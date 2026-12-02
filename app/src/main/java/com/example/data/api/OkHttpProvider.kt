package com.example.data.api

import android.content.Context
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import com.example.domain.models.ApiProfile
import okhttp3.Headers
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONObject
import java.net.URI
import java.util.concurrent.TimeUnit

object EndpointValidator {
    fun validateHttpsUrl(rawUrl: String): String {
        val trimmed = rawUrl.trim().trimEnd('/')
        require(trimmed.isNotEmpty()) { "Base URL cannot be empty." }
        val uri = try {
            URI(trimmed)
        } catch (_: Exception) {
            throw IllegalArgumentException("Invalid Base URL format.")
        }
        require(uri.scheme?.equals("https", ignoreCase = true) == true) {
            "Only secure HTTPS endpoints (https://) are permitted."
        }
        require(!uri.host.isNullOrBlank()) { "Base URL must contain a valid hostname." }
        return trimmed
    }

    fun joinUrl(baseUrl: String, path: String): String {
        val cleanBase = validateHttpsUrl(baseUrl)
        val cleanPath = path.trim()
        if (cleanPath.isEmpty()) return cleanBase
        return if (cleanPath.startsWith("https://", ignoreCase = true)) {
            validateHttpsUrl(cleanPath)
        } else {
            val normalizedPath = if (cleanPath.startsWith("/")) cleanPath else "/$cleanPath"
            "$cleanBase$normalizedPath"
        }
    }
}

class OkHttpProvider(private val context: Context) {

    private val baseClient: OkHttpClient = OkHttpClient.Builder()
        .retryOnConnectionFailure(true)
        .followRedirects(false)
        .followSslRedirects(false)
        .connectTimeout(20, TimeUnit.SECONDS)
        .readTimeout(60, TimeUnit.SECONDS)
        .writeTimeout(30, TimeUnit.SECONDS)
        .build()

    fun clientForProfile(profile: ApiProfile, isStreaming: Boolean = false): OkHttpClient {
        val timeout = profile.timeoutSeconds.coerceIn(10, 300).toLong()
        return baseClient.newBuilder()
            .connectTimeout(timeout.coerceAtMost(30), TimeUnit.SECONDS)
            .readTimeout(if (isStreaming) timeout * 2 else timeout, TimeUnit.SECONDS)
            .writeTimeout(timeout, TimeUnit.SECONDS)
            .build()
    }

    fun isNetworkAvailable(): Boolean {
        val cm = context.getSystemService(Context.CONNECTIVITY_SERVICE) as? ConnectivityManager ?: return true
        val network = cm.activeNetwork ?: return false
        val caps = cm.getNetworkCapabilities(network) ?: return false
        return caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)
    }

    fun applyCustomHeaders(builder: Request.Builder, customHeadersJson: String) {
        if (customHeadersJson.isBlank()) return
        try {
            val obj = JSONObject(customHeadersJson)
            val keys = obj.keys()
            while (keys.hasNext()) {
                val key = keys.next().trim()
                val value = obj.optString(key, "").trim()
                if (key.isNotEmpty() && value.isNotEmpty() &&
                    !key.equals("Host", ignoreCase = true)
                ) {
                    builder.header(key, value)
                }
            }
        } catch (_: Exception) {
            // Ignore malformed optional custom headers JSON cleanly
        }
    }

    fun buildSafeHeaders(vararg pairs: Pair<String, String>): Headers {
        val b = Headers.Builder()
        for ((k, v) in pairs) {
            if (k.isNotBlank() && v.isNotBlank()) b.add(k, v)
        }
        return b.build()
    }
}
