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
    private const val KEY_API_KEY_LEGACY = "api_key"
    private const val KEY_API_KEY_ENC = "api_key_enc"
    private const val KEYSTORE_ALIAS = "expense_tracker_api_key_v1"

    // Shared across workers and UI so OkHttp reuses one connection pool.
    val httpClient: OkHttpClient by lazy { ExpenseTrackerApiClient.defaultHttpClient() }

    fun read(context: Context): BackendConfig {
        val prefs = context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        val storedUrl = prefs.getString(KEY_BACKEND_URL, null)
        val effectiveUrl = if (!storedUrl.isNullOrBlank()) storedUrl else BuildConfig.BACKEND_URL

        val encryptedKey = prefs.getString(KEY_API_KEY_ENC, null)
        val decryptedKey = if (!encryptedKey.isNullOrBlank()) {
            try {
                AesGcmCrypto.decrypt(AesGcmCrypto.getOrCreateKeystoreKey(KEYSTORE_ALIAS), encryptedKey)
            } catch (_: Exception) {
                null
            }
        } else {
            null
        }

        return BackendConfig(
            backendUrl = effectiveUrl.trim().trimEnd('/'),
            apiKey = decryptedKey?.trim().orEmpty(),
        )
    }

    fun save(context: Context, backendUrl: String, apiKey: String) {
        val prefs = context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        val trimmedKey = apiKey.trim()
        val editor = prefs.edit()
            .putString(KEY_BACKEND_URL, backendUrl.trim().trimEnd('/'))
            .remove(KEY_API_KEY_LEGACY)

        if (trimmedKey.isNotEmpty()) {
            val key = AesGcmCrypto.getOrCreateKeystoreKey(KEYSTORE_ALIAS)
            editor.putString(KEY_API_KEY_ENC, AesGcmCrypto.encrypt(key, trimmedKey))
        } else {
            editor.remove(KEY_API_KEY_ENC)
        }
        editor.apply()
    }

    fun createApiClient(context: Context): ExpenseTrackerApiClient? {
        val config = read(context)
        if (!config.isConfigured) return null
        return ExpenseTrackerApiClient(config.backendUrl, config.apiKey, httpClient)
    }
}
