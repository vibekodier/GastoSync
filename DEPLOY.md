# Expense Tracker — $0 Cloud Deploy Guide

> [!WARNING]
> **Personal & Portfolio Project — Use at Your Own Risk.** This deployment guide is for single-user self-hosting only (not public or Google Play distribution; `RECEIVE_SMS` / `READ_SMS` are restricted on Play Store). Provided **"AS IS"** without warranty or liability—you are solely responsible for your own secrets, hosting, data, platform compliance, and local privacy laws.

Deploys the backend on **Neon PostgreSQL ($0)** + **Render Free Docker Web Service ($0)**, wired to the **Cloudflare Email Worker ($0)** and the **Android APK**.

## 1. Generate `API_KEY`

Generate a 64-character hex secret (meets the backend's 32-char minimum). You will reuse this same value in Render, `email-worker`, and Android Settings:

```powershell
$bytes = New-Object byte[] 32
[System.Security.Cryptography.RandomNumberGenerator]::Create().GetBytes($bytes)
($bytes | ForEach-Object { $_.ToString("x2") }) -join ""
```

Keep it private—do not commit it to Git.

## 2. Create Neon PostgreSQL Database (`neon.tech`)

1. Sign up / log in at <https://neon.tech> and create a free project.
2. Pick region **AWS Singapore (`ap-southeast-1`)** to stay close to Render `singapore`.
3. Under **Connection Details**:
   - Select the **direct** connection string (toggle **Connection pooling** OFF—no `-pooler` in the host). A single-user app does not need PgBouncer, and `prisma migrate deploy` avoids advisory-lock issues on direct connections.
   - Ensure the query string uses `?sslmode=verify-full` (preferred over `?sslmode=require` so TLS stays strictly verified and `pg` v9 deprecation warnings stay silent).
   - Example shape:
     `postgresql://USER:PASSWORD@ep-example.ap-southeast-1.aws.neon.tech/neondb?sslmode=verify-full`
   - Do **not** add `uselibpqcompat=true`—the backend rejects it because it disables certificate verification in `pg`.

## 3. Deploy Backend on Render (`render.com`)

1. Push this repo to a **private** GitHub repository yourself (`git push`).
2. In Render Dashboard: **New +** → **Blueprint** → select your GitHub repo. Render automatically reads [render.yaml](render.yaml).
3. Enter the two prompted environment variables:
   - `DATABASE_URL`: your Neon direct URL with `?sslmode=verify-full`
   - `API_KEY`: the 64-char secret from Step 1
4. Click **Apply**.
   - Render builds `backend/Dockerfile`, runs `./node_modules/.bin/prisma migrate deploy` automatically on startup (creates `raw_events`, `transactions`, `transaction_items` in Neon), and starts Express on Render's injected `PORT`.
   - Wait until the service status is **Live** and Render's `/health` check passes.
5. Note your public URL: `https://<your-service>.onrender.com`.

> **Optional Tier 3 LLM fallback ($0 Google Gemini via AI Studio):** [render.yaml](render.yaml) pre-sets `LLM_API_URL` (`https://generativelanguage.googleapis.com/v1beta/openai/chat/completions`) and `LLM_MODEL` (`gemini-3.5-flash-lite`), leaving `LLM_API_KEY` empty so Tier 3 stays safely disabled until you add a key. To turn it on:
> 1. Create a free API key at <https://aistudio.google.com/apikey> (click **Create API key**, no billing required).
> 2. In Render → your service → **Environment**, set `LLM_API_KEY` to your `AIza...` key and click **Save Changes** (Render auto-redeploys).
> 3. Check Render logs for `API listening on port ... (Tier 3 LLM enabled)`.

## 4. Verify Live Deployment

Replace `<your-service>` and `<your-api-key>` with your real values:

```powershell
$base = "https://<your-service>.onrender.com"
$key  = "<your-api-key>"

curl.exe -i "$base/health"
curl.exe -i "$base/api/transactions"
curl.exe -i -H "x-api-key: $key" "$base/api/transactions"
```

Expected:
1. `200 OK` — `{"status":"ok"}`
2. `401 Unauthorized` — confirms API key auth is active
3. `200 OK` — `{"data":[],"nextCursor":null}` — confirms Neon TLS connection and `0001_init` migration succeeded

## 5. Wire `email-worker` & Android App

- **`email-worker`:** follow [email-worker/README.md](email-worker/README.md) with:
  - `BACKEND_URL`: `https://<your-service>.onrender.com` (no trailing `/api/...`)
  - `API_KEY`: the same 64-char secret from Step 1
- **Android APK:** add both lines to gitignored `android/local.properties` before building (`.\gradlew.bat assembleDebug`):
  ```properties
  BACKEND_URL=https://<your-service>.onrender.com
  API_KEY=<your-api-key>
  ```
  Both values are baked into `BuildConfig` at build time—no in-app setup required.

## Free-Tier Tradeoffs

- **Render free web service:** sleeps after ~15 min idle, with a ~30–60s cold start on the next request. Android `WorkManager` retries automatically. `email-worker` uses a 25s timeout (`REQUEST_TIMEOUT_MS = 25_000`), so the very first email to a sleeping instance may time out and throw—Cloudflare Email Routing will retry after Render wakes up.
- **Neon free tier:** scales to zero after ~5 min idle (~0.5–2s wake-up) with 0.5 GB storage.
- **Zero pre-deploy hook on Render free tier:** migrations run in the container `CMD` right before `exec node dist/server.js`.
