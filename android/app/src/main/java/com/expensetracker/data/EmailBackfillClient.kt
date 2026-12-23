package com.expensetracker.data

import com.expensetracker.sms.SmsBackfillScanner
import com.expensetracker.sms.SmsScanSummary
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import okhttp3.Response
import org.json.JSONException
import org.json.JSONObject
import java.io.IOException
import java.time.LocalDate
import java.util.concurrent.TimeUnit

data class EmailBackfillResponse(
    val ok: Boolean,
    val totalMatched: Int = 0,
    val added: Int = 0,
    val matched: Int = 0,
    val alreadySaved: Int = 0,
    val skippedOrFailed: Int = 0,
    val lastError: String? = null,
    val error: String? = null,
) {
    fun toScanSummary(): SmsScanSummary = SmsScanSummary(
        totalMatched = totalMatched,
        added = added,
        matched = matched,
        alreadySaved = alreadySaved,
        skippedOrFailed = skippedOrFailed,
        lastError = lastError,
    )

    companion object {
        fun fromJson(json: JSONObject): EmailBackfillResponse {
            val ok = json.getBoolean("ok")
            return if (ok) {
                EmailBackfillResponse(
                    ok = true,
                    totalMatched = json.optInt("totalMatched", 0),
                    added = json.optInt("added", 0),
                    matched = json.optInt("matched", 0),
                    alreadySaved = json.optInt("alreadySaved", 0),
                    skippedOrFailed = json.optInt("skippedOrFailed", 0),
                    lastError = json.optNullableString("lastError"),
                )
            } else {
                EmailBackfillResponse(
                    ok = false,
                    error = json.optNullableString("error"),
                )
            }
        }
    }
}

/**
 * Synchronous OkHttp client for the Apps Script Gmail backfill Web App (email-worker/gmail-backfill.gs).
 * Call from Dispatchers.IO.
 */
class EmailBackfillClient(
    endpointUrl: String,
    private val secret: String,
    baseHttpClient: OkHttpClient = defaultHttpClient(),
) {
    private val endpointHttpUrl: HttpUrl = validateEndpointUrl(endpointUrl)
    // Always disable automatic redirects even if a caller passes a custom OkHttpClient.
    private val httpClient: OkHttpClient = baseHttpClient.newBuilder()
        .followRedirects(false)
        .followSslRedirects(false)
        .build()

    init {
        require(secret.isNotBlank()) { "Email backfill secret must not be blank" }
    }

    fun backfill(startDate: LocalDate, endDateInclusive: LocalDate): EmailBackfillResponse {
        val range = SmsBackfillScanner.validateDateRange(startDate, endDateInclusive)
        val payload = JSONObject()
            .put("secret", secret)
            .put("startDate", range.startDate.toString())
            .put("endDate", range.endDateInclusive.toString())

        val postRequest = Request.Builder()
            .url(endpointHttpUrl)
            .header("Accept", "application/json")
            .post(payload.toString().toRequestBody(JSON_MEDIA_TYPE))
            .build()

        val redirectUrl: HttpUrl = execute(postRequest).use { res ->
            if (res.code == 302) {
                validateRedirectUrl(res.header("Location"))
            } else {
                return parseResponse(res)
            }
        }

        // Apps Script ContentService replies with 302 to script.googleusercontent.com;
        // follow exactly one clean HTTPS GET with no secret headers or body.
        val getRequest = Request.Builder()
            .url(redirectUrl)
            .header("Accept", "application/json")
            .get()
            .build()

        return execute(getRequest).use { res ->
            parseResponse(res)
        }
    }

    private fun execute(request: Request): Response = try {
        httpClient.newCall(request).execute()
    } catch (e: IOException) {
        throw ApiException(
            statusCode = null,
            serverMessage = e.message,
            isRetryable = true,
            cause = e,
        )
    }

    private fun parseResponse(res: Response): EmailBackfillResponse {
        val rawBody = try {
            res.body.string()
        } catch (e: IOException) {
            throw ApiException(
                statusCode = res.code,
                serverMessage = e.message,
                isRetryable = true,
                cause = e,
            )
        }

        if (res.code != 200) {
            val serverError = try {
                JSONObject(rawBody).optNullableString("error")
            } catch (_: JSONException) {
                null
            }
            val isRetryable = res.code == 408 || res.code == 429 || res.code >= 500
            throw ApiException(
                statusCode = res.code,
                serverMessage = serverError,
                isRetryable = isRetryable,
            )
        }

        return try {
            EmailBackfillResponse.fromJson(JSONObject(rawBody))
        } catch (e: JSONException) {
            throw ApiException(
                statusCode = res.code,
                serverMessage = "Invalid JSON response",
                isRetryable = false,
                cause = e,
            )
        }
    }

    companion object {
        const val ALLOWED_REDIRECT_HOST = "script.googleusercontent.com"
        private val JSON_MEDIA_TYPE = "application/json; charset=utf-8".toMediaType()

        fun defaultHttpClient(base: OkHttpClient? = null): OkHttpClient =
            (base?.newBuilder() ?: OkHttpClient.Builder())
                .connectTimeout(15, TimeUnit.SECONDS)
                // Apps Script scans and posts matching receipts sequentially with a 450ms throttle.
                .readTimeout(180, TimeUnit.SECONDS)
                .writeTimeout(15, TimeUnit.SECONDS)
                .followRedirects(false)
                .followSslRedirects(false)
                .build()

        internal fun validateEndpointUrl(rawUrl: String): HttpUrl {
            val parsed = rawUrl.trim().toHttpUrlOrNull()
                ?: throw IllegalArgumentException("Invalid email backfill URL")
            val isHttps = parsed.scheme == "https"
            val isLocalhostHttp = parsed.scheme == "http" &&
                (parsed.host.equals("localhost", ignoreCase = true) || parsed.host == "127.0.0.1")
            if (!isHttps && !isLocalhostHttp) {
                throw IllegalArgumentException("Email backfill URL must use https://")
            }
            return parsed
        }

        internal fun validateRedirectUrl(rawLocation: String?): HttpUrl {
            val location = rawLocation?.trim().orEmpty()
            if (location.isEmpty()) {
                throw ApiException(
                    statusCode = 302,
                    serverMessage = "Redirect response missing Location header",
                    isRetryable = false,
                )
            }
            val parsed = location.toHttpUrlOrNull()
                ?: throw ApiException(
                    statusCode = 302,
                    serverMessage = "Invalid redirect Location URL",
                    isRetryable = false,
                )
            val allowed = parsed.scheme == "https" &&
                parsed.host.equals(ALLOWED_REDIRECT_HOST, ignoreCase = true) &&
                parsed.port == 443 &&
                parsed.username.isEmpty() &&
                parsed.password.isEmpty()
            if (!allowed) {
                throw ApiException(
                    statusCode = 302,
                    serverMessage = "Blocked redirect to untrusted URL (${parsed.scheme}://${parsed.host})",
                    isRetryable = false,
                )
            }
            return parsed
        }
    }
}
