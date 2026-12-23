import { resolveTransactionCategory } from "./categorize";
import { checkEmailAllowlist, type EmailSource } from "./gatekeeper";
import { parseGcashSms } from "./gcash";
import { decodeMimeEmail, type DecodedEmail } from "./mimeDecoder";
import type { ParsedTransaction } from "./schema";
import { parseEmailTier2 } from "./tier2";
import { parseWithLlmFallback, type LlmClient } from "./tier3";

export type EmailPipelineResult =
  | { status: "IGNORED"; reason: string; decoded: DecodedEmail }
  | { status: "PARSED"; tier: 2 | 3; transaction: ParsedTransaction; decoded: DecodedEmail }
  | { status: "FAILED"; reason: string; source: EmailSource; decoded: DecodedEmail };

export type SmsPipelineResult =
  | { status: "IGNORED"; reason: string }
  | { status: "PARSED"; tier: 2 | 3; transaction: ParsedTransaction }
  | { status: "FAILED"; reason: string };

const SMS_BLOCKED_SENSITIVE_OR_NON_EXPENSE =
  /\b(?:otp|one-time|mpin|pin|password|passcode|authentication\s+code|verification\s+code|security\s+code|do\s+not\s+share|never\s+share|cvv|card\s+number|you(?:'ve|\s+have)?\s+received|failed|declined|unsuccessful|cancell?ed)\b/i;

const SMS_PAYMENT_SIGNAL = /\b(?:payment|paid|you(?:'ve|\s+have)?\s+sent)\b/i;

const SMS_AMOUNT_OR_REF_SIGNAL =
  /(?:₱\s*\d|\b(?:PHP|PhP|P)\s*\d|\b\d[\d,]*(?:\.\d{1,2})?\s*pesos?\b|Ref\.?(?:\s*no\.?|\s*#)\s*[A-Za-z0-9]+)/i;

/**
 * Full 3-tier email parsing pipeline:
 * Decode MIME/HTML -> Tier 1 allowlist -> Tier 2 parser -> optional Tier 3 LLM fallback.
 */
export async function parseEmailPipeline(
  rawEmail: string | Buffer,
  options?: { fallbackDate?: Date; llmClient?: LlmClient },
): Promise<EmailPipelineResult> {
  const decoded = await decodeMimeEmail(rawEmail);
  const gate = checkEmailAllowlist({ from: decoded.from, subject: decoded.subject });

  if (!gate.allowed) {
    return { status: "IGNORED", reason: gate.reason, decoded };
  }

  const tier2 = parseEmailTier2({
    source: gate.source,
    email: decoded,
    subjectRef: gate.subjectRef,
    fallbackDate: options?.fallbackDate,
  });

  if (tier2) {
    return {
      status: "PARSED",
      tier: 2,
      transaction: { ...tier2, category: resolveTransactionCategory(tier2) },
      decoded,
    };
  }

  if (!options?.llmClient) {
    return {
      status: "FAILED",
      source: gate.source,
      reason: "Tier 2 parser returned null and no Tier 3 LLM client is configured",
      decoded,
    };
  }

  const tier3 = await parseWithLlmFallback({
    source: gate.source,
    text: decoded.text,
    subject: decoded.subject,
    subjectRef: gate.subjectRef,
    fallbackDate: decoded.date ?? options.fallbackDate ?? null,
    llmClient: options.llmClient,
  });

  if (tier3.ok) {
    return {
      status: "PARSED",
      tier: 3,
      transaction: {
        ...tier3.transaction,
        category: resolveTransactionCategory(tier3.transaction),
      },
      decoded,
    };
  }

  return {
    status: "FAILED",
    source: gate.source,
    reason: tier3.error,
    decoded,
  };
}

/**
 * Full 3-tier GCash SMS parsing pipeline:
 * Never forwards OTPs, MPIN alerts, promos, or incoming transfers to Tier 3 LLM.
 */
export async function parseSmsPipeline(
  rawSms: string,
  options?: { fallbackDate?: Date; llmClient?: LlmClient },
): Promise<SmsPipelineResult> {
  const trimmed = rawSms.trim();
  if (!trimmed) {
    return { status: "IGNORED", reason: "Empty SMS body" };
  }

  if (SMS_BLOCKED_SENSITIVE_OR_NON_EXPENSE.test(trimmed)) {
    return { status: "IGNORED", reason: "Non-expense or sensitive SMS (OTP/incoming)" };
  }

  const tier2 = parseGcashSms(trimmed);
  if (tier2) {
    return {
      status: "PARSED",
      tier: 2,
      transaction: { ...tier2, category: resolveTransactionCategory(tier2) },
    };
  }

  if (!SMS_PAYMENT_SIGNAL.test(trimmed) || !SMS_AMOUNT_OR_REF_SIGNAL.test(trimmed)) {
    return { status: "IGNORED", reason: "SMS does not look like a payment alert" };
  }

  if (!options?.llmClient) {
    return {
      status: "FAILED",
      reason: "Tier 2 GCash parser returned null and no Tier 3 LLM client is configured",
    };
  }

  const tier3 = await parseWithLlmFallback({
    source: "SMS_GCASH",
    text: trimmed,
    fallbackDate: options.fallbackDate ?? null,
    llmClient: options.llmClient,
  });

  if (tier3.ok) {
    return {
      status: "PARSED",
      tier: 3,
      transaction: {
        ...tier3.transaction,
        category: resolveTransactionCategory(tier3.transaction),
      },
    };
  }

  return { status: "FAILED", reason: tier3.error };
}
