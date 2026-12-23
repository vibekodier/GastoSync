import { afterEach, describe, expect, it, vi } from "vitest";
import {
  buildLlmClient,
  createOpenAiCompatibleClient,
  parseWithLlmFallback,
  type LlmClient,
} from "../../src/parsers/tier3";

afterEach(() => {
  vi.unstubAllGlobals();
});

describe("buildLlmClient", () => {
  it("stays disabled when LLM_API_KEY is unset or blank even if URL and model are pre-set", () => {
    expect(buildLlmClient({})).toBeUndefined();
    expect(
      buildLlmClient({
        LLM_API_URL: "https://api.groq.com/openai/v1/chat/completions",
        LLM_MODEL: "llama-3.3-70b-versatile",
      }),
    ).toBeUndefined();
    expect(
      buildLlmClient({
        LLM_API_URL: "https://api.groq.com/openai/v1/chat/completions",
        LLM_MODEL: "llama-3.3-70b-versatile",
        LLM_API_KEY: "   ",
      }),
    ).toBeUndefined();
  });

  it("throws when LLM_API_KEY is provided without LLM_API_URL or LLM_MODEL", () => {
    expect(() =>
      buildLlmClient({
        LLM_API_KEY: "gsk_test_key",
        LLM_MODEL: "llama-3.3-70b-versatile",
      }),
    ).toThrow("LLM_API_URL and LLM_MODEL");
    expect(() =>
      buildLlmClient({
        LLM_API_KEY: "gsk_test_key",
        LLM_API_URL: "https://api.groq.com/openai/v1/chat/completions",
      }),
    ).toThrow("LLM_API_URL and LLM_MODEL");
  });

  it("builds a Groq-compatible OpenAI client when all three vars are set", async () => {
    const fetchMock = vi.fn().mockResolvedValue(
      new Response(
        JSON.stringify({
          choices: [{ message: { content: '{"totalPaid":"250.00"}' } }],
        }),
        { status: 200, headers: { "Content-Type": "application/json" } },
      ),
    );
    vi.stubGlobal("fetch", fetchMock);

    const client = buildLlmClient({
      LLM_API_URL: "https://api.groq.com/openai/v1/chat/completions",
      LLM_API_KEY: " gsk_test_key ",
      LLM_MODEL: "llama-3.3-70b-versatile",
    });

    expect(client).toBeDefined();
    const content = await client?.completeJson("system prompt", "user prompt");
    expect(content).toBe('{"totalPaid":"250.00"}');
    expect(fetchMock).toHaveBeenCalledTimes(1);

    const [url, init] = fetchMock.mock.calls[0] as [string, RequestInit];
    expect(url).toBe("https://api.groq.com/openai/v1/chat/completions");
    expect(init.method).toBe("POST");
    expect(init.headers).toEqual({
      "Content-Type": "application/json",
      Authorization: "Bearer gsk_test_key",
    });
    expect(JSON.parse(String(init.body))).toEqual({
      model: "llama-3.3-70b-versatile",
      temperature: 0,
      response_format: { type: "json_object" },
      messages: [
        { role: "system", content: "system prompt" },
        { role: "user", content: "user prompt" },
      ],
    });
  });
});

describe("createOpenAiCompatibleClient", () => {
  it("throws on non-2xx responses and malformed Groq response bodies", async () => {
    vi.stubGlobal(
      "fetch",
      vi.fn().mockResolvedValueOnce(new Response("rate limited", { status: 429 })),
    );
    const client = createOpenAiCompatibleClient({
      apiUrl: "https://api.groq.com/openai/v1/chat/completions",
      apiKey: "gsk_test_key",
      model: "llama-3.3-70b-versatile",
    });
    await expect(client.completeJson("sys", "user")).rejects.toThrow("LLM HTTP 429");

    vi.stubGlobal(
      "fetch",
      vi.fn().mockResolvedValueOnce(
        new Response(JSON.stringify({ choices: [] }), { status: 200 }),
      ),
    );
    await expect(client.completeJson("sys", "user")).rejects.toThrow(
      "Unexpected LLM API response shape",
    );
  });
});

describe("parseWithLlmFallback", () => {
  it("parses fenced LLM JSON and converts peso strings to exact centavos", async () => {
    const llmClient: LlmClient = {
      completeJson: vi.fn().mockResolvedValue(
        [
          "```json",
          JSON.stringify({
            externalRef: "576899112233",
            totalPaid: "₱505.50",
            merchant: "TikTok Shop",
            paymentMethod: null,
            occurredAt: "2026-11-24T09:21:03+08:00",
            items: [{ name: "Desk Lamp", quantity: 1, price: "460.50" }],
          }),
          "```",
        ].join("\n"),
      ),
    };

    const result = await parseWithLlmFallback({
      source: "GMAIL_TIKTOK",
      text: "Order ID 576899112233 Desk Lamp 460.50 Final 505.50",
      llmClient,
    });

    expect(result).toEqual({
      ok: true,
      transaction: {
        source: "GMAIL_TIKTOK",
        externalRef: "576899112233",
        amountCentavos: 50550,
        merchant: "TikTok Shop",
        paymentMethod: null,
        occurredAt: new Date("2026-11-24T01:21:03.000Z"),
        items: [{ name: "Desk Lamp", quantity: 1, priceCentavos: 46050 }],
      },
    });
  });

  it("uses subjectRef and fallbackDate when LLM omits them and strips Lazada ads before prompting", async () => {
    const completeJson = vi.fn().mockResolvedValue(
      JSON.stringify({
        externalRef: null,
        totalPaid: 344,
        merchant: "Lazada",
        paymentMethod: "Cash On Delivery",
        occurredAt: null,
        items: [],
      }),
    );

    const fallbackDate = new Date("2026-11-23T06:30:00.000Z");
    const result = await parseWithLlmFallback({
      source: "GMAIL_LAZADA",
      text: "Order total 344\nDon't Forget To Buy These\nFake Ad Laptop ₱50,000.00",
      subjectRef: "987654321",
      fallbackDate,
      llmClient: { completeJson },
    });

    expect(completeJson).toHaveBeenCalledTimes(1);
    const sentUserPrompt = completeJson.mock.calls[0]?.[1] as string;
    expect(sentUserPrompt).not.toContain("Fake Ad Laptop");

    expect(result).toEqual({
      ok: true,
      transaction: {
        source: "GMAIL_LAZADA",
        externalRef: "987654321",
        amountCentavos: 34400,
        merchant: "Lazada",
        paymentMethod: "Cash On Delivery",
        occurredAt: fallbackDate,
        items: [],
      },
    });
  });

  it("rejects malformed JSON, negative totals, and schema violations strictly", async () => {
    const invalidJson = await parseWithLlmFallback({
      source: "GMAIL_SHOPEE",
      text: "Some receipt text",
      llmClient: { completeJson: vi.fn().mockResolvedValue("not json at all") },
    });
    expect(invalidJson.ok).toBe(false);

    const negativeTotal = await parseWithLlmFallback({
      source: "GMAIL_SHOPEE",
      text: "Some receipt text",
      fallbackDate: new Date("2026-11-22T00:00:00.000Z"),
      llmClient: {
        completeJson: vi.fn().mockResolvedValue(
          JSON.stringify({
            externalRef: "ORD-1",
            totalPaid: "-50.00",
            merchant: "Shopee",
            paymentMethod: null,
            items: [],
          }),
        ),
      },
    });
    expect(negativeTotal.ok).toBe(false);

    const floatQty = await parseWithLlmFallback({
      source: "GMAIL_SHOPEE",
      text: "Some receipt text",
      fallbackDate: new Date("2026-11-22T00:00:00.000Z"),
      llmClient: {
        completeJson: vi.fn().mockResolvedValue(
          JSON.stringify({
            externalRef: "ORD-1",
            totalPaid: "100.00",
            merchant: "Shopee",
            paymentMethod: null,
            items: [{ name: "Item", quantity: 1.5, price: "100.00" }],
          }),
        ),
      },
    });
    expect(floatQty.ok).toBe(false);
  });

  it("catches LLM network/timeout errors without throwing", async () => {
    const result = await parseWithLlmFallback({
      source: "SMS_GCASH",
      text: "Payment alert text",
      llmClient: {
        completeJson: vi.fn().mockRejectedValue(new Error("LLM HTTP 429")),
      },
    });

    expect(result).toEqual({
      ok: false,
      error: "LLM call failed: LLM HTTP 429",
    });
  });

  it("preserves normalized app categories and omits unknown categories for keyword fallback", async () => {
    const valid = await parseWithLlmFallback({
      source: "SMS_GCASH",
      text: "You paid P200 to Clinic. Ref 123.",
      fallbackDate: new Date("2026-11-22T00:00:00.000Z"),
      llmClient: {
        completeJson: vi.fn().mockResolvedValue(
          JSON.stringify({
            externalRef: "123",
            totalPaid: "200.00",
            merchant: "Local Vet",
            category: "  other ",
            paymentMethod: "GCash",
            items: [],
          }),
        ),
      },
    });
    expect(valid.ok).toBe(true);
    if (valid.ok) {
      expect(valid.transaction.category).toBe("Other");
    }

    const unknown = await parseWithLlmFallback({
      source: "SMS_GCASH",
      text: "You paid P200 to Jollibee. Ref 124.",
      fallbackDate: new Date("2026-11-22T00:00:00.000Z"),
      llmClient: {
        completeJson: vi.fn().mockResolvedValue(
          JSON.stringify({
            externalRef: "124",
            totalPaid: "200.00",
            merchant: "Jollibee",
            category: "Fast Food",
            paymentMethod: "GCash",
            items: [],
          }),
        ),
      },
    });
    expect(unknown.ok).toBe(true);
    if (unknown.ok) {
      expect(unknown.transaction.category).toBeUndefined();
    }
  });
});
