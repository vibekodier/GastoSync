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

object AppConfig {
    // Shared across workers and UI so OkHttp reuses one connection pool.
    val httpClient: OkHttpClient by lazy { ExpenseTrackerApiClient.defaultHttpClient() }

    fun read(): BackendConfig = BackendConfig(
        backendUrl = BuildConfig.BACKEND_URL.trim().trimEnd('/'),
        apiKey = BuildConfig.API_KEY.trim(),
    )

    fun createApiClient(): ExpenseTrackerApiClient? {
        val config = read()
        if (!config.isConfigured) return null
        return ExpenseTrackerApiClient(config.backendUrl, config.apiKey, httpClient)
    }
}
