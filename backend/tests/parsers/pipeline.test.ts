import { describe, expect, it, vi } from "vitest";
import { parseEmailPipeline, parseSmsPipeline } from "../../src/parsers/pipeline";
import type { LlmClient } from "../../src/parsers/tier3";

describe("parseEmailPipeline", () => {
  it("ignores non-allowlisted emails at Tier 1 without invoking LLM", async () => {
    const completeJson = vi.fn();
    const rawMime = [
      "From: Shopee <info@mail.shopee.ph>",
      "Subject: We want to hear from you!",
      "Content-Type: text/plain; charset=utf-8",
      "",
      "Please rate your recent purchase.",
    ].join("\r\n");

    const result = await parseEmailPipeline(rawMime, {
      llmClient: { completeJson },
    });

    expect(result.status).toBe("IGNORED");
    expect(completeJson).not.toHaveBeenCalled();
  });

  it("uses Tier 2 without calling LLM for standard allowlisted receipts", async () => {
    const completeJson = vi.fn();
    const rawMime = [
      "From: TikTok Shop <no-reply@shop.tiktok.com>",
      "Subject: Your order is confirmed!",
      "Date: Sun, 24 Nov 2026 09:21:03 +0800",
      "Content-Type: text/html; charset=utf-8",
      "",
      "<div>Order ID: 576899112233</div><div>Total ₱505.00</div>",
    ].join("\r\n");

    const result = await parseEmailPipeline(rawMime, {
      llmClient: { completeJson },
    });

    expect(result.status).toBe("PARSED");
    if (result.status === "PARSED") {
      expect(result.tier).toBe(2);
      expect(result.transaction.amountCentavos).toBe(50500);
    }
    expect(completeJson).not.toHaveBeenCalled();
  });

  it("falls back to Tier 3 LLM when Tier 2 cannot parse an allowlisted email", async () => {
    const llmClient: LlmClient = {
      completeJson: vi.fn().mockResolvedValue(
        JSON.stringify({
          externalRef: "241122XYZ999",
          totalPaid: "620.00",
          merchant: "Shopee",
          paymentMethod: "ShopeePay",
          occurredAt: null,
          items: [],
        }),
      ),
    };

    const rawMime = [
      "From: Shopee <info@mail.shopee.ph>",
      "Subject: Your order #241122XYZ999 has been delivered",
      "Date: Fri, 22 Nov 2026 10:15:00 +0800",
      "Content-Type: text/html; charset=utf-8",
      "",
      "<p>Unusual layout: you settled six hundred twenty (620.00) via ShopeePay.</p>",
    ].join("\r\n");

    const result = await parseEmailPipeline(rawMime, { llmClient });

    expect(result.status).toBe("PARSED");
    if (result.status === "PARSED") {
      expect(result.tier).toBe(3);
      expect(result.transaction.externalRef).toBe("241122XYZ999");
      expect(result.transaction.amountCentavos).toBe(62000);
      expect(result.transaction.paymentMethod).toBe("ShopeePay");
    }
  });

  it("returns FAILED when Tier 2 returns null and no LLM client is configured", async () => {
    const rawMime = [
      "From: Shopee <info@mail.shopee.ph>",
      "Subject: Your order #241122XYZ999 has been delivered",
      "Date: Fri, 22 Nov 2026 10:15:00 +0800",
      "Content-Type: text/html; charset=utf-8",
      "",
      "<p>No total amount found here.</p>",
    ].join("\r\n");

    const result = await parseEmailPipeline(rawMime);
    expect(result.status).toBe("FAILED");
  });
});

describe("parseSmsPipeline", () => {
  it("parses standard GCash SMS at Tier 2 without calling LLM", async () => {
    const completeJson = vi.fn();
    const sms =
      "Your payment of 505 pesos to TikTok repayment has been successfully processed on 11-22-26 09:21:03 AM. Ref no. 012XXXXX.";

    const result = await parseSmsPipeline(sms, { llmClient: { completeJson } });

    expect(result.status).toBe("PARSED");
    if (result.status === "PARSED") {
      expect(result.tier).toBe(2);
      expect(result.transaction.amountCentavos).toBe(50500);
    }
    expect(completeJson).not.toHaveBeenCalled();
  });

  it("never sends OTPs, MPIN alerts, incoming transfers, or promos to Tier 3 LLM", async () => {
    const completeJson = vi.fn();
    const sensitiveOrNonExpense = [
      "Your GCash OTP is 987654. Never share your payment OTP with anyone.",
      "Your payment PIN was requested. Do not share this with anyone.",
      "Your payment of PHP 500.00 to Store failed. No amount was deducted.",
      "Your payment of PHP 300.00 was declined by the merchant.",
      "Please update your payment settings soon.",
      "You have received PHP 1,000.00 from JUAN DELA CRUZ. Ref No. 555666.",
      "Get 10% cashback this weekend with GCash!",
    ];

    for (const sms of sensitiveOrNonExpense) {
      const result = await parseSmsPipeline(sms, { llmClient: { completeJson } });
      expect(result.status).toBe("IGNORED");
    }
    expect(completeJson).not.toHaveBeenCalled();
  });

  it("falls back to Tier 3 LLM for a payment SMS with an updated template", async () => {
    const llmClient: LlmClient = {
      completeJson: vi.fn().mockResolvedValue(
        JSON.stringify({
          externalRef: "GC998877",
          totalPaid: "750.00",
          merchant: "GrabFood",
          paymentMethod: "GCash",
          occurredAt: "2026-11-25T12:00:00+08:00",
          items: [],
        }),
      ),
    };

    const result = await parseSmsPipeline(
      "GCash: You paid P750.00 to GrabFood on Nov 25 2026. Ref GC998877.",
      { llmClient },
    );

    expect(result.status).toBe("PARSED");
    if (result.status === "PARSED") {
      expect(result.tier).toBe(3);
      expect(result.transaction.amountCentavos).toBe(75000);
      expect(result.transaction.externalRef).toBe("GC998877");
    }
  });
});
