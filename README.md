<p align="center">
  <img src="android/app/src/main/res/mipmap-xxxhdpi/ic_launcher.png" alt="GastoSync icon" width="76" />
</p>

<h1 align="center">GastoSync</h1>

<p align="center">
  A <strong>$0/month</strong>, self-hosted personal expense tracker for Philippine payment SMS and online shopping email receipts—with automatic reconciliation, categorization, and a companion Android app.
</p>

> [!WARNING]
> **Personal & Portfolio Project — Use at Your Own Risk**
> GastoSync is built strictly for **personal, single-user self-hosting and portfolio demonstration**—not for public or Google Play distribution. Google Play strictly restricts apps using `RECEIVE_SMS` / `READ_SMS` permissions, and Gmail automation here is designed only for your own account. If you fork, build, sideload, or deploy this project yourself, you do so **entirely at your own risk** and are solely responsible for your own secrets, data, platform policy compliance, and local privacy laws. This project is provided **"AS IS"**, without warranty or liability of any kind.

<p align="center">
  <a href="#why-i-built-this">Why I Built This</a> ·
  <a href="#screenshots">Screenshots</a> ·
  <a href="#supported-providers--requirements">Supported Providers</a> ·
  <a href="#design-decisions--tradeoffs">Design Decisions</a> ·
  <a href="#architecture">Architecture</a> ·
  <a href="#local-development">Local Dev</a> ·
  <a href="#0-cloud-deployment">Cloud Deploy</a> ·
  <a href="#android-apk-build--install">Android APK</a> ·
  <a href="#api-endpoints">API</a>
</p>

---

## Why I Built This

Manual expense tracking always falls apart after a week or two—especially when spending is split across cash, e-wallet SMS confirmations, and online shopping receipts. Generic budgeting apps rarely parse Philippine formats cleanly (e.g., `pesos`, `P`-prefixed amounts, `Ref. No.`, and Shopee/Lazada/TikTok Shop emails), and I didn't want a paid subscription or a fragile Google OAuth setup whose testing token expires every 7 days.

GastoSync automates the boring capture step using free infrastructure I own: SMS is filtered on-device and queued reliably, receipts are pulled automatically from Gmail, duplicates merge into one transaction, and I only spend a few seconds confirming or tagging what needs review.

---

## Screenshots

| Log | Review | Spending |
| :---: | :---: | :---: |
| <img src="docs/screenshots/log.png" alt="GastoSync Log tab" width="235" /> | <img src="docs/screenshots/review.png" alt="GastoSync Review tab" width="235" /> | <img src="docs/screenshots/spending.png" alt="GastoSync Spending tab" width="235" /> |
| Quick manual entry (`₱` amount, payment method, date, category) | Auto-captured SMS & Gmail inbox, line items, and one-tap triage | Monthly total, daily average, category filters, search, and timeline |

<sub>HTML/CSS UI previews matching GastoSync's Warm Paper Jetpack Compose screens.</sub>

---

## Supported Providers & Requirements

Auto-capture uses a **strict allowlist**—it does **not** detect every bank or e-wallet.

| Channel | Provider | Exact Trigger / Allowlist |
| --- | --- | --- |
| **SMS** | GCash | Sender **`GCash`** or **`2882`** only (`SmsFilter.isGcashSender`). Must contain an outgoing payment signal + amount/ref; OTPs, MPINs, incoming transfers, and failed/cancelled alerts are blocked. |
| **Gmail** | Shopee PH | Sender `info@mail.shopee.ph` with subject `Your order #<ID> has been delivered` or `Your payment has been confirmed`. |
| **Gmail** | Lazada PH | Sender `noreply@support.lazada.com.ph` with subject `Order Being Processed #<ID>`. |
| **Gmail** | TikTok Shop | Sender `no-reply@shop.tiktok.com` with subject `Your order is confirmed!`. |
| **Manual** | Anything | The **Log** tab accepts any cash, card, bank, or e-wallet expense. |

> **Not currently auto-detected:** Other banks and e-wallets (e.g., **Maya, BPI, BDO, UnionBank, SeaBank, GoTyme, ShopeePay, GrabPay**) are **not** captured automatically—log them manually on the **Log** tab unless new sender rules and parsers are added to `SmsFilter.kt`, `backend/src/parsers/`, and `email-worker/gmail-backfill.gs`.

### Strict Settings & Permissions Required

- **Android 13+ Restricted Settings & Sideloading:** Because GastoSync is sideloaded (not installed from Google Play), Android blocks SMS permissions by default. You must allow installing from unknown sources, open **Settings → Apps → GastoSync → ⋮ → Allow restricted settings**, and only then grant **`RECEIVE_SMS`** (live capture) and **`READ_SMS`** (only needed for **Scan Past**). Set battery usage to **Unrestricted** on aggressive OEM skins so background SMS capture isn't killed.
- **Build-Time Credentials (`android/local.properties`):** There is no in-app server settings screen. `BACKEND_URL` (HTTPS) and `API_KEY` (≥32 chars) must be set at build time; `EMAIL_BACKFILL_URL` and `EMAIL_BACKFILL_SECRET` are also required for **Scan Gmail Now** and Gmail backfill.
- **Gmail Capture Setup:** Gmail receipts require either deploying `email-worker/gmail-backfill.gs` with Script Properties + Google permission approval, or configuring Cloudflare Email Routing with an auto-forward filter (manual `Fwd:` emails break the Tier 1 sender/subject allowlist). Historical SMS and Gmail scans are strictly capped at **31 days per run**.
- **Strict Backend TLS & Auth:** Production `DATABASE_URL` must use `sslmode=verify-full` or `sslmode=require` (`uselibpqcompat=true` is rejected). All `/api/*` endpoints require HTTPS (except `localhost` / `127.0.0.1` in local dev) and the `x-api-key` header.

---

## Design Decisions & Tradeoffs

1. **3-tier parsing (Gatekeeper → Deterministic Regex/HTML → Optional LLM fallback)**
   - **Why:** Most payment alerts and receipts follow predictable templates. Filtering by sender/subject allowlist first and parsing deterministically keeps ingestion fast, free, repeatable, and easy to unit-test. An optional OpenAI-compatible LLM (defaulting to free Gemini AI Studio) only runs when `LLM_API_KEY` is set and Tier 2 can't parse an event.
   - **Tradeoff:** If a merchant changes its email or SMS template, Tier 2 needs a parser update (and strict Zod validation still guards Tier 3 output).

2. **Cross-channel reconciliation & `RawEvent` idempotency**
   - **Why:** One online purchase can trigger both a payment SMS and a shopping receipt email, and mobile retries can resend the same event. Recording every accepted payload in `raw_events` with `idempotencyKey` and unique `(source, externalRef)` turns retries into safe no-ops and links both events onto a single `Transaction` (`paymentEventId` + `receiptEventId`). Deleting a `Transaction` keeps its `RawEvent` rows intact so future backfills don't re-add it.
   - **Tradeoff:** More schema and matching logic than inserting rows directly, and deleting a transaction intentionally blocks automatic re-import of that exact event.

3. **$0 self-hosted stack (Neon + Render Free + Google Apps Script + sideloaded APK)**
   - **Why:** Keeps hosting at **$0/month**, avoids Google OAuth's 7-day testing token expiry for Gmail access, and sidesteps Play Store SMS permission restrictions by sideloading the APK directly.
   - **Tradeoff:** Render's free web service sleeps after ~15 min idle (~30–60s cold starts, absorbed by `WorkManager` retries and a 45s Android timeout); `BuildConfig` bakes `BACKEND_URL` and `API_KEY` into the APK so the APK itself must stay private; and current Tier 2 parsers target GCash / `2882` SMS plus Shopee, Lazada, and TikTok Shop receipts.

---

## Features

- **Automatic SMS Capture (Android):** Listens for outgoing payment SMS via `BroadcastReceiver` and uploads with a `WorkManager` exponential-backoff retry queue. OTPs, MPINs, failed/cancelled alerts, incoming transfers, and personal texts are filtered out on-device before leaving the phone.
- **Email Receipt Capture (Gmail):**
  - **Google Apps Script** ([email-worker/gmail-backfill.gs](email-worker/gmail-backfill.gs)) — free hourly time-driven auto-capture plus on-demand Web App backfill (no custom domain needed).
  - **Cloudflare Email Worker** ([email-worker/](email-worker/)) — optional real-time auto-forwarding from Gmail filters (requires a domain on Cloudflare Email Routing).
- **Exact Integer Money:** Stores `PHP` / `₱` as integer `amountCentavos` (= final **Total Paid**, not sum of line items) to avoid floating-point rounding drift.
- **Auto-Categorization:** Deterministic keyword rules ([backend/src/parsers/categorize.ts](backend/src/parsers/categorize.ts)) map merchants and receipt items to `Food`, `Shopping`, `Transport`, `Bills`, `Groceries`, `Health`, `Entertainment` (shown as `Fun` in the app), or `Other` / `Uncategorized`.
- **Warm Paper Android UI (3 Tabs):**
  - **Log:** Centered `₱` amount input (`rememberTextMeasurer`-sized with clean cursor alignment), payment method toggle (`Cash` / `GCash` / `Card`), merchant/note, date presets (`Today`, `Yesterday`, `Pick`), and 2-row category chips.
  - **Review:** `SyncStatusStrip` (`SMS` / `Gmail` badges, `Scan Gmail Now`, and `Scan Past` 31-day backfill sheet), expandable receipt items, inline quick-category pills, `Ignore` / `Confirm`, `Confirm All`, edit, and delete.
  - **Spending:** Monthly hero total + daily average, stacked category bar, tappable category filters, `< Mon YYYY >` pill with a calendar picker clamped to `<= today`, inline search, and date-grouped history.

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
    App["GastoSync Android App (Log / Review / Spending)"] <-->|"REST + x-api-key"| API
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
├── android/                  # Kotlin + Jetpack Compose app (GastoSync APK)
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
├── docs/screenshots/         # README UI previews (log.png, review.png, spending.png)
├── email-worker/             # Cloudflare Email Worker + Apps Script Gmail capture
│   ├── gmail-backfill.gs     # Apps Script Web App backfill & hourly trigger
│   ├── src/index.ts          # Cloudflare Email Worker handler
│   ├── tests/                # Vitest worker tests
│   └── README.md             # Cloudflare & Apps Script setup guide
├── docker-compose.yml        # Local PostgreSQL 17 + API stack
├── render.yaml               # Render Free Docker Blueprint
└── DEPLOY.md                 # Detailed Neon + Render deployment runbook
```

---

## Local Development

### Option A: Docker Compose (Recommended)

Starts PostgreSQL 17 and the API bound to `127.0.0.1` (`5432` and `3000`). Migrations run automatically on startup.

```powershell
docker compose up --build
```

Smoke check:

```powershell
curl.exe http://127.0.0.1:3000/health
curl.exe -H "x-api-key: local-dev-api-key-change-me-32-chars-min" http://127.0.0.1:3000/api/transactions
```

Override defaults with `POSTGRES_USER`, `POSTGRES_PASSWORD`, `POSTGRES_DB`, `PORT`, `API_KEY`, `LLM_API_URL`, `LLM_API_KEY`, or `LLM_MODEL`.

### Option B: Run Backend Directly

```powershell
cd backend
npm install
Copy-Item .env.example .env
# Edit DATABASE_URL and set API_KEY (min 32 chars) in .env
npm run migrate:deploy
npm run dev
```

Production-mode build:

```powershell
cd backend
npm run build
npm start
```

### Cloudflare Email Worker (Optional)

```powershell
cd email-worker
npm install
Copy-Item .dev.vars.example .dev.vars
npm run dev
```

See [email-worker/README.md](email-worker/README.md) for local `.eml` testing.

---

## $0 Cloud Deployment

Step-by-step guides live in [DEPLOY.md](DEPLOY.md) and [email-worker/README.md](email-worker/README.md). High-level flow:

1. **Generate `API_KEY`** (min 32 chars; [DEPLOY.md](DEPLOY.md) includes a 64-char PowerShell generator). Reuse it across Render, Apps Script / `email-worker`, and `android/local.properties`.
2. **Neon PostgreSQL (free):** Create a project in **AWS Singapore (`ap-southeast-1`)** and copy the **direct** (non-pooled) URL with `?sslmode=verify-full`. Do **not** add `uselibpqcompat=true`.
3. **Render Web Service (free Docker Blueprint):** Deploy via **New + → Blueprint** (`render.yaml` configures `plan: free`, `region: singapore`, `healthCheckPath: /health`). Provide `DATABASE_URL` and `API_KEY`. On startup, `backend/Dockerfile` runs `prisma migrate deploy && exec node dist/server.js`.
   - *(Optional)* Add `LLM_API_KEY` from [Google AI Studio](https://aistudio.google.com/apikey) to enable Tier 3 fallback (`LLM_API_URL` and `LLM_MODEL` are pre-set in `render.yaml`).
4. **Google Apps Script (recommended Gmail capture):** Paste `email-worker/gmail-backfill.gs` into [script.google.com](https://script.google.com), set Script Properties (`BACKEND_URL`, `API_KEY`, and `BACKFILL_SECRET` for Android calls), deploy as a Web App (`Execute as: Me`, `Who has access: Anyone` — constant-time secret guarded), and add an hourly time-driven trigger for `runScheduledBackfill`.
5. **Cloudflare Email Worker (optional real-time alternative):** Follow [email-worker/README.md](email-worker/README.md) to deploy with `wrangler`, verify Gmail auto-forwarding, and add the receipt filter.

---

## Android APK Build & Install

### 1. Configure `android/local.properties`

Create `android/local.properties` (gitignored—never commit secrets):

```properties
sdk.dir=C:\\Users\\YOUR_USER\\AppData\\Local\\Android\\Sdk
BACKEND_URL=https://<your-service>.onrender.com
API_KEY=<your-64-char-api-key>

# Optional: enables in-app Gmail backfill and "Scan Gmail Now"
EMAIL_BACKFILL_URL=https://script.google.com/macros/s/<deployment-id>/exec
EMAIL_BACKFILL_SECRET=<your-backfill-secret>
```

### 2. Test & Build Debug APK

```powershell
cd android
.\gradlew.bat testDebugUnitTest assembleDebug
```

Output: `android/app/build/outputs/apk/debug/app-debug.apk`.

### 3. Install on Phone

```powershell
adb install -r android\app\build\outputs\apk\debug\app-debug.apk
```

Or copy the APK to your phone and sideload it directly.

### 4. Grant Runtime Permissions

- **`RECEIVE_SMS`:** Prompted from the top banner / Live status sheet for automatic background SMS capture.
- **`READ_SMS`:** Requested separately inside **Review → Scan Past** only when running a historical SMS scan (max 31 days per run).

---

## API Endpoints

All `/api/*` routes require `x-api-key` and set `X-Content-Type-Options: nosniff` and `Cache-Control: no-store`. `GET /health` is public.

| Method | Path | Auth | Description |
| --- | --- | --- | --- |
| `GET` | `/health` | Public | Liveness probe (`200 {"status":"ok"}`, no DB query). |
| `POST` | `/api/ingest/sms` | `x-api-key` | Body: `{ rawSms (<=10k chars), receivedAt?, idempotencyKey? }`. Returns `201 CREATED`, `200 MATCHED`/`DUPLICATE`/`IGNORED`, or `202 FAILED` (stops retries while recording parse failure). |
| `POST` | `/api/ingest/email` | `x-api-key` | Body: `{ rawEmail, receivedAt?, idempotencyKey? }` (2 MB JSON body limit). Same outcomes and status codes as `/api/ingest/sms`. |
| `GET` | `/api/transactions` | `x-api-key` | Query: `status?`, `from?`, `to?` (ISO datetime, `from` inclusive / `to` exclusive), `limit?` (`1..100`, default `50`), `cursor?` (`<occurredAtMs>_<id>`). Returns `{ data, nextCursor }`. |
| `POST` | `/api/transactions` | `x-api-key` | Manual entry. Body: `{ amountCentavos (int >= 1), merchant, category?, paymentMethod?, occurredAt?, reviewStatus? }`. Defaults: `category="Uncategorized"`, `reviewStatus="CONFIRMED"`. Returns `201`. |
| `PATCH` | `/api/transactions/:id` | `x-api-key` | Body (at least one): `{ merchant?, category?, reviewStatus? }`. Returns `200`, `400`, or `404`. |
| `DELETE` | `/api/transactions/:id` | `x-api-key` | Deletes the transaction and cascades `TransactionItem` rows while keeping `RawEvent` rows intact. Returns `204`, `400`, or `404`. |
| `GET` | `/api/summary` | `x-api-key` | Required query: `from`, `to` (ISO datetime). Excludes `DISMISSED`. Returns `{ from, to, totalCentavos, count, pendingReviewCount, byCategory }`. |

---

## Tests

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

- **Pre-auth body bypass:** `/api` validates `x-api-key` *before* `express.json({ limit: "2mb" })`, so unauthenticated traffic never buffers large payloads.
- **Strict TLS:** Production `DATABASE_URL` values require `sslmode=require` or `sslmode=verify-full`; `uselibpqcompat=true` and weaker modes are rejected.
- **No secret-forwarding redirects:** Android `OkHttp` clients disable redirects on API calls (`EmailBackfillClient` only allows one HTTPS GET redirect to `script.googleusercontent.com` with no secret headers).
- **On-device SMS filtering:** Historical scans check the sender before reading the body and apply the same outgoing-payment/sensitive-keyword filter as live capture.
- **Keep built APKs private:** `BACKEND_URL`, `API_KEY`, `EMAIL_BACKFILL_URL`, and `EMAIL_BACKFILL_SECRET` are compiled into `BuildConfig`—never distribute your personal APK publicly.
