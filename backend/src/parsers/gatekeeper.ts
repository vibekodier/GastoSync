export type EmailSource = "GMAIL_SHOPEE" | "GMAIL_LAZADA" | "GMAIL_TIKTOK";

export type GatekeeperResult =
  | {
      allowed: true;
      source: EmailSource;
      subjectRef: string | null;
    }
  | {
      allowed: false;
      reason: string;
    };

interface SenderRule {
  source: EmailSource;
  subjectPatterns: ReadonlyArray<RegExp>;
}

const EMAIL_RULES: Readonly<Record<string, SenderRule>> = {
  "info@mail.shopee.ph": {
    source: "GMAIL_SHOPEE",
    subjectPatterns: [
      /^Your order #([A-Za-z0-9-]+) has been delivered\.?$/i,
      /^Your payment has been confirmed(?:\s+#([A-Za-z0-9-]+))?\.?$/i,
    ],
  },
  "noreply@support.lazada.com.ph": {
    source: "GMAIL_LAZADA",
    subjectPatterns: [/^Order Being Processed #([A-Za-z0-9-]+)\.?$/i],
  },
  "no-reply@shop.tiktok.com": {
    source: "GMAIL_TIKTOK",
    subjectPatterns: [/^Your order is confirmed!?$/i],
  },
};

function normalizeEmailAddress(rawFrom: string): string {
  const angleMatch = rawFrom.match(/<([^>]+)>/);
  const address = angleMatch?.[1] ?? rawFrom;
  return address.trim().toLowerCase();
}

/**
 * Tier 1 allowlist gatekeeper: rejects any email whose sender and subject
 * do not match a verified transaction receipt pattern.
 */
export function checkEmailAllowlist(input: {
  from: string;
  subject: string;
}): GatekeeperResult {
  const sender = normalizeEmailAddress(input.from);
  if (!sender) {
    return { allowed: false, reason: "Missing sender address" };
  }

  const rule = EMAIL_RULES[sender];
  if (!rule) {
    return { allowed: false, reason: `Sender not allowlisted: ${sender}` };
  }

  const subject = input.subject.replace(/\s+/g, " ").trim();
  for (const pattern of rule.subjectPatterns) {
    const match = subject.match(pattern);
    if (match) {
      return {
        allowed: true,
        source: rule.source,
        subjectRef: match[1] ?? null,
      };
    }
  }

  return {
    allowed: false,
    reason: `Subject not allowlisted for ${rule.source}: ${subject || "(empty)"}`,
  };
}
