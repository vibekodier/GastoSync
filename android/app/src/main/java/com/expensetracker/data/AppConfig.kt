package com.expensetracker.data

import android.content.Context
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
    private const val PREFS_NAME = "expense_tracker_config"
    private const val KEY_BACKEND_URL = "backend_url"
    private const val KEY_API_KEY = "api_key"

    // Shared across workers and UI so OkHttp reuses one connection pool.
    val httpClient: OkHttpClient by lazy { ExpenseTrackerApiClient.defaultHttpClient() }

    fun read(context: Context): BackendConfig {
        val prefs = context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        val storedUrl = prefs.getString(KEY_BACKEND_URL, null)
        val storedKey = prefs.getString(KEY_API_KEY, null)

        val effectiveUrl = if (!storedUrl.isNullOrBlank()) storedUrl else BuildConfig.BACKEND_URL
        val effectiveKey = if (!storedKey.isNullOrBlank()) storedKey else BuildConfig.API_KEY

        return BackendConfig(
            backendUrl = effectiveUrl.trim().trimEnd('/'),
            apiKey = effectiveKey.trim(),
        )
    }

    fun save(context: Context, backendUrl: String, apiKey: String) {
        val prefs = context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        prefs.edit()
            .putString(KEY_BACKEND_URL, backendUrl.trim().trimEnd('/'))
            .putString(KEY_API_KEY, apiKey.trim())
            .apply()
    }

    fun createApiClient(context: Context): ExpenseTrackerApiClient? {
        val config = read(context)
        if (!config.isConfigured) return null
        return ExpenseTrackerApiClient(config.backendUrl, config.apiKey, httpClient)
    }
}
