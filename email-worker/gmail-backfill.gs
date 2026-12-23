/**
 * Expense Tracker — Historical Gmail Receipt Backfill (Google Apps Script)
 *
 * Searches Shopee, Lazada, and TikTok Shop receipt emails over a bounded date range
 * (max 31 days inclusive) and POSTs raw .eml payloads sequentially to POST /api/ingest/email.
 *
 * Required Script Properties (Project Settings -> Script Properties):
 *   - BACKEND_URL     : HTTPS base URL of your backend (e.g. https://your-app.onrender.com)
 *   - API_KEY         : Backend API_KEY (sent in x-api-key header)
 *   - BACKFILL_SECRET : Shared secret required by doPost(e) when triggered from the Android app
 */

const MAX_SCAN_DAYS = 31;
const THROTTLE_MS = 450;
const MAX_RAW_EMAIL_BYTES = 1800000;
const MAX_THREADS_PER_RUN = 500;
const DAY_MS = 24 * 60 * 60 * 1000;
const ISO_DATE_RE = /^\d{4}-\d{2}-\d{2}$/;

// Mirrors the Gmail filter in email-worker/README.md and backend Tier 1 allowlist.
const RECEIPT_QUERY =
  '((from:info@mail.shopee.ph subject:("Your order" "has been delivered" OR "Your payment has been confirmed")) ' +
  'OR (from:noreply@support.lazada.com.ph subject:"Order Being Processed") ' +
  'OR (from:no-reply@shop.tiktok.com subject:"Your order is confirmed!"))';

/**
 * Web App POST handler for in-app backtracking from Android.
 * Body JSON: { "secret": "...", "startDate": "YYYY-MM-DD", "endDate": "YYYY-MM-DD" }
 */
function doPost(e) {
  try {
    if (!e || !e.postData || !e.postData.contents) {
      return jsonResponse_({ ok: false, error: "Missing JSON request body" });
    }

    let payload;
    try {
      payload = JSON.parse(e.postData.contents);
    } catch (_) {
      return jsonResponse_({ ok: false, error: "Invalid JSON body" });
    }

    const props = PropertiesService.getScriptProperties();
    const expectedSecret = (props.getProperty("BACKFILL_SECRET") || "").trim();
    if (!expectedSecret) {
      return jsonResponse_({ ok: false, error: "BACKFILL_SECRET is not configured in Script Properties" });
    }

    const providedSecret = typeof payload.secret === "string" ? payload.secret.trim() : "";
    if (!timingSafeEqual_(providedSecret, expectedSecret)) {
      return jsonResponse_({ ok: false, error: "Unauthorized" });
    }

    const startDate = typeof payload.startDate === "string" ? payload.startDate.trim() : "";
    const endDate = typeof payload.endDate === "string" ? payload.endDate.trim() : "";
    const summary = runEmailBackfill_(startDate, endDate);
    return jsonResponse_({
      ok: true,
      totalMatched: summary.totalMatched,
      added: summary.added,
      matched: summary.matched,
      alreadySaved: summary.alreadySaved,
      skippedOrFailed: summary.skippedOrFailed,
      lastError: summary.lastError,
    });
  } catch (err) {
    return jsonResponse_({
      ok: false,
      error: err && err.message ? String(err.message) : "Unexpected backfill error",
    });
  }
}

/**
 * Optional manual runner for testing from the Apps Script editor.
 * Edit the dates below (YYYY-MM-DD, inclusive, max 31 days) and click Run.
 */
function runManualBackfill() {
  const startDate = "2026-11-01";
  const endDate = "2026-11-30";
  const summary = runEmailBackfill_(startDate, endDate);
  Logger.log(
    "Backfill %s to %s -> Added %s / Matched %s / Already saved %s / Skipped or Failed %s (total %s)%s",
    startDate,
    endDate,
    summary.added,
    summary.matched,
    summary.alreadySaved,
    summary.skippedOrFailed,
    summary.totalMatched,
    summary.lastError ? " | Last error: " + summary.lastError : "",
  );
  return summary;
}

/**
 * Scheduled runner for automatic $0 Gmail receipt capture without Cloudflare or a custom domain.
 * Scans yesterday + today in Asia/Manila so overnight receipts aren't missed.
 * Attach a time-driven trigger (Triggers -> Add Trigger -> runScheduledBackfill, hourly or daily).
 */
function runScheduledBackfill() {
  const now = new Date();
  const yesterday = new Date(now.getTime() - DAY_MS);
  const startDate = Utilities.formatDate(yesterday, "Asia/Manila", "yyyy-MM-dd");
  const endDate = Utilities.formatDate(now, "Asia/Manila", "yyyy-MM-dd");
  const summary = runEmailBackfill_(startDate, endDate);
  Logger.log(
    "Scheduled backfill %s to %s -> Added %s / Matched %s / Already saved %s / Skipped or Failed %s (total %s)%s",
    startDate,
    endDate,
    summary.added,
    summary.matched,
    summary.alreadySaved,
    summary.skippedOrFailed,
    summary.totalMatched,
    summary.lastError ? " | Last error: " + summary.lastError : "",
  );
  return summary;
}

function runEmailBackfill_(startDateStr, endDateStr) {
  const range = validateAndParseRange_(startDateStr, endDateStr);
  const config = loadBackendConfig_();
  const candidates = findMatchingMessages_(range);

  const summary = {
    totalMatched: candidates.length,
    added: 0,
    matched: 0,
    alreadySaved: 0,
    skippedOrFailed: 0,
    lastError: null,
  };

  for (let i = 0; i < candidates.length; i++) {
    if (i > 0 && THROTTLE_MS > 0) {
      Utilities.sleep(THROTTLE_MS);
    }

    const msg = candidates[i];
    const rawEmail = msg.getRawContent();
    if (!rawEmail || !rawEmail.trim()) {
      summary.skippedOrFailed++;
      continue;
    }

    const byteSize = Utilities.newBlob(rawEmail).getBytes().length;
    if (byteSize > MAX_RAW_EMAIL_BYTES) {
      summary.skippedOrFailed++;
      summary.lastError = "Skipped oversized email (" + byteSize + " bytes)";
      continue;
    }

    const res = postRawEmail_(config, rawEmail, msg.getDate().toISOString());
    if (res.authError) {
      summary.skippedOrFailed += candidates.length - i;
      summary.lastError = res.error;
      return summary;
    }
    if (res.error) {
      summary.skippedOrFailed++;
      summary.lastError = res.error;
      continue;
    }

    switch (res.outcome) {
      case "CREATED":
        summary.added++;
        break;
      case "MATCHED":
        summary.matched++;
        break;
      case "DUPLICATE":
        summary.alreadySaved++;
        break;
      case "IGNORED":
        summary.skippedOrFailed++;
        break;
      case "FAILED":
        summary.skippedOrFailed++;
        if (res.reason) summary.lastError = res.reason;
        break;
      default:
        summary.skippedOrFailed++;
        summary.lastError = "Unexpected backend outcome: " + String(res.outcome);
        break;
    }
  }

  return summary;
}

function validateAndParseRange_(startDateStr, endDateStr) {
  if (!ISO_DATE_RE.test(startDateStr) || !ISO_DATE_RE.test(endDateStr)) {
    throw new Error("Dates must use YYYY-MM-DD format.");
  }

  const startMs = new Date(startDateStr + "T00:00:00+08:00").getTime();
  const endDayStartMs = new Date(endDateStr + "T00:00:00+08:00").getTime();
  if (isNaN(startMs) || isNaN(endDayStartMs)) {
    throw new Error("Invalid calendar date.");
  }

  // Verify no calendar rollover (e.g. reject 2026-02-31).
  if (
    Utilities.formatDate(new Date(startMs), "Asia/Manila", "yyyy-MM-dd") !== startDateStr ||
    Utilities.formatDate(new Date(endDayStartMs), "Asia/Manila", "yyyy-MM-dd") !== endDateStr
  ) {
    throw new Error("Invalid calendar date.");
  }

  if (endDayStartMs < startMs) {
    throw new Error("Start date must be on or before end date.");
  }

  const inclusiveDays = Math.round((endDayStartMs - startMs) / DAY_MS) + 1;
  if (inclusiveDays > MAX_SCAN_DAYS) {
    throw new Error("Date range cannot exceed " + MAX_SCAN_DAYS + " days (selected " + inclusiveDays + " days).");
  }

  return {
    startMs: startMs,
    endExclusiveMs: endDayStartMs + DAY_MS,
    // Pad Gmail search by +/- 1 day to avoid Gmail search timezone boundary misses;
    // exact Asia/Manila bounds are enforced on msg.getDate() below.
    queryAfter: formatGmailDate_(new Date(startMs - DAY_MS)),
    queryBefore: formatGmailDate_(new Date(endDayStartMs + 2 * DAY_MS)),
  };
}

function loadBackendConfig_() {
  const props = PropertiesService.getScriptProperties();
  const backendUrl = (props.getProperty("BACKEND_URL") || "").trim().replace(/\/+$/, "");
  const apiKey = (props.getProperty("API_KEY") || "").trim();

  if (!backendUrl || !apiKey) {
    throw new Error("Missing BACKEND_URL or API_KEY in Script Properties.");
  }
  if (!/^https:\/\/[^/\s]+/i.test(backendUrl)) {
    throw new Error("BACKEND_URL must start with https://");
  }

  return {
    endpoint: backendUrl + "/api/ingest/email",
    apiKey: apiKey,
  };
}

function findMatchingMessages_(range) {
  const query = RECEIPT_QUERY + " after:" + range.queryAfter + " before:" + range.queryBefore;
  const matched = [];
  const seenIds = {};
  const batchSize = 100;

  for (let offset = 0; offset < MAX_THREADS_PER_RUN; offset += batchSize) {
    const threads = GmailApp.search(query, offset, batchSize);
    if (!threads.length) break;

    for (let t = 0; t < threads.length; t++) {
      const messages = threads[t].getMessages();
      for (let m = 0; m < messages.length; m++) {
        const msg = messages[m];
        const msgId = msg.getId();
        if (seenIds[msgId]) continue;
        const msgMs = msg.getDate().getTime();
        if (msgMs >= range.startMs && msgMs < range.endExclusiveMs) {
          seenIds[msgId] = true;
          matched.push(msg);
        }
      }
    }

    if (threads.length < batchSize) break;
  }

  matched.sort(function (a, b) {
    return a.getDate().getTime() - b.getDate().getTime();
  });
  return matched;
}

function postRawEmail_(config, rawEmail, receivedAtIso) {
  let response;
  try {
    response = UrlFetchApp.fetch(config.endpoint, {
      method: "post",
      contentType: "application/json",
      headers: {
        "x-api-key": config.apiKey,
        Accept: "application/json",
      },
      payload: JSON.stringify({
        rawEmail: rawEmail,
        receivedAt: receivedAtIso,
      }),
      followRedirects: false,
      muteHttpExceptions: true,
    });
  } catch (err) {
    return { error: err && err.message ? String(err.message) : "Network error" };
  }

  const code = response.getResponseCode();
  const body = response.getContentText() || "";

  if (code === 401 || code === 403) {
    return { authError: true, error: "Backend auth failed (HTTP " + code + ")" };
  }

  if (code !== 200 && code !== 201 && code !== 202) {
    return { error: "Backend HTTP " + code + ": " + body.slice(0, 200) };
  }

  try {
    const parsed = JSON.parse(body);
    return {
      outcome: parsed.outcome || null,
      reason: parsed.reason || null,
    };
  } catch (_) {
    return { error: "Invalid JSON from backend (HTTP " + code + ")" };
  }
}

function formatGmailDate_(date) {
  return Utilities.formatDate(date, "Asia/Manila", "yyyy/MM/dd");
}

function timingSafeEqual_(a, b) {
  if (typeof a !== "string" || typeof b !== "string") return false;
  let diff = a.length ^ b.length;
  const maxLen = Math.max(a.length, b.length);
  for (let i = 0; i < maxLen; i++) {
    const ca = i < a.length ? a.charCodeAt(i) : 0;
    const cb = i < b.length ? b.charCodeAt(i) : 0;
    diff |= ca ^ cb;
  }
  return diff === 0 && a.length > 0;
}

function jsonResponse_(obj) {
  return ContentService.createTextOutput(JSON.stringify(obj)).setMimeType(
    ContentService.MimeType.JSON,
  );
}
