import request from "supertest";
import { afterEach, describe, expect, it, vi } from "vitest";
import { createApp, type AppStore } from "../../src/app";
import { createOpenAiCompatibleClient } from "../../src/parsers/tier3";
import { createInMemoryStore } from "../helpers/inMemoryStore";

afterEach(() => {
  vi.unstubAllGlobals();
});

const API_KEY = "test-secret-api-key";

const REAL_GCASH_SMS =
  "Your payment of 505 pesos to TikTok repayment has been successfully processed on 11-22-26 09:21:03 AM. Ref no. 012XXXXX.";

const TIKTOK_ORDER_EMAIL = [
  "From: TikTok Shop <no-reply@shop.tiktok.com>",
  "Subject: Your order is confirmed!",
  "Message-ID: <tiktok-order-576899@shop.tiktok.com>",
  "Date: Sun, 22 Nov 2026 09:22:00 +0800",
  "Content-Type: text/html; charset=utf-8",
  "",
  "<div>Order ID: 576899112233</div><div>Wireless Mouse x1 ₱505.00</div><div>Total ₱505.00</div>",
].join("\r\n");

describe("createApp auth and error handling", () => {
  it("throws when initialized with an empty API key", () => {
    const { store } = createInMemoryStore();
    expect(() => createApp({ db: store, apiKey: "   " })).toThrow("API_KEY");
  });

  it("rejects missing, wrong, and duplicate x-api-key headers with 401", async () => {
    const { store, rawEvents } = createInMemoryStore();
    const app = createApp({ db: store, apiKey: API_KEY });

    const missing = await request(app)
      .post("/api/ingest/sms")
      .send({ rawSms: REAL_GCASH_SMS });
    expect(missing.status).toBe(401);
    expect(missing.body).toEqual({ error: "Unauthorized" });

    const wrong = await request(app)
      .post("/api/ingest/sms")
      .set("x-api-key", "wrong-key")
      .send({ rawSms: REAL_GCASH_SMS });
    expect(wrong.status).toBe(401);

    const duplicate = await request(app)
      .post("/api/ingest/sms")
      .set("x-api-key", [API_KEY, API_KEY] as unknown as string)
      .send({ rawSms: REAL_GCASH_SMS });
    expect(duplicate.status).toBe(401);

    expect(rawEvents).toHaveLength(0);
  });

  it("returns 400 for malformed JSON bodies when authenticated", async () => {
    const { store } = createInMemoryStore();
    const app = createApp({ db: store, apiKey: API_KEY });

    const res = await request(app)
      .post("/api/ingest/sms")
      .set("x-api-key", API_KEY)
      .set("Content-Type", "application/json")
      .send("{not valid json");

    expect(res.status).toBe(400);
    expect(res.body).toEqual({ error: "Invalid JSON body" });
  });

  it("returns 404 for unknown routes under /api", async () => {
    const { store } = createInMemoryStore();
    const app = createApp({ db: store, apiKey: API_KEY });

    const res = await request(app)
      .get("/api/does-not-exist")
      .set("x-api-key", API_KEY);

    expect(res.status).toBe(404);
    expect(res.body).toEqual({ error: "Not found" });
  });

  it("returns 500 without leaking error details when ingestion throws", async () => {
    const { store } = createInMemoryStore();
    const brokenStore: AppStore = {
      ...store,
      rawEvent: {
        ...store.rawEvent,
        async create() {
          throw new Error("db password leaked in stack trace");
        },
      },
    };
    const app = createApp({ db: brokenStore, apiKey: API_KEY });

    const res = await request(app)
      .post("/api/ingest/sms")
      .set("x-api-key", API_KEY)
      .send({ rawSms: REAL_GCASH_SMS });

    expect(res.status).toBe(500);
    expect(res.body).toEqual({ error: "Internal server error" });
  });
});

describe("POST /api/ingest/sms & POST /api/ingest/email", () => {
  it("validates request bodies with Zod and returns 400 on invalid input", async () => {
    const { store, rawEvents } = createInMemoryStore();
    const app = createApp({ db: store, apiKey: API_KEY });

    const emptySms = await request(app)
      .post("/api/ingest/sms")
      .set("x-api-key", API_KEY)
      .send({ rawSms: "   " });
    expect(emptySms.status).toBe(400);
    expect(emptySms.body.error).toBe("Invalid request body");

    const badDate = await request(app)
      .post("/api/ingest/sms")
      .set("x-api-key", API_KEY)
      .send({ rawSms: REAL_GCASH_SMS, receivedAt: "2026-11-22" });
    expect(badDate.status).toBe(400);

    const missingEmail = await request(app)
      .post("/api/ingest/email")
      .set("x-api-key", API_KEY)
      .send({});
    expect(missingEmail.status).toBe(400);

    expect(rawEvents).toHaveLength(0);
  });

  it("returns 201 on SMS CREATED, 200 on email MATCHED, and 200 on DUPLICATE retries", async () => {
    const { store, rawEvents, transactions } = createInMemoryStore();
    const app = createApp({ db: store, apiKey: API_KEY });

    const smsRes = await request(app)
      .post("/api/ingest/sms")
      .set("x-api-key", API_KEY)
      .send({
        rawSms: REAL_GCASH_SMS,
        receivedAt: "2026-11-22T01:21:05.000Z",
      });

    expect(smsRes.status).toBe(201);
    expect(smsRes.body.outcome).toBe("CREATED");
    expect(smsRes.body.tier).toBe(2);
    expect(smsRes.body.transaction.amountCentavos).toBe(50500);

    const emailRes = await request(app)
      .post("/api/ingest/email")
      .set("x-api-key", API_KEY)
      .send({
        rawEmail: TIKTOK_ORDER_EMAIL,
        receivedAt: "2026-11-22T09:22:05+08:00",
      });

    expect(emailRes.status).toBe(200);
    expect(emailRes.body.outcome).toBe("MATCHED");
    expect(emailRes.body.transaction.id).toBe(smsRes.body.transaction.id);
    expect(emailRes.body.transaction.merchant).toBe("TikTok Shop");
    expect(emailRes.body.transaction.paymentMethod).toBe("GCash");
    expect(emailRes.body.transaction.items).toHaveLength(1);

    const dupRes = await request(app)
      .post("/api/ingest/email")
      .set("x-api-key", API_KEY)
      .send({ rawEmail: TIKTOK_ORDER_EMAIL });

    expect(dupRes.status).toBe(200);
    expect(dupRes.body.outcome).toBe("DUPLICATE");
    expect(dupRes.body.reason).toBe("IDEMPOTENCY_KEY");
    expect(rawEvents).toHaveLength(2);
    expect(transactions).toHaveLength(1);
  });

  it("returns 200 IGNORED without persisting OTPs or non-receipt emails", async () => {
    const { store, rawEvents } = createInMemoryStore();
    const app = createApp({ db: store, apiKey: API_KEY });

    const otpRes = await request(app)
      .post("/api/ingest/sms")
      .set("x-api-key", API_KEY)
      .send({ rawSms: "Your GCash OTP is 123456. Never share it." });
    expect(otpRes.status).toBe(200);
    expect(otpRes.body.outcome).toBe("IGNORED");

    const promoEmail = [
      "From: Shopee <info@mail.shopee.ph>",
      "Subject: We want to hear from you!",
      "Content-Type: text/plain; charset=utf-8",
      "",
      "Rate your order.",
    ].join("\r\n");

    const emailRes = await request(app)
      .post("/api/ingest/email")
      .set("x-api-key", API_KEY)
      .send({ rawEmail: promoEmail });
    expect(emailRes.status).toBe(200);
    expect(emailRes.body.outcome).toBe("IGNORED");

    expect(rawEvents).toHaveLength(0);
  });

  it("returns 202 FAILED when a receipt passes gatekeeper but fails parsing", async () => {
    const { store, rawEvents, transactions } = createInMemoryStore();
    const app = createApp({ db: store, apiKey: API_KEY });

    const brokenEmail = [
      "From: Shopee <info@mail.shopee.ph>",
      "Subject: Your order #241122XYZ999 has been delivered",
      "Message-ID: <broken-http-1@mail.shopee.ph>",
      "Date: Fri, 22 Nov 2026 10:15:00 +0800",
      "Content-Type: text/html; charset=utf-8",
      "",
      "<p>Missing total amount in broken template.</p>",
    ].join("\r\n");

    const res = await request(app)
      .post("/api/ingest/email")
      .set("x-api-key", API_KEY)
      .send({ rawEmail: brokenEmail });

    expect(res.status).toBe(202);
    expect(res.body.outcome).toBe("FAILED");
    expect(typeof res.body.rawEventId).toBe("number");
    expect(rawEvents).toHaveLength(1);
    expect(rawEvents[0]?.status).toBe("FAILED");
    expect(transactions).toHaveLength(0);
  });

  it("accepts email payloads larger than Express's default 100kb JSON limit", async () => {
    const { store } = createInMemoryStore();
    const app = createApp({ db: store, apiKey: API_KEY });

    const paddedHtml = `<div>Order ID: 576899112299</div><div>Item x1 ₱150.00</div><div>Total ₱150.00</div><!-- ${"a".repeat(150_000)} -->`;
    const largeEmail = [
      "From: TikTok Shop <no-reply@shop.tiktok.com>",
      "Subject: Your order is confirmed!",
      "Message-ID: <large-email@shop.tiktok.com>",
      "Date: Sun, 22 Nov 2026 09:22:00 +0800",
      "Content-Type: text/html; charset=utf-8",
      "",
      paddedHtml,
    ].join("\r\n");

    const res = await request(app)
      .post("/api/ingest/email")
      .set("x-api-key", API_KEY)
      .send({ rawEmail: largeEmail });

    expect(res.status).toBe(201);
    expect(res.body.outcome).toBe("CREATED");
    expect(res.body.transaction.amountCentavos).toBe(15000);
  });

  it("rejects oversized rawSms payloads over 10,000 chars with 400", async () => {
    const { store, rawEvents } = createInMemoryStore();
    const app = createApp({ db: store, apiKey: API_KEY });

    const res = await request(app)
      .post("/api/ingest/sms")
      .set("x-api-key", API_KEY)
      .send({ rawSms: "a".repeat(10_001) });

    expect(res.status).toBe(400);
    expect(res.headers["x-content-type-options"]).toBe("nosniff");
    expect(res.headers["cache-control"]).toBe("no-store");
    expect(rawEvents).toHaveLength(0);
  });

  it("returns 404 (not 400) for unauthenticated malformed JSON on non-/api routes", async () => {
    const { store } = createInMemoryStore();
    const app = createApp({ db: store, apiKey: API_KEY });

    const res = await request(app)
      .post("/unknown")
      .set("Content-Type", "application/json")
      .send("{invalid-json");

    expect(res.status).toBe(404);
  });

  it("falls back from Tier 2 miss to Groq-style Tier 3 JSON and creates a PENDING_REVIEW transaction", async () => {
    const fetchMock = vi.fn().mockResolvedValue(
      new Response(
        JSON.stringify({
          choices: [
            {
              message: {
                content: JSON.stringify({
                  externalRef: "556677889",
                  totalPaid: "250.00",
                  merchant: "Juan Dela Cruz",
                  paymentMethod: "GCash",
                  occurredAt: "2026-12-23T10:15:00+08:00",
                  items: [],
                }),
              },
            },
          ],
        }),
        { status: 200, headers: { "Content-Type": "application/json" } },
      ),
    );
    vi.stubGlobal("fetch", fetchMock);

    const { store, rawEvents, transactions } = createInMemoryStore();
    const llmClient = createOpenAiCompatibleClient({
      apiUrl: "https://api.groq.com/openai/v1/chat/completions",
      apiKey: "gsk_test_key",
      model: "llama-3.3-70b-versatile",
    });
    const app = createApp({ db: store, apiKey: API_KEY, llmClient });

    const sms =
      "You have sent PHP 250.00 to 09171234567 (Juan Dela Cruz) on 12-23-26 10:15 AM. Ref. No. 556677889.";
    const res = await request(app)
      .post("/api/ingest/sms")
      .set("x-api-key", API_KEY)
      .send({ rawSms: sms, receivedAt: "2026-12-23T02:15:05.000Z" });

    expect(fetchMock).toHaveBeenCalledTimes(1);
    expect(res.status).toBe(201);
    expect(res.body.outcome).toBe("CREATED");
    expect(res.body.tier).toBe(3);
    expect(res.body.transaction.amountCentavos).toBe(25000);
    expect(res.body.transaction.merchant).toBe("Juan Dela Cruz");
    expect(res.body.transaction.paymentMethod).toBe("GCash");
    expect(res.body.transaction.reviewStatus).toBe("PENDING_REVIEW");
    expect(rawEvents).toHaveLength(1);
    expect(rawEvents[0]?.status).toBe("PARSED");
    expect(rawEvents[0]?.externalRef).toBe("556677889");
    expect(transactions).toHaveLength(1);
    expect(transactions[0]?.reviewStatus).toBe("PENDING_REVIEW");
  });

  it("returns 202 FAILED without creating a transaction when Tier 3 returns invalid Zod payload", async () => {
    vi.stubGlobal(
      "fetch",
      vi.fn().mockResolvedValue(
        new Response(
          JSON.stringify({
            choices: [
              {
                message: {
                  content: JSON.stringify({
                    externalRef: "556677890",
                    totalPaid: "-250.00",
                    merchant: "Juan Dela Cruz",
                    paymentMethod: "GCash",
                    items: [],
                  }),
                },
              },
            ],
          }),
          { status: 200, headers: { "Content-Type": "application/json" } },
        ),
      ),
    );

    const { store, rawEvents, transactions } = createInMemoryStore();
    const llmClient = createOpenAiCompatibleClient({
      apiUrl: "https://api.groq.com/openai/v1/chat/completions",
      apiKey: "gsk_test_key",
      model: "llama-3.3-70b-versatile",
    });
    const app = createApp({ db: store, apiKey: API_KEY, llmClient });

    const res = await request(app)
      .post("/api/ingest/sms")
      .set("x-api-key", API_KEY)
      .send({
        rawSms: "You have sent PHP 250.00 to 09171234567. Ref. No. 556677890.",
        receivedAt: "2026-12-23T02:15:05.000Z",
      });

    expect(res.status).toBe(202);
    expect(res.body.outcome).toBe("FAILED");
    expect(rawEvents).toHaveLength(1);
    expect(rawEvents[0]?.status).toBe("FAILED");
    expect(transactions).toHaveLength(0);
  });
});
