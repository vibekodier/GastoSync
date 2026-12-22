import type { EmailSource } from "./gatekeeper";
import { parseLazadaEmail } from "./lazada";
import type { DecodedEmail } from "./mimeDecoder";
import type { ParsedTransaction } from "./schema";
import { parseShopeeEmail } from "./shopee";
import { parseTikTokEmail } from "./tiktok";

export function parseEmailTier2(input: {
  source: EmailSource;
  email: DecodedEmail;
  subjectRef?: string | null;
  fallbackDate?: Date;
}): ParsedTransaction | null {
  switch (input.source) {
    case "GMAIL_SHOPEE":
      return parseShopeeEmail(input);
    case "GMAIL_LAZADA":
      return parseLazadaEmail(input);
    case "GMAIL_TIKTOK":
      return parseTikTokEmail(input);
  }
}
