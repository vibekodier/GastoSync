import { extractReceiptItems, extractTotalCentavos } from "./helpers";
import type { DecodedEmail } from "./mimeDecoder";
import { ParsedTransactionSchema, type ParsedTransaction } from "./schema";

export interface EmailParseInput {
  email: DecodedEmail;
  subjectRef?: string | null;
  fallbackDate?: Date;
}

const SHOPEE_ORDER_ID_REGEX = /Order\s*(?:ID|No\.?|#)\s*:?\s*#?([A-Za-z0-9-]{6,})/i;
const SHOPEE_PAYMENT_METHOD_REGEX = /Payment\s+Method\s*:?\s*([^\n]+)/i;

/**
 * Tier 2 parser for Shopee receipt emails ("Your order #<ID> has been delivered"
 * or "Your payment has been confirmed").
 */
export function parseShopeeEmail(input: EmailParseInput): ParsedTransaction | null {
  const { email, subjectRef, fallbackDate } = input;

  const bodyOrderMatch = email.text.match(SHOPEE_ORDER_ID_REGEX);
  const subjectOrderMatch = email.subject.match(SHOPEE_ORDER_ID_REGEX);
  const externalRef = subjectRef?.trim() || bodyOrderMatch?.[1] || subjectOrderMatch?.[1] || null;

  const amountCentavos = extractTotalCentavos(email.text);
  const occurredAt = email.date ?? fallbackDate ?? null;

  if (!externalRef || amountCentavos === null || occurredAt === null) {
    return null;
  }

  const paymentMethodMatch = email.text.match(SHOPEE_PAYMENT_METHOD_REGEX);
  const paymentMethod = paymentMethodMatch?.[1]?.trim() || null;

  const parsed = ParsedTransactionSchema.safeParse({
    source: "GMAIL_SHOPEE",
    externalRef,
    amountCentavos,
    merchant: "Shopee",
    paymentMethod,
    occurredAt,
    items: extractReceiptItems(email.text),
  });

  return parsed.success ? parsed.data : null;
}
