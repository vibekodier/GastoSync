import { describe, expect, it } from "vitest";
import { checkEmailAllowlist } from "../../src/parsers/gatekeeper";
import { stripLazadaAds } from "../../src/parsers/lazada";
import { decodeMimeEmail } from "../../src/parsers/mimeDecoder";
import { parseEmailTier2 } from "../../src/parsers/tier2";

describe("Tier 2 email parsers (MIME -> Gatekeeper -> Parser)", () => {
  it("parses a Shopee quoted-printable delivered receipt using final Total Paid despite Voucher Discount", async () => {
    const rawMime = [
      "From: Shopee <info@mail.shopee.ph>",
      "Subject: Your order #241122ABC123 has been delivered",
      "Date: Fri, 22 Nov 2026 10:15:00 +0800",
      "MIME-Version: 1.0",
      'Content-Type: text/html; charset="UTF-8"',
      "Content-Transfer-Encoding: quoted-printable",
      "",
      "<html><body>",
      "<p>Order ID: 241122ABC123</p>",
      "<p>Payment Method: GCash</p>",
      "<table>",
      "<tr><td>USB-C Fast Charging Cable</td><td>x2</td><td>=E2=82=B1250.00</td></tr>",
      "<tr><td>Phone Stand</td><td>x1</td><td>=E2=82=B1100.00</td></tr>",
      "<tr><td>Merchandise Subtotal</td><td>=E2=82=B1600.00</td></tr>",
      "<tr><td>Shipping Subtotal</td><td>=E2=82=B138.00</td></tr>",
      "<tr><td>Shopee Voucher Discount</td><td>-=E2=82=B1153.00</td></tr>",
      "<tr><td>Total Payment</td><td>=E2=82=B1485.00</td></tr>",
      "</table>",
      "</body></html>",
    ].join("\r\n");

    const decoded = await decodeMimeEmail(rawMime);
    const gate = checkEmailAllowlist(decoded);
    expect(gate.allowed).toBe(true);
    if (!gate.allowed) return;

    const parsed = parseEmailTier2({
      source: gate.source,
      email: decoded,
      subjectRef: gate.subjectRef,
    });

    expect(parsed).toEqual({
      source: "GMAIL_SHOPEE",
      externalRef: "241122ABC123",
      amountCentavos: 48500,
      merchant: "Shopee",
      paymentMethod: "GCash",
      occurredAt: new Date("2026-11-22T02:15:00.000Z"),
      items: [
        { name: "USB-C Fast Charging Cable", quantity: 2, priceCentavos: 25000 },
        { name: "Phone Stand", quantity: 1, priceCentavos: 10000 },
      ],
    });
  });

  it("parses a Lazada quoted-printable receipt and strictly stops before 'Don't Forget To Buy These' ads", async () => {
    const rawMime = [
      "From: Lazada <noreply@support.lazada.com.ph>",
      "Subject: Order Being Processed #987654321",
      "Date: Sat, 23 Nov 2026 14:30:00 +0800",
      "MIME-Version: 1.0",
      'Content-Type: text/html; charset="UTF-8"',
      "Content-Transfer-Encoding: quoted-printable",
      "",
      "<html><body>",
      "<p>Order #987654321</p>",
      "<p>Paid by: Cash On Delivery</p>",
      "<table>",
      "<tr><td>Mechanical Keyboard Wrist Rest</td><td>Qty: 1</td><td>=E2=82=B1299.00</td></tr>",
      "<tr><td>Subtotal</td><td>=E2=82=B1299.00</td></tr>",
      "<tr><td>Shipping Fee</td><td>=E2=82=B145.00</td></tr>",
      "<tr><td>Total</td><td>=E2=82=B1344.00</td></tr>",
      "</table>",
      "<h3>Don&#39;t Forget To Buy These</h3>",
      "<table>",
      "<tr><td>Gaming Monitor 27-inch</td><td>x1</td><td>=E2=82=B112,999.00</td></tr>",
      "<tr><td>Total Amount</td><td>=E2=82=B112,999.00</td></tr>",
      "</table>",
      "</body></html>",
    ].join("\r\n");

    const decoded = await decodeMimeEmail(rawMime);
    expect(stripLazadaAds(decoded.text)).not.toContain("Gaming Monitor");

    const gate = checkEmailAllowlist(decoded);
    expect(gate.allowed).toBe(true);
    if (!gate.allowed) return;

    const parsed = parseEmailTier2({
      source: gate.source,
      email: decoded,
      subjectRef: gate.subjectRef,
    });

    expect(parsed).toEqual({
      source: "GMAIL_LAZADA",
      externalRef: "987654321",
      amountCentavos: 34400,
      merchant: "Lazada",
      paymentMethod: "Cash On Delivery",
      occurredAt: new Date("2026-11-23T06:30:00.000Z"),
      items: [{ name: "Mechanical Keyboard Wrist Rest", quantity: 1, priceCentavos: 29900 }],
    });
  });

  it("parses a TikTok Shop 8bit UTF-8 receipt with null paymentMethod and preserves items starting with 'Total'", async () => {
    const rawMime = [
      "From: TikTok Shop <no-reply@shop.tiktok.com>",
      "Subject: Your order is confirmed!",
      "Date: Sun, 24 Nov 2026 09:21:03 +0800",
      "MIME-Version: 1.0",
      'Content-Type: text/html; charset="UTF-8"',
      "Content-Transfer-Encoding: 8bit",
      "",
      "<html><body>",
      "<div>Order ID: 576899112233</div>",
      "<div>Total Care Shampoo 500ml</div>",
      "<div>Variation: Cool Mint</div>",
      "<div>x1</div>",
      "<div>₱460.00</div>",
      "<div>Subtotal ₱460.00</div>",
      "<div>Delivery ₱45.00</div>",
      "<div>Total ₱505.00</div>",
      "</body></html>",
    ].join("\r\n");

    const decoded = await decodeMimeEmail(rawMime);
    const gate = checkEmailAllowlist(decoded);
    expect(gate.allowed).toBe(true);
    if (!gate.allowed) return;

    const parsed = parseEmailTier2({
      source: gate.source,
      email: decoded,
      subjectRef: gate.subjectRef,
    });

    expect(parsed).toEqual({
      source: "GMAIL_TIKTOK",
      externalRef: "576899112233",
      amountCentavos: 50500,
      merchant: "TikTok Shop",
      paymentMethod: null,
      occurredAt: new Date("2026-11-24T01:21:03.000Z"),
      items: [{ name: "Total Care Shampoo 500ml", quantity: 1, priceCentavos: 46000 }],
    });
  });

  it("returns null when total or order ID is missing so Tier 3 fallback can run", async () => {
    const rawMime = [
      "From: TikTok Shop <no-reply@shop.tiktok.com>",
      "Subject: Your order is confirmed!",
      "Date: Sun, 24 Nov 2026 09:21:03 +0800",
      "Content-Type: text/html; charset=utf-8",
      "",
      "<html><body><div>Order ID: 576899112233</div><div>Thanks for shopping!</div></body></html>",
    ].join("\r\n");

    const decoded = await decodeMimeEmail(rawMime);
    const parsed = parseEmailTier2({
      source: "GMAIL_TIKTOK",
      email: decoded,
    });

    expect(parsed).toBeNull();
  });
});
