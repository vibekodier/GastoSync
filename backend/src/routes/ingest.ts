import { Router, type Response } from "express";
import { z } from "zod";
import type { LlmClient } from "../parsers/tier3";
import {
  ingestEmail,
  ingestSms,
  type IngestOutcome,
  type IngestStore,
} from "../services/ingestPipeline";

const IngestSmsBodySchema = z.object({
  rawSms: z
    .string()
    .max(10_000, "rawSms must not exceed 10,000 characters")
    .refine((value) => value.trim().length > 0, {
      message: "rawSms must not be empty",
    }),
  receivedAt: z.iso.datetime({ offset: true }).optional(),
  idempotencyKey: z.string().trim().min(1).max(255).nullable().optional(),
});

const IngestEmailBodySchema = z.object({
  rawEmail: z.string().refine((value) => value.trim().length > 0, {
    message: "rawEmail must not be empty",
  }),
  receivedAt: z.iso.datetime({ offset: true }).optional(),
  idempotencyKey: z.string().trim().min(1).max(255).nullable().optional(),
});

function sendIngestOutcome(res: Response, result: IngestOutcome): void {
  switch (result.outcome) {
    case "CREATED":
      res.status(201).json({
        outcome: result.outcome,
        tier: result.tier,
        rawEventId: result.rawEvent.id,
        transaction: result.transaction,
      });
      return;
    case "MATCHED":
      res.status(200).json({
        outcome: result.outcome,
        tier: result.tier,
        rawEventId: result.rawEvent.id,
        transaction: result.transaction,
      });
      return;
    case "DUPLICATE":
      res.status(200).json({
        outcome: result.outcome,
        reason: result.reason,
        rawEventId: result.rawEvent.id,
      });
      return;
    case "IGNORED":
      res.status(200).json({
        outcome: result.outcome,
        reason: result.reason,
      });
      return;
    case "FAILED":
      // 202 stops WorkManager / Email Worker retries while marking parse failure for review
      res.status(202).json({
        outcome: result.outcome,
        reason: result.reason,
        rawEventId: result.rawEvent.id,
      });
      return;
  }
}

export function createIngestRouter(db: IngestStore, llmClient?: LlmClient): Router {
  const router = Router();

  router.post("/sms", async (req, res) => {
    const parsed = IngestSmsBodySchema.safeParse(req.body);
    if (!parsed.success) {
      res.status(400).json({
        error: "Invalid request body",
        details: parsed.error.issues,
      });
      return;
    }

    const result = await ingestSms(db, {
      rawSms: parsed.data.rawSms,
      receivedAt: parsed.data.receivedAt ? new Date(parsed.data.receivedAt) : undefined,
      idempotencyKey: parsed.data.idempotencyKey,
      llmClient,
    });
    sendIngestOutcome(res, result);
  });

  router.post("/email", async (req, res) => {
    const parsed = IngestEmailBodySchema.safeParse(req.body);
    if (!parsed.success) {
      res.status(400).json({
        error: "Invalid request body",
        details: parsed.error.issues,
      });
      return;
    }

    const result = await ingestEmail(db, {
      rawEmail: parsed.data.rawEmail,
      receivedAt: parsed.data.receivedAt ? new Date(parsed.data.receivedAt) : undefined,
      idempotencyKey: parsed.data.idempotencyKey,
      llmClient,
    });
    sendIngestOutcome(res, result);
  });

  return router;
}
