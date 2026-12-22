import { extractReceiptItems, extractTotalCentavos } from "./helpers";
import type { EmailParseInput } from "./shopee";
import { ParsedTransactionSchema, type ParsedTransaction } from "./schema";

const LAZADA_ADS_CUTOFF_REGEX = /don['’]t\s+forget\s+to\s+buy\s+these/i;
const LAZADA_ORDER_ID_REGEX = /Order\s*(?:Number|ID|No\.?|#)\s*:?\s*#?([A-Za-z0-9-]{5,})/i;
const LAZADA_PAYMENT_METHOD_REGEX = /(?:Paid\s+by|Payment\s+Method)\s*:?\s*([^\n]+)/i;

/**
 * Strips embedded product recommendation ads appended to Lazada order emails.
 */
export function stripLazadaAds(text: string): string {
  const match = LAZADA_ADS_CUTOFF_REGEX.exec(text);
  return match ? text.slice(0, match.index).trim() : text;
}

/**
 * Tier 2 parser for Lazada "Order Being Processed #<ID>" emails.
 */
export function parseLazadaEmail(input: EmailParseInput): ParsedTransaction | null {
  const { email, subjectRef, fallbackDate } = input;
  const cleanText = stripLazadaAds(email.text);

  const bodyOrderMatch = cleanText.match(LAZADA_ORDER_ID_REGEX);
  const subjectOrderMatch = email.subject.match(LAZADA_ORDER_ID_REGEX);
  const externalRef = subjectRef?.trim() || bodyOrderMatch?.[1] || subjectOrderMatch?.[1] || null;

  const amountCentavos = extractTotalCentavos(cleanText);
  const occurredAt = email.date ?? fallbackDate ?? null;

  if (!externalRef || amountCentavos === null || occurredAt === null) {
    return null;
  }

  const paymentMethodMatch = cleanText.match(LAZADA_PAYMENT_METHOD_REGEX);
  const paymentMethod = paymentMethodMatch?.[1]?.trim() || null;

  const parsed = ParsedTransactionSchema.safeParse({
    source: "GMAIL_LAZADA",
    externalRef,
    amountCentavos,
    merchant: "Lazada",
    paymentMethod,
    occurredAt,
    items: extractReceiptItems(cleanText),
  });

  return parsed.success ? parsed.data : null;
}
