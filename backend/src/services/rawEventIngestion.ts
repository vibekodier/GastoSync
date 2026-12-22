import { createHash } from "node:crypto";
import {
  Prisma,
  type EventSource,
  type RawEvent,
  type RawEventStatus,
} from "../generated/prisma/client";

export interface RawEventStore {
  rawEvent: {
    create(args: {
      data: {
        source: EventSource;
        idempotencyKey: string;
        externalRef: string | null;
        rawPayload: string;
        receivedAt: Date;
        status: RawEventStatus;
        errorReason: string | null;
      };
    }): Promise<RawEvent>;
    findUnique(args: {
      where:
        | { idempotencyKey: string }
        | { source_externalRef: { source: EventSource; externalRef: string } };
    }): Promise<RawEvent | null>;
  };
}

export interface IngestRawEventInput {
  source: EventSource;
  rawPayload: string;
  receivedAt: Date;
  externalRef?: string | null;
  idempotencyKey?: string | null;
  status?: RawEventStatus;
  errorReason?: string | null;
}

export type DuplicateReason = "IDEMPOTENCY_KEY" | "SOURCE_EXTERNAL_REF";

export type IngestRawEventResult =
  | { created: true; event: RawEvent }
  | { created: false; reason: DuplicateReason; event: RawEvent };

/**
 * Converts blank external refs to null so Postgres treats them as distinct
 * under @@unique([source, externalRef]) instead of colliding unrelated rows.
 */
export function normalizeExternalRef(externalRef?: string | null): string | null {
  const trimmed = externalRef?.trim();
  return trimmed ? trimmed : null;
}

/**
 * Builds a source-scoped idempotency key from a transport key (e.g. Message-ID)
 * or a SHA-256 hash of the payload with normalized line endings.
 */
export function buildIdempotencyKey(
  source: EventSource,
  rawPayload: string,
  providedKey?: string | null,
): string {
  const trimmedKey = providedKey?.trim();
  if (trimmedKey) {
    return `${source}:${trimmedKey}`;
  }

  const normalizedPayload = rawPayload.replace(/\r\n/g, "\n").trim();
  if (!normalizedPayload) {
    throw new Error("rawPayload must not be empty");
  }

  const hash = createHash("sha256").update(`${source}\0${normalizedPayload}`).digest("hex");
  return `${source}:sha256:${hash}`;
}

function isUniqueConstraintError(error: unknown): boolean {
  return error instanceof Prisma.PrismaClientKnownRequestError && error.code === "P2002";
}

async function findExistingDuplicate(
  db: RawEventStore,
  keys: { source: EventSource; idempotencyKey: string; externalRef: string | null },
): Promise<{ reason: DuplicateReason; event: RawEvent } | null> {
  const byKey = await db.rawEvent.findUnique({
    where: { idempotencyKey: keys.idempotencyKey },
  });
  if (byKey) {
    return { reason: "IDEMPOTENCY_KEY", event: byKey };
  }

  if (keys.externalRef !== null) {
    const byRef = await db.rawEvent.findUnique({
      where: {
        source_externalRef: {
          source: keys.source,
          externalRef: keys.externalRef,
        },
      },
    });
    if (byRef) {
      return { reason: "SOURCE_EXTERNAL_REF", event: byRef };
    }
  }

  return null;
}

/**
 * Persists a RawEvent idempotently, deduplicating by both idempotencyKey
 * (transport retries) and (source, externalRef) (multiple emails per order).
 * Pass a top-level PrismaClient rather than an interactive $transaction client,
 * because PostgreSQL aborts a transaction after a P2002 unique violation.
 */
export async function ingestRawEvent(
  db: RawEventStore,
  input: IngestRawEventInput,
): Promise<IngestRawEventResult> {
  if (!input.rawPayload.trim()) {
    throw new Error("rawPayload must not be empty");
  }
  if (Number.isNaN(input.receivedAt.getTime())) {
    throw new Error("receivedAt must be a valid Date");
  }

  const externalRef = normalizeExternalRef(input.externalRef);
  const idempotencyKey = buildIdempotencyKey(input.source, input.rawPayload, input.idempotencyKey);

  try {
    const event = await db.rawEvent.create({
      data: {
        source: input.source,
        idempotencyKey,
        externalRef,
        rawPayload: input.rawPayload,
        receivedAt: input.receivedAt,
        status: input.status ?? "PENDING",
        errorReason: input.errorReason ?? null,
      },
    });
    return { created: true, event };
  } catch (error) {
    if (!isUniqueConstraintError(error)) {
      throw error;
    }

    const existing = await findExistingDuplicate(db, {
      source: input.source,
      idempotencyKey,
      externalRef,
    });
    if (existing) {
      return { created: false, reason: existing.reason, event: existing.event };
    }

    throw error;
  }
}
