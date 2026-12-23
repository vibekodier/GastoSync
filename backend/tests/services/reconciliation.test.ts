import { describe, expect, it } from "vitest";
import {
  Prisma,
  type RawEvent,
  type Transaction,
  type TransactionItem,
} from "../../src/generated/prisma/client";
import type { ParsedTransaction } from "../../src/parsers/schema";
import { ingestEmail, ingestSms, type IngestStore } from "../../src/services/ingestPipeline";
import {
  doesGcashMerchantMatchReceiptSource,
  isCompatibleReceiptPaymentMethod,
  isWithinReconciliationWindow,
  reconcileParsedTransaction,
  type TransactionCandidate,
  type TransactionWithItems,
} from "../../src/services/reconciliation";

function makeUniqueError(): Prisma.PrismaClientKnownRequestError {
  return new Prisma.PrismaClientKnownRequestError("Unique constraint failed", {
    code: "P2002",
    clientVersion: "7.10.1",
  });
}

function createInMemoryStore() {
  const rawEvents: RawEvent[] = [];
  const transactions: Transaction[] = [];
  const items: TransactionItem[] = [];
  let nextRawEventId = 1;
  let nextTxId = 1;
  let nextItemId = 1;

  function hydrate(tx: Transaction): TransactionWithItems {
    return {
      ...tx,
      items: items.filter((item) => item.transactionId === tx.id),
    };
  }

  const store: IngestStore = {
    rawEvent: {
      async create({ data }) {
        const keyCollision = rawEvents.some((e) => e.idempotencyKey === data.idempotencyKey);
        const refCollision =
          data.externalRef !== null &&
          rawEvents.some((e) => e.source === data.source && e.externalRef === data.externalRef);

        if (keyCollision || refCollision) {
          throw makeUniqueError();
        }

        const created: RawEvent = {
          id: nextRawEventId++,
          source: data.source,
          idempotencyKey: data.idempotencyKey,
          externalRef: data.externalRef,
          rawPayload: data.rawPayload,
          receivedAt: data.receivedAt,
          status: data.status,
          errorReason: data.errorReason,
        };
        rawEvents.push(created);
        return created;
      },

      async findUnique({ where }) {
        if ("idempotencyKey" in where) {
          return rawEvents.find((e) => e.idempotencyKey === where.idempotencyKey) ?? null;
        }
        const { source, externalRef } = where.source_externalRef;
        return (
          rawEvents.find((e) => e.source === source && e.externalRef === externalRef) ?? null
        );
      },
    },

    async $transaction(fn) {
      return fn({
        rawEvent: {
          async update({ where, data }) {
            const event = rawEvents.find((e) => e.id === where.id);
            if (!event) {
              throw new Error(`RawEvent ${where.id} not found`);
            }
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
                if (t.occurredAt < where.occurredAt.gte || t.occurredAt > where.occurredAt.lte) {
                  return false;
                }
                return true;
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
            if (
              data.paymentEventId != null &&
              transactions.some((t) => t.paymentEventId === data.paymentEventId)
            ) {
              throw makeUniqueError();
            }
            if (
              data.receiptEventId != null &&
              transactions.some((t) => t.receiptEventId === data.receiptEventId)
            ) {
              throw makeUniqueError();
            }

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

            if (data.items?.create) {
              for (const item of data.items.create) {
                items.push({
                  id: nextItemId++,
                  transactionId: created.id,
                  name: item.name,
                  quantity: item.quantity,
                  priceCentavos: item.priceCentavos,
                  category: null,
                });
              }
            }

            return hydrate(created);
          },

          async update({ where, data }) {
            const tx = transactions.find((t) => t.id === where.id);
            if (!tx) {
              throw new Error(`Transaction ${where.id} not found`);
            }
            if ("paymentEventId" in where.AND && tx.paymentEventId !== null) {
              throw new Error("paymentEventId already linked");
            }
            if ("receiptEventId" in where.AND && tx.receiptEventId !== null) {
              throw new Error("receiptEventId already linked");
            }

            if (data.paymentEventId !== undefined) tx.paymentEventId = data.paymentEventId;
            if (data.receiptEventId !== undefined) tx.receiptEventId = data.receiptEventId;
            if (data.merchant !== undefined) tx.merchant = data.merchant;
            if (data.category !== undefined) tx.category = data.category;
            if (data.paymentMethod !== undefined) tx.paymentMethod = data.paymentMethod;
            if (data.occurredAt !== undefined) tx.occurredAt = data.occurredAt;

            if (data.items?.create) {
              for (const item of data.items.create) {
                items.push({
                  id: nextItemId++,
                  transactionId: tx.id,
                  name: item.name,
                  quantity: item.quantity,
                  priceCentavos: item.priceCentavos,
                  category: null,
                });
              }
            }

            return hydrate(tx);
          },
        },
      });
    },
  };

  return { store, rawEvents, transactions, items };
}

describe("reconciliation matching helpers", () => {
  it("matches GCash merchant names to the right shopping receipt source", () => {
    expect(doesGcashMerchantMatchReceiptSource("TikTok repayment", "GMAIL_TIKTOK")).toBe(true);
    expect(doesGcashMerchantMatchReceiptSource("ShopeePay", "GMAIL_SHOPEE")).toBe(true);
    expect(doesGcashMerchantMatchReceiptSource("Lazada PH", "GMAIL_LAZADA")).toBe(true);
    expect(doesGcashMerchantMatchReceiptSource("GrabFood", "GMAIL_SHOPEE")).toBe(false);
    expect(doesGcashMerchantMatchReceiptSource("TikTok repayment", "GMAIL_LAZADA")).toBe(false);
  });

  it("allows only null or GCash receipt payment methods to reconcile with GCash SMS", () => {
    expect(isCompatibleReceiptPaymentMethod(null)).toBe(true);
    expect(isCompatibleReceiptPaymentMethod("GCash")).toBe(true);
    expect(isCompatibleReceiptPaymentMethod("G-Cash E-Wallet")).toBe(true);
    expect(isCompatibleReceiptPaymentMethod("Cash On Delivery")).toBe(false);
    expect(isCompatibleReceiptPaymentMethod("ShopeePay")).toBe(false);
    expect(isCompatibleReceiptPaymentMethod("Credit Card")).toBe(false);
  });

  it("enforces source-specific directional time windows", () => {
    const paidAt = new Date("2026-11-10T02:00:00.000Z");
    const deliveredSixDaysLater = new Date("2026-11-16T02:00:00.000Z");
    const tooEarlyReceipt = new Date("2026-11-08T00:00:00.000Z");

    expect(isWithinReconciliationWindow(paidAt, deliveredSixDaysLater, "GMAIL_SHOPEE")).toBe(true);
    expect(isWithinReconciliationWindow(paidAt, deliveredSixDaysLater, "GMAIL_TIKTOK")).toBe(false);
    expect(isWithinReconciliationWindow(paidAt, tooEarlyReceipt, "GMAIL_SHOPEE")).toBe(false);
  });
});

describe("reconcileParsedTransaction", () => {
  it("merges an arriving TikTok receipt into an existing GCash SMS transaction", async () => {
    const { store, rawEvents, transactions, items } = createInMemoryStore();

    const smsEvent = await store.rawEvent.create({
      data: {
        source: "SMS_GCASH",
        idempotencyKey: "SMS_GCASH:k1",
        externalRef: "012XXXXX",
        rawPayload: "gcash sms",
        receivedAt: new Date("2026-11-22T01:21:03.000Z"),
        status: "PENDING",
        errorReason: null,
      },
    });
    const smsParsed: ParsedTransaction = {
      source: "SMS_GCASH",
      externalRef: "012XXXXX",
      amountCentavos: 50500,
      merchant: "TikTok repayment",
      paymentMethod: "GCash",
      occurredAt: new Date("2026-11-22T01:21:03.000Z"),
      items: [],
    };

    const first = await reconcileParsedTransaction(store, smsEvent.id, smsParsed);
    expect(first.action).toBe("CREATED");
    expect(first.rawEvent.status).toBe("PARSED");

    const emailEvent = await store.rawEvent.create({
      data: {
        source: "GMAIL_TIKTOK",
        idempotencyKey: "GMAIL_TIKTOK:m1",
        externalRef: "576899112233",
        rawPayload: "tiktok email",
        receivedAt: new Date("2026-11-22T01:22:00.000Z"),
        status: "PENDING",
        errorReason: null,
      },
    });
    const emailParsed: ParsedTransaction = {
      source: "GMAIL_TIKTOK",
      externalRef: "576899112233",
      amountCentavos: 50500,
      merchant: "TikTok Shop",
      paymentMethod: null,
      occurredAt: new Date("2026-11-22T01:22:00.000Z"),
      items: [{ name: "USB-C Cable", quantity: 2, priceCentavos: 25000 }],
    };

    const second = await reconcileParsedTransaction(store, emailEvent.id, emailParsed);
    expect(second.action).toBe("MATCHED");
    expect(transactions).toHaveLength(1);
    expect(second.transaction.id).toBe(first.transaction.id);
    expect(second.transaction.paymentEventId).toBe(smsEvent.id);
    expect(second.transaction.receiptEventId).toBe(emailEvent.id);
    expect(second.transaction.merchant).toBe("TikTok Shop");
    expect(second.transaction.paymentMethod).toBe("GCash");
    expect(second.transaction.occurredAt).toEqual(smsParsed.occurredAt);
    expect(second.transaction.items).toHaveLength(1);
    expect(items).toHaveLength(1);
    expect(rawEvents.every((e) => e.status === "PARSED")).toBe(true);
  });

  it("merges an arriving GCash SMS into an existing Shopee delivered receipt and uses SMS payment timestamp", async () => {
    const { store, transactions } = createInMemoryStore();

    const shopeeEvent = await store.rawEvent.create({
      data: {
        source: "GMAIL_SHOPEE",
        idempotencyKey: "GMAIL_SHOPEE:m1",
        externalRef: "241122SHOPEE1",
        rawPayload: "shopee delivered",
        receivedAt: new Date("2026-11-27T04:00:00.000Z"),
        status: "PENDING",
        errorReason: null,
      },
    });
    const receiptRes = await reconcileParsedTransaction(store, shopeeEvent.id, {
      source: "GMAIL_SHOPEE",
      externalRef: "241122SHOPEE1",
      amountCentavos: 34900,
      merchant: "Shopee",
      paymentMethod: null,
      occurredAt: new Date("2026-11-27T04:00:00.000Z"),
      items: [{ name: "Notebook", quantity: 1, priceCentavos: 34900 }],
    });
    expect(receiptRes.action).toBe("CREATED");

    const smsEvent = await store.rawEvent.create({
      data: {
        source: "SMS_GCASH",
        idempotencyKey: "SMS_GCASH:k2",
        externalRef: "GCASH999",
        rawPayload: "gcash shopee",
        receivedAt: new Date("2026-11-22T02:00:00.000Z"),
        status: "PENDING",
        errorReason: null,
      },
    });
    const smsPaidAt = new Date("2026-11-22T02:00:00.000Z");
    const smsRes = await reconcileParsedTransaction(store, smsEvent.id, {
      source: "SMS_GCASH",
      externalRef: "GCASH999",
      amountCentavos: 34900,
      merchant: "Shopee",
      paymentMethod: "GCash",
      occurredAt: smsPaidAt,
      items: [],
    });

    expect(smsRes.action).toBe("MATCHED");
    expect(transactions).toHaveLength(1);
    expect(smsRes.transaction.paymentEventId).toBe(smsEvent.id);
    expect(smsRes.transaction.receiptEventId).toBe(shopeeEvent.id);
    expect(smsRes.transaction.merchant).toBe("Shopee");
    expect(smsRes.transaction.paymentMethod).toBe("GCash");
    expect(smsRes.transaction.occurredAt).toEqual(smsPaidAt);
    expect(smsRes.transaction.items).toHaveLength(1);
  });

  it("does NOT merge a Cash On Delivery Lazada receipt with a same-amount GCash SMS", async () => {
    const { store, transactions } = createInMemoryStore();

    const smsEvent = await store.rawEvent.create({
      data: {
        source: "SMS_GCASH",
        idempotencyKey: "SMS_GCASH:cod-guard",
        externalRef: "GC100",
        rawPayload: "gcash lazada",
        receivedAt: new Date("2026-11-22T01:00:00.000Z"),
        status: "PENDING",
        errorReason: null,
      },
    });
    await reconcileParsedTransaction(store, smsEvent.id, {
      source: "SMS_GCASH",
      externalRef: "GC100",
      amountCentavos: 50500,
      merchant: "Lazada",
      paymentMethod: "GCash",
      occurredAt: new Date("2026-11-22T01:00:00.000Z"),
      items: [],
    });

    const lazadaEvent = await store.rawEvent.create({
      data: {
        source: "GMAIL_LAZADA",
        idempotencyKey: "GMAIL_LAZADA:cod-guard",
        externalRef: "LAZ-COD-1",
        rawPayload: "lazada cod",
        receivedAt: new Date("2026-11-22T01:05:00.000Z"),
        status: "PENDING",
        errorReason: null,
      },
    });
    const res = await reconcileParsedTransaction(store, lazadaEvent.id, {
      source: "GMAIL_LAZADA",
      externalRef: "LAZ-COD-1",
      amountCentavos: 50500,
      merchant: "Lazada",
      paymentMethod: "Cash On Delivery",
      occurredAt: new Date("2026-11-22T01:05:00.000Z"),
      items: [{ name: "Mouse Pad", quantity: 1, priceCentavos: 50500 }],
    });

    expect(res.action).toBe("CREATED");
    expect(transactions).toHaveLength(2);
    expect(res.transaction.paymentEventId).toBeNull();
    expect(res.transaction.paymentMethod).toBe("Cash On Delivery");
  });

  it("does NOT merge unrelated GCash merchant (GrabFood) with a same-amount Shopee receipt", async () => {
    const { store, transactions } = createInMemoryStore();

    const smsEvent = await store.rawEvent.create({
      data: {
        source: "SMS_GCASH",
        idempotencyKey: "SMS_GCASH:grab",
        externalRef: "GC200",
        rawPayload: "grabfood",
        receivedAt: new Date("2026-11-22T01:00:00.000Z"),
        status: "PENDING",
        errorReason: null,
      },
    });
    await reconcileParsedTransaction(store, smsEvent.id, {
      source: "SMS_GCASH",
      externalRef: "GC200",
      amountCentavos: 50500,
      merchant: "GrabFood",
      paymentMethod: "GCash",
      occurredAt: new Date("2026-11-22T01:00:00.000Z"),
      items: [],
    });

    const shopeeEvent = await store.rawEvent.create({
      data: {
        source: "GMAIL_SHOPEE",
        idempotencyKey: "GMAIL_SHOPEE:not-grab",
        externalRef: "SHP-200",
        rawPayload: "shopee",
        receivedAt: new Date("2026-11-22T01:05:00.000Z"),
        status: "PENDING",
        errorReason: null,
      },
    });
    const res = await reconcileParsedTransaction(store, shopeeEvent.id, {
      source: "GMAIL_SHOPEE",
      externalRef: "SHP-200",
      amountCentavos: 50500,
      merchant: "Shopee",
      paymentMethod: null,
      occurredAt: new Date("2026-11-22T01:05:00.000Z"),
      items: [],
    });

    expect(res.action).toBe("CREATED");
    expect(transactions).toHaveLength(2);
  });

  it("picks the closest-in-time unlinked candidate when two same-amount payments exist", async () => {
    const { store, transactions } = createInMemoryStore();

    const earlierSms = await store.rawEvent.create({
      data: {
        source: "SMS_GCASH",
        idempotencyKey: "SMS_GCASH:t1",
        externalRef: "GC-EARLIER",
        rawPayload: "sms 1",
        receivedAt: new Date("2026-11-22T01:00:00.000Z"),
        status: "PENDING",
        errorReason: null,
      },
    });
    const txEarlier = await reconcileParsedTransaction(store, earlierSms.id, {
      source: "SMS_GCASH",
      externalRef: "GC-EARLIER",
      amountCentavos: 29900,
      merchant: "TikTok repayment",
      paymentMethod: "GCash",
      occurredAt: new Date("2026-11-22T01:00:00.000Z"),
      items: [],
    });

    const closerSms = await store.rawEvent.create({
      data: {
        source: "SMS_GCASH",
        idempotencyKey: "SMS_GCASH:t2",
        externalRef: "GC-CLOSER",
        rawPayload: "sms 2",
        receivedAt: new Date("2026-11-22T06:00:00.000Z"),
        status: "PENDING",
        errorReason: null,
      },
    });
    const txCloser = await reconcileParsedTransaction(store, closerSms.id, {
      source: "SMS_GCASH",
      externalRef: "GC-CLOSER",
      amountCentavos: 29900,
      merchant: "TikTok repayment",
      paymentMethod: "GCash",
      occurredAt: new Date("2026-11-22T06:00:00.000Z"),
      items: [],
    });

    const receiptEvent = await store.rawEvent.create({
      data: {
        source: "GMAIL_TIKTOK",
        idempotencyKey: "GMAIL_TIKTOK:t2",
        externalRef: "TT-CLOSER",
        rawPayload: "email 2",
        receivedAt: new Date("2026-11-22T06:01:00.000Z"),
        status: "PENDING",
        errorReason: null,
      },
    });
    const matched = await reconcileParsedTransaction(store, receiptEvent.id, {
      source: "GMAIL_TIKTOK",
      externalRef: "TT-CLOSER",
      amountCentavos: 29900,
      merchant: "TikTok Shop",
      paymentMethod: null,
      occurredAt: new Date("2026-11-22T06:01:00.000Z"),
      items: [],
    });

    expect(matched.action).toBe("MATCHED");
    expect(matched.transaction.id).toBe(txCloser.transaction.id);
    expect(matched.transaction.id).not.toBe(txEarlier.transaction.id);
    expect(transactions).toHaveLength(2);
  });

  it("skips DISMISSED candidates and preserves user-edited merchant on CONFIRMED candidates", async () => {
    const { store, transactions } = createInMemoryStore();

    const sms1 = await store.rawEvent.create({
      data: {
        source: "SMS_GCASH",
        idempotencyKey: "SMS_GCASH:dismissed",
        externalRef: "GC-DISM",
        rawPayload: "sms dismissed",
        receivedAt: new Date("2026-11-22T01:00:00.000Z"),
        status: "PENDING",
        errorReason: null,
      },
    });
    const res1 = await reconcileParsedTransaction(store, sms1.id, {
      source: "SMS_GCASH",
      externalRef: "GC-DISM",
      amountCentavos: 19900,
      merchant: "TikTok repayment",
      paymentMethod: "GCash",
      occurredAt: new Date("2026-11-22T01:00:00.000Z"),
      items: [],
    });
    // Mark first transaction as DISMISSED
    const dismissedTx = transactions.find((t) => t.id === res1.transaction.id);
    if (dismissedTx) dismissedTx.reviewStatus = "DISMISSED";

    const sms2 = await store.rawEvent.create({
      data: {
        source: "SMS_GCASH",
        idempotencyKey: "SMS_GCASH:confirmed",
        externalRef: "GC-CONF",
        rawPayload: "sms confirmed",
        receivedAt: new Date("2026-11-22T03:00:00.000Z"),
        status: "PENDING",
        errorReason: null,
      },
    });
    const res2 = await reconcileParsedTransaction(store, sms2.id, {
      source: "SMS_GCASH",
      externalRef: "GC-CONF",
      amountCentavos: 19900,
      merchant: "TikTok repayment",
      paymentMethod: "GCash",
      occurredAt: new Date("2026-11-22T03:00:00.000Z"),
      items: [],
    });
    const confirmedTx = transactions.find((t) => t.id === res2.transaction.id);
    if (confirmedTx) {
      confirmedTx.reviewStatus = "CONFIRMED";
      confirmedTx.merchant = "TikTok - Custom Label";
    }

    const emailEvent = await store.rawEvent.create({
      data: {
        source: "GMAIL_TIKTOK",
        idempotencyKey: "GMAIL_TIKTOK:conf-match",
        externalRef: "TT-CONF",
        rawPayload: "tiktok email",
        receivedAt: new Date("2026-11-22T01:01:00.000Z"),
        status: "PENDING",
        errorReason: null,
      },
    });
    const matched = await reconcileParsedTransaction(store, emailEvent.id, {
      source: "GMAIL_TIKTOK",
      externalRef: "TT-CONF",
      amountCentavos: 19900,
      merchant: "TikTok Shop",
      paymentMethod: null,
      occurredAt: new Date("2026-11-22T01:01:00.000Z"),
      items: [{ name: "Phone Case", quantity: 1, priceCentavos: 19900 }],
    });

    expect(matched.action).toBe("MATCHED");
    expect(matched.transaction.id).toBe(res2.transaction.id);
    expect(matched.transaction.merchant).toBe("TikTok - Custom Label");
    expect(matched.transaction.reviewStatus).toBe("CONFIRMED");
    expect(matched.transaction.items).toHaveLength(1);
  });

  it("is idempotent if called again for an already-linked rawEventId", async () => {
    const { store, transactions } = createInMemoryStore();

    const smsEvent = await store.rawEvent.create({
      data: {
        source: "SMS_GCASH",
        idempotencyKey: "SMS_GCASH:idem",
        externalRef: "GC-IDEM",
        rawPayload: "sms",
        receivedAt: new Date("2026-11-22T01:00:00.000Z"),
        status: "PENDING",
        errorReason: null,
      },
    });
    const parsed: ParsedTransaction = {
      source: "SMS_GCASH",
      externalRef: "GC-IDEM",
      amountCentavos: 10000,
      merchant: "GrabFood",
      paymentMethod: "GCash",
      occurredAt: new Date("2026-11-22T01:00:00.000Z"),
      items: [],
    };

    const first = await reconcileParsedTransaction(store, smsEvent.id, parsed);
    const second = await reconcileParsedTransaction(store, smsEvent.id, parsed);

    expect(first.action).toBe("CREATED");
    expect(second.action).toBe("ALREADY_LINKED");
    expect(second.transaction.id).toBe(first.transaction.id);
    expect(transactions).toHaveLength(1);
  });
});

describe("ingestSms & ingestEmail end-to-end orchestration", () => {
  it("reconciles real GCash SMS + TikTok Shop confirmation email into a single Transaction", async () => {
    const { store, rawEvents, transactions } = createInMemoryStore();

    const smsResult = await ingestSms(store, {
      rawSms:
        "Your payment of 505 pesos to TikTok repayment has been successfully processed on 11-22-26 09:21:03 AM. Ref no. 012XXXXX.",
      receivedAt: new Date("2026-11-22T01:21:05.000Z"),
    });

    expect(smsResult.outcome).toBe("CREATED");

    const tiktokEmail = [
      "From: TikTok Shop <no-reply@shop.tiktok.com>",
      "Subject: Your order is confirmed!",
      "Message-ID: <tiktok-order-576899@shop.tiktok.com>",
      "Date: Sun, 22 Nov 2026 09:22:00 +0800",
      "Content-Type: text/html; charset=utf-8",
      "",
      "<div>Order ID: 576899112233</div><div>Wireless Mouse x1 ₱505.00</div><div>Total ₱505.00</div>",
    ].join("\r\n");

    const emailResult = await ingestEmail(store, {
      rawEmail: tiktokEmail,
      receivedAt: new Date("2026-11-22T01:22:05.000Z"),
    });

    expect(emailResult.outcome).toBe("MATCHED");
    if (emailResult.outcome === "MATCHED" && smsResult.outcome === "CREATED") {
      expect(emailResult.transaction.id).toBe(smsResult.transaction.id);
      expect(emailResult.transaction.merchant).toBe("TikTok Shop");
      expect(emailResult.transaction.paymentMethod).toBe("GCash");
      expect(emailResult.transaction.items).toHaveLength(1);
    }

    // Retry of the exact same email returns DUPLICATE without creating another event/tx
    const emailRetry = await ingestEmail(store, {
      rawEmail: tiktokEmail,
      receivedAt: new Date("2026-11-22T01:25:00.000Z"),
    });
    expect(emailRetry.outcome).toBe("DUPLICATE");
    expect(rawEvents).toHaveLength(2);
    expect(transactions).toHaveLength(1);
  });

  it("never persists IGNORED messages (OTPs, promos) in raw_events", async () => {
    const { store, rawEvents, transactions } = createInMemoryStore();

    const otpResult = await ingestSms(store, {
      rawSms: "Your GCash OTP is 123456. Never share your payment OTP with anyone.",
    });
    expect(otpResult.outcome).toBe("IGNORED");

    const promoEmail = [
      "From: Shopee <info@mail.shopee.ph>",
      "Subject: We want to hear from you!",
      "Content-Type: text/plain; charset=utf-8",
      "",
      "Rate your order.",
    ].join("\r\n");
    const emailResult = await ingestEmail(store, { rawEmail: promoEmail });
    expect(emailResult.outcome).toBe("IGNORED");

    expect(rawEvents).toHaveLength(0);
    expect(transactions).toHaveLength(0);
  });

  it("stores FAILED emails with externalRef=null so a later valid email for the same order is not blocked", async () => {
    const { store, rawEvents, transactions } = createInMemoryStore();

    const brokenEmail = [
      "From: Shopee <info@mail.shopee.ph>",
      "Subject: Your order #241122XYZ999 has been delivered",
      "Message-ID: <broken-1@mail.shopee.ph>",
      "Date: Fri, 22 Nov 2026 10:15:00 +0800",
      "Content-Type: text/html; charset=utf-8",
      "",
      "<p>Missing total amount in broken template.</p>",
    ].join("\r\n");

    const failed = await ingestEmail(store, { rawEmail: brokenEmail });
    expect(failed.outcome).toBe("FAILED");
    if (failed.outcome === "FAILED") {
      expect(failed.rawEvent.status).toBe("FAILED");
      expect(failed.rawEvent.externalRef).toBeNull();
    }

    const validEmail = [
      "From: Shopee <info@mail.shopee.ph>",
      "Subject: Your order #241122XYZ999 has been delivered",
      "Message-ID: <valid-2@mail.shopee.ph>",
      "Date: Fri, 22 Nov 2026 10:20:00 +0800",
      "Content-Type: text/html; charset=utf-8",
      "",
      "<div>Order ID: 241122XYZ999</div><div>Total Payment: ₱420.00</div>",
    ].join("\r\n");

    const succeeded = await ingestEmail(store, { rawEmail: validEmail });
    expect(succeeded.outcome).toBe("CREATED");
    expect(rawEvents).toHaveLength(2);
    expect(transactions).toHaveLength(1);
    expect(transactions[0]?.category).toBe("Shopping");
  });

  it("refines a PENDING_REVIEW SMS category when a matching email receipt has specific items, without overwriting CONFIRMED", async () => {
    const { store, transactions } = createInMemoryStore();

    const sms = await ingestSms(store, {
      rawSms:
        "Your payment of 350 pesos to ShopeePay has been successfully processed on 11-22-26 09:21:03 AM. Ref no. CAT001.",
      receivedAt: new Date("2026-11-22T01:21:05.000Z"),
    });
    expect(sms.outcome).toBe("CREATED");
    if (sms.outcome === "CREATED") {
      expect(sms.transaction.category).toBe("Shopping");
    }

    const email = [
      "From: Shopee <info@mail.shopee.ph>",
      "Subject: Your order #241122HEALTH1 has been delivered",
      "Message-ID: <health-1@mail.shopee.ph>",
      "Date: Sun, 22 Nov 2026 10:00:00 +0800",
      "Content-Type: text/html; charset=utf-8",
      "",
      "<div>Order ID: 241122HEALTH1</div><div>Biogesic Paracetamol 500mg x1 ₱350.00</div><div>Total Payment: ₱350.00</div>",
    ].join("\r\n");

    const matched = await ingestEmail(store, { rawEmail: email });
    expect(matched.outcome).toBe("MATCHED");
    if (matched.outcome === "MATCHED") {
      expect(matched.transaction.category).toBe("Health");
    }

    // Confirmed transaction keeps user-edited category when receipt arrives later
    const confirmedSms = await ingestSms(store, {
      rawSms:
        "Your payment of 400 pesos to ShopeePay has been successfully processed on 11-23-26 09:21:03 AM. Ref no. CAT002.",
      receivedAt: new Date("2026-11-23T01:21:05.000Z"),
    });
    if (confirmedSms.outcome === "CREATED") {
      const tx = transactions.find((t) => t.id === confirmedSms.transaction.id);
      if (tx) {
        tx.reviewStatus = "CONFIRMED";
        tx.category = "Bills";
      }
    }

    const email2 = [
      "From: Shopee <info@mail.shopee.ph>",
      "Subject: Your order #241123CONF1 has been delivered",
      "Message-ID: <conf-1@mail.shopee.ph>",
      "Date: Mon, 23 Nov 2026 10:00:00 +0800",
      "Content-Type: text/html; charset=utf-8",
      "",
      "<div>Order ID: 241123CONF1</div><div>Biogesic Paracetamol 500mg x1 ₱400.00</div><div>Total Payment: ₱400.00</div>",
    ].join("\r\n");
    const matchedConfirmed = await ingestEmail(store, { rawEmail: email2 });
    expect(matchedConfirmed.outcome).toBe("MATCHED");
    if (matchedConfirmed.outcome === "MATCHED") {
      expect(matchedConfirmed.transaction.category).toBe("Bills");
    }
  });
});
