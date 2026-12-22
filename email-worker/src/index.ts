export interface Env {
  BACKEND_URL: string;
  API_KEY: string;
  FORWARD_VERIFICATION_TO?: string;
}

const INGEST_PATH = "/api/ingest/email";
const REQUEST_TIMEOUT_MS = 25_000;
const GMAIL_FORWARDING_SENDER = "forwarding-noreply@google.com";

function normalizeEmailAddress(raw: string): string {
  const angleMatch = raw.match(/<([^>]+)>/);
  return (angleMatch?.[1] ?? raw).trim().toLowerCase();
}

function isGmailForwardingVerification(message: ForwardableEmailMessage): boolean {
  return (
    normalizeEmailAddress(message.from) === GMAIL_FORWARDING_SENDER ||
    normalizeEmailAddress(message.headers.get("from") ?? "") === GMAIL_FORWARDING_SENDER
  );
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

  const backendUrl = env.BACKEND_URL?.trim();
  const apiKey = env.API_KEY?.trim();

  if (!backendUrl || !apiKey) {
    throw new Error("Missing required worker secrets: BACKEND_URL and/or API_KEY");
  }

  const endpoint = `${backendUrl.replace(/\/+$/, "")}${INGEST_PATH}`;
  // Validate URL shape upfront so misconfigured BACKEND_URL fails with a clear error
  new URL(endpoint);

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
