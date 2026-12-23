package com.expensetracker.data

import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONException
import org.json.JSONObject
import java.io.IOException
import java.util.concurrent.TimeUnit

/**
 * Synchronous OkHttp client for the Expense Tracker backend API.
 * Call from Dispatchers.IO or a WorkManager CoroutineWorker.
 */
class ExpenseTrackerApiClient(
    baseUrl: String,
    private val apiKey: String,
    private val httpClient: OkHttpClient = defaultHttpClient(),
) {
    private val baseHttpUrl: HttpUrl = baseUrl.trim().trimEnd('/').toHttpUrlOrNull()
        ?: throw IllegalArgumentException("Invalid backend URL")

    init {
        require(apiKey.isNotBlank()) { "API key must not be blank" }
    }

    fun ingestSms(
        rawSms: String,
        receivedAtIso: String,
        idempotencyKey: String,
    ): IngestSmsResult {
        val url = baseHttpUrl.newBuilder()
            .addPathSegments("api/ingest/sms")
            .build()
        val payload = JSONObject()
            .put("rawSms", rawSms)
            .put("receivedAt", receivedAtIso)
            .put("idempotencyKey", idempotencyKey)
        val request = Request.Builder()
            .url(url)
            .post(payload.toString().toRequestBody(JSON_MEDIA_TYPE))
            .build()

        // 202 indicates FAILED parse persisted for review; accept it so WorkManager stops retrying.
        return IngestSmsResult.fromJson(executeJson(request, acceptedCodes = setOf(200, 201, 202)))
    }

    fun listTransactions(
        status: ReviewStatus? = null,
        fromIso: String? = null,
        toIso: String? = null,
        limit: Int = 50,
        cursor: String? = null,
    ): TransactionPageDto {
        require(limit in 1..100) { "limit must be between 1 and 100" }
        val url = baseHttpUrl.newBuilder()
            .addPathSegments("api/transactions")
            .apply {
                status?.let { addQueryParameter("status", it.name) }
                fromIso?.let { addQueryParameter("from", it) }
                toIso?.let { addQueryParameter("to", it) }
                addQueryParameter("limit", limit.toString())
                cursor?.let { addQueryParameter("cursor", it) }
            }
            .build()
        val request = Request.Builder()
            .url(url)
            .get()
            .build()

        return TransactionPageDto.fromJson(executeJson(request))
    }

    fun createTransaction(body: CreateTransactionRequest): TransactionDto {
        val url = baseHttpUrl.newBuilder()
            .addPathSegments("api/transactions")
            .build()
        val request = Request.Builder()
            .url(url)
            .post(body.toJson().toString().toRequestBody(JSON_MEDIA_TYPE))
            .build()

        return TransactionDto.fromJson(executeJson(request, acceptedCodes = setOf(201)))
    }

    fun patchTransaction(id: Int, patch: TransactionPatchRequest): TransactionDto {
        require(id > 0) { "id must be positive" }
        val url = baseHttpUrl.newBuilder()
            .addPathSegments("api/transactions")
            .addPathSegment(id.toString())
            .build()
        val request = Request.Builder()
            .url(url)
            .patch(patch.toJson().toString().toRequestBody(JSON_MEDIA_TYPE))
            .build()

        return TransactionDto.fromJson(executeJson(request))
    }

    fun deleteTransaction(id: Int) {
        require(id > 0) { "id must be positive" }
        val url = baseHttpUrl.newBuilder()
            .addPathSegments("api/transactions")
            .addPathSegment(id.toString())
            .build()
        val request = Request.Builder()
            .url(url)
            .delete()
            .build()

        executeRequest(request, acceptedCodes = setOf(200, 204))
    }

    fun getSummary(fromIso: String, toIso: String): SummaryDto {
        val url = baseHttpUrl.newBuilder()
            .addPathSegments("api/summary")
            .addQueryParameter("from", fromIso)
            .addQueryParameter("to", toIso)
            .build()
        val request = Request.Builder()
            .url(url)
            .get()
            .build()

        return SummaryDto.fromJson(executeJson(request))
    }

    private data class RawResponse(val statusCode: Int, val body: String)

    private fun executeJson(
        request: Request,
        acceptedCodes: Set<Int> = setOf(200),
    ): JSONObject {
        val res = executeRequest(request, acceptedCodes)
        return try {
            JSONObject(res.body)
        } catch (e: JSONException) {
            throw ApiException(
                statusCode = res.statusCode,
                serverMessage = "Invalid JSON response",
                isRetryable = false,
                cause = e,
            )
        }
    }

    private fun executeRequest(
        request: Request,
        acceptedCodes: Set<Int> = setOf(200),
    ): RawResponse {
        val signedRequest = request.newBuilder()
            .header("x-api-key", apiKey)
            .header("Accept", "application/json")
            .build()

        val response = try {
            httpClient.newCall(signedRequest).execute()
        } catch (e: IOException) {
            throw ApiException(
                statusCode = null,
                serverMessage = e.message,
                isRetryable = true,
                cause = e,
            )
        }

        return response.use { res ->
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

            if (res.code !in acceptedCodes) {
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

            RawResponse(statusCode = res.code, body = rawBody)
        }
    }

    companion object {
        private val JSON_MEDIA_TYPE = "application/json; charset=utf-8".toMediaType()

        fun defaultHttpClient(): OkHttpClient = OkHttpClient.Builder()
            .connectTimeout(15, TimeUnit.SECONDS)
            // Render free-tier cold starts can take up to ~40s
            .readTimeout(45, TimeUnit.SECONDS)
            .writeTimeout(15, TimeUnit.SECONDS)
            // Never forward x-api-key across 3xx redirects
            .followRedirects(false)
            .followSslRedirects(false)
            .build()
    }
}
