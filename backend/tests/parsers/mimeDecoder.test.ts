import { describe, expect, it } from "vitest";
import { decodeMimeEmail, htmlToCleanText } from "../../src/parsers/mimeDecoder";

describe("htmlToCleanText", () => {
  it("strips scripts/styles and preserves table cell and row spacing", () => {
    const html = `
      <html>
        <head><style>.hidden { display: none; }</style></head>
        <body>
          <script>console.log("ignore");</script>
          <table>
            <tr><td>Item A</td><td>&#8369;150.00</td></tr>
            <tr><td>Shopee Voucher Discount</td><td>-&#8369;20.00</td></tr>
            <tr><td>Total Paid</td><td>&#8369;130.00</td></tr>
          </table>
        </body>
      </html>
    `;

    expect(htmlToCleanText(html)).toBe(
      [
        "Item A ₱150.00",
        "Shopee Voucher Discount -₱20.00",
        "Total Paid ₱130.00",
      ].join("\n"),
    );
  });

  it("returns empty string for blank HTML", () => {
    expect(htmlToCleanText("   \n  ")).toBe("");
  });
});

describe("decodeMimeEmail", () => {
  it("decodes a quoted-printable Shopee HTML email", async () => {
    const rawMime = [
      'From: "Shopee" <Info@Mail.Shopee.PH>',
      "Subject: Your order #241122ABC123 has been delivered",
      "Date: Fri, 22 Nov 2024 10:15:00 +0800",
      "Message-ID: <shopee-123@mail.shopee.ph>",
      "MIME-Version: 1.0",
      'Content-Type: text/html; charset="UTF-8"',
      "Content-Transfer-Encoding: quoted-printable",
      "",
      "<html><body>",
      "<p>Your order #241122ABC123 has been delivered.</p>",
      "<table><tr><td>Shopee Voucher Discount</td><td>=E2=82=B120.00</td></tr>",
      "<tr><td>Total Payment</td><td>=E2=82=B1485.00</td></tr></table>",
      "</body></html>",
    ].join("\r\n");

    const decoded = await decodeMimeEmail(rawMime);

    expect(decoded.from).toBe("info@mail.shopee.ph");
    expect(decoded.subject).toBe("Your order #241122ABC123 has been delivered");
    expect(decoded.messageId).toBe("<shopee-123@mail.shopee.ph>");
    expect(decoded.date).toBeInstanceOf(Date);
    expect(decoded.html).toContain("₱485.00");
    expect(decoded.text).toContain("Shopee Voucher Discount ₱20.00");
    expect(decoded.text).toContain("Total Payment ₱485.00");
  });

  it("decodes an 8bit UTF-8 TikTok Shop HTML email", async () => {
    const rawMime = [
      "From: TikTok Shop <no-reply@shop.tiktok.com>",
      "Subject: Your order is confirmed!",
      "Date: Sat, 23 Nov 2024 09:21:03 +0800",
      "MIME-Version: 1.0",
      'Content-Type: text/html; charset="UTF-8"',
      "Content-Transfer-Encoding: 8bit",
      "",
      "<html><body><div>Order ID: 576899112233</div><div>Total: ₱505.00</div></body></html>",
    ].join("\r\n");

    const decoded = await decodeMimeEmail(rawMime);

    expect(decoded.from).toBe("no-reply@shop.tiktok.com");
    expect(decoded.subject).toBe("Your order is confirmed!");
    expect(decoded.text).toBe("Order ID: 576899112233\nTotal: ₱505.00");
  });

  it("prefers decoded HTML over a stub text/plain part in multipart emails", async () => {
    const rawMime = [
      "From: Lazada <noreply@support.lazada.com.ph>",
      "Subject: Order Being Processed #987654321",
      "MIME-Version: 1.0",
      'Content-Type: multipart/alternative; boundary="b1"',
      "",
      "--b1",
      "Content-Type: text/plain; charset=utf-8",
      "",
      "Please view this email in an HTML-capable client.",
      "--b1",
      "Content-Type: text/html; charset=utf-8",
      "Content-Transfer-Encoding: quoted-printable",
      "",
      "<p>Paid by: Cash On Delivery</p><p>Total: =E2=82=B1299.00</p>",
      "--b1--",
    ].join("\r\n");

    const decoded = await decodeMimeEmail(rawMime);

    expect(decoded.from).toBe("noreply@support.lazada.com.ph");
    expect(decoded.text).toBe("Paid by: Cash On Delivery\nTotal: ₱299.00");
  });

  it("handles plain-text-only emails and empty input safely", async () => {
    const empty = await decodeMimeEmail("   ");
    expect(empty).toEqual({
      from: "",
      subject: "",
      date: null,
      messageId: null,
      html: null,
      text: "",
    });

    const plainMime = [
      "From: test@example.com",
      "Subject: Plain notice",
      "Content-Type: text/plain; charset=utf-8",
      "",
      "Hello world",
    ].join("\r\n");

    const decoded = await decodeMimeEmail(plainMime);
    expect(decoded.html).toBeNull();
    expect(decoded.text).toBe("Hello world");
  });
});
