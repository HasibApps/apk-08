package com.example.adapters.custom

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

/**
 * Universal Custom API Adapter supporting configurable HTTP methods, endpoints,
 * auth headers, JSON request templates, dot/bracket JSON path extraction, and SSE streaming.
 */
class CustomApiAdapter(
    private val okHttpProvider: OkHttpProvider
) : ProviderAdapter {

    private val jsonMediaType = "application/json; charset=utf-8".toMediaType()

    override fun capabilities(profile: ApiProfile): ProviderCapabilities {
        return ProviderCapabilities(
            supportsStreaming = profile.streamingEnabled && profile.customSupportStreaming,
            supportsImageInput = false,
            supportsImageGeneration = false,
            supportsModelFetch = false,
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

        if (attachments.any { it.type == AttachmentType.IMAGE }) {
            trySend(
                StreamChunk.Failed(
                    AiError(
                        AiErrorType.UNSUPPORTED_IMAGE_INPUT,
                        "Universal Custom API profiles send text and document text only.",
                        "Remove the image or switch to a multimodal OpenAI/Gemini/Anthropic profile."
                    )
                )
            )
            close()
            return@callbackFlow
        }

        val url = try {
            EndpointValidator.joinUrl(profile.baseUrl, profile.customEndpointPath)
        } catch (e: Exception) {
            trySend(StreamChunk.Failed(ApiErrorMapper.fromException(e, apiKey)))
            close()
            return@callbackFlow
        }

        val requestBodyString = buildRequestFromTemplate(profile, messages, systemPrompt, attachments)
        val method = profile.customHttpMethod.uppercase().ifBlank { "POST" }
        val reqBuilder = Request.Builder().url(url)

        val authHeader = profile.customAuthHeaderName.trim()
        if (authHeader.isNotEmpty() && apiKey.isNotBlank()) {
            val authVal = if (profile.customAuthPrefix.isNotEmpty()) {
                "${profile.customAuthPrefix}$apiKey"
            } else {
                apiKey
            }
            reqBuilder.header(authHeader, authVal)
        }
        reqBuilder.header("Content-Type", "application/json")
        okHttpProvider.applyCustomHeaders(reqBuilder, profile.customHeadersJson)

        when (method) {
            "GET" -> reqBuilder.get()
            "PUT" -> reqBuilder.put(requestBodyString.toRequestBody(jsonMediaType))
            else -> reqBuilder.post(requestBodyString.toRequestBody(jsonMediaType))
        }

        val shouldStream = profile.streamingEnabled && profile.customSupportStreaming
        val call = okHttpProvider.clientForProfile(profile, shouldStream).newCall(reqBuilder.build())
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
                trySend(StreamChunk.Failed(AiError(AiErrorType.EMPTY_RESPONSE, "Empty response from custom endpoint.")))
                close()
                return@callbackFlow
            }

            val contentType = response.header("Content-Type").orEmpty()
            val isSse = shouldStream && (contentType.contains("text/event-stream", ignoreCase = true) ||
                profile.customStreamJsonPath.isNotBlank())

            if (!isSse) {
                val raw = body.string()
                val extracted = extractJsonPath(raw, profile.customResponseJsonPath)
                if (extracted.isBlank()) {
                    trySend(
                        StreamChunk.Failed(
                            AiError(
                                AiErrorType.MALFORMED_JSON,
                                "Could not extract response at path '${profile.customResponseJsonPath}'.",
                                "Check the Response JSON Path in Universal Custom API settings."
                            )
                        )
                    )
                } else {
                    trySend(StreamChunk.Delta(extracted))
                    trySend(StreamChunk.Completed(extracted))
                }
                close()
                return@callbackFlow
            }

            val source = body.source()
            val fullFallback = StringBuilder()
            while (!source.exhausted()) {
                val line = source.readUtf8Line() ?: break
                if (line.isBlank()) continue
                if (line.startsWith("data:")) {
                    val data = line.removePrefix("data:").trim()
                    if (data == "[DONE]") break
                    val chunkText = extractJsonPath(data, profile.customStreamJsonPath)
                        .ifBlank { extractJsonPath(data, profile.customResponseJsonPath) }
                    if (chunkText.isNotEmpty()) {
                        accumulated.append(chunkText)
                        trySend(StreamChunk.Delta(chunkText))
                    }
                } else {
                    fullFallback.append(line)
                }
            }

            if (accumulated.isEmpty() && fullFallback.isNotEmpty()) {
                // Server ignored stream=true and returned regular JSON
                val extracted = extractJsonPath(fullFallback.toString(), profile.customResponseJsonPath)
                if (extracted.isNotEmpty()) {
                    accumulated.append(extracted)
                    trySend(StreamChunk.Delta(extracted))
                }
            }

            if (accumulated.isEmpty()) {
                trySend(StreamChunk.Failed(AiError(AiErrorType.EMPTY_RESPONSE, "Custom endpoint returned no text.")))
            } else {
                trySend(StreamChunk.Completed(accumulated.toString()))
            }
        } catch (e: Exception) {
            if (!call.isCanceled()) {
                Log.w("CustomApiAdapter", "Request failed: ${ApiErrorMapper.sanitize(e.message, apiKey)}")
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
            try {
                val url = EndpointValidator.joinUrl(profile.baseUrl, profile.customEndpointPath)
                val start = System.currentTimeMillis()
                val sampleMsg = listOf(
                    ChatMessage(
                        id = "test",
                        sessionId = "test",
                        role = MessageRole.USER,
                        content = "Hello"
                    )
                )
                val nonStreamProfile = profile.copy(streamingEnabled = false)
                val payload = buildRequestFromTemplate(nonStreamProfile, sampleMsg, "", emptyList())
                val reqBuilder = Request.Builder().url(url)
                val authHeader = profile.customAuthHeaderName.trim()
                if (authHeader.isNotEmpty() && apiKey.isNotBlank()) {
                    reqBuilder.header(authHeader, "${profile.customAuthPrefix}$apiKey")
                }
                reqBuilder.header("Content-Type", "application/json")
                okHttpProvider.applyCustomHeaders(reqBuilder, profile.customHeadersJson)
                if (profile.customHttpMethod.equals("GET", ignoreCase = true)) {
                    reqBuilder.get()
                } else {
                    reqBuilder.post(payload.toRequestBody(jsonMediaType))
                }
                val resp = okHttpProvider.clientForProfile(profile, false).newCall(reqBuilder.build()).execute()
                val latency = System.currentTimeMillis() - start
                val raw = resp.body?.string()
                if (resp.isSuccessful) {
                    resp.close()
                    val parsed = extractJsonPath(raw.orEmpty(), profile.customResponseJsonPath)
                    if (parsed.isNotBlank()) {
                        ConnectionTestResult(true, "Custom endpoint verified (${latency}ms).", latency)
                    } else {
                        ConnectionTestResult(
                            true,
                            "HTTP ${resp.code} OK, but JSON path '${profile.customResponseJsonPath}' matched empty.",
                            latency
                        )
                    }
                } else {
                    val err = ApiErrorMapper.fromHttpStatus(resp.code, raw, apiKey)
                    resp.close()
                    ConnectionTestResult(false, err.userMessage, latency)
                }
            } catch (e: Exception) {
                ConnectionTestResult(false, ApiErrorMapper.fromException(e, apiKey).userMessage)
            }
        }

    override suspend fun fetchModels(profile: ApiProfile, apiKey: String): Result<List<String>> =
        Result.failure(UnsupportedOperationException("Custom endpoints use manual model names."))

    override suspend fun generateImage(
        profile: ApiProfile,
        apiKey: String,
        prompt: String,
        model: String,
        aspectRatio: String
    ): Result<GeneratedImageResult> = Result.failure(
        UnsupportedOperationException("Image generation is not configured for Universal Custom API.")
    )

    fun buildRequestFromTemplate(
        profile: ApiProfile,
        messages: List<ChatMessage>,
        systemPrompt: String,
        attachments: List<AttachmentItem>
    ): String = Companion.buildRequestFromTemplate(profile, messages, systemPrompt, attachments)

    fun extractJsonPath(rawJson: String, path: String): String =
        Companion.extractJsonPath(rawJson, path)

    companion object {
        fun buildRequestFromTemplate(
            profile: ApiProfile,
            messages: List<ChatMessage>,
            systemPrompt: String,
            attachments: List<AttachmentItem>
        ): String {
            val msgArray = JSONArray()
            if (systemPrompt.isNotBlank()) {
                msgArray.put(JSONObject().put("role", "system").put("content", systemPrompt))
            }
            messages.forEachIndexed { idx, msg ->
                val role = when (msg.role) {
                    MessageRole.USER -> "user"
                    MessageRole.ASSISTANT -> "assistant"
                    MessageRole.SYSTEM -> "system"
                }
                val isLast = idx == messages.lastIndex
                val docTexts = (if (isLast) attachments else msg.attachments)
                    .filter { !it.extractedText.isNullOrBlank() }
                    .joinToString("\n\n") { "[${it.displayName}]\n${it.extractedText}" }
                val text = if (docTexts.isNotBlank()) "${msg.content}\n\n$docTexts" else msg.content
                msgArray.put(JSONObject().put("role", role).put("content", text))
            }

            val lastPrompt = messages.lastOrNull { it.role == MessageRole.USER }?.content.orEmpty()
            val template = profile.customRequestTemplate.ifBlank { ApiProfile.DEFAULT_CUSTOM_REQUEST_TEMPLATE }

            return template
                .replace("{{model}}", escapeJsonString(profile.modelName))
                .replace("{{prompt}}", escapeJsonString(lastPrompt))
                .replace("{{system}}", escapeJsonString(systemPrompt))
                .replace("{{messages}}", msgArray.toString())
                .replace("{{temperature}}", profile.temperature.toString())
                .replace("{{max_tokens}}", profile.maxOutputTokens.toString())
                .replace("{{stream}}", (profile.streamingEnabled && profile.customSupportStreaming).toString())
        }

        /**
         * Extracts text from nested JSON using dot/bracket notation such as:
         * "choices[0].message.content" or "candidates[0].content.parts[0].text"
         */
        fun extractJsonPath(rawJson: String, path: String): String {
            if (rawJson.isBlank() || path.isBlank()) return ""
            return try {
                var current: Any? = JSONObject(rawJson)
                val segments = path.split('.')
                for (seg in segments) {
                    if (current == null) return ""
                    val bracketStart = seg.indexOf('[')
                    if (bracketStart >= 0 && seg.endsWith("]")) {
                        val key = seg.substring(0, bracketStart)
                        val index = seg.substring(bracketStart + 1, seg.length - 1).toIntOrNull() ?: return ""
                        if (key.isNotEmpty() && current is JSONObject) {
                            current = current.opt(key)
                        }
                        current = if (current is JSONArray && index in 0 until current.length()) {
                            current.opt(index)
                        } else null
                    } else {
                        current = if (current is JSONObject) current.opt(seg) else null
                    }
                }
                when (current) {
                    null, JSONObject.NULL -> ""
                    else -> current.toString()
                }
            } catch (_: Exception) {
                ""
            }
        }

        private fun escapeJsonString(value: String): String {
            return JSONObject.quote(value).let {
                if (it.length >= 2) it.substring(1, it.length - 1) else it
            }
        }
    }
}
