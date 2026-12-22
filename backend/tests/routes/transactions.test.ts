import request from "supertest";
import { describe, expect, it } from "vitest";
import { createApp } from "../../src/app";
import { createInMemoryStore } from "../helpers/inMemoryStore";

const API_KEY = "test-secret-api-key";

function setup() {
  const fake = createInMemoryStore();
  const app = createApp({ db: fake.store, apiKey: API_KEY });
  return { ...fake, app };
}

describe("GET /health", () => {
  it("is public and does not require x-api-key", async () => {
    const { app } = setup();
    const res = await request(app).get("/health");
    expect(res.status).toBe(200);
    expect(res.body).toEqual({ status: "ok" });
  });
});

describe("GET /api/transactions", () => {
  it("requires x-api-key", async () => {
    const { app } = setup();
    const res = await request(app).get("/api/transactions");
    expect(res.status).toBe(401);
  });

  it("lists newest first with items, and filters by status and [from, to) range", async () => {
    const { app, seedTransaction } = setup();
    const oldest = seedTransaction({ amountCentavos: 100, occurredAt: "2026-11-01T00:00:00.000Z" });
    const middle = seedTransaction({
      amountCentavos: 200,
      occurredAt: "2026-11-15T00:00:00.000Z",
      reviewStatus: "CONFIRMED",
      items: [{ name: "Mouse", quantity: 1, priceCentavos: 200 }],
    });
    const newest = seedTransaction({ amountCentavos: 300, occurredAt: "2026-12-01T00:00:00.000Z" });

    const all = await request(app).get("/api/transactions").set("x-api-key", API_KEY);
    expect(all.status).toBe(200);
    expect(all.body.data.map((t: { id: number }) => t.id)).toEqual([newest.id, middle.id, oldest.id]);
    expect(all.body.data[1].items).toHaveLength(1);
    expect(all.body.nextCursor).toBeNull();

    const pending = await request(app)
      .get("/api/transactions")
      .query({ status: "PENDING_REVIEW" })
      .set("x-api-key", API_KEY);
    expect(pending.body.data.map((t: { id: number }) => t.id)).toEqual([newest.id, oldest.id]);

    // `to` is exclusive: newest (exactly 2026-12-01T00:00Z) is excluded
    const ranged = await request(app)
      .get("/api/transactions")
      .query({ from: "2026-11-01T08:00:00+08:00", to: "2026-12-01T00:00:00Z" })
      .set("x-api-key", API_KEY);
    expect(ranged.body.data.map((t: { id: number }) => t.id)).toEqual([middle.id, oldest.id]);
  });

  it("paginates with a keyset cursor across rows sharing the same occurredAt", async () => {
    const { app, seedTransaction } = setup();
    const sameTime = "2026-11-10T00:00:00.000Z";
    const seeded = [
      seedTransaction({ amountCentavos: 1, occurredAt: "2026-11-09T00:00:00.000Z" }),
      seedTransaction({ amountCentavos: 2, occurredAt: sameTime }),
      seedTransaction({ amountCentavos: 3, occurredAt: sameTime }),
      seedTransaction({ amountCentavos: 4, occurredAt: sameTime }),
      seedTransaction({ amountCentavos: 5, occurredAt: "2026-11-11T00:00:00.000Z" }),
    ];

    const seenIds: number[] = [];
    let cursor: string | null = null;
    let pages = 0;
    do {
      const query: Record<string, string> = { limit: "2" };
      if (cursor) query.cursor = cursor;
      const res = await request(app).get("/api/transactions").query(query).set("x-api-key", API_KEY);
      expect(res.status).toBe(200);
      seenIds.push(...res.body.data.map((t: { id: number }) => t.id));
      cursor = res.body.nextCursor;
      pages += 1;
    } while (cursor && pages < 10);

    // Expected order: occurredAt DESC, then id DESC
    const [t1, t2, t3, t4, t5] = seeded.map((t) => t.id);
    expect(seenIds).toEqual([t5, t4, t3, t2, t1]);
    expect(pages).toBe(3);
  });

  it("does not skip rows when the cursor row leaves the filter between page loads", async () => {
    const { app, seedTransaction } = setup();
    const a = seedTransaction({ amountCentavos: 1, occurredAt: "2026-11-03T00:00:00.000Z" });
    const b = seedTransaction({ amountCentavos: 2, occurredAt: "2026-11-02T00:00:00.000Z" });
    const c = seedTransaction({ amountCentavos: 3, occurredAt: "2026-11-01T00:00:00.000Z" });

    const page1 = await request(app)
      .get("/api/transactions")
      .query({ status: "PENDING_REVIEW", limit: "1" })
      .set("x-api-key", API_KEY);
    expect(page1.body.data.map((t: { id: number }) => t.id)).toEqual([a.id]);

    // User confirms the last row of page 1 in the Pending Review screen
    await request(app)
      .patch(`/api/transactions/${a.id}`)
      .set("x-api-key", API_KEY)
      .send({ reviewStatus: "CONFIRMED" })
      .expect(200);

    const page2 = await request(app)
      .get("/api/transactions")
      .query({ status: "PENDING_REVIEW", limit: "5", cursor: page1.body.nextCursor })
      .set("x-api-key", API_KEY);
    expect(page2.body.data.map((t: { id: number }) => t.id)).toEqual([b.id, c.id]);
  });

  it("returns 400 for invalid query params", async () => {
    const { app } = setup();
    const badQueries: Array<Record<string, string>> = [
      { limit: "0" },
      { limit: "101" },
      { limit: "abc" },
      { status: "APPROVED" },
      { cursor: "garbage" },
      { cursor: "1700000000000_99999999999" },
      { from: "2026-11-01" },
      { from: "2026-12-01T00:00:00Z", to: "2026-12-01T00:00:00Z" },
    ];

    for (const query of badQueries) {
      const res = await request(app).get("/api/transactions").query(query).set("x-api-key", API_KEY);
      expect(res.status, JSON.stringify(query)).toBe(400);
      expect(res.body.error).toBe("Invalid query");
    }
  });
});

describe("PATCH /api/transactions/:id", () => {
  it("updates merchant, category, and reviewStatus (trimmed)", async () => {
    const { app, seedTransaction, transactions } = setup();
    const tx = seedTransaction({ amountCentavos: 50500, occurredAt: "2026-11-22T01:21:03.000Z" });

    const res = await request(app)
      .patch(`/api/transactions/${tx.id}`)
      .set("x-api-key", API_KEY)
      .send({ merchant: "  TikTok Shop  ", category: " Gadgets ", reviewStatus: "CONFIRMED" });

    expect(res.status).toBe(200);
    expect(res.body).toMatchObject({
      id: tx.id,
      merchant: "TikTok Shop",
      category: "Gadgets",
      reviewStatus: "CONFIRMED",
      amountCentavos: 50500,
    });
    expect(res.body.items).toEqual([]);
    expect(transactions[0]?.reviewStatus).toBe("CONFIRMED");
  });

  it("returns 400 for invalid ids and bodies without touching data", async () => {
    const { app, seedTransaction, transactions } = setup();
    const tx = seedTransaction({ amountCentavos: 100, occurredAt: "2026-11-01T00:00:00.000Z" });

    for (const badId of ["abc", "0", "-1", "1.5", "0x10", "99999999999"]) {
      const res = await request(app)
        .patch(`/api/transactions/${badId}`)
        .set("x-api-key", API_KEY)
        .send({ category: "Food" });
      expect(res.status, badId).toBe(400);
      expect(res.body.error).toBe("Invalid transaction id");
    }

    const badBodies: unknown[] = [
      {},
      { merchant: "   " },
      { reviewStatus: "APPROVED" },
      { amountCentavos: 1 }, // not editable; strict object rejects unknown keys
      { category: "Food", paymentEventId: 99 },
    ];
    for (const body of badBodies) {
      const res = await request(app)
        .patch(`/api/transactions/${tx.id}`)
        .set("x-api-key", API_KEY)
        .send(body as object);
      expect(res.status, JSON.stringify(body)).toBe(400);
      expect(res.body.error).toBe("Invalid request body");
    }

    expect(transactions[0]).toMatchObject({ category: "Uncategorized", amountCentavos: 100 });
  });

  it("returns 404 when the transaction does not exist", async () => {
    const { app } = setup();
    const res = await request(app)
      .patch("/api/transactions/12345")
      .set("x-api-key", API_KEY)
      .send({ reviewStatus: "DISMISSED" });

    expect(res.status).toBe(404);
    expect(res.body).toEqual({ error: "Transaction not found" });
  });
});

describe("GET /api/summary", () => {
  it("totals by category over [from, to), excluding DISMISSED, and counts pending reviews", async () => {
    const { app, seedTransaction } = setup();
    seedTransaction({ amountCentavos: 50000, occurredAt: "2026-11-05T00:00:00Z", category: "Food", reviewStatus: "CONFIRMED" });
    seedTransaction({ amountCentavos: 25000, occurredAt: "2026-11-06T00:00:00Z", category: "Food" });
    seedTransaction({ amountCentavos: 99900, occurredAt: "2026-11-07T00:00:00Z", category: "Gadgets", reviewStatus: "CONFIRMED" });
    seedTransaction({ amountCentavos: 77700, occurredAt: "2026-11-08T00:00:00Z", category: "Food", reviewStatus: "DISMISSED" });
    seedTransaction({ amountCentavos: 11100, occurredAt: "2026-10-31T23:59:59Z", category: "Food" }); // before range
    seedTransaction({ amountCentavos: 22200, occurredAt: "2026-12-01T00:00:00Z", category: "Food" }); // `to` exclusive

    const res = await request(app)
      .get("/api/summary")
      .query({ from: "2026-11-01T00:00:00Z", to: "2026-12-01T00:00:00Z" })
      .set("x-api-key", API_KEY);

    expect(res.status).toBe(200);
    expect(res.body).toEqual({
      from: "2026-11-01T00:00:00.000Z",
      to: "2026-12-01T00:00:00.000Z",
      totalCentavos: 174900,
      count: 3,
      pendingReviewCount: 1,
      byCategory: [
        { category: "Gadgets", totalCentavos: 99900, count: 1 },
        { category: "Food", totalCentavos: 75000, count: 2 },
      ],
    });
  });

  it("returns zeros for an empty range", async () => {
    const { app } = setup();
    const res = await request(app)
      .get("/api/summary")
      .query({ from: "2026-11-01T00:00:00+08:00", to: "2026-12-01T00:00:00+08:00" })
      .set("x-api-key", API_KEY);

    expect(res.status).toBe(200);
    expect(res.body).toMatchObject({ totalCentavos: 0, count: 0, pendingReviewCount: 0, byCategory: [] });
    expect(res.body.from).toBe("2026-10-31T16:00:00.000Z");
  });

  it("requires valid from/to and rejects inverted ranges", async () => {
    const { app } = setup();
    const badQueries: Array<Record<string, string>> = [
      {},
      { from: "2026-11-01T00:00:00Z" },
      { from: "2026-11-01", to: "2026-12-01" },
      { from: "2026-12-01T00:00:00Z", to: "2026-11-01T00:00:00Z" },
    ];

    for (const query of badQueries) {
      const res = await request(app).get("/api/summary").query(query).set("x-api-key", API_KEY);
      expect(res.status, JSON.stringify(query)).toBe(400);
    }
  });
});
