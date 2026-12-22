import { extractReceiptItems, extractTotalCentavos } from "./helpers";
import type { EmailParseInput } from "./shopee";
import { ParsedTransactionSchema, type ParsedTransaction } from "./schema";

const TIKTOK_ORDER_ID_REGEX = /Order\s*ID\s*:?\s*#?([A-Za-z0-9-]{6,})/i;
const TIKTOK_PAYMENT_METHOD_REGEX = /Payment\s+Method\s*:?\s*([^\n]+)/i;

/**
 * Tier 2 parser for TikTok Shop "Your order is confirmed!" emails.
 * Payment method is typically absent in TikTok Shop emails (stored as null).
 */
export function parseTikTokEmail(input: EmailParseInput): ParsedTransaction | null {
  const { email, fallbackDate } = input;

  const orderMatch = email.text.match(TIKTOK_ORDER_ID_REGEX);
  const externalRef = orderMatch?.[1] ?? null;
  const amountCentavos = extractTotalCentavos(email.text);
  const occurredAt = email.date ?? fallbackDate ?? null;

  if (!externalRef || amountCentavos === null || occurredAt === null) {
    return null;
  }

  const paymentMethodMatch = email.text.match(TIKTOK_PAYMENT_METHOD_REGEX);
  const paymentMethod = paymentMethodMatch?.[1]?.trim() || null;

  const parsed = ParsedTransactionSchema.safeParse({
    source: "GMAIL_TIKTOK",
    externalRef,
    amountCentavos,
    merchant: "TikTok Shop",
    paymentMethod,
    occurredAt,
    items: extractReceiptItems(email.text),
  });

  return parsed.success ? parsed.data : null;
}
