package com.expensetracker.sms

import android.content.Context
import androidx.work.BackoffPolicy
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.ExistingWorkPolicy
import androidx.work.NetworkType
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import androidx.work.workDataOf
import com.expensetracker.data.ApiException
import com.expensetracker.data.AppConfig
import com.expensetracker.data.ExpenseTrackerApiClient
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.util.concurrent.TimeUnit

class SmsUploadWorker(
    appContext: Context,
    params: WorkerParameters,
) : CoroutineWorker(appContext, params) {

    override suspend fun doWork(): Result {
        val rawSms = inputData.getString(KEY_RAW_SMS)
        val receivedAtIso = inputData.getString(KEY_RECEIVED_AT_ISO)
        val idempotencyKey = inputData.getString(KEY_IDEMPOTENCY_KEY)

        if (rawSms.isNullOrBlank() || receivedAtIso.isNullOrBlank() || idempotencyKey.isNullOrBlank()) {
            return Result.failure()
        }

        val config = AppConfig.read()
        if (!config.isConfigured) {
            // A build missing BuildConfig credentials will not succeed on retry.
            return Result.failure()
        }

        val client = try {
            ExpenseTrackerApiClient(config.backendUrl, config.apiKey, AppConfig.httpClient)
        } catch (_: IllegalArgumentException) {
            // Malformed backend URL will not succeed on retry.
            return Result.failure()
        }

        return withContext(Dispatchers.IO) {
            try {
                // Any returned IngestSmsResult (including 200 DUPLICATE / IGNORED and 202 FAILED) is terminal.
                client.ingestSms(rawSms, receivedAtIso, idempotencyKey)
                Result.success()
            } catch (e: ApiException) {
                decideResultForException(runAttemptCount, e)
            }
        }
    }

    companion object {
        const val KEY_RAW_SMS = "raw_sms"
        const val KEY_RECEIVED_AT_ISO = "received_at_iso"
        const val KEY_IDEMPOTENCY_KEY = "idempotency_key"
        const val WORK_TAG = "sms_upload"
        const val MAX_ATTEMPTS = 8

        internal fun decideResultForException(attemptCount: Int, error: ApiException): Result =
            if (error.isRetryable && attemptCount < MAX_ATTEMPTS) {
                Result.retry()
            } else {
                Result.failure()
            }

        fun enqueue(context: Context, rawSms: String, receivedAtMillis: Long) {
            val idempotencyKey = SmsFilter.buildIdempotencyKey(rawSms, receivedAtMillis)
            val receivedAtIso = SmsFilter.formatIsoUtc(receivedAtMillis)

            val request = OneTimeWorkRequestBuilder<SmsUploadWorker>()
                .setInputData(
                    workDataOf(
                        KEY_RAW_SMS to rawSms,
                        KEY_RECEIVED_AT_ISO to receivedAtIso,
                        KEY_IDEMPOTENCY_KEY to idempotencyKey,
                    ),
                )
                .setConstraints(
                    Constraints.Builder()
                        .setRequiredNetworkType(NetworkType.CONNECTED)
                        .build(),
                )
                .setBackoffCriteria(BackoffPolicy.EXPONENTIAL, 30, TimeUnit.SECONDS)
                .addTag(WORK_TAG)
                .build()

            WorkManager.getInstance(context.applicationContext)
                .enqueueUniqueWork(idempotencyKey, ExistingWorkPolicy.KEEP, request)
        }
    }
}
