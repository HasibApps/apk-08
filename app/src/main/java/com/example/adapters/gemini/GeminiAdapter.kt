package com.example.adapters.gemini

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.util.Base64
import android.util.Log
import com.example.data.api.ApiErrorMapper
import com.example.data.api.EndpointValidator
import com.example.data.api.GeminiModelNormalizer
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
import java.io.File
import java.io.FileOutputStream
import java.util.UUID

class GeminiAdapter(
    private val context: Context,
    private val okHttpProvider: OkHttpProvider
) : ProviderAdapter {

    private val jsonMediaType = "application/json; charset=utf-8".toMediaType()

    override fun capabilities(profile: ApiProfile): ProviderCapabilities {
        return ProviderCapabilities(
            supportsStreaming = profile.streamingEnabled,
            supportsImageInput = true,
            supportsImageGeneration = true,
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

        val model = GeminiModelNormalizer.normalizeChatModel(
            profile.modelName.ifBlank { profile.providerType.defaultModel }
        )
        val action = if (profile.streamingEnabled) "streamGenerateContent?alt=sse" else "generateContent"
        val base = GeminiModelNormalizer.normalizeGeminiRestBaseUrl(
            profile.baseUrl.ifBlank { profile.providerType.defaultBaseUrl }
        )
        val endpoint = try {
            EndpointValidator.joinUrl(
                base,
                "/models/$model:$action"
            )
        } catch (e: Exception) {
            trySend(StreamChunk.Failed(ApiErrorMapper.fromException(e, apiKey)))
            close()
            return@callbackFlow
        }

        val payload = buildGeminiPayload(profile, messages, systemPrompt, attachments)
        val reqBuilder = Request.Builder()
            .url(endpoint)
            .header("x-goog-api-key", apiKey)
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
                trySend(StreamChunk.Failed(AiError(AiErrorType.EMPTY_RESPONSE, "Empty response from Gemini.")))
                close()
                return@callbackFlow
            }

            if (!profile.streamingEnabled) {
                val text = extractTextFromGeminiJson(JSONObject(body.string()))
                if (text.isBlank()) {
                    trySend(StreamChunk.Failed(AiError(AiErrorType.EMPTY_RESPONSE, "Gemini returned an empty response.")))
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
                    val delta = extractTextFromGeminiJson(JSONObject(data))
                    if (delta.isNotEmpty()) {
                        accumulated.append(delta)
                        trySend(StreamChunk.Delta(delta))
                    }
                } catch (_: Exception) {
                    // Skip incomplete chunks
                }
            }
            if (accumulated.isEmpty()) {
                trySend(StreamChunk.Failed(AiError(AiErrorType.EMPTY_RESPONSE, "Stream ended with no generated text.")))
            } else {
                trySend(StreamChunk.Completed(accumulated.toString()))
            }
        } catch (e: Exception) {
            if (!call.isCanceled()) {
                Log.w("GeminiAdapter", "Request failed: ${ApiErrorMapper.sanitize(e.message, apiKey)}")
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
            val model = GeminiModelNormalizer.normalizeChatModel(
                profile.modelName.ifBlank { profile.providerType.defaultModel }
            )
            val base = GeminiModelNormalizer.normalizeGeminiRestBaseUrl(
                profile.baseUrl.ifBlank { profile.providerType.defaultBaseUrl }
            )
            val modelsCount = fetchModels(profile, apiKey).getOrDefault(emptyList()).size
            try {
                val url = EndpointValidator.joinUrl(base, "/models/$model:generateContent")
                val payload = JSONObject().apply {
                    put(
                        "contents",
                        JSONArray().put(
                            JSONObject().put("role", "user").put(
                                "parts",
                                JSONArray().put(JSONObject().put("text", "Hi"))
                            )
                        )
                    )
                    put("generationConfig", JSONObject().put("maxOutputTokens", 16))
                }
                val req = Request.Builder()
                    .url(url)
                    .header("x-goog-api-key", apiKey)
                    .post(payload.toString().toRequestBody(jsonMediaType))
                okHttpProvider.applyCustomHeaders(req, profile.customHeadersJson)
                val resp = okHttpProvider.clientForProfile(profile, false).newCall(req.build()).execute()
                val latency = System.currentTimeMillis() - start
                if (resp.isSuccessful) {
                    resp.close()
                    ConnectionTestResult(
                        true,
                        "Connected to Google Gemini ($model, ${latency}ms).",
                        latency,
                        modelsCount
                    )
                } else {
                    val err = ApiErrorMapper.fromHttpStatus(resp.code, resp.body?.string(), apiKey)
                    resp.close()
                    val detail = if (err.actionHint.isNotBlank()) "${err.userMessage} ${err.actionHint}" else err.userMessage
                    ConnectionTestResult(false, detail, latency, modelsCount)
                }
            } catch (e: Exception) {
                ConnectionTestResult(false, ApiErrorMapper.fromException(e, apiKey).userMessage)
            }
        }

    override suspend fun fetchModels(profile: ApiProfile, apiKey: String): Result<List<String>> =
        withContext(Dispatchers.IO) {
            try {
                val base = GeminiModelNormalizer.normalizeGeminiRestBaseUrl(
                    profile.baseUrl.ifBlank { profile.providerType.defaultBaseUrl }
                )
                val url = EndpointValidator.joinUrl(base, "/models")
                val req = Request.Builder()
                    .url(url)
                    .header("x-goog-api-key", apiKey)
                    .get()
                okHttpProvider.applyCustomHeaders(req, profile.customHeadersJson)
                val response = okHttpProvider.clientForProfile(profile, false).newCall(req.build()).execute()
                val raw = response.body?.string()
                if (!response.isSuccessful || raw.isNullOrBlank()) {
                    val err = ApiErrorMapper.fromHttpStatus(response.code, raw, apiKey)
                    response.close()
                    return@withContext Result.failure(IllegalStateException(err.userMessage))
                }
                response.close()
                val arr = JSONObject(raw).optJSONArray("models") ?: JSONArray()
                val rawModels = buildList {
                    for (i in 0 until arr.length()) {
                        val name = arr.optJSONObject(i)?.optString("name").orEmpty()
                        if (name.isNotBlank()) add(name)
                    }
                }.sorted()
                Result.success(GeminiModelNormalizer.filterFetchedGeminiModels(rawModels))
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
    ): Result<GeneratedImageResult> = withContext(Dispatchers.IO) {
        try {
            val chosenModel = GeminiModelNormalizer.normalizeImageModel(model)
            val base = GeminiModelNormalizer.normalizeGeminiRestBaseUrl(
                profile.baseUrl.ifBlank { profile.providerType.defaultBaseUrl }
            )
            val isImagen = chosenModel.contains("imagen", ignoreCase = true)
            val url = if (isImagen) {
                EndpointValidator.joinUrl(base, "/models/$chosenModel:predict")
            } else {
                EndpointValidator.joinUrl(base, "/models/$chosenModel:generateContent")
            }

            val payload = if (isImagen) {
                JSONObject().apply {
                    put("instances", JSONArray().put(JSONObject().put("prompt", prompt)))
                    put(
                        "parameters",
                        JSONObject()
                            .put("sampleCount", 1)
                            .put("aspectRatio", aspectRatio)
                    )
                }
            } else {
                JSONObject().apply {
                    put(
                        "contents",
                        JSONArray().put(
                            JSONObject().put(
                                "parts",
                                JSONArray().put(
                                    JSONObject().put("text", "$prompt (Aspect ratio: $aspectRatio)")
                                )
                            )
                        )
                    )
                    put(
                        "generationConfig",
                        JSONObject().put("responseModalities", JSONArray().put("TEXT").put("IMAGE"))
                    )
                }
            }

            val req = Request.Builder()
                .url(url)
                .header("x-goog-api-key", apiKey)
                .post(payload.toString().toRequestBody(jsonMediaType))
            okHttpProvider.applyCustomHeaders(req, profile.customHeadersJson)
            val resp = okHttpProvider.clientForProfile(profile, false).newCall(req.build()).execute()
            val raw = resp.body?.string()
            if (!resp.isSuccessful || raw.isNullOrBlank()) {
                val err = ApiErrorMapper.fromHttpStatus(resp.code, raw, apiKey)
                resp.close()
                return@withContext Result.failure(IllegalStateException(err.userMessage))
            }
            resp.close()
            val json = JSONObject(raw)
            val b64 = if (isImagen) {
                json.optJSONArray("predictions")?.optJSONObject(0)?.optString("bytesBase64Encoded").orEmpty()
            } else {
                extractImageBase64FromGeminiJson(json)
            }
            if (b64.isBlank()) {
                return@withContext Result.failure(
                    IllegalStateException("Selected Gemini model did not return an image. Choose an image-capable model.")
                )
            }
            val bytes = Base64.decode(b64, Base64.DEFAULT)
            val bitmap = BitmapFactory.decodeByteArray(bytes, 0, bytes.size)
                ?: return@withContext Result.failure(IllegalStateException("Failed to decode generated image."))
            val dir = File(context.filesDir, "generated").apply { mkdirs() }
            val file = File(dir, "veax_gemini_${UUID.randomUUID()}.png")
            FileOutputStream(file).use { bitmap.compress(Bitmap.CompressFormat.PNG, 100, it) }
            Result.success(GeneratedImageResult(file.absolutePath, prompt))
        } catch (e: Exception) {
            Result.failure(IllegalStateException(ApiErrorMapper.fromException(e, apiKey).userMessage))
        }
    }

    private fun buildGeminiPayload(
        profile: ApiProfile,
        messages: List<ChatMessage>,
        systemPrompt: String,
        currentAttachments: List<AttachmentItem>
    ): JSONObject {
        val contents = JSONArray()
        messages.forEachIndexed { index, msg ->
            if (msg.role == MessageRole.SYSTEM) return@forEachIndexed
            val role = if (msg.role == MessageRole.ASSISTANT) "model" else "user"
            val parts = JSONArray()
            val isLastUser = index == messages.lastIndex && msg.role == MessageRole.USER
            val atts = if (isLastUser && currentAttachments.isNotEmpty()) currentAttachments else msg.attachments
            val docText = atts.filter { it.type != AttachmentType.IMAGE && !it.extractedText.isNullOrBlank() }
                .joinToString("\n\n") { "[Attachment: ${it.displayName}]\n${it.extractedText}" }
            val combined = if (docText.isNotBlank()) "${msg.content}\n\n$docText" else msg.content
            if (combined.isNotBlank()) {
                parts.put(JSONObject().put("text", combined))
            }
            atts.filter { it.type == AttachmentType.IMAGE && !it.base64Data.isNullOrBlank() }.forEach { img ->
                parts.put(
                    JSONObject().put(
                        "inlineData",
                        JSONObject()
                            .put("mimeType", img.mimeType)
                            .put("data", img.base64Data)
                    )
                )
            }
            contents.put(JSONObject().put("role", role).put("parts", parts))
        }

        return JSONObject().apply {
            put("contents", contents)
            if (systemPrompt.isNotBlank()) {
                put(
                    "systemInstruction",
                    JSONObject().put("parts", JSONArray().put(JSONObject().put("text", systemPrompt)))
                )
            }
            put(
                "generationConfig",
                JSONObject()
                    .put("temperature", profile.temperature.toDouble())
                    .put("maxOutputTokens", profile.maxOutputTokens)
            )
        }
    }

    private fun extractTextFromGeminiJson(json: JSONObject): String {
        val parts = json.optJSONArray("candidates")
            ?.optJSONObject(0)
            ?.optJSONObject("content")
            ?.optJSONArray("parts") ?: return ""
        val sb = StringBuilder()
        for (i in 0 until parts.length()) {
            val t = parts.optJSONObject(i)?.optString("text").orEmpty()
            if (t.isNotEmpty()) sb.append(t)
        }
        return sb.toString()
    }

    private fun extractImageBase64FromGeminiJson(json: JSONObject): String {
        val parts = json.optJSONArray("candidates")
            ?.optJSONObject(0)
            ?.optJSONObject("content")
            ?.optJSONArray("parts") ?: return ""
        for (i in 0 until parts.length()) {
            val inline = parts.optJSONObject(i)?.optJSONObject("inlineData")
                ?: parts.optJSONObject(i)?.optJSONObject("inline_data")
            val data = inline?.optString("data").orEmpty()
            if (data.isNotBlank()) return data
        }
        return ""
    }

    private fun normalizeModelName(name: String): String = name.trim().removePrefix("models/")
}
