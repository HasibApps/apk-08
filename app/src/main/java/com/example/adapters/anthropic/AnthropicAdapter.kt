package com.example.adapters.anthropic

import android.util.Log
import com.example.data.api.ApiErrorMapper
import com.example.data.api.EndpointValidator
import com.example.data.api.OkHttpProvider
import com.example.data.api.ProviderAdapter
import com.example.domain.models.AiError
import com.example.domain.models.AiErrorType
import com.example.domain.models.ApiProfile
import com.example.domain.models.AttachmentItem
import com.example.domain.models.AttachmentType
import com.example.domain.models.ChatMessage
import com.example.domain.models.ConnectionTestResult
import com.example.domain.models.GeneratedImageResult
import com.example.domain.models.MessageRole
import com.example.domain.models.ProviderCapabilities
import com.example.domain.models.StreamChunk
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.callbackFlow
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.withContext
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONArray
import org.json.JSONObject

class AnthropicAdapter(
    private val okHttpProvider: OkHttpProvider
) : ProviderAdapter {

    private val jsonMediaType = "application/json; charset=utf-8".toMediaType()

    override fun capabilities(profile: ApiProfile): ProviderCapabilities {
        return ProviderCapabilities(
            supportsStreaming = profile.streamingEnabled,
            supportsImageInput = true,
            supportsImageGeneration = false,
            supportsModelFetch = true,
            supportsRealtimeVoice = false
        )
    }

    override fun streamChat(
        profile: ApiProfile,
        apiKey: String,
        messages: List<ChatMessage>,
        systemPrompt: String,
        attachments: List<AttachmentItem>
    ): Flow<StreamChunk> = callbackFlow {
        if (!okHttpProvider.isNetworkAvailable()) {
            trySend(StreamChunk.Failed(AiError(AiErrorType.NETWORK_UNAVAILABLE, "No internet connection.")))
            close()
            return@callbackFlow
        }

        val endpoint = try {
            EndpointValidator.joinUrl(
                profile.baseUrl.ifBlank { profile.providerType.defaultBaseUrl },
                "/messages"
            )
        } catch (e: Exception) {
            trySend(StreamChunk.Failed(ApiErrorMapper.fromException(e, apiKey)))
            close()
            return@callbackFlow
        }

        val apiVersion = profile.apiVersion.ifBlank { "2023-06-01" }
        val payload = buildAnthropicPayload(profile, messages, systemPrompt, attachments)

        val reqBuilder = Request.Builder()
            .url(endpoint)
            .header("x-api-key", apiKey)
            .header("anthropic-version", apiVersion)
            .header("Content-Type", "application/json")
            .post(payload.toString().toRequestBody(jsonMediaType))
        okHttpProvider.applyCustomHeaders(reqBuilder, profile.customHeadersJson)

        val call = okHttpProvider.clientForProfile(profile, profile.streamingEnabled).newCall(reqBuilder.build())
        val accumulated = StringBuilder()

        try {
            val response = call.execute()
            if (!response.isSuccessful) {
                val errBody = response.body?.string()
                trySend(StreamChunk.Failed(ApiErrorMapper.fromHttpStatus(response.code, errBody, apiKey)))
                response.close()
                close()
                return@callbackFlow
            }

            val body = response.body
            if (body == null) {
                trySend(StreamChunk.Failed(AiError(AiErrorType.EMPTY_RESPONSE, "Empty response from Anthropic.")))
                close()
                return@callbackFlow
            }

            if (!profile.streamingEnabled) {
                val json = JSONObject(body.string())
                val text = extractAnthropicContent(json)
                if (text.isBlank()) {
                    trySend(StreamChunk.Failed(AiError(AiErrorType.EMPTY_RESPONSE, "Anthropic returned empty content.")))
                } else {
                    trySend(StreamChunk.Delta(text))
                    trySend(StreamChunk.Completed(text))
                }
                close()
                return@callbackFlow
            }

            val source = body.source()
            while (!source.exhausted()) {
                val line = source.readUtf8Line() ?: break
                if (!line.startsWith("data:")) continue
                val data = line.removePrefix("data:").trim()
                if (data.isBlank() || data == "[DONE]") continue
                try {
                    val json = JSONObject(data)
                    val type = json.optString("type")
                    if (type == "content_block_delta") {
                        val deltaText = json.optJSONObject("delta")?.optString("text").orEmpty()
                        if (deltaText.isNotEmpty()) {
                            accumulated.append(deltaText)
                            trySend(StreamChunk.Delta(deltaText))
                        }
                    } else if (type == "message_stop") {
                        break
                    }
                } catch (_: Exception) {
                    // Skip malformed SSE lines
                }
            }

            if (accumulated.isEmpty()) {
                trySend(StreamChunk.Failed(AiError(AiErrorType.EMPTY_RESPONSE, "Stream ended with no output.")))
            } else {
                trySend(StreamChunk.Completed(accumulated.toString()))
            }
        } catch (e: Exception) {
            if (!call.isCanceled()) {
                Log.w("AnthropicAdapter", "Request failed: ${ApiErrorMapper.sanitize(e.message, apiKey)}")
                if (accumulated.isNotEmpty()) {
                    trySend(StreamChunk.Completed(accumulated.toString()))
                } else {
                    trySend(StreamChunk.Failed(ApiErrorMapper.fromException(e, apiKey)))
                }
            }
        }
        awaitClose { call.cancel() }
    }.flowOn(Dispatchers.IO)

    override suspend fun testConnection(profile: ApiProfile, apiKey: String): ConnectionTestResult =
        withContext(Dispatchers.IO) {
            if (apiKey.isBlank()) return@withContext ConnectionTestResult(false, "API key is required.")
            val start = System.currentTimeMillis()
            val modelsRes = fetchModels(profile, apiKey)
            val latency = System.currentTimeMillis() - start
            if (modelsRes.isSuccess) {
                val models = modelsRes.getOrDefault(emptyList())
                ConnectionTestResult(
                    true,
                    "Connected to Anthropic (${models.size} models available).",
                    latency,
                    models.size
                )
            } else {
                ConnectionTestResult(
                    false,
                    modelsRes.exceptionOrNull()?.message ?: "Anthropic connection failed.",
                    latency,
                    0
                )
            }
        }

    override suspend fun fetchModels(profile: ApiProfile, apiKey: String): Result<List<String>> =
        withContext(Dispatchers.IO) {
            try {
                val url = EndpointValidator.joinUrl(
                    profile.baseUrl.ifBlank { profile.providerType.defaultBaseUrl },
                    "/models"
                )
                val req = Request.Builder()
                    .url(url)
                    .header("x-api-key", apiKey)
                    .header("anthropic-version", profile.apiVersion.ifBlank { "2023-06-01" })
                    .get()
                okHttpProvider.applyCustomHeaders(req, profile.customHeadersJson)
                val resp = okHttpProvider.clientForProfile(profile, false).newCall(req.build()).execute()
                val raw = resp.body?.string()
                if (!resp.isSuccessful || raw.isNullOrBlank()) {
                    val err = ApiErrorMapper.fromHttpStatus(resp.code, raw, apiKey)
                    resp.close()
                    return@withContext Result.failure(IllegalStateException(err.userMessage))
                }
                resp.close()
                val arr = JSONObject(raw).optJSONArray("data") ?: JSONArray()
                val models = buildList {
                    for (i in 0 until arr.length()) {
                        val id = arr.optJSONObject(i)?.optString("id").orEmpty()
                        if (id.isNotBlank()) add(id)
                    }
                }.sorted()
                Result.success(models)
            } catch (e: Exception) {
                Result.failure(IllegalStateException(ApiErrorMapper.fromException(e, apiKey).userMessage))
            }
        }

    override suspend fun generateImage(
        profile: ApiProfile,
        apiKey: String,
        prompt: String,
        model: String,
        aspectRatio: String
    ): Result<GeneratedImageResult> = Result.failure(
        UnsupportedOperationException("Anthropic Claude does not support image generation.")
    )

    private fun buildAnthropicPayload(
        profile: ApiProfile,
        messages: List<ChatMessage>,
        systemPrompt: String,
        currentAttachments: List<AttachmentItem>
    ): JSONObject {
        val msgArray = JSONArray()
        messages.forEachIndexed { index, msg ->
            if (msg.role == MessageRole.SYSTEM) return@forEachIndexed
            val role = if (msg.role == MessageRole.ASSISTANT) "assistant" else "user"
            val isLastUser = index == messages.lastIndex && msg.role == MessageRole.USER
            val atts = if (isLastUser && currentAttachments.isNotEmpty()) currentAttachments else msg.attachments
            val docText = atts.filter { it.type != AttachmentType.IMAGE && !it.extractedText.isNullOrBlank() }
                .joinToString("\n\n") { "[Attachment: ${it.displayName}]\n${it.extractedText}" }
            val fullText = if (docText.isNotBlank()) "${msg.content}\n\n$docText" else msg.content
            val images = atts.filter { it.type == AttachmentType.IMAGE && !it.base64Data.isNullOrBlank() }

            if (images.isNotEmpty()) {
                val blocks = JSONArray()
                images.forEach { img ->
                    blocks.put(
                        JSONObject()
                            .put("type", "image")
                            .put(
                                "source",
                                JSONObject()
                                    .put("type", "base64")
                                    .put("media_type", img.mimeType)
                                    .put("data", img.base64Data)
                            )
                    )
                }
                if (fullText.isNotBlank()) {
                    blocks.put(JSONObject().put("type", "text").put("text", fullText))
                }
                msgArray.put(JSONObject().put("role", role).put("content", blocks))
            } else {
                msgArray.put(JSONObject().put("role", role).put("content", fullText))
            }
        }

        return JSONObject().apply {
            put("model", profile.modelName.ifBlank { profile.providerType.defaultModel })
            put("messages", msgArray)
            if (systemPrompt.isNotBlank()) put("system", systemPrompt)
            put("max_tokens", profile.maxOutputTokens.coerceAtLeast(64))
            put("temperature", profile.temperature.toDouble())
            put("stream", profile.streamingEnabled)
        }
    }

    private fun extractAnthropicContent(json: JSONObject): String {
        val contentArr = json.optJSONArray("content") ?: return ""
        val sb = StringBuilder()
        for (i in 0 until contentArr.length()) {
            val item = contentArr.optJSONObject(i)
            if (item?.optString("type") == "text") {
                sb.append(item.optString("text"))
            }
        }
        return sb.toString()
    }
}
