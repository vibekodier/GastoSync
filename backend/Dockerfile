# syntax=docker/dockerfile:1

FROM node:24-bookworm-slim AS base
WORKDIR /app

# Install OpenSSL 3.0.x before `npm ci` so Prisma bundles schema-engine-debian-openssl-3.0.x
# instead of downloading it at runtime; ca-certificates enables verified TLS to Neon.
RUN apt-get update \
  && apt-get install -y --no-install-recommends ca-certificates openssl \
  && rm -rf /var/lib/apt/lists/*

FROM base AS builder

COPY package.json package-lock.json ./
RUN npm ci

COPY prisma ./prisma
COPY prisma.config.ts tsconfig.json ./
COPY src ./src

# prisma generate works without DATABASE_URL (prisma.config.ts uses process.env.DATABASE_URL)
RUN npm run build

FROM base AS runner

ENV NODE_ENV=production
ENV PORT=3000
ENV CHECKPOINT_DISABLE=1

COPY --from=builder /app/package.json ./package.json
COPY --from=builder /app/prisma ./prisma
COPY --from=builder /app/prisma.config.ts ./prisma.config.ts
COPY --from=builder /app/node_modules ./node_modules
COPY --from=builder /app/dist ./dist

USER node
EXPOSE 3000

HEALTHCHECK --interval=30s --timeout=5s --start-period=20s --retries=3 \
  CMD node -e "fetch('http://127.0.0.1:' + (process.env.PORT || 3000) + '/health').then(r => process.exit(r.ok ? 0 : 1)).catch(() => process.exit(1))"

# Apply pending migrations on startup (Render free tier has no pre-deploy hook),
# then exec Node so PID 1 receives SIGTERM directly for graceful shutdown.
CMD ["sh", "-c", "./node_modules/.bin/prisma migrate deploy && exec node dist/server.js"]
