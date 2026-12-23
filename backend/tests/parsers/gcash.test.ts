import { describe, expect, it } from "vitest";
import { parseGcashSms } from "../../src/parsers/gcash";

describe("parseGcashSms", () => {
  it("parses the verified real GCash payment SMS format", () => {
    const sms =
      "Your payment of 505 pesos to TikTok repayment has been successfully processed on 11-22-26 09:21:03 AM. Ref no. 012XXXXX.";

    const result = parseGcashSms(sms);

    expect(result).toEqual({
      source: "SMS_GCASH",
      externalRef: "012XXXXX",
      amountCentavos: 50500,
      merchant: "TikTok repayment",
      paymentMethod: "GCash",
      occurredAt: new Date("2026-11-22T01:21:03.000Z"),
      items: [],
    });
  });

  it("handles commas and decimals in payment amount", () => {
    const sms =
      "Your payment of 1,249.75 pesos to MERALCO Online has been successfully processed on 12-01-26 08:05:10 PM. Ref no. 9012345678.";

    const result = parseGcashSms(sms);

    expect(result?.amountCentavos).toBe(124975);
    expect(result?.merchant).toBe("MERALCO Online");
    expect(result?.externalRef).toBe("9012345678");
    expect(result?.occurredAt.toISOString()).toBe("2026-12-01T12:05:10.000Z");
  });

  it("parses P-prefixed amount with 'Ref. No.' (period after Ref)", () => {
    const sms =
      "Your payment of P162.13 to TikTok Repaymen has been successfully processed on 12-23-26 11:03:12 AM. Ref. No. 076021405";

    const result = parseGcashSms(sms);

    expect(result).toEqual({
      source: "SMS_GCASH",
      externalRef: "076021405",
      amountCentavos: 16213,
      merchant: "TikTok Repaymen",
      paymentMethod: "GCash",
      occurredAt: new Date("2026-12-23T03:03:12.000Z"),
      items: [],
    });
  });

  it("returns null for non-payment GCash messages (OTP, incoming transfer, promo)", () => {
    const nonPayments = [
      "Never share your OTP. Your authentication code is 123456.",
      "You have received PHP 500.00 from JUAN DELA CRUZ on 11-22-26 10:00 AM. Ref No. 111222.",
      "Enjoy up to 50% cashback with GCash this weekend!",
    ];

    for (const msg of nonPayments) {
      expect(parseGcashSms(msg)).toBeNull();
    }
  });
});
