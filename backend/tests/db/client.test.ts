import { describe, expect, it } from "vitest";
import { parseIntoClientConfig } from "pg-connection-string";
import { validateDatabaseUrl } from "../../src/db/client";

const NEON_BASE = "postgresql://user:super-secret-pw@ep-sample.us-east-2.aws.neon.tech/neondb";

describe("validateDatabaseUrl", () => {
  it("allows local and single-label internal hosts without TLS", () => {
    expect(validateDatabaseUrl("postgresql://postgres:postgres@localhost:5432/expense_tracker")).toContain(
      "localhost",
    );
    expect(validateDatabaseUrl("postgresql://postgres:postgres@127.0.0.1:5432/expense_tracker")).toContain(
      "127.0.0.1",
    );
    expect(validateDatabaseUrl("postgresql://postgres:postgres@[::1]:5432/expense_tracker")).toContain(
      "[::1]",
    );
    expect(validateDatabaseUrl("postgresql://postgres:postgres@db:5432/expense_tracker")).toContain("@db:");
    expect(validateDatabaseUrl("postgres://postgres:postgres@dpg-internal-a:5432/expense_tracker")).toContain(
      "dpg-internal-a",
    );
  });

  it("allows remote Neon URLs with sslmode=require or sslmode=verify-full", () => {
    expect(validateDatabaseUrl(`${NEON_BASE}?sslmode=require`)).toBe(`${NEON_BASE}?sslmode=require`);
    expect(validateDatabaseUrl(`${NEON_BASE}?sslmode=require&channel_binding=require`)).toBe(
      `${NEON_BASE}?sslmode=require&channel_binding=require`,
    );
    expect(validateDatabaseUrl(`${NEON_BASE}?sslmode=verify-full`)).toBe(`${NEON_BASE}?sslmode=verify-full`);
  });

  it("rejects empty, malformed, and non-postgres URLs without leaking credentials", () => {
    expect(() => validateDatabaseUrl("   ")).toThrow(/required/i);
    expect(() => validateDatabaseUrl("not-a-url-with-super-secret-pw")).toThrow(
      /valid PostgreSQL URL/i,
    );
    expect(() => validateDatabaseUrl("mysql://user:super-secret-pw@db.example.com/app")).toThrow(
      /postgres/i,
    );
  });

  it("rejects remote URLs with missing or weakened TLS without leaking credentials", () => {
    const rejected = [
      NEON_BASE,
      `${NEON_BASE}?sslmode=disable`,
      `${NEON_BASE}?sslmode=prefer`,
      `${NEON_BASE}?sslmode=no-verify`,
      `${NEON_BASE}?sslmode=verify-ca`,
      `${NEON_BASE}?uselibpqcompat=true&sslmode=require`,
      `${NEON_BASE}?sslmode=require&ssl=0`,
      `${NEON_BASE}?sslmode=verify-full&ssl=false`,
    ];

    for (const url of rejected) {
      expect(() => validateDatabaseUrl(url), url).toThrow();
      try {
        validateDatabaseUrl(url);
      } catch (error) {
        expect((error as Error).message).not.toContain("super-secret-pw");
      }
    }
  });
});

describe("pg-connection-string TLS semantics (installed pg driver)", () => {
  it("treats sslmode=require and sslmode=verify-full as verified TLS (ssl object, rejectUnauthorized not false)", () => {
    const requireCfg = parseIntoClientConfig(`${NEON_BASE}?sslmode=require&channel_binding=require`);
    expect(requireCfg.ssl).toEqual({});
    expect((requireCfg.ssl as { rejectUnauthorized?: boolean }).rejectUnauthorized).not.toBe(false);

    const verifyFullCfg = parseIntoClientConfig(`${NEON_BASE}?sslmode=verify-full`);
    expect(verifyFullCfg.ssl).toEqual({});
    expect((verifyFullCfg.ssl as { rejectUnauthorized?: boolean }).rejectUnauthorized).not.toBe(false);
  });

  it("confirms uselibpqcompat=true&sslmode=require disables cert verification (why we reject it)", () => {
    const libpqCfg = parseIntoClientConfig(`${NEON_BASE}?uselibpqcompat=true&sslmode=require`);
    expect(libpqCfg.ssl).toMatchObject({ rejectUnauthorized: false });
  });
});
