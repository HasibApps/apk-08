package com.example.data.api

import com.example.domain.models.WebSource
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONObject
import java.util.concurrent.TimeUnit

/**
 * Optional Web Search service supporting user-configured search endpoints
 * (e.g., Tavily, Serper, or custom JSON search proxy).
 */
class WebSearchService {

    private val client = OkHttpClient.Builder()
        .connectTimeout(15, TimeUnit.SECONDS)
        .readTimeout(20, TimeUnit.SECONDS)
        .build()

    private val jsonType = "application/json; charset=utf-8".toMediaType()

    suspend fun search(
        query: String,
        endpointUrl: String,
        apiKey: String
    ): Result<List<WebSource>> = withContext(Dispatchers.IO) {
        if (endpointUrl.isBlank()) {
            return@withContext Result.failure(
                IllegalStateException("Web search endpoint is not configured in Settings.")
            )
        }
        try {
            val validUrl = EndpointValidator.validateHttpsUrl(endpointUrl)
            val payload = JSONObject().apply {
                put("query", query)
                put("q", query)
                put("max_results", 5)
            }
            val reqBuilder = Request.Builder()
                .url(validUrl)
                .header("Content-Type", "application/json")
                .post(payload.toString().toRequestBody(jsonType))
            if (apiKey.isNotBlank()) {
                reqBuilder.header("Authorization", "Bearer $apiKey")
                reqBuilder.header("X-API-KEY", apiKey)
            }
            val resp = client.newCall(reqBuilder.build()).execute()
            val raw = resp.body?.string()
            if (!resp.isSuccessful || raw.isNullOrBlank()) {
                val err = ApiErrorMapper.fromHttpStatus(resp.code, raw, apiKey)
                resp.close()
                return@withContext Result.failure(IllegalStateException(err.userMessage))
            }
            resp.close()
            val json = JSONObject(raw)
            val arr = json.optJSONArray("results")
                ?: json.optJSONArray("organic")
                ?: json.optJSONArray("items")
            val sources = buildList {
                if (arr != null) {
                    for (i in 0 until arr.length().coerceAtMost(5)) {
                        val obj = arr.optJSONObject(i) ?: continue
                        val title = obj.optString("title").ifBlank { obj.optString("name", "Web Result") }
                        val link = obj.optString("url").ifBlank { obj.optString("link") }
                        val snippet = obj.optString("content")
                            .ifBlank { obj.optString("snippet") }
                            .ifBlank { obj.optString("description") }
                        if (link.isNotBlank()) {
                            add(WebSource(title = title, url = link, snippet = snippet.take(280)))
                        }
                    }
                }
            }
            Result.success(sources)
        } catch (e: Exception) {
            Result.failure(IllegalStateException(ApiErrorMapper.fromException(e, apiKey).userMessage))
        }
    }
}
