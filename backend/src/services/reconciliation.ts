import type {
  EventSource,
  RawEvent,
  RawEventStatus,
  ReviewStatus,
  Transaction,
  TransactionItem,
} from "../generated/prisma/client";
import { DEFAULT_CATEGORY, resolveTransactionCategory } from "../parsers/categorize";
import type { ParsedTransaction } from "../parsers/schema";

export type ReceiptSource = Exclude<EventSource, "SMS_GCASH">;

export interface TransactionWithItems extends Transaction {
  items: TransactionItem[];
}

export interface TransactionCandidate extends TransactionWithItems {
  paymentEvent?: { source: EventSource } | null;
  receiptEvent?: { source: EventSource } | null;
}

export interface ReconciliationTx {
  rawEvent: {
    update(args: {
      where: { id: number };
      data: { status: RawEventStatus; errorReason: string | null };
    }): Promise<RawEvent>;
  };
  transaction: {
    findUnique(args: {
      where: { paymentEventId: number } | { receiptEventId: number };
      include: { items: true };
    }): Promise<TransactionWithItems | null>;
    findMany(args: {
      where: {
        amountCentavos: number;
        paymentEventId: null | { not: null };
        receiptEventId: null | { not: null };
        reviewStatus: { not: ReviewStatus };
        occurredAt: { gte: Date; lte: Date };
      };
      include: {
        paymentEvent?: { select: { source: true } };
        receiptEvent?: { select: { source: true } };
        items: true;
      };
    }): Promise<TransactionCandidate[]>;
    create(args: {
      data: {
        amountCentavos: number;
        merchant: string;
        category: string;
        paymentMethod: string | null;
        occurredAt: Date;
        paymentEventId?: number | null;
        receiptEventId?: number | null;
        items?: {
          create: Array<{
            name: string;
            quantity: number;
            priceCentavos: number;
          }>;
        };
      };
      include: { items: true };
    }): Promise<TransactionWithItems>;
    update(args: {
      where: {
        id: number;
        AND: { paymentEventId: null } | { receiptEventId: null };
      };
      data: {
        paymentEventId?: number;
        receiptEventId?: number;
        merchant?: string;
        category?: string;
        paymentMethod?: string | null;
        occurredAt?: Date;
        items?: {
          create: Array<{
            name: string;
            quantity: number;
            priceCentavos: number;
          }>;
        };
      };
      include: { items: true };
    }): Promise<TransactionWithItems>;
  };
}

export interface ReconciliationStore {
  $transaction<R>(fn: (tx: ReconciliationTx) => Promise<R>): Promise<R>;
}

export type ReconcileResult =
  | { action: "CREATED"; transaction: TransactionWithItems; rawEvent: RawEvent }
  | { action: "MATCHED"; transaction: TransactionWithItems; rawEvent: RawEvent }
  | { action: "ALREADY_LINKED"; transaction: TransactionWithItems; rawEvent: RawEvent };

const DAY_MS = 24 * 60 * 60 * 1000;

const RECEIPT_WINDOWS_MS: Record<ReceiptSource, { beforePaymentMs: number; afterPaymentMs: number }> =
  {
    // Shopee "Your order #ID has been delivered" can arrive days after GCash payment
    GMAIL_SHOPEE: { beforePaymentMs: 1 * DAY_MS, afterPaymentMs: 14 * DAY_MS },
    GMAIL_LAZADA: { beforePaymentMs: 1 * DAY_MS, afterPaymentMs: 2 * DAY_MS },
    GMAIL_TIKTOK: { beforePaymentMs: 1 * DAY_MS, afterPaymentMs: 2 * DAY_MS },
  };

const MAX_BEFORE_PAYMENT_MS = 1 * DAY_MS;
const MAX_AFTER_PAYMENT_MS = 14 * DAY_MS;

const GCASH_MERCHANT_PATTERNS: Record<ReceiptSource, RegExp> = {
  GMAIL_SHOPEE: /\bshopee/i,
  GMAIL_LAZADA: /\blazada/i,
  GMAIL_TIKTOK: /\btik\s*tok/i,
};

export function isPaymentSource(source: EventSource): source is "SMS_GCASH" {
  return source === "SMS_GCASH";
}

export function isReceiptSource(source: EventSource): source is ReceiptSource {
  return source !== "SMS_GCASH";
}

export function doesGcashMerchantMatchReceiptSource(
  gcashMerchant: string,
  receiptSource: ReceiptSource,
): boolean {
  return GCASH_MERCHANT_PATTERNS[receiptSource].test(gcashMerchant);
}

/**
 * Only reconcile a shopping receipt with a GCash SMS when the receipt either
 * omits payment method (e.g. TikTok Shop) or explicitly indicates GCash.
 * Prevents merging Cash On Delivery / ShopeePay / card orders with GCash SMS.
 */
export function isCompatibleReceiptPaymentMethod(paymentMethod: string | null): boolean {
  if (paymentMethod === null || !paymentMethod.trim()) {
    return true;
  }
  return /\bg\s*-?\s*cash\b/i.test(paymentMethod);
}

export function getReconciliationWindow(receiptSource: ReceiptSource): {
  beforePaymentMs: number;
  afterPaymentMs: number;
} {
  return RECEIPT_WINDOWS_MS[receiptSource];
}

export function isWithinReconciliationWindow(
  paymentAt: Date,
  receiptAt: Date,
  receiptSource: ReceiptSource,
): boolean {
  const deltaMs = receiptAt.getTime() - paymentAt.getTime();
  const { beforePaymentMs, afterPaymentMs } = getReconciliationWindow(receiptSource);
  return deltaMs >= -beforePaymentMs && deltaMs <= afterPaymentMs;
}

function pickClosestCandidate(
  candidates: TransactionCandidate[],
  targetTimeMs: number,
): TransactionCandidate | null {
  let best: TransactionCandidate | null = null;
  let bestDiff = Number.POSITIVE_INFINITY;

  for (const candidate of candidates) {
    const diff = Math.abs(candidate.occurredAt.getTime() - targetTimeMs);
    if (diff < bestDiff) {
      best = candidate;
      bestDiff = diff;
    }
  }

  return best;
}

/**
 * Links a parsed RawEvent to an existing counterpart Transaction across channels
 * (GCash SMS <-> Shopee/Lazada/TikTok receipt) or creates a new Transaction + items,
 * and marks the RawEvent PARSED atomically in a single DB transaction.
 */
export async function reconcileParsedTransaction(
  db: ReconciliationStore,
  rawEventId: number,
  parsed: ParsedTransaction,
): Promise<ReconcileResult> {
  return db.$transaction(async (tx) => {
    const existingForEvent = await tx.transaction.findUnique({
      where: isPaymentSource(parsed.source)
        ? { paymentEventId: rawEventId }
        : { receiptEventId: rawEventId },
      include: { items: true },
    });
    if (existingForEvent) {
      const rawEvent = await tx.rawEvent.update({
        where: { id: rawEventId },
        data: { status: "PARSED", errorReason: null },
      });
      return { action: "ALREADY_LINKED", transaction: existingForEvent, rawEvent };
    }

    let action: "CREATED" | "MATCHED";
    let transaction: TransactionWithItems;
    const category = resolveTransactionCategory(parsed);

    if (isPaymentSource(parsed.source)) {
      const paymentTimeMs = parsed.occurredAt.getTime();
      const candidates = await tx.transaction.findMany({
        where: {
          amountCentavos: parsed.amountCentavos,
          paymentEventId: null,
          receiptEventId: { not: null },
          reviewStatus: { not: "DISMISSED" },
          occurredAt: {
            gte: new Date(paymentTimeMs - MAX_BEFORE_PAYMENT_MS),
            lte: new Date(paymentTimeMs + MAX_AFTER_PAYMENT_MS),
          },
        },
        include: {
          receiptEvent: { select: { source: true } },
          items: true,
        },
      });

      const eligible = candidates.filter((candidate) => {
        const receiptSource = candidate.receiptEvent?.source;
        if (!receiptSource || !isReceiptSource(receiptSource)) {
          return false;
        }
        return (
          isCompatibleReceiptPaymentMethod(candidate.paymentMethod) &&
          doesGcashMerchantMatchReceiptSource(parsed.merchant, receiptSource) &&
          isWithinReconciliationWindow(parsed.occurredAt, candidate.occurredAt, receiptSource)
        );
      });

      const match = pickClosestCandidate(eligible, paymentTimeMs);
      if (match) {
        transaction = await tx.transaction.update({
          where: { id: match.id, AND: { paymentEventId: null } },
          data: {
            paymentEventId: rawEventId,
            paymentMethod: "GCash",
            ...(match.reviewStatus === "PENDING_REVIEW" &&
            match.category === DEFAULT_CATEGORY &&
            category !== DEFAULT_CATEGORY
              ? { category }
              : {}),
            occurredAt:
              match.reviewStatus === "PENDING_REVIEW" ? parsed.occurredAt : match.occurredAt,
          },
          include: { items: true },
        });
        action = "MATCHED";
      } else {
        transaction = await tx.transaction.create({
          data: {
            amountCentavos: parsed.amountCentavos,
            merchant: parsed.merchant,
            category,
            paymentMethod: parsed.paymentMethod,
            occurredAt: parsed.occurredAt,
            paymentEventId: rawEventId,
            receiptEventId: null,
          },
          include: { items: true },
        });
        action = "CREATED";
      }
    } else {
      const receiptSource = parsed.source;
      let match: TransactionCandidate | null = null;

      if (isCompatibleReceiptPaymentMethod(parsed.paymentMethod)) {
        const receiptTimeMs = parsed.occurredAt.getTime();
        const { beforePaymentMs, afterPaymentMs } = getReconciliationWindow(receiptSource);

        const candidates = await tx.transaction.findMany({
          where: {
            amountCentavos: parsed.amountCentavos,
            receiptEventId: null,
            paymentEventId: { not: null },
            reviewStatus: { not: "DISMISSED" },
            occurredAt: {
              gte: new Date(receiptTimeMs - afterPaymentMs),
              lte: new Date(receiptTimeMs + beforePaymentMs),
            },
          },
          include: {
            paymentEvent: { select: { source: true } },
            items: true,
          },
        });

        const eligible = candidates.filter((candidate) => {
          if (candidate.paymentEvent?.source !== "SMS_GCASH") {
            return false;
          }
          return (
            doesGcashMerchantMatchReceiptSource(candidate.merchant, receiptSource) &&
            isWithinReconciliationWindow(candidate.occurredAt, parsed.occurredAt, receiptSource)
          );
        });

        match = pickClosestCandidate(eligible, receiptTimeMs);
      }

      const itemsCreate =
        parsed.items.length > 0
          ? {
              create: parsed.items.map((item) => ({
                name: item.name,
                quantity: item.quantity,
                priceCentavos: item.priceCentavos,
              })),
            }
          : undefined;

      if (match) {
        transaction = await tx.transaction.update({
          where: { id: match.id, AND: { receiptEventId: null } },
          data: {
            receiptEventId: rawEventId,
            merchant:
              match.reviewStatus === "PENDING_REVIEW" ? parsed.merchant : match.merchant,
            ...(match.reviewStatus === "PENDING_REVIEW" && category !== DEFAULT_CATEGORY
              ? { category }
              : {}),
            items: itemsCreate,
          },
          include: { items: true },
        });
        action = "MATCHED";
      } else {
        transaction = await tx.transaction.create({
          data: {
            amountCentavos: parsed.amountCentavos,
            merchant: parsed.merchant,
            category,
            paymentMethod: parsed.paymentMethod,
            occurredAt: parsed.occurredAt,
            paymentEventId: null,
            receiptEventId: rawEventId,
            items: itemsCreate,
          },
          include: { items: true },
        });
        action = "CREATED";
      }
    }

    const rawEvent = await tx.rawEvent.update({
      where: { id: rawEventId },
      data: { status: "PARSED", errorReason: null },
    });

    return { action, transaction, rawEvent };
  });
}
