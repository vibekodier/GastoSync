import "dotenv/config";
import { defineConfig } from "prisma/config";

export default defineConfig({
  schema: "prisma/schema.prisma",
  migrations: {
    path: "prisma/migrations",
  },
  datasource: {
    // Allow commands without DB access (e.g. `prisma generate` in Docker build, `migrate diff --from-empty`)
    url: process.env.DATABASE_URL,
  },
});
