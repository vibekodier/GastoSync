import express, { type ErrorRequestHandler, type Express } from "express";
import { createApiKeyAuth } from "./middleware/auth";
import type { LlmClient } from "./parsers/tier3";
import { createIngestRouter } from "./routes/ingest";
import { createSummaryRouter, type SummaryStore } from "./routes/summary";
import { createTransactionsRouter, type TransactionsStore } from "./routes/transactions";
import type { IngestStore } from "./services/ingestPipeline";

export type AppStore = IngestStore & TransactionsStore & SummaryStore;

export interface CreateAppOptions {
  db: AppStore;
  apiKey: string;
  llmClient?: LlmClient;
}

const errorHandler: ErrorRequestHandler = (err: unknown, _req, res, _next) => {
  if (typeof err === "object" && err !== null && "type" in err) {
    const errorType = (err as { type?: unknown }).type;
    if (errorType === "entity.parse.failed") {
      res.status(400).json({ error: "Invalid JSON body" });
      return;
    }
    if (errorType === "entity.too.large") {
      res.status(413).json({ error: "Payload too large" });
      return;
    }
  }

  res.status(500).json({ error: "Internal server error" });
};

/**
 * Express app factory. Keeps HTTP wiring decoupled from DB bootstrap and port binding
 * so routes can be tested in-memory with Supertest.
 */
export function createApp(options: CreateAppOptions): Express {
  const app = express();
  app.disable("x-powered-by");

  // Public liveness probe for Render/Docker (no DB hit, no secrets)
  app.get("/health", (_req, res) => {
    res.json({ status: "ok" });
  });

  // Set defensive headers and authenticate before JSON parsing so unauthenticated traffic never buffers 2MB bodies
  app.use("/api", (_req, res, next) => {
    res.setHeader("X-Content-Type-Options", "nosniff");
    res.setHeader("Cache-Control", "no-store");
    next();
  });
  app.use("/api", createApiKeyAuth(options.apiKey));
  app.use("/api", express.json({ limit: "2mb" }));

  app.use("/api/ingest", createIngestRouter(options.db, options.llmClient));
  app.use("/api/transactions", createTransactionsRouter(options.db));
  app.use("/api/summary", createSummaryRouter(options.db));

  app.use((_req, res) => {
    res.status(404).json({ error: "Not found" });
  });

  app.use(errorHandler);
  return app;
}
