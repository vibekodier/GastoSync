<img src="android/app/src/main/res/mipmap-xxxhdpi/ic_launcher.png" alt="GastoSync icon" width="72" />

# GastoSync

A **$0-budget**, self-hosted personal expense tracker that automatically captures payment SMS notifications and online shopping email receipts, reconciles duplicates across channels, categorizes transactions, and pairs with a sideloaded Android app.

Built around Philippine payment and shopping formats (`PHP` / `₱` stored as exact integer centavos).

---

## Why I Built This

Manual expense tracking always falls apart after a week or two—especially when spending is split between cash, e-wallet SMS confirmations, and online shopping emails. Generic budgeting apps rarely parse Philippine formats cleanly (e.g., `pesos`, `P`-prefixed amounts, `Ref. No.`, and Shopee/Lazada/TikTok Shop receipts), and I did not want a paid subscription or a fragile Google OAuth setup whose token expires every 7 days.

GastoSync automates the boring capture step using free infrastructure I own: SMS is filtered on-device and queued reliably, receipts are pulled automatically from Gmail, duplicates get merged into one transaction, and I only spend a few seconds confirming or tagging what needs review.

---

## Screenshots

| Log | Review | Spending |
| --- | --- | --- |
| *Add `docs/screenshots/log.png`* | *Add `docs/screenshots/review.png`* | *Add `docs/screenshots/spending.png`* |
| Quick manual entry (`₱` amount, payment method, date, category) | Pending inbox for SMS & Gmail captures, quick triage, and `Scan Past` | Monthly total, daily average, category filters, search, and timeline |

> Drop 3 on-device screenshots into `docs/screenshots/` and replace the italic placeholders with Markdown image tags (e.g., `![Log screen](docs/screenshots/log.png)`).

---

## Design Decisions & Tradeoffs

1. **3-tier parsing (Gatekeeper → Deterministic Regex/HTML → Optional LLM fallback)**
   - **Why:** Most receipts and payment alerts follow predictable formats. Filtering by sender/subject allowlist first and parsing deterministically keeps ingestion fast, free, predictable, and easy to unit-test. An optional OpenAI-compatible LLM (defaulting to free Gemini AI Studio) only runs when `LLM_API_KEY` is set and Tier 2 cannot parse an event.
   - **Tradeoff:** If a merchant changes its email or SMS template, Tier 2 needs a parser update (and strict Zod validation still guards Tier 3 output).

2. **Cross-channel reconciliation & `RawEvent` idempotency**
   - **Why:** A single online purchase can trigger both a payment SMS and a shopping receipt email, and mobile retries can resend the same event. Storing every accepted payload in `raw_events` with `idempotencyKey` and unique `(source, externalRef)` lets retries no-op and links both events onto one `Transaction` (`paymentEventId` + `receiptEventId`). Deleting a `Transaction` keeps its `RawEvent` rows intact so future backfills do not re-add it.
   - **Tradeoff:** Extra schema and reconciliation logic compared to inserting rows directly, and currently deleting a transaction intentionally prevents automatic re-import of that exact event.

3. **$0 self-hosted stack (Neon + Render Free + Google Apps Script + sideloaded APK)**
   - **Why:** Keeps running costs at **$0/month**, avoids Google OAuth's 7-day testing token expiry for Gmail access, and avoids Google Play Store SMS permission restrictions by sideloading the APK directly.
   - **Tradeoff:** Render's free web service sleeps after ~15 min idle (~30–60s cold starts, handled by `WorkManager` retries and a 45s Android timeout); `BuildConfig` bakes `BACKEND_URL` and `API_KEY` into the APK so the APK itself must stay private; and current Tier 2 parsers target GCash / `2882` SMS plus Shopee, Lazada, and TikTok Shop receipts.

---

## Features

- **Automatic SMS Capture (Android):** Listens for outgoing payment SMS in the background via `BroadcastReceiver` and uploads them reliably with a `WorkManager` exponential-backoff retry queue. Sensitive messages (OTPs, MPINs, failed/cancelled alerts, incoming transfers, personal texts) are filtered out on-device before leaving the phone.
- **Email Receipt Capture (Gmail):** Supports both:
  - **Google Apps Script** (`email-worker/gmail-backfill.gs`) — free hourly time-driven auto-capture plus on-demand Web App backfill (no domain required).
  - **Cloudflare Email Worker** (`email-worker/`) — real-time auto-forwarding from Gmail filters (optional, requires a domain on Cloudflare Email Routing).
- **3-Tier Parsing Pipeline:**
  1. **Tier 1 (Gatekeeper):** Sender, subject, and signal allowlist filtering.
  2. **Tier 2 (Deterministic):** Regex and HTML parsers (quoted-printable & UTF-8 MIME decoding, `cheerio` HTML extraction) for outgoing payment SMS and Shopee, Lazada, and TikTok Shop receipts.
  3. **Tier 3 (Optional LLM Fallback):** Disabled unless `LLM_API_KEY` is set. Works with any OpenAI-compatible endpoint (pre-configured in `render.yaml` for free Google Gemini AI Studio `gemini-3.5-flash-lite`) with strict Zod schema validation.
- **Deduplication & Cross-Channel Reconciliation:**
  - Idempotency keys prevent duplicate rows on retries (`raw_events.idempotencyKey`).
  - Unique `(source, externalRef)` blocks duplicate emails for the same order.
  - Links a payment SMS and its matching shopping email receipt onto a single `Transaction` (`paymentEventId` + `receiptEventId`).
- **Auto-Categorization:** Deterministic keyword rules (`backend/src/parsers/categorize.ts`) classify merchants and line items into `Food`, `Shopping`, `Transport`, `Bills`, `Groceries`, `Health`, `Entertainment` (displayed as `Fun` in the app), or `Other` / `Uncategorized`.
- **Android Warm Paper UI (3 Tabs):**
  - **Log:** Quick manual expense entry with `₱` amount input, payment method selector (`Cash` / `GCash` / `Card`), merchant/note, date presets (`Today`, `Yesterday`, `Pick` calendar), and category chips.
  - **Review:** Pending inbox for auto-captured expenses with `SyncStatusStrip` (`SMS` / `Gmail` status, `Scan Gmail Now`, and `Scan Past` 31-day backfill sheet), expandable receipt line items, inline quick-category chips, `Ignore` / `Confirm`, `Confirm All`, edit, and delete.
  - **Spending:** Monthly total hero card with daily average, stacked category bar, tappable category breakdown filters, `< Mon YYYY >` pill with calendar picker (clamped to `<= today`), inline search, and date-grouped timeline.

---

## Architecture

```mermaid
flowchart LR
    SMS["Payment SMS (Android)"] --> Filter["SmsFilter + WorkManager Queue"]
    Filter -->|"POST /api/ingest/sms"| API["Express 5 API (Node.js + TS)"]
    Gmail["Gmail Receipts (Shopee, Lazada, TikTok)"] --> GAS["Apps Script (Hourly + Backfill)"]
    Gmail -.->|"Optional auto-forward"| CFW["Cloudflare Email Worker"]
    GAS -->|"POST /api/ingest/email"| API
    CFW -->|"POST /api/ingest/email"| API
    API --> Pipe["3-Tier Parser + Categorizer + Reconciliation"]
    Pipe --> DB["PostgreSQL (Prisma 7)"]
    App["Android Compose App (Log / Review / Spending)"] <-->|"REST + x-api-key"| API
```

---

## Tech Stack

| Layer | Stack |
| --- | --- |
| **Backend** | Node.js 24 (`node:24-bookworm-slim` in Docker), TypeScript 7, Express 5, Prisma 7 (`@prisma/adapter-pg`), PostgreSQL 17 (local) / Neon (cloud), Zod 4, `cheerio`, `mailparser`, Vitest 5, Supertest |
| **Android** | Kotlin 2.2, Jetpack Compose (BOM `2026.12.00`), Material 3, OkHttp 5, WorkManager 2.12, AGP 9.1, Gradle 9.3.1, `minSdk 26` / `targetSdk 36` / `compileSdk 37`, JUnit 4 |
| **Email Ingestion** | Google Apps Script (`email-worker/gmail-backfill.gs`) + optional Cloudflare Email Worker (Wrangler 4, TypeScript 7, Vitest 5) |
| **Hosting ($0)** | Render Free Docker Web Service + Neon Free PostgreSQL + Google Apps Script |

---

## Project Structure

```text
expense-tracker/
├── android/                  # Kotlin + Jetpack Compose Android app (APK)
│   ├── app/src/main/java/com/expensetracker/
│   │   ├── data/             # ApiModels, AppConfig, EmailBackfillClient, ExpenseTrackerApiClient
│   │   ├── sms/              # SmsFilter, SmsReceiver, SmsUploadWorker, SmsBackfillScanner
│   │   └── ui/               # ExpenseTrackerApp, ExpenseTrackerViewModel, Formatters, Theme
│   └── app/src/test/         # JUnit 4 unit tests
├── backend/                  # Express 5 + Prisma 7 API
│   ├── prisma/               # schema.prisma + migrations/
│   ├── src/
│   │   ├── db/               # Prisma pg adapter + TLS URL validation
│   │   ├── middleware/       # x-api-key auth
│   │   ├── parsers/          # gatekeeper, mimeDecoder, gcash, shopee, lazada, tiktok, tier2, tier3, categorize, pipeline
│   │   ├── routes/           # ingest, transactions, summary, validation
│   │   └── services/         # rawEventIngestion, reconciliation, ingestPipeline
│   ├── tests/                # Vitest + Supertest suites
│   └── Dockerfile            # Multi-stage production container
├── email-worker/             # Cloudflare Email Worker + Apps Script Gmail capture
│   ├── gmail-backfill.gs     # Apps Script Web App backfill & hourly trigger
│   ├── src/index.ts          # Cloudflare Email Worker handler
│   ├── tests/                # Vitest worker tests
│   └── README.md             # Cloudflare & Apps Script setup instructions
├── docker-compose.yml        # Local PostgreSQL 17 + API stack
├── render.yaml               # Render Free Docker Blueprint
└── DEPLOY.md                 # Detailed Neon + Render deployment runbook
```

---

## Local Development

### Option A: Docker Compose (Recommended)

Runs PostgreSQL 17 and the API container locally, bound to `127.0.0.1` (`5432` and `3000`). Migrations run automatically on API startup.

```powershell
docker compose up --build
```

Verify:

```powershell
curl.exe http://127.0.0.1:3000/health
curl.exe -H "x-api-key: local-dev-api-key-change-me-32-chars-min" http://127.0.0.1:3000/api/transactions
```

Override defaults with `POSTGRES_USER`, `POSTGRES_PASSWORD`, `POSTGRES_DB`, `PORT`, `API_KEY`, `LLM_API_URL`, `LLM_API_KEY`, or `LLM_MODEL` environment variables as needed.

### Option B: Run Backend Directly

Requires Node.js and a running PostgreSQL database.

```powershell
cd backend
npm install
Copy-Item .env.example .env
# Edit DATABASE_URL and set API_KEY (at least 32 characters) in .env
npm run migrate:deploy
npm run dev
```

For production-mode builds:

```powershell
cd backend
npm run build
npm start
```

### Cloudflare Email Worker (Optional Local Dev)

```powershell
cd email-worker
npm install
Copy-Item .dev.vars.example .dev.vars
npm run dev
```

See [email-worker/README.md](email-worker/README.md) for simulating `.eml` payloads locally.

---

## $0 Cloud Deployment (Neon + Render + Apps Script)

Full step-by-step instructions live in [DEPLOY.md](DEPLOY.md) and [email-worker/README.md](email-worker/README.md). Summary:

1. **Generate `API_KEY`** (minimum 32 chars; example in [DEPLOY.md](DEPLOY.md) generates a 64-char hex secret). Reuse this exact key in Render, Apps Script / `email-worker`, and `android/local.properties`.
2. **Neon PostgreSQL (free):**
   - Create a project in **AWS Singapore (`ap-southeast-1`)**.
   - Copy the **direct** (non-pooled) connection string with `?sslmode=verify-full`.
   - Do **not** add `uselibpqcompat=true` (rejected by backend TLS validation).
3. **Render Web Service (free Docker Blueprint):**
   - Push this repo to a private GitHub repository.
   - In Render: **New + → Blueprint** and select the repo (`render.yaml` sets `plan: free`, `region: singapore`, `healthCheckPath: /health`).
   - Supply `DATABASE_URL` and `API_KEY`. On startup, `backend/Dockerfile` runs `prisma migrate deploy && exec node dist/server.js`.
   - *(Optional)* Set `LLM_API_KEY` from [Google AI Studio](https://aistudio.google.com/apikey) to enable Tier 3 fallback (`LLM_API_URL` and `LLM_MODEL` are pre-set in `render.yaml`).
4. **Google Apps Script (Gmail auto-capture + in-app backfill):**
   - Create a project at [script.google.com](https://script.google.com) and paste `email-worker/gmail-backfill.gs`.
   - Add Script Properties: `BACKEND_URL` (no `/api/...` suffix), `API_KEY`, and `BACKFILL_SECRET` (for Web App calls from Android).
   - Deploy as a **Web app** (`Execute as: Me`, `Who has access: Anyone` — guarded by constant-time `BACKFILL_SECRET` check) and copy the `.../exec` URL.
   - Add a **Time-driven** trigger for `runScheduledBackfill` (e.g. hourly) to auto-capture yesterday + today (`Asia/Manila`).
5. **Cloudflare Email Worker (optional alternative for real-time auto-forwarding):**
   - Follow [email-worker/README.md](email-worker/README.md) to deploy with `wrangler`, verify Gmail auto-forwarding, and configure the receipt filter.

### Free-Tier Tradeoffs

- **Render free tier:** Sleeps after ~15 min idle with ~30–60s cold starts. Android `WorkManager` retries automatically; `OkHttp` read timeout is 45s.
- **Neon free tier:** Scales to zero after ~5 min idle (~0.5–2s wake-up), 0.5 GB storage.
- **Cloudflare Email Worker:** Uses a 25s request timeout; the first email to a sleeping Render instance may time out and retry via Cloudflare Email Routing.

---

## Android APK Build & Install

### 1. Configure `android/local.properties`

Create/edit `android/local.properties` (gitignored — never commit secrets):

```properties
sdk.dir=C:\\Users\\YOUR_USER\\AppData\\Local\\Android\\Sdk
BACKEND_URL=https://<your-service>.onrender.com
API_KEY=<your-64-char-api-key>

# Optional: enables in-app Gmail backfill and "Scan Gmail Now"
EMAIL_BACKFILL_URL=https://script.google.com/macros/s/<deployment-id>/exec
EMAIL_BACKFILL_SECRET=<your-backfill-secret>
```

These values are baked into `BuildConfig` at build time—no in-app server settings screen is needed.

### 2. Test & Build Debug APK

```powershell
cd android
.\gradlew.bat testDebugUnitTest assembleDebug
```

Output APK: `android/app/build/outputs/apk/debug/app-debug.apk`.

### 3. Install on Phone

Via ADB:

```powershell
adb install -r android\app\build\outputs\apk\debug\app-debug.apk
```

Or copy `app-debug.apk` to your phone and sideload it directly.

### 4. Grant Runtime Permissions

- **`RECEIVE_SMS`:** Prompted from the top banner / Live status sheet to enable automatic background SMS capture.
- **`READ_SMS`:** Requested separately inside **Review → Scan Past** only when running a historical SMS scan (max 31 days per run).

---

## API Endpoints

All `/api/*` routes require the `x-api-key` header and return `X-Content-Type-Options: nosniff` and `Cache-Control: no-store`. `GET /health` is public.

| Method | Path | Auth | Description |
| --- | --- | --- | --- |
| `GET` | `/health` | Public | Liveness probe (`200 {"status":"ok"}`, no DB query). |
| `POST` | `/api/ingest/sms` | `x-api-key` | Body: `{ rawSms (<=10k chars), receivedAt?, idempotencyKey? }`. Returns `201 CREATED`, `200 MATCHED`/`DUPLICATE`/`IGNORED`, or `202 FAILED` (stops client retries while recording parse failure). |
| `POST` | `/api/ingest/email` | `x-api-key` | Body: `{ rawEmail, receivedAt?, idempotencyKey? }` (2 MB JSON body limit). Same outcomes and status codes as `/api/ingest/sms`. |
| `GET` | `/api/transactions` | `x-api-key` | Query: `status?`, `from?`, `to?` (ISO datetime, `from` inclusive / `to` exclusive), `limit?` (`1..100`, default `50`), `cursor?` (keyset `<occurredAtMs>_<id>`). Returns `{ data, nextCursor }`. |
| `POST` | `/api/transactions` | `x-api-key` | Manual entry. Body: `{ amountCentavos (int >= 1), merchant, category?, paymentMethod?, occurredAt?, reviewStatus? }`. Defaults: `category="Uncategorized"`, `reviewStatus="CONFIRMED"`. Returns `201`. |
| `PATCH` | `/api/transactions/:id` | `x-api-key` | Body (at least one): `{ merchant?, category?, reviewStatus? }`. Returns `200`, `400`, or `404`. |
| `DELETE` | `/api/transactions/:id` | `x-api-key` | Deletes the transaction and cascades `TransactionItem` rows while keeping `RawEvent` rows intact (prevents deleted auto-captured items from re-adding on future scans). Returns `204`, `400`, or `404`. |
| `GET` | `/api/summary` | `x-api-key` | Required query: `from`, `to` (ISO datetime). Excludes `DISMISSED`. Returns `{ from, to, totalCentavos, count, pendingReviewCount, byCategory }`. |

---

## Tests

Run all three test suites:

```powershell
# Backend (parsers, categorizer, DB TLS validation, reconciliation, Express API)
cd backend
npm test
npx tsc --noEmit

# Email worker (auth headers, forwarding verification, size/URL guards)
cd email-worker
npm test
npm run typecheck

# Android (SMS filter, backfill scanner, Gmail backfill client, API client, formatters)
cd android
.\gradlew.bat testDebugUnitTest assembleDebug
```

---

## Security & Privacy Notes

- **Pre-auth body bypass:** `/api` runs `x-api-key` verification *before* `express.json({ limit: "2mb" })`, so unauthenticated traffic never buffers large payloads.
- **Strict TLS:** Production `DATABASE_URL` values require `sslmode=require` or `sslmode=verify-full`; `uselibpqcompat=true` and weaker modes are rejected.
- **No secret-forwarding redirects:** Android `OkHttp` clients disable redirects on API calls (`EmailBackfillClient` only allows a single HTTPS GET redirect to `script.googleusercontent.com` without secret headers).
- **On-device SMS filtering:** Historical scans check the sender before reading the message body and apply the same outgoing-payment/sensitive-keyword filter as live ingestion.
- **Current parser scope:** SMS capture currently targets GCash / `2882` outgoing payment alerts, and email receipt parsers target Shopee, Lazada, and TikTok Shop. Adding new providers means adding a parser in `backend/src/parsers/` and updating `SmsFilter.kt` / `email-worker/gmail-backfill.gs` accordingly.
