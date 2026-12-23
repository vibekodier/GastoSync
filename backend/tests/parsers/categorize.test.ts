import { describe, expect, it } from "vitest";
import {
  categorizeTransaction,
  normalizeCategory,
  resolveTransactionCategory,
} from "../../src/parsers/categorize";

describe("normalizeCategory", () => {
  it("normalizes canonical app categories case-insensitively", () => {
    expect(normalizeCategory("food")).toBe("Food");
    expect(normalizeCategory("  GROCERIES ")).toBe("Groceries");
    expect(normalizeCategory("other")).toBe("Other");
    expect(normalizeCategory("Shopping")).toBe("Shopping");
  });

  it("returns null for blank, Uncategorized, or unknown categories", () => {
    expect(normalizeCategory(null)).toBeNull();
    expect(normalizeCategory(undefined)).toBeNull();
    expect(normalizeCategory("   ")).toBeNull();
    expect(normalizeCategory("Uncategorized")).toBeNull();
    expect(normalizeCategory("Gadgets")).toBeNull();
  });
});

describe("categorizeTransaction", () => {
  it("categorizes known Philippine merchants across all keyword categories", () => {
    expect(categorizeTransaction({ merchant: "Jollibee" })).toBe("Food");
    expect(categorizeTransaction({ merchant: "GrabFood" })).toBe("Food");
    expect(categorizeTransaction({ merchant: "Puregold Price Club" })).toBe("Groceries");
    expect(categorizeTransaction({ merchant: "7-Eleven" })).toBe("Groceries");
    expect(categorizeTransaction({ merchant: "SM Supermarket" })).toBe("Groceries");
    expect(categorizeTransaction({ merchant: "Mercury Drug" })).toBe("Health");
    expect(categorizeTransaction({ merchant: "Watsons" })).toBe("Health");
    expect(categorizeTransaction({ merchant: "SM Tickets" })).toBe("Entertainment");
    expect(categorizeTransaction({ merchant: "Netflix" })).toBe("Entertainment");
    expect(categorizeTransaction({ merchant: "MERALCO Online" })).toBe("Bills");
    expect(categorizeTransaction({ merchant: "Converge ICT" })).toBe("Bills");
    expect(categorizeTransaction({ merchant: "SMART Postpaid" })).toBe("Bills");
    expect(categorizeTransaction({ merchant: "Angkas" })).toBe("Transport");
    expect(categorizeTransaction({ merchant: "GrabCar" })).toBe("Transport");
    expect(categorizeTransaction({ merchant: "TikTok repayment" })).toBe("Shopping");
    expect(categorizeTransaction({ merchant: "TikTok Repaymen" })).toBe("Shopping");
    expect(categorizeTransaction({ merchant: "ShopeePay" })).toBe("Shopping");
    expect(categorizeTransaction({ merchant: "Lazada" })).toBe("Shopping");
    expect(categorizeTransaction({ merchant: "SM Store" })).toBe("Shopping");
  });

  it("uses receipt items to refine marketplace orders without false positives", () => {
    expect(
      categorizeTransaction({
        merchant: "Shopee",
        items: [{ name: "Biogesic Paracetamol 500mg" }],
      }),
    ).toBe("Health");
    expect(
      categorizeTransaction({
        merchant: "Lazada",
        items: [{ name: "Steam Wallet Code 500" }],
      }),
    ).toBe("Entertainment");

    // Ambiguous item words should NOT override marketplace Shopping category
    expect(
      categorizeTransaction({
        merchant: "Shopee",
        items: [{ name: "Smart Watch Band Silicone" }],
      }),
    ).toBe("Shopping");
    expect(
      categorizeTransaction({
        merchant: "Shopee",
        items: [{ name: "Ceramic Coffee Mug" }],
      }),
    ).toBe("Shopping");
    expect(
      categorizeTransaction({
        merchant: "Lazada",
        items: [{ name: "Dog Food 2kg" }],
      }),
    ).toBe("Shopping");
    expect(
      categorizeTransaction({
        merchant: "TikTok Shop",
        items: [{ name: "Christmas Snow Globe" }],
      }),
    ).toBe("Shopping");
  });

  it("falls back to Uncategorized for unknown merchants", () => {
    expect(categorizeTransaction({ merchant: "Juan Dela Cruz" })).toBe("Uncategorized");
    expect(categorizeTransaction({ merchant: "Random Store 123" })).toBe("Uncategorized");
  });
});

describe("resolveTransactionCategory", () => {
  it("preserves valid normalized Tier 3 categories including Other", () => {
    expect(
      resolveTransactionCategory({ category: "health", merchant: "Shopee" }),
    ).toBe("Health");
    expect(
      resolveTransactionCategory({ category: "other", merchant: "Juan Dela Cruz" }),
    ).toBe("Other");
  });

  it("falls back to keyword categorization when category is missing, Uncategorized, or invalid", () => {
    expect(
      resolveTransactionCategory({ category: "Uncategorized", merchant: "Jollibee" }),
    ).toBe("Food");
    expect(
      resolveTransactionCategory({ category: "RandomThing", merchant: "MERALCO Online" }),
    ).toBe("Bills");
    expect(
      resolveTransactionCategory({ category: null, merchant: "Unknown Person" }),
    ).toBe("Uncategorized");
  });
});
