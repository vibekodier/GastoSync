import { describe, expect, it } from "vitest";
import { checkEmailAllowlist } from "../../src/parsers/gatekeeper";

describe("checkEmailAllowlist", () => {
  it("allows Shopee delivered and payment confirmed emails", () => {
    expect(
      checkEmailAllowlist({
        from: "Shopee <Info@Mail.Shopee.PH>",
        subject: "Your order #241122ABC123 has been delivered",
      }),
    ).toEqual({
      allowed: true,
      source: "GMAIL_SHOPEE",
      subjectRef: "241122ABC123",
    });

    expect(
      checkEmailAllowlist({
        from: "info@mail.shopee.ph",
        subject: "Your payment has been confirmed",
      }),
    ).toEqual({
      allowed: true,
      source: "GMAIL_SHOPEE",
      subjectRef: null,
    });
  });

  it("rejects non-receipt Shopee emails (feedback, delivery reminder, security)", () => {
    const ignoredSubjects = [
      "Have you received your order #241122ABC123?",
      "We want to hear from you! Rate your Shopee order",
      "New login detected on your Shopee account",
      "11.11 Mega Voucher Sale Starts Now!",
    ];

    for (const subject of ignoredSubjects) {
      const result = checkEmailAllowlist({
        from: "info@mail.shopee.ph",
        subject,
      });
      expect(result.allowed).toBe(false);
    }
  });

  it("allows Lazada Order Being Processed emails and extracts order ID", () => {
    expect(
      checkEmailAllowlist({
        from: "noreply@support.lazada.com.ph",
        subject: "Order Being Processed #1092837465",
      }),
    ).toEqual({
      allowed: true,
      source: "GMAIL_LAZADA",
      subjectRef: "1092837465",
    });

    expect(
      checkEmailAllowlist({
        from: "noreply@support.lazada.com.ph",
        subject: "Items waiting in your cart!",
      }).allowed,
    ).toBe(false);
  });

  it("allows TikTok Shop order confirmed emails", () => {
    expect(
      checkEmailAllowlist({
        from: "no-reply@shop.tiktok.com",
        subject: "Your order is confirmed!",
      }),
    ).toEqual({
      allowed: true,
      source: "GMAIL_TIKTOK",
      subjectRef: null,
    });

    expect(
      checkEmailAllowlist({
        from: "no-reply@shop.tiktok.com",
        subject: "Flash deals just for you",
      }).allowed,
    ).toBe(false);
  });

  it("rejects unknown senders and missing headers even with matching subject", () => {
    expect(
      checkEmailAllowlist({
        from: "phishing@evil.example",
        subject: "Your order #123 has been delivered",
      }),
    ).toEqual({
      allowed: false,
      reason: "Sender not allowlisted: phishing@evil.example",
    });

    expect(
      checkEmailAllowlist({
        from: "",
        subject: "Your order is confirmed!",
      }),
    ).toEqual({
      allowed: false,
      reason: "Missing sender address",
    });
  });
});
