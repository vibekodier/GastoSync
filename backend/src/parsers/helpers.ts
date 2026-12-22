import { MAX_INT32, type ParsedTransactionItem } from "./schema";

const CURRENCY_AMOUNT_PATTERN = /(?:₱|PHP|PhP|P)\s*[\d,]+(?:\.\d{1,2})?/i;

const SUMMARY_START_PATTERN =
  /^(?:merchandise\s+subtotal|item\s+subtotal|subtotal|shipping\s+subtotal|shipping\s+fee|shipping\s+cost|delivery\s+fee|delivery\s+cost|delivery\s*:?\s*(?:$|free\b|₱|PHP|PhP|P)|shopee\s+voucher|voucher\s+discount|order\s+total|total\s+payment|total\s+paid|total\s+amount|grand\s+total|total\s*(?:\([^)]*\))?\s*:?\s*(?:$|₱|PHP|PhP|P))/i;

const META_LINE_PATTERN =
  /^(?:order\s*(?:id|no\.?|number|#)|order\s+date|order\s+time|payment\s+(?:method|time|date)|paid\s+by|shipping\s+address|delivery\s+address|billing\s+address|recipient|status|your\s+order|hi\b|hello\b|dear\b|thank\s+you)/i;

const VARIATION_LINE_PATTERN = /^(?:variation|variant|color|colour|size|option)\s*:/i;

const QTY_ONLY_PATTERN = /^(?:(?:qty|quantity)\s*:?\s*|[x×]\s*)(\d+)$/i;

const PRICE_ONLY_PATTERN = /^(?:₱|PHP|PhP|P)\s*([\d,]+(?:\.\d{1,2})?)$/i;

/**
 * Parses a PHP peso amount string into exact integer centavos without floating-point math.
 * Rejects negative values (e.g. "-₱20.00" voucher discounts).
 */
export function parsePhpToCentavos(raw: string): number | null {
  const cleaned = raw.trim();
  const match = cleaned.match(
    /^(?:(?:₱|PHP|PhP|P)\s*)?(\d{1,3}(?:,\d{3})*|\d+)(?:\.(\d{1,2}))?(?:\s*pesos?)?$/i,
  );
  if (!match) {
    return null;
  }

  const intPart = match[1];
  const fracPart = match[2];
  if (!intPart) {
    return null;
  }

  const pesos = Number.parseInt(intPart.replace(/,/g, ""), 10);
  const centavos = fracPart ? Number.parseInt(fracPart.padEnd(2, "0"), 10) : 0;

  if (!Number.isSafeInteger(pesos) || !Number.isSafeInteger(centavos)) {
    return null;
  }

  const total = pesos * 100 + centavos;
  if (!Number.isSafeInteger(total) || total > MAX_INT32) {
    return null;
  }

  return total;
}

/**
 * Parses GCash SMS timestamp ("MM-DD-YY hh:mm:ss AM/PM") in Philippine Time (UTC+08:00).
 */
export function parseGcashTimestamp(raw: string): Date | null {
  const match = raw
    .trim()
    .match(/^(\d{2})-(\d{2})-(\d{2,4})\s+(\d{1,2}):(\d{2}):(\d{2})\s*([AP]M)$/i);
  if (!match) {
    return null;
  }

  const month = Number.parseInt(match[1] ?? "", 10);
  const day = Number.parseInt(match[2] ?? "", 10);
  const yearRaw = match[3] ?? "";
  const year = yearRaw.length === 2 ? 2000 + Number.parseInt(yearRaw, 10) : Number.parseInt(yearRaw, 10);
  const hour12 = Number.parseInt(match[4] ?? "", 10);
  const minute = Number.parseInt(match[5] ?? "", 10);
  const second = Number.parseInt(match[6] ?? "", 10);
  const meridiem = (match[7] ?? "").toUpperCase();

  if (month < 1 || month > 12 || day < 1 || day > 31) {
    return null;
  }
  if (hour12 < 1 || hour12 > 12 || minute > 59 || second > 59) {
    return null;
  }

  let hour24 = hour12 % 12;
  if (meridiem === "PM") {
    hour24 += 12;
  }

  // Validate real calendar date (rejects e.g. Feb 31)
  const calendarCheck = new Date(Date.UTC(year, month - 1, day));
  if (
    calendarCheck.getUTCFullYear() !== year ||
    calendarCheck.getUTCMonth() !== month - 1 ||
    calendarCheck.getUTCDate() !== day
  ) {
    return null;
  }

  const iso =
    `${String(year).padStart(4, "0")}-${String(month).padStart(2, "0")}-${String(day).padStart(2, "0")}` +
    `T${String(hour24).padStart(2, "0")}:${String(minute).padStart(2, "0")}:${String(second).padStart(2, "0")}+08:00`;

  const parsed = new Date(iso);
  return Number.isNaN(parsed.getTime()) ? null : parsed;
}

/**
 * Extracts the final Total Paid in centavos from normalized receipt text,
 * ignoring subtotals, shipping/delivery fees, and voucher discounts.
 */
export function extractTotalCentavos(text: string): number | null {
  const explicitTotalPattern = new RegExp(
    `(?:Total\\s+Payment|Order\\s+Total|Total\\s+Paid|Total\\s+Amount|Amount\\s+Paid|Grand\\s+Total)(?:\\s*\\([^)]*\\))?\\s*:?\\s*(${CURRENCY_AMOUNT_PATTERN.source})`,
    "i",
  );
  const explicitMatch = text.match(explicitTotalPattern);
  if (explicitMatch?.[1]) {
    return parsePhpToCentavos(explicitMatch[1]);
  }

  const standaloneTotalPattern = new RegExp(
    `(?:^|\\n)\\s*Total(?:\\s*\\([^)]*\\))?\\s*:?\\s*(${CURRENCY_AMOUNT_PATTERN.source})`,
    "i",
  );
  const standaloneMatch = text.match(standaloneTotalPattern);
  if (standaloneMatch?.[1]) {
    return parsePhpToCentavos(standaloneMatch[1]);
  }

  return null;
}

/**
 * Extracts itemized product rows from normalized receipt text.
 * Stops scanning once the price summary section begins.
 */
export function extractReceiptItems(text: string): ParsedTransactionItem[] {
  const lines = text
    .split("\n")
    .map((line) => line.trim())
    .filter((line) => line.length > 0);

  const items: ParsedTransactionItem[] = [];

  for (let i = 0; i < lines.length; i++) {
    const line = lines[i];
    if (!line) {
      continue;
    }

    if (SUMMARY_START_PATTERN.test(line)) {
      break;
    }

    if (META_LINE_PATTERN.test(line) || VARIATION_LINE_PATTERN.test(line)) {
      continue;
    }

    // Pattern 1: "Item Name x2 ₱150.00" or "Item Name Qty: 2 ₱150.00"
    const inlineQtyThenPrice = line.match(
      /^(.+?)\s+(?:(?:qty|quantity)\s*:?\s*|[x×]\s*)(\d+)\s+((?:₱|PHP|PhP|P)\s*[\d,]+(?:\.\d{1,2})?)$/i,
    );
    if (inlineQtyThenPrice?.[1] && inlineQtyThenPrice[2] && inlineQtyThenPrice[3]) {
      const priceCentavos = parsePhpToCentavos(inlineQtyThenPrice[3]);
      const quantity = Number.parseInt(inlineQtyThenPrice[2], 10);
      if (priceCentavos !== null && quantity > 0) {
        items.push({ name: inlineQtyThenPrice[1].trim(), quantity, priceCentavos });
      }
      continue;
    }

    // Pattern 2: "Item Name ₱150.00 x2" or "Item Name ₱150.00 Qty: 2"
    const inlinePriceThenQty = line.match(
      /^(.+?)\s+((?:₱|PHP|PhP|P)\s*[\d,]+(?:\.\d{1,2})?)\s+(?:(?:qty|quantity)\s*:?\s*|[x×]\s*)(\d+)$/i,
    );
    if (inlinePriceThenQty?.[1] && inlinePriceThenQty[2] && inlinePriceThenQty[3]) {
      const priceCentavos = parsePhpToCentavos(inlinePriceThenQty[2]);
      const quantity = Number.parseInt(inlinePriceThenQty[3], 10);
      if (priceCentavos !== null && quantity > 0) {
        items.push({ name: inlinePriceThenQty[1].trim(), quantity, priceCentavos });
      }
      continue;
    }

    // Pattern 3: "Item Name ₱150.00" (single line, no explicit qty -> default 1)
    const inlinePriceOnly = line.match(
      /^(.+?)\s+((?:₱|PHP|PhP|P)\s*[\d,]+(?:\.\d{1,2})?)$/i,
    );
    if (inlinePriceOnly?.[1] && inlinePriceOnly[2]) {
      const name = inlinePriceOnly[1].trim();
      const priceCentavos = parsePhpToCentavos(inlinePriceOnly[2]);
      if (priceCentavos !== null && name.length > 0 && !SUMMARY_START_PATTERN.test(name)) {
        items.push({ name, quantity: 1, priceCentavos });
      }
      continue;
    }

    // Pattern 4: Multi-line item block (name, optional variation, qty, price)
    if (QTY_ONLY_PATTERN.test(line) || PRICE_ONLY_PATTERN.test(line)) {
      continue;
    }

    let quantity: number | null = null;
    let priceCentavos: number | null = null;
    let consumed = i;

    for (let j = i + 1; j <= Math.min(i + 3, lines.length - 1); j++) {
      const next = lines[j];
      if (!next || SUMMARY_START_PATTERN.test(next) || META_LINE_PATTERN.test(next)) {
        break;
      }

      if (VARIATION_LINE_PATTERN.test(next)) {
        consumed = j;
        continue;
      }

      const qtyAndPrice = next.match(
        /^(?:(?:qty|quantity)\s*:?\s*|[x×]\s*)(\d+)\s+((?:₱|PHP|PhP|P)\s*[\d,]+(?:\.\d{1,2})?)$/i,
      );
      if (qtyAndPrice?.[1] && qtyAndPrice[2]) {
        quantity = Number.parseInt(qtyAndPrice[1], 10);
        priceCentavos = parsePhpToCentavos(qtyAndPrice[2]);
        consumed = j;
        break;
      }

      const qtyMatch = next.match(QTY_ONLY_PATTERN);
      if (qtyMatch?.[1] && quantity === null) {
        quantity = Number.parseInt(qtyMatch[1], 10);
        consumed = j;
        if (priceCentavos !== null) {
          break;
        }
        continue;
      }

      const priceMatch = next.match(PRICE_ONLY_PATTERN);
      if (priceMatch?.[1] && priceCentavos === null) {
        priceCentavos = parsePhpToCentavos(next);
        consumed = j;
        if (quantity !== null) {
          break;
        }
        continue;
      }

      break;
    }

    if (quantity !== null && quantity > 0 && priceCentavos !== null) {
      items.push({ name: line, quantity, priceCentavos });
      i = consumed;
    }
  }

  return items;
}
