# Personal Expense Tracker — Progress & Decisions

## Goal & Stack ($0 Budget)
- **Backend (build first):** Node.js, TypeScript, Express 5, Prisma 7, PostgreSQL (Neon/Supabase free), Zod 4, Vitest.
- **Mobile (build after backend):** Pure Kotlin + Jetpack Compose sideloaded APK (`RECEIVE_SMS` BroadcastReceiver + `WorkManager` retry queue + 2-screen UI: Pending Review & History/Summary).
- **Email Ingestion ($0):** Gmail filter auto-forwarding → Cloudflare Email Worker → `POST /api/ingest/email`.

## Verified Real-Data Rules (Do Not Break)
- **GCash SMS (`SMS_GCASH`):** Format `"Your payment of 505 pesos to TikTok repayment has been successfully processed on 11-22-26 09:21:03 AM. Ref no. 012XXXXX."` — uses `pesos` (NO `₱`/`PHP`), has `Ref no.` as `externalRef`. Also observed `"Your payment of P162.13 to TikTok Repaymen has been successfully processed on 12-23-26 11:03:12 AM. Ref. No. 076021405"` — uses `P`-prefixed amount and `Ref. No.` (period after `Ref`).
- **Shopee (`GMAIL_SHOPEE`, `info@mail.shopee.ph`):** `quoted-printable` HTML. Subject allowlist ONLY: `Your order #<ID> has been delivered` (and optionally `Your payment has been confirmed`). Ignore `Have you received`, `want to hear from you`, security emails. Dedup by Order ID. Contains `Shopee Voucher Discount` (do NOT block word `voucher`).
- **Lazada (`GMAIL_LAZADA`, `noreply@support.lazada.com.ph`):** `quoted-printable` HTML. Subject allowlist: `Order Being Processed #<ID>`. Has `Paid by: Cash On Delivery` / payment method. **Stop parsing before `"Don't Forget To Buy These"`** (embedded product ads).
- **TikTok Shop (`GMAIL_TIKTOK`, `no-reply@shop.tiktok.com`):** 8bit UTF-8 HTML. Subject allowlist: `Your order is confirmed!`. Has `Order ID`, items, subtotal, delivery, total. No payment method shown.
- **Money & Dedup:** Always store integer `amountCentavos` = final **Total Paid** (not sum of item prices). Dedup via `raw_events.idempotencyKey` (retries) AND `@@unique([source, externalRef])` (multiple emails per order). Link GCash SMS + shopping email on the same `Transaction` via `paymentEventId` + `receiptEventId`.

## Task Checklist
- [x] **Task 1: Project & Database Setup**
  - [x] Part 1: Write slim `prisma/schema.prisma` (`RawEvent`, `Transaction`, `TransactionItem`)
  - [x] Part 2: Create `package.json`, `tsconfig.json`, `prisma.config.ts`, `.env.example`, `.gitignore` (next: `npm install` + `npx prisma validate` in new workspace)
- [x] **Task 2: 3-Tier Parsing Pipeline (Pure Functions + Vitest unit tests)**
  - [x] MIME/HTML decoder + Tier 1 subject/sender allowlist gatekeeper
  - [x] Tier 2 regex/HTML parsers (`gcash`, `shopee`, `lazada`, `tiktok`) + Zod output schema
  - [x] Tier 3 LLM fallback (strict Zod validation)
- [x] **Task 3: Deduplication & Cross-Channel Reconciliation Service**
  - [x] Part 1: Prisma 7 `pg` adapter DB client + `RawEvent` idempotent ingestion/deduplication + Vitest tests
  - [x] Part 2: `Transaction` / `TransactionItem` persistence + cross-channel GCash SMS ↔ shopping email reconciliation + end-to-end `ingestSms` / `ingestEmail` pipeline
- [x] **Task 4: Express API (`POST /api/ingest/sms`, `/api/ingest/email`, `GET/PATCH /api/transactions`, `GET /api/summary`) + `x-api-key` auth**
  - [x] Part 1: Express app factory (`src/app.ts`), `x-api-key` auth middleware (`src/middleware/auth.ts`), `POST /api/ingest/sms` & `POST /api/ingest/email` with Zod validation (`src/routes/ingest.ts`), Supertest/Vitest tests (72 passing tests total)
  - [x] Part 2: `GET/PATCH /api/transactions`, `GET /api/summary`, public `GET /health`, `src/server.ts` entrypoint (env validation + graceful shutdown), Supertest/Vitest tests (84 passing tests total)
- [x] **Task 5: Cloudflare Email Worker + Gmail Auto-Forward Setup**
  - [x] Part 1: Cloudflare Email Worker scaffold (`email-worker/`) + `email()` handler forwarding raw `.eml` to `POST /api/ingest/email` with `x-api-key` + `tsc --noEmit`, 6 passing Vitest tests, and `wrangler deploy --dry-run` bundle check
  - [x] Part 2: Gmail forwarding verification handler (`FORWARD_VERIFICATION_TO` + `forwarding-noreply@google.com`), 9 passing Vitest tests, and `email-worker/README.md` setup guide (Cloudflare Email Routing, Gmail verification, and receipt filter)
- [x] **Task 6: Kotlin Android APK (`SmsReceiver`, `WorkManager`, 2-screen Compose UI)**
  - [x] Part 1: Android Gradle Kotlin DSL scaffold (`android/`), version catalog (`libs.versions.toml`), `AndroidManifest.xml` (`INTERNET`, `ACCESS_NETWORK_STATE`, `RECEIVE_SMS`), optional `local.properties` → `BuildConfig`, minimal `MainActivity.kt`, Gradle `9.3.1` wrapper (`gradlew`, `gradlew.bat`, `gradle-wrapper.jar`)
  - [x] Part 2: SMS pre-filter (`SmsFilter.kt`), idempotency key helper, DTOs/JSON parsers (`ApiModels.kt`), OkHttp API client (`ExpenseTrackerApiClient.kt`), and JUnit 4 unit tests (11/11 passing; `assembleDebug` builds `app-debug.apk`)
  - [x] Part 3: `AppConfig.kt` (`SharedPreferences` + `BuildConfig` defaults), multipart SMS reassembly in `SmsFilter.kt`, `SmsUploadWorker.kt` (`WorkManager` exponential backoff retry queue), `SmsReceiver.kt` (`BROADCAST_SMS`-guarded), runtime `RECEIVE_SMS` permission + config form in `MainActivity.kt`, and unit tests (`SmsFilterTest.kt`, `SmsUploadWorkerTest.kt`)
  - [x] Part 4: 2-screen Jetpack Compose UI (`Formatters.kt`, `ExpenseTrackerViewModel.kt`, `ExpenseTrackerApp.kt`, updated `MainActivity.kt`, `FormattersTest.kt`) — Pending Review (Confirm/Edit/Dismiss + line items + pagination), History & Summary (This/Last Month, category breakdown, pagination), Settings dialog (`OutlinedSecureTextField`), and SMS permission banner (18/18 Android unit tests passing; `app-debug.apk` built)
- [x] **Security Hardening Pass (SEC-001 – SEC-006 + 3 hardening items)**
  - [x] `email-worker`: `Authentication-Results` check, Google DKIM + envelope check for Gmail verification, optional `ALLOWED_FORWARDER`, HTTPS-only `BACKEND_URL` (except localhost), `redirect: "error"`, `rawSize <= 1.8MB` pre-check (13/13 Vitest tests)
  - [x] `backend`: INT4 + string/array bounds in `schema.ts`/`parsePhpToCentavos`, expanded SMS blocklist + amount/`pesos`/ref signal in `pipeline.ts`, `rawSms` 10k cap, prompt-injection framing in `tier3.ts`, `/api`-scoped `express.json` + `nosniff`/`no-store` headers (86/86 Vitest tests)
  - [x] `android`: removed `BuildConfig.API_KEY`, Android Keystore AES-256-GCM encryption in `AppConfig.kt` (`AesGcmCrypto.kt`), disabled OkHttp redirects, expanded `SmsFilter.kt`, enforced `https://` + host-change key guard in Settings (20/20 JUnit tests; `app-debug.apk` rebuilt)
- [x] **Task 7: Docker Compose (local) & $0 Cloud Deploy (Neon + Render)**
  - [x] Part 1: Initial Prisma migration (`prisma/migrations/0001_init/migration.sql` + `migration_lock.toml`), `prisma.config.ts` optional `DATABASE_URL` so `prisma generate` works in Docker builds, `validateDatabaseUrl` TLS enforcement (`sslmode=require` / `sslmode=verify-full`, rejecting `uselibpqcompat=true` & weak modes) + verified `pg-connection-string` v2.14.1 TLS semantics (92/92 Vitest tests), `0.0.0.0` bind in `src/server.ts`, updated `.env.example`
  - [x] Part 2: `backend/Dockerfile` (multi-stage `node:24-bookworm-slim` with shared `base` stage installing `ca-certificates` + `openssl` before `npm ci` so `schema-engine-debian-openssl-3.0.x` is bundled for non-root `USER node`, `prisma migrate deploy && exec node dist/server.js`), `backend/.dockerignore`, root `docker-compose.yml` (`postgres:17-alpine` + `api` with healthchecks), root `.gitignore`, `migrate:deploy` script (full Docker Compose build + `0001_init` migration + `/health`/auth/GCash SMS `CREATED`→`DUPLICATE`/list smoke test passed; torn down cleanly)
  - [x] Part 3: `render.yaml` Blueprint (free Docker web service in `singapore`, `/health` check, `DATABASE_URL` + `API_KEY` as `sync: false`) and `DEPLOY.md` runbook (Neon direct `sslmode=verify-full`, Render Blueprint, verification probes, `email-worker`/Android wiring, free-tier cold-start tradeoffs)
  - [x] Part 4: Live Neon + Render deployment verified, Android APK installed on phone, committed locally

## Refactor Pass
- [x] Baked Android `BuildConfig` (`BACKEND_URL` + `API_KEY` via gitignored `android/local.properties`) and removed in-app Backend Settings dialog + Keystore/`SharedPreferences` boilerplate
- [x] Manual expense input (`POST /api/transactions` + Android quick-add FAB/dialog) and combined manual + SMS + email integration tests
- [x] Warm Paper 3-tab Android UI redesign (`Log`, `Review`, `Spending` with `< Month >` backtracking, category breakdown bar, date-grouped timeline, and bottom sheets)
- [x] Fixed GCash SMS parser & Android `SmsFilter` for `"Ref. No."` (period after `Ref`) + `P`-prefixed amounts
- [x] Tier 3 LLM repo setup ($0 Gemini AI Studio): pre-configured `LLM_API_URL` (`generativelanguage.googleapis.com/v1beta/openai/chat/completions`) & `LLM_MODEL` (`gemini-3.5-flash-lite`) in `render.yaml` with `LLM_API_KEY` as `sync: false`, updated `buildLlmClient` to stay disabled when `LLM_API_KEY` is blank/unset, aligned outgoing SMS filter regexes (`You have sent`, `You have paid`, `Your GCash payment`) and tightened non-expense blocks (`unsuccessful`, `cancelled`/`canceled`, `you('ve| have) received`, `\b` before `PHP`/`P`) in `pipeline.ts` and `SmsFilter.kt`, added unit & end-to-end mocked HTTP tests, and updated `.env.example` + `DEPLOY.md`
- [x] **Past SMS & Email Backfill (max 31 days per run)**
  - [x] Part 1 (Android Past SMS Date-Range Scanner): added `READ_SMS` permission + separate runtime flow, `SmsBackfillScanner.kt` (`Telephony.Sms.Inbox.CONTENT_URI`, strict 31-day/1-month range guard, sender check before reading body + `SmsFilter.shouldUploadSms`, sequential upload with 400ms throttle, early stop on 401/403, cancellation support), Warm Paper `ScanPastSmsSheet` (presets: Today, Last 7 Days, This Month, Last Month + UTC-safe custom Start/End `DatePickerDialog`, live progress, result summary, entry points from `Review` and `Live` status sheet), `SmsBackfillScannerTest.kt` (31/31 JUnit tests passing via `testDebugUnitTest`)
  - [x] Part 2a (Gmail Backfill Apps Script Web App): added `email-worker/gmail-backfill.gs` (`doPost` guarded by constant-time `BACKFILL_SECRET`, max 31-day `Asia/Manila` window with calendar rollover guard, Shopee/Lazada/TikTok subject+sender search, raw `.eml` sequential `POST /api/ingest/email` with 450ms throttle & 1.8MB cap, `runManualBackfill` helper) and deployment guide in `email-worker/README.md`
  - [x] Part 2b (Android in-app Gmail Backfill): wired optional `EMAIL_BACKFILL_URL`/`EMAIL_BACKFILL_SECRET` from `android/local.properties` into `BuildConfig` + `AppConfig.kt`, added `EmailBackfillClient.kt` (31-day guard via `SmsBackfillScanner.validateDateRange`, HTTPS-only except localhost/127.0.0.1, single HTTPS GET 302 redirect allowlist to `script.googleusercontent.com` with no secret headers), added Warm Paper `GCash SMS | Gmail` segmented toggle in `ScanPastSheet` sharing presets/date pickers/summary card with setup hint & refresh on `added > 0 || matched > 0`, and `EmailBackfillClientTest.kt` (36/36 JUnit tests passing via `testDebugUnitTest`)
- [x] **Revision Pass**
  - [x] Task 1 (Scheduled Apps Script Gmail Auto-Capture): added `runScheduledBackfill()` (yesterday + today in `Asia/Manila` via `runEmailBackfill_`) in `email-worker/gmail-backfill.gs` and documented time-driven trigger setup in `email-worker/README.md`
