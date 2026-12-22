import { describe, expect, it, vi } from "vitest";
import { parseWithLlmFallback, type LlmClient } from "../../src/parsers/tier3";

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
});
