import "dotenv/config";
import { z } from "zod";
import { createApp } from "./app";
import { createPrismaClient, validateDatabaseUrl } from "./db/client";
import { createOpenAiCompatibleClient, type LlmClient } from "./parsers/tier3";

// Treat `KEY=""` in .env the same as an unset variable
const emptyToUndefined = (value: unknown) =>
  typeof value === "string" && value.trim() === "" ? undefined : value;

const envSchema = z.object({
  PORT: z.coerce.number().int().min(1).max(65535).default(3000),
  DATABASE_URL: z
    .string()
    .trim()
    .min(1)
    .superRefine((value, ctx) => {
      try {
        validateDatabaseUrl(value);
      } catch (error) {
        ctx.addIssue({
          code: "custom",
          message: error instanceof Error ? error.message : "Invalid DATABASE_URL",
        });
      }
    }),
  API_KEY: z.string().trim().min(32, "API_KEY must be at least 32 characters"),
  LLM_API_URL: z.preprocess(emptyToUndefined, z.url().optional()),
  LLM_API_KEY: z.preprocess(emptyToUndefined, z.string().trim().optional()),
  LLM_MODEL: z.preprocess(emptyToUndefined, z.string().trim().optional()),
});

const parsedEnv = envSchema.safeParse(process.env);
if (!parsedEnv.success) {
  console.error(`Invalid environment:\n${z.prettifyError(parsedEnv.error)}`);
  process.exit(1);
}
const env = parsedEnv.data;

function buildLlmClient(): LlmClient | undefined {
  const { LLM_API_URL, LLM_API_KEY, LLM_MODEL } = env;
  const setCount = [LLM_API_URL, LLM_API_KEY, LLM_MODEL].filter(Boolean).length;

  if (setCount === 0) {
    return undefined;
  }
  if (!LLM_API_URL || !LLM_API_KEY || !LLM_MODEL) {
    console.error("LLM_API_URL, LLM_API_KEY and LLM_MODEL must all be set (or all unset)");
    process.exit(1);
  }
  return createOpenAiCompatibleClient({ apiUrl: LLM_API_URL, apiKey: LLM_API_KEY, model: LLM_MODEL });
}

const llmClient = buildLlmClient();
const prisma = createPrismaClient(env.DATABASE_URL);
const app = createApp({ db: prisma, apiKey: env.API_KEY, llmClient });

const server = app.listen(env.PORT, "0.0.0.0", (error) => {
  if (error) {
    console.error("Failed to start server:", error.message);
    process.exit(1);
  }
  console.log(`API listening on port ${env.PORT} (Tier 3 LLM ${llmClient ? "enabled" : "disabled"})`);
});

let shuttingDown = false;
function shutdown(signal: string): void {
  if (shuttingDown) return;
  shuttingDown = true;
  console.log(`${signal} received, shutting down`);

  // Force exit if in-flight requests hang past Render's ~30s grace window
  setTimeout(() => process.exit(1), 10_000).unref();

  server.close(() => {
    prisma
      .$disconnect()
      .catch((error: unknown) => console.error("Prisma disconnect failed:", error))
      .finally(() => process.exit(0));
  });
}

process.on("SIGTERM", () => shutdown("SIGTERM"));
process.on("SIGINT", () => shutdown("SIGINT"));
