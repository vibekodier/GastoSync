import { z } from "zod";

export const MAX_INT32 = 2_147_483_647;

export const EventSourceSchema = z.enum([
  "SMS_GCASH",
  "GMAIL_SHOPEE",
  "GMAIL_LAZADA",
  "GMAIL_TIKTOK",
]);

export const ParsedTransactionItemSchema = z.object({
  name: z.string().trim().min(1).max(300),
  quantity: z.number().int().positive().max(MAX_INT32),
  priceCentavos: z.number().int().nonnegative().max(MAX_INT32),
});

export const ParsedTransactionSchema = z.object({
  source: EventSourceSchema,
  externalRef: z.string().trim().min(1).max(255),
  amountCentavos: z.number().int().positive().max(MAX_INT32),
  merchant: z.string().trim().min(1).max(200),
  category: z.string().trim().min(1).max(100).optional(),
  paymentMethod: z.string().trim().min(1).max(100).nullable(),
  occurredAt: z.date(),
  items: z.array(ParsedTransactionItemSchema).max(200),
});

export type EventSourceType = z.infer<typeof EventSourceSchema>;
export type ParsedTransactionItem = z.infer<typeof ParsedTransactionItemSchema>;
export type ParsedTransaction = z.infer<typeof ParsedTransactionSchema>;
