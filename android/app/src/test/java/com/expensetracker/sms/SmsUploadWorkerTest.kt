package com.expensetracker.sms

import androidx.work.ListenableWorker
import com.expensetracker.data.ApiException
import org.junit.Assert.assertEquals
import org.junit.Test

class SmsUploadWorkerTest {
    @Test
    fun retriesOnRetryableErrorsUntilMaxAttempts() {
        val networkError = ApiException(statusCode = null, serverMessage = "timeout", isRetryable = true)
        val rateLimit = ApiException(statusCode = 429, serverMessage = "too many", isRetryable = true)
        val serverError = ApiException(statusCode = 503, serverMessage = "unavailable", isRetryable = true)

        assertEquals(ListenableWorker.Result.retry(), SmsUploadWorker.decideResultForException(0, networkError))
        assertEquals(ListenableWorker.Result.retry(), SmsUploadWorker.decideResultForException(3, rateLimit))
        assertEquals(
            ListenableWorker.Result.retry(),
            SmsUploadWorker.decideResultForException(SmsUploadWorker.MAX_ATTEMPTS - 1, serverError),
        )
        assertEquals(
            ListenableWorker.Result.failure(),
            SmsUploadWorker.decideResultForException(SmsUploadWorker.MAX_ATTEMPTS, serverError),
        )
    }

    @Test
    fun failsImmediatelyOnNonRetryableErrors() {
        val badRequest = ApiException(statusCode = 400, serverMessage = "invalid", isRetryable = false)
        val unauthorized = ApiException(statusCode = 401, serverMessage = "unauthorized", isRetryable = false)

        assertEquals(ListenableWorker.Result.failure(), SmsUploadWorker.decideResultForException(0, badRequest))
        assertEquals(ListenableWorker.Result.failure(), SmsUploadWorker.decideResultForException(0, unauthorized))
    }
}
