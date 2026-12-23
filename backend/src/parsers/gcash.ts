import { parseGcashTimestamp, parsePhpToCentavos } from "./helpers";
import { ParsedTransactionSchema, type ParsedTransaction } from "./schema";

const GCASH_PAYMENT_REGEX =
  /Your payment of\s+((?:(?:₱|PHP|PhP|P)\s*)?[\d,]+(?:\.\d{1,2})?)\s*(?:pesos?)?\s+to\s+(.+?)\s+has been successfully processed on\s+(\d{2}-\d{2}-\d{2,4}\s+\d{1,2}:\d{2}:\d{2}\s*[AP]M)\.?\s*Ref\.?(?:\s*no\.?|\s*#)\s*([A-Za-z0-9]+)/i;

/**
 * Tier 2 parser for GCash outgoing payment SMS messages.
 * Returns null for non-payment messages (OTPs, promos, incoming transfers, etc.).
 */
export function parseGcashSms(rawSms: string): ParsedTransaction | null {
  const normalized = rawSms.replace(/\s+/g, " ").trim();
  const match = normalized.match(GCASH_PAYMENT_REGEX);
  if (!match) {
    return null;
  }

  const amountRaw = match[1];
  const merchantRaw = match[2];
  const timestampRaw = match[3];
  const refNo = match[4];

  if (!amountRaw || !merchantRaw || !timestampRaw || !refNo) {
    return null;
  }

  const amountCentavos = parsePhpToCentavos(amountRaw);
  const occurredAt = parseGcashTimestamp(timestampRaw);
  if (amountCentavos === null || occurredAt === null) {
    return null;
  }

  const parsed = ParsedTransactionSchema.safeParse({
    source: "SMS_GCASH",
    externalRef: refNo,
    amountCentavos,
    merchant: merchantRaw,
    paymentMethod: "GCash",
    occurredAt,
    items: [],
  });

  return parsed.success ? parsed.data : null;
}
