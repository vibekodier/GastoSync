import { afterEach, describe, expect, it, vi } from "vitest";
import worker, { type Env } from "../src/index";

const SAMPLE_EML = [
  "From: TikTok Shop <no-reply@shop.tiktok.com>",
  "To: expenses@example.com",
  "Subject: Your order is confirmed!",
  "Message-ID: <tiktok-123@shop.tiktok.com>",
  "Date: Sun, 22 Nov 2026 09:22:00 +0800",
  "Content-Type: text/html; charset=utf-8",
  "",
  "<div>Order ID: 576899112233</div><div>Total ₱505.00</div>",
].join("\r\n");

interface MockEmailOverrides {
  from?: string;
  headers?: Headers;
  rawSize?: number;
  raw?: ReadableStream<Uint8Array>;
}

const DEFAULT_AUTH_RESULTS =
  "mx.cloudflare.net; spf=pass smtp.mailfrom=gmail.com; dkim=pass header.d=shop.tiktok.com";
const GOOGLE_DKIM_AUTH_RESULTS =
  "mx.cloudflare.net; spf=pass smtp.mailfrom=gaia.bounces.google.com; dkim=pass header.d=google.com";

function createMockEmailMessage(
  rawEml: string,
  overrides?: MockEmailOverrides,
): ForwardableEmailMessage {
  const bytes = new TextEncoder().encode(rawEml);
  const raw =
    overrides?.raw ??
    new ReadableStream<Uint8Array>({
      start(controller) {
        if (bytes.byteLength > 0) {
          controller.enqueue(bytes);
        }
        controller.close();
      },
    });

  return {
    from: overrides?.from ?? "no-reply@shop.tiktok.com",
    to: "expenses@example.com",
    headers:
      overrides?.headers ??
      new Headers({
        from: "TikTok Shop <no-reply@shop.tiktok.com>",
        subject: "Your order is confirmed!",
        "authentication-results": DEFAULT_AUTH_RESULTS,
      }),
    raw,
    rawSize: overrides?.rawSize ?? bytes.byteLength,
    canBeForwarded: true,
    setReject: vi.fn(),
    forward: vi.fn(async () => ({ messageId: "<forwarded@example.com>" })),
    reply: vi.fn(async () => ({ messageId: "<reply@example.com>" })),
  };
}

const TEST_ENV: Env = {
  BACKEND_URL: "https://expense-api.example.com/",
  API_KEY: "test-secret-api-key-1234567890123456",
};

const MOCK_CTX = {
  waitUntil: vi.fn(),
  passThroughOnException: vi.fn(),
} as unknown as ExecutionContext;

describe("Cloudflare Email Worker", () => {
  afterEach(() => {
    vi.unstubAllGlobals();
    vi.restoreAllMocks();
  });

  it("forwards raw .eml to POST /api/ingest/email with x-api-key header", async () => {
    const fetchMock = vi.fn(async () => {
      return new Response(
        JSON.stringify({ outcome: "CREATED", tier: 2, rawEventId: 1 }),
        { status: 201, headers: { "Content-Type": "application/json" } },
      );
    });
    vi.stubGlobal("fetch", fetchMock);

    const message = createMockEmailMessage(SAMPLE_EML);
    await worker.email!(message, TEST_ENV, MOCK_CTX);

    expect(fetchMock).toHaveBeenCalledTimes(1);
    const [url, init] = fetchMock.mock.calls[0] as unknown as [string, RequestInit];
    expect(url).toBe("https://expense-api.example.com/api/ingest/email");
    expect(init.method).toBe("POST");
    expect(init.headers).toEqual({
      "Content-Type": "application/json",
      "x-api-key": TEST_ENV.API_KEY,
    });

    const payload = JSON.parse(init.body as string) as {
      rawEmail: string;
      receivedAt: string;
    };
    expect(payload.rawEmail).toBe(SAMPLE_EML);
    expect(Number.isNaN(Date.parse(payload.receivedAt))).toBe(false);
    expect(message.setReject).not.toHaveBeenCalled();
  });

  it("treats 200 IGNORED/DUPLICATE/MATCHED and 202 FAILED responses as complete without retrying", async () => {
    const fetchMock = vi
      .fn()
      .mockResolvedValueOnce(
        new Response(JSON.stringify({ outcome: "IGNORED", reason: "promo" }), {
          status: 200,
        }),
      )
      .mockResolvedValueOnce(
        new Response(JSON.stringify({ outcome: "FAILED", rawEventId: 9 }), {
          status: 202,
        }),
      );
    vi.stubGlobal("fetch", fetchMock);

    await expect(
      worker.email!(createMockEmailMessage(SAMPLE_EML), TEST_ENV, MOCK_CTX),
    ).resolves.toBeUndefined();
    await expect(
      worker.email!(createMockEmailMessage(SAMPLE_EML), TEST_ENV, MOCK_CTX),
    ).resolves.toBeUndefined();
    expect(fetchMock).toHaveBeenCalledTimes(2);
  });

  it("skips empty emails without calling backend or rejecting", async () => {
    const fetchMock = vi.fn();
    vi.stubGlobal("fetch", fetchMock);

    const message = createMockEmailMessage("   \r\n  ");
    await expect(worker.email!(message, TEST_ENV, MOCK_CTX)).resolves.toBeUndefined();

    expect(fetchMock).not.toHaveBeenCalled();
    expect(message.setReject).not.toHaveBeenCalled();
  });

  it("does not throw on permanent 400/413 payload rejections", async () => {
    const fetchMock = vi.fn(async () => {
      return new Response(JSON.stringify({ error: "Payload too large" }), {
        status: 413,
      });
    });
    vi.stubGlobal("fetch", fetchMock);

    const message = createMockEmailMessage(SAMPLE_EML);
    await expect(worker.email!(message, TEST_ENV, MOCK_CTX)).resolves.toBeUndefined();
    expect(message.setReject).not.toHaveBeenCalled();
  });

  it("throws on 5xx and 401 responses so Cloudflare triggers retry/alerting", async () => {
    const fetchMock = vi
      .fn()
      .mockResolvedValueOnce(new Response("Service Unavailable", { status: 503 }))
      .mockResolvedValueOnce(new Response("Unauthorized", { status: 401 }));
    vi.stubGlobal("fetch", fetchMock);

    await expect(
      worker.email!(createMockEmailMessage(SAMPLE_EML), TEST_ENV, MOCK_CTX),
    ).rejects.toThrow("HTTP 503");

    await expect(
      worker.email!(createMockEmailMessage(SAMPLE_EML), TEST_ENV, MOCK_CTX),
    ).rejects.toThrow("HTTP 401");
  });

  it("throws when BACKEND_URL or API_KEY secrets are missing", async () => {
    const fetchMock = vi.fn();
    vi.stubGlobal("fetch", fetchMock);

    await expect(
      worker.email!(
        createMockEmailMessage(SAMPLE_EML),
        { BACKEND_URL: "", API_KEY: "secret" },
        MOCK_CTX,
      ),
    ).rejects.toThrow("Missing required worker secrets");

    await expect(
      worker.email!(
        createMockEmailMessage(SAMPLE_EML),
        { BACKEND_URL: "https://expense-api.example.com", API_KEY: "  " },
        MOCK_CTX,
      ),
    ).rejects.toThrow("Missing required worker secrets");

    expect(fetchMock).not.toHaveBeenCalled();
  });

  it("forwards Gmail forwarding verification emails to FORWARD_VERIFICATION_TO without calling backend", async () => {
    const fetchMock = vi.fn();
    vi.stubGlobal("fetch", fetchMock);

    const verificationEml = [
      "From: Gmail Team <forwarding-noreply@google.com>",
      "To: expenses@example.com",
      "Subject: Gmail Forwarding Confirmation - Receive Mail from me@gmail.com",
      "",
      "Please click the link to confirm forwarding.",
    ].join("\r\n");

    const message = createMockEmailMessage(verificationEml, {
      from: "3abc@gaia.bounces.google.com",
      headers: new Headers({
        from: "Gmail Team <forwarding-noreply@google.com>",
        subject: "Gmail Forwarding Confirmation - Receive Mail from me@gmail.com",
        "authentication-results": GOOGLE_DKIM_AUTH_RESULTS,
      }),
    });

    await worker.email!(
      message,
      { BACKEND_URL: "", API_KEY: "", FORWARD_VERIFICATION_TO: "  owner@gmail.com  " },
      MOCK_CTX,
    );

    expect(message.forward).toHaveBeenCalledTimes(1);
    expect(message.forward).toHaveBeenCalledWith("owner@gmail.com");
    expect(fetchMock).not.toHaveBeenCalled();
  });

  it("ignores Gmail forwarding verification emails when FORWARD_VERIFICATION_TO is unset", async () => {
    const fetchMock = vi.fn();
    vi.stubGlobal("fetch", fetchMock);

    const message = createMockEmailMessage("Confirm forwarding", {
      from: "forwarding-noreply@google.com",
      headers: new Headers({
        from: "Gmail Team <forwarding-noreply@google.com>",
        subject: "Gmail Forwarding Confirmation",
        "authentication-results": GOOGLE_DKIM_AUTH_RESULTS,
      }),
    });

    await expect(worker.email!(message, TEST_ENV, MOCK_CTX)).resolves.toBeUndefined();

    expect(message.forward).not.toHaveBeenCalled();
    expect(fetchMock).not.toHaveBeenCalled();
  });

  it("forwards Gmail auto-forwarded receipt emails with SRS envelope to POST /api/ingest/email", async () => {
    const fetchMock = vi.fn(async () => {
      return new Response(JSON.stringify({ outcome: "CREATED", tier: 2 }), {
        status: 201,
        headers: { "Content-Type": "application/json" },
      });
    });
    vi.stubGlobal("fetch", fetchMock);

    const message = createMockEmailMessage(SAMPLE_EML, {
      from: "me+caf_=expenses=example.com@gmail.com",
      headers: new Headers({
        from: "TikTok Shop <no-reply@shop.tiktok.com>",
        subject: "Your order is confirmed!",
        "authentication-results": DEFAULT_AUTH_RESULTS,
      }),
    });

    await worker.email!(message, TEST_ENV, MOCK_CTX);

    expect(fetchMock).toHaveBeenCalledTimes(1);
    expect(message.forward).not.toHaveBeenCalled();
    const [url, init] = fetchMock.mock.calls[0] as unknown as [string, RequestInit];
    expect(url).toBe("https://expense-api.example.com/api/ingest/email");
    expect(init.redirect).toBe("error");
    const payload = JSON.parse(init.body as string) as { rawEmail: string };
    expect(payload.rawEmail).toBe(SAMPLE_EML);
  });

  it("drops spoofed receipt and verification emails without valid Authentication-Results", async () => {
    const fetchMock = vi.fn();
    vi.stubGlobal("fetch", fetchMock);

    const spoofedShopee = createMockEmailMessage(SAMPLE_EML, {
      from: "attacker@evil.example",
      headers: new Headers({
        from: "Shopee <info@mail.shopee.ph>",
        subject: "Your order #123 has been delivered",
      }),
    });
    await worker.email!(spoofedShopee, TEST_ENV, MOCK_CTX);

    const spoofedVerify = createMockEmailMessage("Fake confirm", {
      from: "attacker@evil.example",
      headers: new Headers({
        from: "Gmail Team <forwarding-noreply@google.com>",
        subject: "Gmail Forwarding Confirmation",
        "authentication-results": "mx.cloudflare.net; spf=fail; dkim=fail",
      }),
    });
    await worker.email!(
      spoofedVerify,
      { ...TEST_ENV, FORWARD_VERIFICATION_TO: "owner@gmail.com" },
      MOCK_CTX,
    );

    expect(spoofedVerify.forward).not.toHaveBeenCalled();
    expect(fetchMock).not.toHaveBeenCalled();
  });

  it("enforces ALLOWED_FORWARDER against X-Forwarded-For and Gmail SRS envelope", async () => {
    const fetchMock = vi.fn(async () => new Response(JSON.stringify({ outcome: "CREATED" }), { status: 201 }));
    vi.stubGlobal("fetch", fetchMock);
    const envWithAllowlist: Env = { ...TEST_ENV, ALLOWED_FORWARDER: "owner@gmail.com" };

    const unauthorized = createMockEmailMessage(SAMPLE_EML, {
      from: "stranger+caf_=expenses=example.com@gmail.com",
      headers: new Headers({
        from: "TikTok Shop <no-reply@shop.tiktok.com>",
        "x-forwarded-for": "stranger@gmail.com expenses@example.com",
        "authentication-results": DEFAULT_AUTH_RESULTS,
      }),
    });
    await worker.email!(unauthorized, envWithAllowlist, MOCK_CTX);
    expect(fetchMock).not.toHaveBeenCalled();

    const viaSrs = createMockEmailMessage(SAMPLE_EML, {
      from: "owner+caf_=expenses=example.com@gmail.com",
      headers: new Headers({
        from: "TikTok Shop <no-reply@shop.tiktok.com>",
        "authentication-results": DEFAULT_AUTH_RESULTS,
      }),
    });
    await worker.email!(viaSrs, envWithAllowlist, MOCK_CTX);
    expect(fetchMock).toHaveBeenCalledTimes(1);

    const viaHeader = createMockEmailMessage(SAMPLE_EML, {
      from: "bounce@mail.gmail.com",
      headers: new Headers({
        from: "TikTok Shop <no-reply@shop.tiktok.com>",
        "x-forwarded-for": "owner@gmail.com expenses@example.com",
        "authentication-results": DEFAULT_AUTH_RESULTS,
      }),
    });
    await worker.email!(viaHeader, envWithAllowlist, MOCK_CTX);
    expect(fetchMock).toHaveBeenCalledTimes(2);
  });

  it("rejects non-HTTPS BACKEND_URL except localhost/127.0.0.1 and throws on redirects", async () => {
    const fetchMock = vi.fn(async () => new Response("Redirect", { status: 302 }));
    vi.stubGlobal("fetch", fetchMock);

    await expect(
      worker.email!(
        createMockEmailMessage(SAMPLE_EML),
        { ...TEST_ENV, BACKEND_URL: "http://example.com" },
        MOCK_CTX,
      ),
    ).rejects.toThrow("https://");
    expect(fetchMock).not.toHaveBeenCalled();

    await expect(
      worker.email!(createMockEmailMessage(SAMPLE_EML), TEST_ENV, MOCK_CTX),
    ).rejects.toThrow("HTTP 302");
    expect(fetchMock).toHaveBeenCalledTimes(1);
    const [, init] = fetchMock.mock.calls[0] as unknown as [string, RequestInit];
    expect(init.redirect).toBe("error");
  });

  it("skips oversized emails before reading message.raw", async () => {
    const fetchMock = vi.fn();
    vi.stubGlobal("fetch", fetchMock);

    const getReaderSpy = vi.fn();
    const oversizedRaw = { getReader: getReaderSpy } as unknown as ReadableStream<Uint8Array>;
    const message = createMockEmailMessage(SAMPLE_EML, {
      raw: oversizedRaw,
      rawSize: 1_800_001,
    });

    await expect(worker.email!(message, TEST_ENV, MOCK_CTX)).resolves.toBeUndefined();
    expect(getReaderSpy).not.toHaveBeenCalled();
    expect(fetchMock).not.toHaveBeenCalled();
  });
});
