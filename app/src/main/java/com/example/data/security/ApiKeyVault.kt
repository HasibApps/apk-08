package com.example.data.security

import android.content.Context
import android.content.SharedPreferences

/**
 * Encrypted credential vault storing user-owned API keys and proxy tokens.
 * Keys are encrypted via Android Keystore before hitting SharedPreferences and
 * are never persisted in Room databases or logged.
 */
class ApiKeyVault(
    context: Context,
    private val cryptoManager: KeystoreCryptoManager = KeystoreCryptoManager()
) {
    private val prefs: SharedPreferences =
        context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

    fun saveApiKey(profileId: String, rawApiKey: String) {
        val trimmed = rawApiKey.trim()
        if (trimmed.isEmpty()) {
            deleteApiKey(profileId)
            return
        }
        val encrypted = cryptoManager.encrypt(trimmed)
        prefs.edit().putString(keyForProfile(profileId), encrypted).apply()
    }

    fun getApiKey(profileId: String): String {
        val encrypted = prefs.getString(keyForProfile(profileId), null) ?: return ""
        return cryptoManager.decrypt(encrypted)
    }

    fun hasApiKey(profileId: String): Boolean {
        return !prefs.getString(keyForProfile(profileId), null).isNullOrEmpty()
    }

    fun getMaskedPreview(profileId: String): String {
        val raw = getApiKey(profileId)
        if (raw.isEmpty()) return ""
        return when {
            raw.length <= 8 -> "••••••••"
            else -> "${raw.take(4)}••••${raw.takeLast(4)}"
        }
    }

    fun deleteApiKey(profileId: String) {
        prefs.edit().remove(keyForProfile(profileId)).apply()
    }

    fun saveProxyToken(token: String) {
        if (token.isBlank()) {
            prefs.edit().remove(KEY_PROXY_TOKEN).apply()
        } else {
            prefs.edit().putString(KEY_PROXY_TOKEN, cryptoManager.encrypt(token.trim())).apply()
        }
    }

    fun getProxyToken(): String {
        val encrypted = prefs.getString(KEY_PROXY_TOKEN, null) ?: return ""
        return cryptoManager.decrypt(encrypted)
    }

    fun saveWebSearchApiKey(key: String) {
        if (key.isBlank()) {
            prefs.edit().remove(KEY_SEARCH_API_KEY).apply()
        } else {
            prefs.edit().putString(KEY_SEARCH_API_KEY, cryptoManager.encrypt(key.trim())).apply()
        }
    }

    fun getWebSearchApiKey(): String {
        val encrypted = prefs.getString(KEY_SEARCH_API_KEY, null) ?: return ""
        return cryptoManager.decrypt(encrypted)
    }

    fun clearAllCredentials() {
        prefs.edit().clear().apply()
    }

    private fun keyForProfile(profileId: String): String = "api_key_$profileId"

    companion object {
        private const val PREFS_NAME = "veax_secure_credential_vault"
        private const val KEY_PROXY_TOKEN = "proxy_auth_token"
        private const val KEY_SEARCH_API_KEY = "web_search_api_key"
    }
}
