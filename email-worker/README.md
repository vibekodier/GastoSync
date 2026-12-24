# Expense Tracker — Cloudflare Email Worker

> [!WARNING]
> **Personal & Portfolio Project — Use at Your Own Risk.** Built strictly for single-user self-hosting on your own Gmail account (not for public or multi-user distribution). Provided **"AS IS"** without warranty or liability—you are solely responsible for your own secrets, data, platform policy compliance, and local privacy laws.

Receives raw `.eml` emails from Cloudflare Email Routing (auto-forwarded by Gmail) and `POST`s them to the backend `POST /api/ingest/email` endpoint with `x-api-key`.

## 1. Deploy the Worker & Set Secrets

```bash
cd email-worker
npm install
npx wrangler login
npx wrangler secret put BACKEND_URL
npx wrangler secret put API_KEY
npx wrangler secret put ALLOWED_FORWARDER         # recommended: your Gmail address
npx wrangler secret put FORWARD_VERIFICATION_TO   # temporary: your verified Gmail address
npx wrangler deploy
```

- `BACKEND_URL`: HTTPS base URL of your backend (e.g. `https://your-app.onrender.com`, no `/api/...` suffix). Plain `http://` is rejected except for `localhost` / `127.0.0.1`.
- `API_KEY`: must match `API_KEY` on the backend.
- `ALLOWED_FORWARDER`: recommended; your Gmail address so the worker only accepts auto-forwarded mail from you (via `X-Forwarded-For` or Gmail's SRS envelope).
- `FORWARD_VERIFICATION_TO`: required only during Step 3 so the worker can forward Google's DKIM-verified confirmation email (`forwarding-noreply@google.com`) to your inbox.

## 2. Configure Cloudflare Email Routing

1. In Cloudflare Dashboard → your domain → **Email** → **Email Routing**.
2. Under **Destination addresses**, add and verify the Gmail address you set as `FORWARD_VERIFICATION_TO` (required before `message.forward()` will succeed).
3. Under **Routing rules** → **Create address**:
   - **Custom address**: use a hard-to-guess local-part (e.g. `exp-7f3k9m2q@yourdomain.com`)
   - **Action**: **Send to a Worker** → select `expense-tracker-email-worker`

## 3. Add & Verify Gmail Auto-Forwarding

1. Gmail → **Settings** → **See all settings** → **Forwarding and POP/IMAP** → **Add a forwarding address**.
2. Enter `expenses@yourdomain.com` and confirm.
3. Wait for Google's confirmation email (forwarded to your inbox by the worker) and click the confirmation link (or enter the confirmation code).
4. Leave **"Disable forwarding"** selected globally so only your filter below forwards emails.
5. Delete the temporary worker secret:

```bash
npx wrangler secret delete FORWARD_VERIFICATION_TO
```

## 4. Create the Gmail Filter

Gmail → **Settings** → **Filters and Blocked Addresses** → **Create a new filter** → paste into **Has the words**:

```text
(from:info@mail.shopee.ph subject:("Your order" "has been delivered" OR "Your payment has been confirmed")) OR (from:noreply@support.lazada.com.ph subject:"Order Being Processed") OR (from:no-reply@shop.tiktok.com subject:"Your order is confirmed!")
```

Click **Create filter** → check **Forward it to:** `expenses@yourdomain.com`.

> Do **not** use manual **Fwd:** — Gmail rewrites the `From` header and body when manually forwarding, which breaks the backend's Tier 1 sender/subject allowlist. Auto-forward filters preserve the original headers and MIME body.

## 5. Local Testing

Copy `.dev.vars.example` to `.dev.vars`, fill in local values, and run:

```bash
npm run dev
```

In another terminal, simulate an incoming email against Wrangler's local email handler:

```bash
curl -X POST "http://127.0.0.1:8787/cdn-cgi/handler/email?from=no-reply@shop.tiktok.com&to=expenses@example.com" \
  -H "Content-Type: text/plain" \
  --data-binary @sample.eml
```

## 6. Historical Gmail Backfill (Apps Script Web App)

Cloudflare Email Worker only receives **new** auto-forwarded emails and cannot query past Gmail messages. To backfill historical Shopee / Lazada / TikTok Shop receipts (max **31 days** per run) directly from the Android app without Google OAuth's 7-day token expiry:

1. Open [script.google.com](https://script.google.com) signed into your Gmail → **New project**.
2. Replace `Code.gs` with the contents of `email-worker/gmail-backfill.gs`.
3. Open **Project Settings → Script Properties** and add:
   - `BACKEND_URL`: your HTTPS Render backend URL (e.g. `https://your-app.onrender.com`, no `/api/...` suffix)
   - `API_KEY`: same `API_KEY` configured on your backend
   - `BACKFILL_SECRET`: a random secret string shared with your Android build
4. Click **Deploy → New deployment → Web app**:
   - **Execute as:** `Me`
   - **Who has access:** `Anyone` *(requests without a valid `BACKFILL_SECRET` are rejected with `Unauthorized`)*
   - Approve Google's permission prompt for your own account and copy the Web App URL (`https://script.google.com/macros/s/.../exec`).
5. Add `EMAIL_BACKFILL_URL` and `EMAIL_BACKFILL_SECRET` to `android/local.properties` and rebuild the APK (wired in Step 2b).
6. You can also test a month directly in the Apps Script editor by editing `startDate`/`endDate` in `runManualBackfill()` and clicking **Run**.

## 7. Scheduled Auto-Capture (Free Trigger — No Cloudflare or Domain Needed)

If you don't want to set up Cloudflare Email Routing or a custom domain, you can run `runScheduledBackfill()` on a free Google Apps Script time-driven trigger to automatically capture Shopee, Lazada, and TikTok Shop receipts:

1. In your Apps Script project (with `email-worker/gmail-backfill.gs` pasted in), set `BACKEND_URL` and `API_KEY` under **Project Settings → Script Properties**. *(You only need `BACKFILL_SECRET` and a Web App deployment if you also want manual in-app backfill from Android.)*
2. Click **Triggers** (alarm-clock icon in the left sidebar) → **Add Trigger**:
   - **Choose which function to run:** `runScheduledBackfill`
   - **Select event source:** `Time-driven`
   - **Select type of time based trigger:** `Hour timer` (e.g. **Every hour**) or `Day timer`
3. Save and approve the Gmail permission prompt. Each run scans yesterday + today (`Asia/Manila`) via `runEmailBackfill_`; duplicate emails are safely ignored by backend idempotency.
