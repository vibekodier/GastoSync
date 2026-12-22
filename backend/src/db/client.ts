import { PrismaPg } from "@prisma/adapter-pg";
import { PrismaClient } from "../generated/prisma/client";

const globalForPrisma = globalThis as unknown as {
  prisma?: PrismaClient;
};

const LOCAL_HOSTS = new Set(["localhost", "127.0.0.1", "[::1]", "::1"]);
const STRICT_SSL_MODES = new Set(["require", "verify-full"]);

function isLocalOrInternalHost(hostname: string): boolean {
  const host = hostname.toLowerCase();
  // Single-label names (e.g. Docker Compose `db`, Render internal `dpg-...-a`) run on private networks
  return LOCAL_HOSTS.has(host) || !host.includes(".");
}

/**
 * Validates DATABASE_URL format and TLS settings without ever echoing the raw URL (contains credentials).
 * Remote hosts (dotted FQDNs such as Neon) must use `sslmode=require` or `sslmode=verify-full`
 * without `uselibpqcompat=true` (which disables certificate verification in `pg`).
 */
export function validateDatabaseUrl(connectionString: string): string {
  const url = connectionString.trim();
  if (!url) {
    throw new Error("DATABASE_URL is required to initialize PrismaClient");
  }

  let parsed: URL;
  try {
    parsed = new URL(url);
  } catch {
    throw new Error("DATABASE_URL must be a valid PostgreSQL URL");
  }

  if (parsed.protocol !== "postgres:" && parsed.protocol !== "postgresql:") {
    throw new Error("DATABASE_URL must use the postgres:// or postgresql:// scheme");
  }

  if (!isLocalOrInternalHost(parsed.hostname)) {
    const sslMode = parsed.searchParams.get("sslmode")?.toLowerCase();
    const sslParam = parsed.searchParams.get("ssl")?.toLowerCase();
    const libpqCompat = parsed.searchParams.get("uselibpqcompat")?.toLowerCase();

    if (sslParam === "0" || sslParam === "false") {
      throw new Error("Remote DATABASE_URL must not disable TLS (remove ssl=0 / ssl=false)");
    }
    if (libpqCompat === "true") {
      throw new Error(
        "Remote DATABASE_URL must not set uselibpqcompat=true (use sslmode=verify-full instead)",
      );
    }
    if (!sslMode || !STRICT_SSL_MODES.has(sslMode)) {
      throw new Error(
        "Remote DATABASE_URL must set sslmode=verify-full (or sslmode=require) for verified TLS",
      );
    }
  }

  return url;
}

/**
 * Creates a Prisma 7 client backed by the node-postgres driver adapter.
 */
export function createPrismaClient(connectionString = process.env.DATABASE_URL): PrismaClient {
  if (!connectionString?.trim()) {
    throw new Error("DATABASE_URL is required to initialize PrismaClient");
  }

  const url = validateDatabaseUrl(connectionString);
  const adapter = new PrismaPg({ connectionString: url });
  return new PrismaClient({ adapter });
}

/**
 * Returns a process-wide cached PrismaClient (reused across dev hot reloads).
 */
export function getPrismaClient(): PrismaClient {
  if (!globalForPrisma.prisma) {
    globalForPrisma.prisma = createPrismaClient();
  }
  return globalForPrisma.prisma;
}
