package com.expensetracker.data

import com.expensetracker.BuildConfig
import okhttp3.OkHttpClient

data class BackendConfig(
    val backendUrl: String,
    val apiKey: String,
) {
    val isConfigured: Boolean
        get() = backendUrl.isNotBlank() && apiKey.isNotBlank()
}

data class EmailBackfillConfig(
    val url: String,
    val secret: String,
) {
    val isConfigured: Boolean
        get() = url.isNotBlank() && secret.isNotBlank()
}

object AppConfig {
    // Shared across workers and UI so OkHttp reuses one connection pool.
    val httpClient: OkHttpClient by lazy { ExpenseTrackerApiClient.defaultHttpClient() }
    val emailBackfillHttpClient: OkHttpClient by lazy {
        EmailBackfillClient.defaultHttpClient(httpClient)
    }

    fun read(): BackendConfig = BackendConfig(
        backendUrl = BuildConfig.BACKEND_URL.trim().trimEnd('/'),
        apiKey = BuildConfig.API_KEY.trim(),
    )

    fun readEmailBackfill(): EmailBackfillConfig = EmailBackfillConfig(
        url = BuildConfig.EMAIL_BACKFILL_URL.trim(),
        secret = BuildConfig.EMAIL_BACKFILL_SECRET.trim(),
    )

    fun createApiClient(): ExpenseTrackerApiClient? {
        val config = read()
        if (!config.isConfigured) return null
        return ExpenseTrackerApiClient(config.backendUrl, config.apiKey, httpClient)
    }

    fun createEmailBackfillClient(): EmailBackfillClient? {
        val config = readEmailBackfill()
        if (!config.isConfigured) return null
        return EmailBackfillClient(config.url, config.secret, emailBackfillHttpClient)
    }
}
