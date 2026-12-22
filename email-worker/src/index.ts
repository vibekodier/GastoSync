export interface Env {
  BACKEND_URL: string;
  API_KEY: string;
  FORWARD_VERIFICATION_TO?: string;
  ALLOWED_FORWARDER?: string;
}

const INGEST_PATH = "/api/ingest/email";
const REQUEST_TIMEOUT_MS = 25_000;
const MAX_RAW_EMAIL_BYTES = 1_800_000;
const GMAIL_FORWARDING_SENDER = "forwarding-noreply@google.com";

function normalizeEmailAddress(raw: string): string {
  const angleMatch = raw.match(/<([^>]+)>/);
  return (angleMatch?.[1] ?? raw).trim().toLowerCase();
}

function hasVerifiedAuth(authResults: string | null): boolean {
  return /\b(?:spf|dkim)=pass\b/i.test(authResults ?? "");
}

function hasGoogleDkimPass(authResults: string | null): boolean {
  return /\bdkim=pass\b[^;]*(?:header\.d=google\.com|header\.i=[^;\s]*@google\.com)\b/i.test(
    authResults ?? "",
  );
}

function isGoogleVerificationEnvelope(rawFrom: string): boolean {
  const sender = normalizeEmailAddress(rawFrom);
  return sender === GMAIL_FORWARDING_SENDER || sender.endsWith(".bounces.google.com");
}

function isGmailForwardingVerification(message: ForwardableEmailMessage): boolean {
  return (
    normalizeEmailAddress(message.headers.get("from") ?? "") === GMAIL_FORWARDING_SENDER &&
    isGoogleVerificationEnvelope(message.from) &&
    hasGoogleDkimPass(message.headers.get("authentication-results"))
  );
}

function matchesAllowedForwarder(
  message: ForwardableEmailMessage,
  allowedForwarder: string,
): boolean {
  const allowed = normalizeEmailAddress(allowedForwarder);
  const atIndex = allowed.lastIndexOf("@");
  if (atIndex <= 0 || atIndex === allowed.length - 1) {
    return false;
  }

  const local = allowed.slice(0, atIndex);
  const domain = allowed.slice(atIndex + 1);

  const forwardedForHeader = message.headers.get("x-forwarded-for") ?? "";
  const forwardedTokens = forwardedForHeader
    .split(/[\s,]+/)
    .map((token) => normalizeEmailAddress(token))
    .filter(Boolean);
  if (forwardedTokens.includes(allowed)) {
    return true;
  }

  const envelope = normalizeEmailAddress(message.from);
  if (envelope === allowed) {
    return true;
  }

  // Gmail auto-forwarding rewrites envelope sender as "<local>+caf_=...@<domain>"
  return envelope.startsWith(`${local}+caf_=`) && envelope.endsWith(`@${domain}`);
}

function extractOutcome(rawBody: string): string | null {
  try {
    const parsed = JSON.parse(rawBody) as { outcome?: unknown };
    return typeof parsed.outcome === "string" ? parsed.outcome : null;
  } catch {
    return null;
  }
}

export async function handleIncomingEmail(
  message: ForwardableEmailMessage,
  env: Env,
  fetchImpl: typeof fetch = fetch,
): Promise<void> {
  // Handle Gmail auto-forward confirmation before requiring backend secrets
  if (isGmailForwardingVerification(message)) {
    const forwardTo = env.FORWARD_VERIFICATION_TO?.trim();
    if (!forwardTo) {
      console.warn(
        "Received Gmail forwarding verification email but FORWARD_VERIFICATION_TO is not set",
      );
      return;
    }

    await message.forward(forwardTo);
    console.log("Forwarded Gmail verification email", {
      action: "forwarded_gmail_verification",
    });
    return;
  }

  // Require SPF or DKIM pass before forwarding any email to the backend
  if (!hasVerifiedAuth(message.headers.get("authentication-results"))) {
    console.warn("Dropping unauthenticated email", { from: message.from });
    return;
  }

  const allowedForwarder = env.ALLOWED_FORWARDER?.trim();
  if (allowedForwarder && !matchesAllowedForwarder(message, allowedForwarder)) {
    console.warn("Dropping email from unauthorized forwarder", { from: message.from });
    return;
  }

  const backendUrl = env.BACKEND_URL?.trim();
  const apiKey = env.API_KEY?.trim();

  if (!backendUrl || !apiKey) {
    throw new Error("Missing required worker secrets: BACKEND_URL and/or API_KEY");
  }

  const endpoint = `${backendUrl.replace(/\/+$/, "")}${INGEST_PATH}`;
  // Validate URL shape and enforce HTTPS (allow plain HTTP only for local dev)
  const parsedUrl = new URL(endpoint);
  const isLocalHttp =
    parsedUrl.protocol === "http:" &&
    (parsedUrl.hostname === "localhost" || parsedUrl.hostname === "127.0.0.1");
  if (parsedUrl.protocol !== "https:" && !isLocalHttp) {
    throw new Error("BACKEND_URL must use https://");
  }

  // Check rawSize before buffering message.raw (Cloudflare allows up to 25 MiB vs backend's 2MB limit)
  if (message.rawSize > MAX_RAW_EMAIL_BYTES) {
    console.warn("Skipping oversized email", { rawSize: message.rawSize });
    return;
  }

  const rawEmail = await new Response(message.raw).text();
  if (!rawEmail.trim()) {
    console.warn("Skipping empty raw email", { rawSize: message.rawSize });
    return;
  }

  const response = await fetchImpl(endpoint, {
    method: "POST",
    headers: {
      "Content-Type": "application/json",
      "x-api-key": apiKey,
    },
    body: JSON.stringify({
      rawEmail,
      receivedAt: new Date().toISOString(),
    }),
    redirect: "error",
    signal: AbortSignal.timeout(REQUEST_TIMEOUT_MS),
  });

  const responseText = await response.text();

  if (response.ok) {
    console.log("Forwarded email to backend", {
      status: response.status,
      outcome: extractOutcome(responseText),
    });
    return;
  }

  // 400/413 are permanent payload errors; retrying will not fix them
  if (response.status === 400 || response.status === 413) {
    console.error("Backend rejected email payload permanently", {
      status: response.status,
      body: responseText.slice(0, 300),
    });
    return;
  }

  // Throw on 401/403/408/429/5xx so Cloudflare logs the failure and retries transient issues
  throw new Error(
    `Backend ingest failed with HTTP ${response.status}: ${responseText.slice(0, 300)}`,
  );
}

const worker: ExportedHandler<Env> = {
  async email(message, env, _ctx) {
    await handleIncomingEmail(message, env);
  },
};

export default worker;
