import { describe, expect, it } from "vitest";
import { parseGcashTimestamp, parsePhpToCentavos } from "../../src/parsers/helpers";
import { ParsedTransactionSchema } from "../../src/parsers/schema";

describe("parsePhpToCentavos", () => {
  it("parses exact centavos across PHP formats without float drift", () => {
    expect(parsePhpToCentavos("505")).toBe(50500);
    expect(parsePhpToCentavos("505 pesos")).toBe(50500);
    expect(parsePhpToCentavos("₱19.99")).toBe(1999);
    expect(parsePhpToCentavos("PHP 1,250.5")).toBe(125050);
    expect(parsePhpToCentavos("P 0.00")).toBe(0);
  });

  it("rejects negative amounts and invalid strings", () => {
    expect(parsePhpToCentavos("-₱20.00")).toBeNull();
    expect(parsePhpToCentavos("-505")).toBeNull();
    expect(parsePhpToCentavos("abc")).toBeNull();
    expect(parsePhpToCentavos("")).toBeNull();
    // Postgres INT4 max is 2,147,483,647 centavos (PHP 21,474,836.47)
    expect(parsePhpToCentavos("₱21,474,836.47")).toBe(2_147_483_647);
    expect(parsePhpToCentavos("₱99,999,999.00")).toBeNull();
  });
});

describe("parseGcashTimestamp", () => {
  it("parses MM-DD-YY hh:mm:ss AM/PM in UTC+08:00", () => {
    const dt = parseGcashTimestamp("11-22-26 09:21:03 AM");
    expect(dt?.toISOString()).toBe("2026-11-22T01:21:03.000Z");

    const midnight = parseGcashTimestamp("01-05-26 12:00:00 AM");
    expect(midnight?.toISOString()).toBe("2026-01-04T16:00:00.000Z");

    const noon = parseGcashTimestamp("01-05-26 12:30:00 PM");
    expect(noon?.toISOString()).toBe("2026-01-05T04:30:00.000Z");
  });

  it("rejects impossible calendar dates", () => {
    expect(parseGcashTimestamp("02-31-26 09:00:00 AM")).toBeNull();
    expect(parseGcashTimestamp("13-01-26 09:00:00 AM")).toBeNull();
  });
});

describe("ParsedTransactionSchema", () => {
  it("rejects zero/negative totals and invalid dates", () => {
    const zeroTotal = ParsedTransactionSchema.safeParse({
      source: "SMS_GCASH",
      externalRef: "012XXXXX",
      amountCentavos: 0,
      merchant: "TikTok repayment",
      paymentMethod: "GCash",
      occurredAt: new Date("2026-11-22T01:21:03.000Z"),
      items: [],
    });
    expect(zeroTotal.success).toBe(false);

    const invalidDate = ParsedTransactionSchema.safeParse({
      source: "SMS_GCASH",
      externalRef: "012XXXXX",
      amountCentavos: 50500,
      merchant: "TikTok repayment",
      paymentMethod: "GCash",
      occurredAt: new Date("not-a-date"),
      items: [],
    });
    expect(invalidDate.success).toBe(false);
  });
});
