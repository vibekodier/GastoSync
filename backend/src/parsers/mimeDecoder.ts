import { simpleParser } from "mailparser";
import * as cheerio from "cheerio";

export interface DecodedEmail {
  from: string;
  subject: string;
  date: Date | null;
  messageId: string | null;
  html: string | null;
  text: string;
}

/**
 * Converts HTML email content into clean, readable plain text.
 * Strips non-visible tags and preserves cell/line boundaries for table-based emails.
 */
export function htmlToCleanText(html: string): string {
  if (!html.trim()) {
    return "";
  }

  const $ = cheerio.load(html);
  $("script, style, head, noscript").remove();
  $("br").replaceWith("\n");
  $("td, th").append(" ");
  $("p, div, tr, li, h1, h2, h3, h4, h5, h6").append("\n");

  const rawText = $("body").length > 0 ? $("body").text() : $.root().text();

  return rawText
    .replace(/\r\n/g, "\n")
    .split("\n")
    .map((line) => line.replace(/[ \t\u00A0]+/g, " ").trim())
    .filter((line) => line.length > 0)
    .join("\n");
}

/**
 * Decodes a raw MIME email (quoted-printable, 8bit, base64, multipart)
 * into normalized headers, raw HTML, and clean plain text.
 */
export async function decodeMimeEmail(rawEmail: string | Buffer): Promise<DecodedEmail> {
  const rawString = typeof rawEmail === "string" ? rawEmail : rawEmail.toString("utf8");
  if (!rawString.trim()) {
    return {
      from: "",
      subject: "",
      date: null,
      messageId: null,
      html: null,
      text: "",
    };
  }

  const parsed = await simpleParser(rawEmail, {
    skipHtmlToText: true,
    skipImageLinks: true,
  });

  const from = parsed.from?.value?.[0]?.address?.trim().toLowerCase() ?? "";
  const subject = (parsed.subject ?? "").replace(/\s+/g, " ").trim();
  const date = parsed.date ?? null;
  const messageId = parsed.messageId?.trim() || null;

  const html = typeof parsed.html === "string" && parsed.html.trim().length > 0
    ? parsed.html
    : null;

  const plainText = (parsed.text ?? "").trim();
  const text = html ? htmlToCleanText(html) || plainText : plainText;

  return {
    from,
    subject,
    date,
    messageId,
    html,
    text,
  };
}
