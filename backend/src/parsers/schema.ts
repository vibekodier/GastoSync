import { z } from "zod";

export const EventSourceSchema = z.enum([
  "SMS_GCASH",
  "GMAIL_SHOPEE",
  "GMAIL_LAZADA",
  "GMAIL_TIKTOK",
]);

export const ParsedTransactionItemSchema = z.object({
  name: z.string().trim().min(1),
  quantity: z.number().int().positive(),
  priceCentavos: z.number().int().nonnegative(),
});

export const ParsedTransactionSchema = z.object({
  source: EventSourceSchema,
  externalRef: z.string().trim().min(1),
  amountCentavos: z.number().int().positive(),
  merchant: z.string().trim().min(1),
  paymentMethod: z.string().trim().min(1).nullable(),
  occurredAt: z.date(),
  items: z.array(ParsedTransactionItemSchema),
});

export type EventSourceType = z.infer<typeof EventSourceSchema>;
export type ParsedTransactionItem = z.infer<typeof ParsedTransactionItemSchema>;
export type ParsedTransaction = z.infer<typeof ParsedTransactionSchema>;
