import type { RawEvent } from "../generated/prisma/client";
import { parseEmailPipeline, parseSmsPipeline } from "../parsers/pipeline";
import type { LlmClient } from "../parsers/tier3";
import {
  ingestRawEvent,
  type DuplicateReason,
  type RawEventStore,
} from "./rawEventIngestion";
import {
  reconcileParsedTransaction,
  type ReconciliationStore,
  type TransactionWithItems,
} from "./reconciliation";

export type IngestStore = RawEventStore & ReconciliationStore;

export type IngestOutcome =
  | { outcome: "IGNORED"; reason: string }
  | { outcome: "DUPLICATE"; reason: DuplicateReason; rawEvent: RawEvent }
  | { outcome: "FAILED"; reason: string; rawEvent: RawEvent }
  | {
      outcome: "CREATED" | "MATCHED";
      tier: 2 | 3;
      rawEvent: RawEvent;
      transaction: TransactionWithItems;
    };

export interface IngestSmsInput {
  rawSms: string;
  receivedAt?: Date;
  idempotencyKey?: string | null;
  llmClient?: LlmClient;
}

export interface IngestEmailInput {
  rawEmail: string | Buffer;
  receivedAt?: Date;
  idempotencyKey?: string | null;
  llmClient?: LlmClient;
}

/**
 * End-to-end GCash SMS ingestion:
 * Parse -> skip DB write for IGNORED (never persist OTP/MPIN/promos) ->
 * idempotent RawEvent insert -> cross-channel Transaction reconciliation.
 */
export async function ingestSms(
  db: IngestStore,
  input: IngestSmsInput,
): Promise<IngestOutcome> {
  const receivedAt = input.receivedAt ?? new Date();
  const parsedResult = await parseSmsPipeline(input.rawSms, {
    fallbackDate: receivedAt,
    llmClient: input.llmClient,
  });

  if (parsedResult.status === "IGNORED") {
    return { outcome: "IGNORED", reason: parsedResult.reason };
  }

  if (parsedResult.status === "FAILED") {
    const failedIngest = await ingestRawEvent(db, {
      source: "SMS_GCASH",
      rawPayload: input.rawSms,
      receivedAt,
      idempotencyKey: input.idempotencyKey,
      externalRef: null,
      status: "FAILED",
      errorReason: parsedResult.reason,
    });

    if (!failedIngest.created) {
      return {
        outcome: "DUPLICATE",
        reason: failedIngest.reason,
        rawEvent: failedIngest.event,
      };
    }

    return {
      outcome: "FAILED",
      reason: parsedResult.reason,
      rawEvent: failedIngest.event,
    };
  }

  const ingested = await ingestRawEvent(db, {
    source: parsedResult.transaction.source,
    rawPayload: input.rawSms,
    receivedAt,
    idempotencyKey: input.idempotencyKey,
    externalRef: parsedResult.transaction.externalRef,
    status: "PENDING",
  });

  // Allow retry recovery if a previous attempt inserted PENDING but crashed before reconciliation
  if (!ingested.created && ingested.event.status !== "PENDING") {
    return {
      outcome: "DUPLICATE",
      reason: ingested.reason,
      rawEvent: ingested.event,
    };
  }

  const reconciled = await reconcileParsedTransaction(
    db,
    ingested.event.id,
    parsedResult.transaction,
  );

  if (reconciled.action === "ALREADY_LINKED") {
    return {
      outcome: "DUPLICATE",
      reason: ingested.created ? "IDEMPOTENCY_KEY" : ingested.reason,
      rawEvent: reconciled.rawEvent,
    };
  }

  return {
    outcome: reconciled.action,
    tier: parsedResult.tier,
    rawEvent: reconciled.rawEvent,
    transaction: reconciled.transaction,
  };
}

/**
 * End-to-end receipt email ingestion:
 * Decode + parse -> skip DB write for IGNORED ->
 * idempotent RawEvent insert (defaults idempotencyKey to email Message-ID) ->
 * cross-channel Transaction reconciliation.
 */
export async function ingestEmail(
  db: IngestStore,
  input: IngestEmailInput,
): Promise<IngestOutcome> {
  const receivedAt = input.receivedAt ?? new Date();
  const rawPayload =
    typeof input.rawEmail === "string" ? input.rawEmail : input.rawEmail.toString("utf8");

  const parsedResult = await parseEmailPipeline(input.rawEmail, {
    fallbackDate: receivedAt,
    llmClient: input.llmClient,
  });

  if (parsedResult.status === "IGNORED") {
    return { outcome: "IGNORED", reason: parsedResult.reason };
  }

  const effectiveKey = input.idempotencyKey ?? parsedResult.decoded.messageId;

  if (parsedResult.status === "FAILED") {
    const failedIngest = await ingestRawEvent(db, {
      source: parsedResult.source,
      rawPayload,
      receivedAt,
      idempotencyKey: effectiveKey,
      externalRef: null,
      status: "FAILED",
      errorReason: parsedResult.reason,
    });

    if (!failedIngest.created) {
      return {
        outcome: "DUPLICATE",
        reason: failedIngest.reason,
        rawEvent: failedIngest.event,
      };
    }

    return {
      outcome: "FAILED",
      reason: parsedResult.reason,
      rawEvent: failedIngest.event,
    };
  }

  const ingested = await ingestRawEvent(db, {
    source: parsedResult.transaction.source,
    rawPayload,
    receivedAt,
    idempotencyKey: effectiveKey,
    externalRef: parsedResult.transaction.externalRef,
    status: "PENDING",
  });

  if (!ingested.created && ingested.event.status !== "PENDING") {
    return {
      outcome: "DUPLICATE",
      reason: ingested.reason,
      rawEvent: ingested.event,
    };
  }

  const reconciled = await reconcileParsedTransaction(
    db,
    ingested.event.id,
    parsedResult.transaction,
  );

  if (reconciled.action === "ALREADY_LINKED") {
    return {
      outcome: "DUPLICATE",
      reason: ingested.created ? "IDEMPOTENCY_KEY" : ingested.reason,
      rawEvent: reconciled.rawEvent,
    };
  }

  return {
    outcome: reconciled.action,
    tier: parsedResult.tier,
    rawEvent: reconciled.rawEvent,
    transaction: reconciled.transaction,
  };
}
