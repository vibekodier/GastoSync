import { describe, expect, it, vi } from "vitest";
import { createPrismaClient } from "../../src/db/client";
import { Prisma, type EventSource, type RawEvent } from "../../src/generated/prisma/client";
import {
  buildIdempotencyKey,
  ingestRawEvent,
  normalizeExternalRef,
  type RawEventStore,
} from "../../src/services/rawEventIngestion";

function makeUniqueError(): Prisma.PrismaClientKnownRequestError {
  return new Prisma.PrismaClientKnownRequestError("Unique constraint failed", {
    code: "P2002",
    clientVersion: "7.10.1",
  });
}

function createInMemoryRawEventStore(): { store: RawEventStore; rows: RawEvent[] } {
  const rows: RawEvent[] = [];
  let nextId = 1;

  const store: RawEventStore = {
    rawEvent: {
      async create({ data }) {
        const keyCollision = rows.some((row) => row.idempotencyKey === data.idempotencyKey);
        const refCollision =
          data.externalRef !== null &&
          rows.some(
            (row) => row.source === data.source && row.externalRef === data.externalRef,
          );

        if (keyCollision || refCollision) {
          throw makeUniqueError();
        }

        const record: RawEvent = {
          id: nextId++,
          source: data.source,
          idempotencyKey: data.idempotencyKey,
          externalRef: data.externalRef,
          rawPayload: data.rawPayload,
          receivedAt: data.receivedAt,
          status: data.status,
          errorReason: data.errorReason,
        };
        rows.push(record);
        return record;
      },

      async findUnique({ where }) {
        if ("idempotencyKey" in where) {
          return rows.find((row) => row.idempotencyKey === where.idempotencyKey) ?? null;
        }
        const { source, externalRef } = where.source_externalRef;
        return (
          rows.find((row) => row.source === source && row.externalRef === externalRef) ?? null
        );
      },
    },
  };

  return { store, rows };
}

const FIXED_DATE = new Date("2026-11-22T01:21:03.000Z");

describe("createPrismaClient", () => {
  it("throws when DATABASE_URL is missing or blank", () => {
    expect(() => createPrismaClient("")).toThrow("DATABASE_URL is required");
    expect(() => createPrismaClient("   ")).toThrow("DATABASE_URL is required");
  });

  it("constructs a PrismaClient with the pg adapter when given a connection string", () => {
    const client = createPrismaClient(
      "postgresql://postgres:postgres@localhost:5432/expense_tracker?schema=public",
    );
    expect(client.rawEvent).toBeDefined();
    expect(client.transaction).toBeDefined();
  });
});

describe("normalizeExternalRef", () => {
  it("trims non-empty refs and turns blank values into null", () => {
    expect(normalizeExternalRef("  241122ABC  ")).toBe("241122ABC");
    expect(normalizeExternalRef("")).toBeNull();
    expect(normalizeExternalRef("   ")).toBeNull();
    expect(normalizeExternalRef(null)).toBeNull();
    expect(normalizeExternalRef(undefined)).toBeNull();
  });
});

describe("buildIdempotencyKey", () => {
  it("scopes caller-provided keys by source", () => {
    expect(buildIdempotencyKey("GMAIL_SHOPEE", "body", "  <msg-1@mail.shopee.ph>  ")).toBe(
      "GMAIL_SHOPEE:<msg-1@mail.shopee.ph>",
    );
    expect(buildIdempotencyKey("GMAIL_LAZADA", "body", "<msg-1@mail.shopee.ph>")).not.toBe(
      buildIdempotencyKey("GMAIL_SHOPEE", "body", "<msg-1@mail.shopee.ph>"),
    );
  });

  it("produces stable SHA-256 keys across CRLF vs LF and outer whitespace", () => {
    const keyA = buildIdempotencyKey("SMS_GCASH", "  line1\r\nline2  ");
    const keyB = buildIdempotencyKey("SMS_GCASH", "line1\nline2");
    expect(keyA).toBe(keyB);
    expect(keyA).toMatch(/^SMS_GCASH:sha256:[a-f0-9]{64}$/);
  });

  it("scopes fallback payload hashes by source", () => {
    const shopee = buildIdempotencyKey("GMAIL_SHOPEE", "same body");
    const lazada = buildIdempotencyKey("GMAIL_LAZADA", "same body");
    expect(shopee).not.toBe(lazada);
  });

  it("rejects empty payload when no key is provided", () => {
    expect(() => buildIdempotencyKey("SMS_GCASH", "   \r\n  ")).toThrow(
      "rawPayload must not be empty",
    );
  });
});

describe("ingestRawEvent", () => {
  it("inserts a new RawEvent with PENDING default status and preserves verbatim payload", async () => {
    const { store, rows } = createInMemoryRawEventStore();
    const rawPayload = "Your payment of 505 pesos to TikTok repayment.\r\n";

    const result = await ingestRawEvent(store, {
      source: "SMS_GCASH",
      rawPayload,
      receivedAt: FIXED_DATE,
      externalRef: "  012XXXXX  ",
    });

    expect(result.created).toBe(true);
    expect(rows).toHaveLength(1);
    expect(result.event.status).toBe("PENDING");
    expect(result.event.externalRef).toBe("012XXXXX");
    expect(result.event.rawPayload).toBe(rawPayload);
  });

  it("deduplicates transport retries by idempotencyKey without creating a second row", async () => {
    const { store, rows } = createInMemoryRawEventStore();

    const first = await ingestRawEvent(store, {
      source: "SMS_GCASH",
      rawPayload: "Payment of 505 pesos Ref no. 012XXXXX\r\n",
      receivedAt: FIXED_DATE,
      externalRef: "012XXXXX",
    });
    const retry = await ingestRawEvent(store, {
      source: "SMS_GCASH",
      rawPayload: "Payment of 505 pesos Ref no. 012XXXXX\n",
      receivedAt: new Date("2026-11-22T01:25:00.000Z"),
      externalRef: "012XXXXX",
    });

    expect(first.created).toBe(true);
    expect(retry.created).toBe(false);
    if (!retry.created) {
      expect(retry.reason).toBe("IDEMPOTENCY_KEY");
    }
    expect(retry.event.id).toBe(first.event.id);
    expect(rows).toHaveLength(1);
  });

  it("deduplicates multiple emails for the same order by (source, externalRef)", async () => {
    const { store, rows } = createInMemoryRawEventStore();

    const confirmed = await ingestRawEvent(store, {
      source: "GMAIL_SHOPEE",
      idempotencyKey: "<msg-confirmed@shopee.ph>",
      rawPayload: "Subject: Your payment has been confirmed",
      receivedAt: FIXED_DATE,
      externalRef: "241122ABC999",
    });
    const delivered = await ingestRawEvent(store, {
      source: "GMAIL_SHOPEE",
      idempotencyKey: "<msg-delivered@shopee.ph>",
      rawPayload: "Subject: Your order #241122ABC999 has been delivered",
      receivedAt: new Date("2026-11-24T05:00:00.000Z"),
      externalRef: "241122ABC999",
    });

    expect(confirmed.created).toBe(true);
    expect(delivered.created).toBe(false);
    if (!delivered.created) {
      expect(delivered.reason).toBe("SOURCE_EXTERNAL_REF");
    }
    expect(delivered.event.id).toBe(confirmed.event.id);
    expect(rows).toHaveLength(1);
  });

  it("allows identical externalRef values across different sources", async () => {
    const { store, rows } = createInMemoryRawEventStore();
    const sources: EventSource[] = ["GMAIL_SHOPEE", "GMAIL_LAZADA"];

    for (const source of sources) {
      const res = await ingestRawEvent(store, {
        source,
        rawPayload: `Receipt from ${source}`,
        receivedAt: FIXED_DATE,
        externalRef: "ORDER-123456",
      });
      expect(res.created).toBe(true);
    }

    expect(rows).toHaveLength(2);
  });

  it("allows multiple events with null or blank externalRef for the same source", async () => {
    const { store, rows } = createInMemoryRawEventStore();

    const first = await ingestRawEvent(store, {
      source: "GMAIL_SHOPEE",
      rawPayload: "Promo email 1",
      receivedAt: FIXED_DATE,
      externalRef: "   ",
      status: "IGNORED",
      errorReason: "Subject not allowlisted",
    });
    const second = await ingestRawEvent(store, {
      source: "GMAIL_SHOPEE",
      rawPayload: "Promo email 2",
      receivedAt: FIXED_DATE,
      externalRef: null,
      status: "IGNORED",
      errorReason: "Subject not allowlisted",
    });

    expect(first.created).toBe(true);
    expect(second.created).toBe(true);
    expect(first.event.externalRef).toBeNull();
    expect(second.event.externalRef).toBeNull();
    expect(rows).toHaveLength(2);
  });

  it("handles concurrent P2002 races by returning the winning row", async () => {
    const { store, rows } = createInMemoryRawEventStore();

    const [a, b] = await Promise.all([
      ingestRawEvent(store, {
        source: "SMS_GCASH",
        rawPayload: "Concurrent SMS",
        receivedAt: FIXED_DATE,
        externalRef: "REF-RACE-1",
      }),
      ingestRawEvent(store, {
        source: "SMS_GCASH",
        rawPayload: "Concurrent SMS",
        receivedAt: FIXED_DATE,
        externalRef: "REF-RACE-1",
      }),
    ]);

    expect([a.created, b.created].filter(Boolean)).toHaveLength(1);
    expect(a.event.id).toBe(b.event.id);
    expect(rows).toHaveLength(1);
  });

  it("rethrows non-P2002 errors and P2002 errors when no duplicate row can be found", async () => {
    const dbDownError = new Error("Connection refused");
    const failingStore: RawEventStore = {
      rawEvent: {
        create: vi.fn().mockRejectedValue(dbDownError),
        findUnique: vi.fn(),
      },
    };

    await expect(
      ingestRawEvent(failingStore, {
        source: "SMS_GCASH",
        rawPayload: "Payment of 100 pesos",
        receivedAt: FIXED_DATE,
      }),
    ).rejects.toThrow("Connection refused");

    const vanishedRowStore: RawEventStore = {
      rawEvent: {
        create: vi.fn().mockRejectedValue(makeUniqueError()),
        findUnique: vi.fn().mockResolvedValue(null),
      },
    };

    await expect(
      ingestRawEvent(vanishedRowStore, {
        source: "SMS_GCASH",
        rawPayload: "Payment of 100 pesos",
        receivedAt: FIXED_DATE,
        externalRef: "REF-MISSING",
      }),
    ).rejects.toBeInstanceOf(Prisma.PrismaClientKnownRequestError);
  });

  it("rejects empty rawPayload and invalid receivedAt before touching the database", async () => {
    const create = vi.fn();
    const store: RawEventStore = {
      rawEvent: {
        create,
        findUnique: vi.fn(),
      },
    };

    await expect(
      ingestRawEvent(store, {
        source: "SMS_GCASH",
        rawPayload: "   ",
        receivedAt: FIXED_DATE,
      }),
    ).rejects.toThrow("rawPayload must not be empty");

    await expect(
      ingestRawEvent(store, {
        source: "SMS_GCASH",
        rawPayload: "Valid text",
        receivedAt: new Date("not-a-date"),
      }),
    ).rejects.toThrow("receivedAt must be a valid Date");

    expect(create).not.toHaveBeenCalled();
  });
});
