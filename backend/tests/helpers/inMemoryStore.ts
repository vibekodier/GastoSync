import {
  Prisma,
  type RawEvent,
  type Transaction,
  type TransactionItem,
} from "../../src/generated/prisma/client";
import type { AppStore } from "../../src/app";
import type { TransactionListWhere } from "../../src/routes/transactions";
import type { TransactionCandidate, TransactionWithItems } from "../../src/services/reconciliation";

function makeKnownError(code: "P2002" | "P2025"): Prisma.PrismaClientKnownRequestError {
  return new Prisma.PrismaClientKnownRequestError(`Simulated ${code}`, {
    code,
    clientVersion: "7.9.1",
  });
}

function matchesListWhere(t: Transaction, where: TransactionListWhere): boolean {
  if (where.reviewStatus && t.reviewStatus !== where.reviewStatus) return false;
  if (where.occurredAt?.gte && t.occurredAt < where.occurredAt.gte) return false;
  if (where.occurredAt?.lt && t.occurredAt >= where.occurredAt.lt) return false;
  if (where.OR) {
    const [older, sameTime] = where.OR;
    const afterCursor =
      t.occurredAt < older.occurredAt.lt ||
      (t.occurredAt.getTime() === sameTime.occurredAt.getTime() && t.id < sameTime.id.lt);
    if (!afterCursor) return false;
  }
  return true;
}

export interface SeedTransactionInput {
  amountCentavos: number;
  occurredAt: string;
  merchant?: string;
  category?: string;
  reviewStatus?: Transaction["reviewStatus"];
  items?: Array<{ name: string; quantity: number; priceCentavos: number }>;
}

/**
 * In-memory fake implementing the full AppStore (ingest + transactions + summary)
 * with Prisma-like unique (P2002) and not-found (P2025) semantics.
 */
export function createInMemoryStore() {
  const rawEvents: RawEvent[] = [];
  const transactions: Transaction[] = [];
  const items: TransactionItem[] = [];
  let nextRawEventId = 1;
  let nextTxId = 1;
  let nextItemId = 1;

  function hydrate(tx: Transaction): TransactionWithItems {
    return { ...tx, items: items.filter((item) => item.transactionId === tx.id) };
  }

  function addItems(
    transactionId: number,
    toCreate: Array<{ name: string; quantity: number; priceCentavos: number }>,
  ): void {
    for (const item of toCreate) {
      items.push({
        id: nextItemId++,
        transactionId,
        name: item.name,
        quantity: item.quantity,
        priceCentavos: item.priceCentavos,
        category: null,
      });
    }
  }

  function seedTransaction(input: SeedTransactionInput): Transaction {
    const created: Transaction = {
      id: nextTxId++,
      amountCentavos: input.amountCentavos,
      merchant: input.merchant ?? "Test Merchant",
      category: input.category ?? "Uncategorized",
      paymentMethod: null,
      occurredAt: new Date(input.occurredAt),
      reviewStatus: input.reviewStatus ?? "PENDING_REVIEW",
      paymentEventId: null,
      receiptEventId: null,
    };
    transactions.push(created);
    addItems(created.id, input.items ?? []);
    return created;
  }

  const store: AppStore = {
    rawEvent: {
      async create({ data }) {
        const keyCollision = rawEvents.some((e) => e.idempotencyKey === data.idempotencyKey);
        const refCollision =
          data.externalRef !== null &&
          rawEvents.some((e) => e.source === data.source && e.externalRef === data.externalRef);
        if (keyCollision || refCollision) {
          throw makeKnownError("P2002");
        }

        const created: RawEvent = { id: nextRawEventId++, ...data };
        rawEvents.push(created);
        return created;
      },

      async findUnique({ where }) {
        if ("idempotencyKey" in where) {
          return rawEvents.find((e) => e.idempotencyKey === where.idempotencyKey) ?? null;
        }
        const { source, externalRef } = where.source_externalRef;
        return rawEvents.find((e) => e.source === source && e.externalRef === externalRef) ?? null;
      },
    },

    transaction: {
      async findMany({ where, take }) {
        return transactions
          .filter((t) => matchesListWhere(t, where))
          .sort((a, b) => b.occurredAt.getTime() - a.occurredAt.getTime() || b.id - a.id)
          .slice(0, take)
          .map(hydrate);
      },

      async create({ data }) {
        const created: Transaction = {
          id: nextTxId++,
          amountCentavos: data.amountCentavos,
          merchant: data.merchant,
          category: data.category,
          paymentMethod: data.paymentMethod,
          occurredAt: data.occurredAt,
          reviewStatus: data.reviewStatus,
          paymentEventId: null,
          receiptEventId: null,
        };
        transactions.push(created);
        return hydrate(created);
      },

      async update({ where, data }) {
        const tx = transactions.find((t) => t.id === where.id);
        if (!tx) throw makeKnownError("P2025");
        if (data.merchant !== undefined) tx.merchant = data.merchant;
        if (data.category !== undefined) tx.category = data.category;
        if (data.reviewStatus !== undefined) tx.reviewStatus = data.reviewStatus;
        return hydrate(tx);
      },

      async delete({ where }) {
        const index = transactions.findIndex((t) => t.id === where.id);
        if (index === -1) throw makeKnownError("P2025");
        const [removed] = transactions.splice(index, 1);
        for (let i = items.length - 1; i >= 0; i--) {
          if (items[i]?.transactionId === where.id) {
            items.splice(i, 1);
          }
        }
        return removed;
      },

      async groupBy({ where }) {
        const groups = new Map<
          string,
          {
            category: string;
            reviewStatus: Transaction["reviewStatus"];
            _sum: { amountCentavos: number | null };
            _count: { _all: number };
          }
        >();

        for (const t of transactions) {
          if (t.reviewStatus === where.reviewStatus.not) continue;
          if (t.occurredAt < where.occurredAt.gte || t.occurredAt >= where.occurredAt.lt) continue;

          const key = `${t.category}\0${t.reviewStatus}`;
          const group = groups.get(key) ?? {
            category: t.category,
            reviewStatus: t.reviewStatus,
            _sum: { amountCentavos: 0 },
            _count: { _all: 0 },
          };
          group._sum.amountCentavos = (group._sum.amountCentavos ?? 0) + t.amountCentavos;
          group._count._all += 1;
          groups.set(key, group);
        }

        return [...groups.values()];
      },
    },

    async $transaction(fn) {
      return fn({
        rawEvent: {
          async update({ where, data }) {
            const event = rawEvents.find((e) => e.id === where.id);
            if (!event) throw new Error(`RawEvent ${where.id} not found`);
            event.status = data.status;
            event.errorReason = data.errorReason;
            return { ...event };
          },
        },

        transaction: {
          async findUnique({ where }) {
            const found =
              "paymentEventId" in where
                ? transactions.find((t) => t.paymentEventId === where.paymentEventId)
                : transactions.find((t) => t.receiptEventId === where.receiptEventId);
            return found ? hydrate(found) : null;
          },

          async findMany({ where, include }) {
            return transactions
              .filter((t) => {
                if (t.amountCentavos !== where.amountCentavos) return false;
                if (where.paymentEventId === null && t.paymentEventId !== null) return false;
                if (where.paymentEventId !== null && t.paymentEventId === null) return false;
                if (where.receiptEventId === null && t.receiptEventId !== null) return false;
                if (where.receiptEventId !== null && t.receiptEventId === null) return false;
                if (t.reviewStatus === where.reviewStatus.not) return false;
                return t.occurredAt >= where.occurredAt.gte && t.occurredAt <= where.occurredAt.lte;
              })
              .map((t): TransactionCandidate => {
                const candidate: TransactionCandidate = hydrate(t);
                if (include.paymentEvent) {
                  const pe = rawEvents.find((e) => e.id === t.paymentEventId);
                  candidate.paymentEvent = pe ? { source: pe.source } : null;
                }
                if (include.receiptEvent) {
                  const re = rawEvents.find((e) => e.id === t.receiptEventId);
                  candidate.receiptEvent = re ? { source: re.source } : null;
                }
                return candidate;
              });
          },

          async create({ data }) {
            const created: Transaction = {
              id: nextTxId++,
              amountCentavos: data.amountCentavos,
              merchant: data.merchant,
              category: data.category,
              paymentMethod: data.paymentMethod,
              occurredAt: data.occurredAt,
              reviewStatus: "PENDING_REVIEW",
              paymentEventId: data.paymentEventId ?? null,
              receiptEventId: data.receiptEventId ?? null,
            };
            transactions.push(created);
            addItems(created.id, data.items?.create ?? []);
            return hydrate(created);
          },

          async update({ where, data }) {
            const tx = transactions.find((t) => t.id === where.id);
            if (!tx) throw makeKnownError("P2025");
            if ("paymentEventId" in where.AND && tx.paymentEventId !== null) {
              throw makeKnownError("P2025");
            }
            if ("receiptEventId" in where.AND && tx.receiptEventId !== null) {
              throw makeKnownError("P2025");
            }

            if (data.paymentEventId !== undefined) tx.paymentEventId = data.paymentEventId;
            if (data.receiptEventId !== undefined) tx.receiptEventId = data.receiptEventId;
            if (data.merchant !== undefined) tx.merchant = data.merchant;
            if (data.category !== undefined) tx.category = data.category;
            if (data.paymentMethod !== undefined) tx.paymentMethod = data.paymentMethod;
            if (data.occurredAt !== undefined) tx.occurredAt = data.occurredAt;
            addItems(tx.id, data.items?.create ?? []);
            return hydrate(tx);
          },
        },
      });
    },
  };

  return { store, rawEvents, transactions, items, seedTransaction };
}
