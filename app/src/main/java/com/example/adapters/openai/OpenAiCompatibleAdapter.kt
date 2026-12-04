package com.example.adapters.openai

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
import com.example.domain.models.ProviderType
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

class OpenAiCompatibleAdapter(
    private val context: Context,
    private val okHttpProvider: OkHttpProvider
) : ProviderAdapter {

    private val jsonMediaType = "application/json; charset=utf-8".toMediaType()

    override fun capabilities(profile: ApiProfile): ProviderCapabilities {
        val modelLower = profile.modelName.lowercase()
        val imageInput = profile.providerType.supportsImageInput &&
            !(modelLower.contains("deepseek") && !modelLower.contains("vl")) &&
            !modelLower.contains("o1-mini")
        val imageGen = profile.providerType == ProviderType.OPENAI ||
            modelLower.contains("dall-e") ||
            modelLower.contains("gpt-image")
        return ProviderCapabilities(
            supportsStreaming = profile.streamingEnabled,
            supportsImageInput = imageInput,
            supportsImageGeneration = imageGen,
            supportsModelFetch = true,
            supportsRealtimeVoice = profile.providerType == ProviderType.OPENAI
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
        val isResponsesApi = profile.providerType == ProviderType.OPENAI_RESPONSES
        val effectiveBase = GeminiModelNormalizer.normalizeOpenAiBaseUrl(
            profile.baseUrl.ifBlank { profile.providerType.defaultBaseUrl }
        )
        val endpoint = try {
            EndpointValidator.joinUrl(
                effectiveBase,
                if (isResponsesApi) "/responses" else "/chat/completions"
            )
        } catch (e: Exception) {
            trySend(StreamChunk.Failed(ApiErrorMapper.fromException(e, apiKey)))
            close()
            return@callbackFlow
        }

        val hasUnsupportedImages = attachments.any { it.type == AttachmentType.IMAGE } &&
            !capabilities(profile).supportsImageInput
        if (hasUnsupportedImages) {
            trySend(
                StreamChunk.Failed(
                    AiError(
                        AiErrorType.UNSUPPORTED_IMAGE_INPUT,
                        "${profile.providerType.displayName} (${profile.modelName}) does not support image attachments.",
                        "Remove the image or switch to a vision-capable model such as GPT-4o or Gemini."
                    )
                )
            )
            close()
            return@callbackFlow
        }

        val payload = if (isResponsesApi) {
            buildResponsesPayload(profile, messages, systemPrompt, attachments)
        } else {
            buildChatCompletionsPayload(profile, messages, systemPrompt, attachments)
        }

        val reqBuilder = Request.Builder()
            .url(endpoint)
            .header("Authorization", "Bearer $apiKey")
            .header("Content-Type", "application/json")
            .post(payload.toString().toRequestBody(jsonMediaType))

        if (profile.providerType == ProviderType.OPENROUTER) {
            reqBuilder.header("HTTP-Referer", "https://veax.ai.app")
            reqBuilder.header("X-Title", "Veax AI")
        }
        okHttpProvider.applyCustomHeaders(reqBuilder, profile.customHeadersJson)

        val client = okHttpProvider.clientForProfile(profile, profile.streamingEnabled)
        val call = client.newCall(reqBuilder.build())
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
                trySend(StreamChunk.Failed(AiError(AiErrorType.EMPTY_RESPONSE, "Empty response from provider.")))
                close()
                return@callbackFlow
            }

            if (!profile.streamingEnabled) {
                val text = body.string()
                val extracted = if (isResponsesApi) parseResponsesNonStream(text) else parseChatCompletionsNonStream(text)
                if (extracted.isBlank()) {
                    trySend(StreamChunk.Failed(AiError(AiErrorType.EMPTY_RESPONSE, "Provider returned an empty response.")))
                } else {
                    trySend(StreamChunk.Delta(extracted))
                    trySend(StreamChunk.Completed(extracted))
                }
                close()
                return@callbackFlow
            }

            val source = body.source()
            while (!source.exhausted()) {
                val line = source.readUtf8Line() ?: break
                if (line.isBlank()) continue
                if (!line.startsWith("data:")) continue
                val data = line.removePrefix("data:").trim()
                if (data == "[DONE]") break
                try {
                    val json = JSONObject(data)
                    val delta = if (isResponsesApi) {
                        val type = json.optString("type")
                        if (type == "response.output_text.delta") json.optString("delta") else ""
                    } else {
                        val choices = json.optJSONArray("choices")
                        val first = choices?.optJSONObject(0)
                        val deltaObj = first?.optJSONObject("delta")
                        deltaObj?.optString("content").orEmpty()
                    }
                    if (delta.isNotEmpty()) {
                        accumulated.append(delta)
                        trySend(StreamChunk.Delta(delta))
                    }
                } catch (_: Exception) {
                    // Ignore partial or heartbeat JSON lines in SSE
                }
            }

            if (accumulated.isEmpty()) {
                trySend(StreamChunk.Failed(AiError(AiErrorType.EMPTY_RESPONSE, "Stream ended with no output text.")))
            } else {
                trySend(StreamChunk.Completed(accumulated.toString()))
            }
        } catch (e: Exception) {
            if (!call.isCanceled()) {
                Log.w("OpenAiAdapter", "Request failed: ${ApiErrorMapper.sanitize(e.message, apiKey)}")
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
            if (apiKey.isBlank()) {
                return@withContext ConnectionTestResult(false, "API key is required.")
            }
            val start = System.currentTimeMillis()
            val effectiveBase = GeminiModelNormalizer.normalizeOpenAiBaseUrl(
                profile.baseUrl.ifBlank { profile.providerType.defaultBaseUrl }
            )
            val effectiveModel = effectiveChatModel(profile, effectiveBase)
            val modelsRes = fetchModels(profile, apiKey)
            val modelsCount = modelsRes.getOrDefault(emptyList()).size

            try {
                val isResponsesApi = profile.providerType == ProviderType.OPENAI_RESPONSES
                val url = EndpointValidator.joinUrl(
                    effectiveBase,
                    if (isResponsesApi) "/responses" else "/chat/completions"
                )
                val body = if (isResponsesApi) {
                    JSONObject().apply {
                        put("model", effectiveModel)
                        put("max_output_tokens", 16)
                        put("stream", false)
                        put("input", JSONArray().put(JSONObject().put("role", "user").put("content", "Hi")))
                    }
                } else {
                    JSONObject().apply {
                        put("model", effectiveModel)
                        put("max_tokens", 16)
                        put("stream", false)
                        put("messages", JSONArray().put(JSONObject().put("role", "user").put("content", "Hi")))
                    }
                }
                val req = Request.Builder()
                    .url(url)
                    .header("Authorization", "Bearer $apiKey")
                    .post(body.toString().toRequestBody(jsonMediaType))
                if (profile.providerType == ProviderType.OPENROUTER) {
                    req.header("HTTP-Referer", "https://veax.ai.app")
                    req.header("X-Title", "Veax AI")
                }
                okHttpProvider.applyCustomHeaders(req, profile.customHeadersJson)
                val resp = okHttpProvider.clientForProfile(profile, false).newCall(req.build()).execute()
                val latency = System.currentTimeMillis() - start
                if (resp.isSuccessful) {
                    resp.close()
                    ConnectionTestResult(
                        isSuccess = true,
                        message = "Connected to ${profile.providerType.displayName} ($effectiveModel, ${latency}ms).",
                        latencyMs = latency,
                        detectedModelsCount = modelsCount
                    )
                } else {
                    val err = ApiErrorMapper.fromHttpStatus(resp.code, resp.body?.string(), apiKey)
                    resp.close()
                    val detail = if (err.actionHint.isNotBlank()) "${err.userMessage} ${err.actionHint}" else err.userMessage
                    ConnectionTestResult(false, detail, latency, modelsCount)
                }
            } catch (e: Exception) {
                val err = ApiErrorMapper.fromException(e, apiKey)
                ConnectionTestResult(false, err.userMessage)
            }
        }

    override suspend fun fetchModels(profile: ApiProfile, apiKey: String): Result<List<String>> =
        withContext(Dispatchers.IO) {
            try {
                val effectiveBase = GeminiModelNormalizer.normalizeOpenAiBaseUrl(
                    profile.baseUrl.ifBlank { profile.providerType.defaultBaseUrl }
                )
                val url = EndpointValidator.joinUrl(effectiveBase, "/models")
                val req = Request.Builder()
                    .url(url)
                    .header("Authorization", "Bearer $apiKey")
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
                val json = JSONObject(raw)
                val data = json.optJSONArray("data") ?: JSONArray()
                val rawModels = buildList {
                    for (i in 0 until data.length()) {
                        val id = data.optJSONObject(i)?.optString("id").orEmpty()
                        if (id.isNotBlank()) add(id)
                    }
                }.sorted()
                val models = if (effectiveBase.contains("generativelanguage.googleapis.com", ignoreCase = true)) {
                    GeminiModelNormalizer.filterFetchedGeminiModels(rawModels)
                } else {
                    rawModels
                }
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
    ): Result<GeneratedImageResult> = withContext(Dispatchers.IO) {
        try {
            val url = EndpointValidator.joinUrl(
                profile.baseUrl.ifBlank { profile.providerType.defaultBaseUrl },
                "/images/generations"
            )
            val size = when (aspectRatio) {
                "16:9", "3:2" -> "1792x1024"
                "9:16", "2:3" -> "1024x1792"
                else -> "1024x1024"
            }
            val chosenModel = model.ifBlank { "dall-e-3" }
            val payload = JSONObject().apply {
                put("model", chosenModel)
                put("prompt", prompt)
                put("n", 1)
                put("size", size)
                if (chosenModel.contains("dall-e")) {
                    put("response_format", "b64_json")
                }
            }
            val req = Request.Builder()
                .url(url)
                .header("Authorization", "Bearer $apiKey")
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
            val first = json.optJSONArray("data")?.optJSONObject(0)
                ?: return@withContext Result.failure(IllegalStateException("No image returned by provider."))
            val revised = first.optString("revised_prompt", "")
            val b64 = first.optString("b64_json", "")
            val imageUrl = first.optString("url", "")
            val filePath = if (b64.isNotBlank()) {
                saveBase64Image(b64)
            } else if (imageUrl.isNotBlank()) {
                downloadImageToLocal(imageUrl)
            } else {
                return@withContext Result.failure(IllegalStateException("Provider returned empty image payload."))
            }
            Result.success(GeneratedImageResult(filePath, revised))
        } catch (e: Exception) {
            Result.failure(IllegalStateException(ApiErrorMapper.fromException(e, apiKey).userMessage))
        }
    }

    private fun saveBase64Image(b64: String): String {
        val bytes = Base64.decode(b64, Base64.DEFAULT)
        val bitmap = BitmapFactory.decodeByteArray(bytes, 0, bytes.size)
            ?: throw IllegalStateException("Failed to decode generated image.")
        val dir = File(context.filesDir, "generated").apply { mkdirs() }
        val file = File(dir, "veax_img_${UUID.randomUUID()}.png")
        FileOutputStream(file).use { out ->
            bitmap.compress(Bitmap.CompressFormat.PNG, 100, out)
        }
        return file.absolutePath
    }

    private fun downloadImageToLocal(url: String): String {
        val validated = EndpointValidator.validateHttpsUrl(url)
        val req = Request.Builder().url(validated).get().build()
        val resp = okHttpProvider.clientForProfile(
            ApiProfile("img", "img", ProviderType.OPENAI, validated, ""),
            false
        ).newCall(req).execute()
        val bytes = resp.body?.bytes() ?: throw IllegalStateException("Failed to download image.")
        resp.close()
        val dir = File(context.filesDir, "generated").apply { mkdirs() }
        val file = File(dir, "veax_img_${UUID.randomUUID()}.png")
        FileOutputStream(file).use { it.write(bytes) }
        return file.absolutePath
    }

    private fun buildChatCompletionsPayload(
        profile: ApiProfile,
        messages: List<ChatMessage>,
        systemPrompt: String,
        currentAttachments: List<AttachmentItem>
    ): JSONObject {
        val msgArray = JSONArray()
        if (systemPrompt.isNotBlank()) {
            msgArray.put(JSONObject().put("role", "system").put("content", systemPrompt))
        }
        messages.forEachIndexed { index, msg ->
            val roleStr = when (msg.role) {
                MessageRole.USER -> "user"
                MessageRole.ASSISTANT -> "assistant"
                MessageRole.SYSTEM -> "system"
            }
            val isLastUser = index == messages.lastIndex && msg.role == MessageRole.USER
            val atts = if (isLastUser && currentAttachments.isNotEmpty()) currentAttachments else msg.attachments
            val docTexts = atts.filter { it.type != AttachmentType.IMAGE && !it.extractedText.isNullOrBlank() }
                .joinToString("\n\n") { "[Attachment: ${it.displayName}]\n${it.extractedText}" }
            val fullText = if (docTexts.isNotBlank()) "${msg.content}\n\n$docTexts" else msg.content
            val images = atts.filter { it.type == AttachmentType.IMAGE && !it.base64Data.isNullOrBlank() }

            if (images.isNotEmpty()) {
                val parts = JSONArray()
                if (fullText.isNotBlank()) {
                    parts.put(JSONObject().put("type", "text").put("text", fullText))
                }
                images.forEach { img ->
                    parts.put(
                        JSONObject()
                            .put("type", "image_url")
                            .put(
                                "image_url",
                                JSONObject().put("url", "data:${img.mimeType};base64,${img.base64Data}")
                            )
                    )
                }
                msgArray.put(JSONObject().put("role", roleStr).put("content", parts))
            } else {
                msgArray.put(JSONObject().put("role", roleStr).put("content", fullText))
            }
        }
        return JSONObject().apply {
            put("model", effectiveChatModel(profile, profile.baseUrl))
            put("messages", msgArray)
            put("temperature", profile.temperature.toDouble())
            put("max_tokens", profile.maxOutputTokens)
            put("stream", profile.streamingEnabled)
        }
    }

    private fun effectiveChatModel(profile: ApiProfile, baseUrl: String): String {
        val raw = profile.modelName.ifBlank { profile.providerType.defaultModel }
        val isGeminiEndpoint = baseUrl.contains("generativelanguage.googleapis.com", ignoreCase = true) ||
            raw.contains("gemini", ignoreCase = true)
        return if (isGeminiEndpoint) GeminiModelNormalizer.normalizeChatModel(raw) else raw
    }

    private fun buildResponsesPayload(
        profile: ApiProfile,
        messages: List<ChatMessage>,
        systemPrompt: String,
        currentAttachments: List<AttachmentItem>
    ): JSONObject {
        val inputArray = JSONArray()
        messages.forEachIndexed { index, msg ->
            val roleStr = when (msg.role) {
                MessageRole.USER -> "user"
                MessageRole.ASSISTANT -> "assistant"
                MessageRole.SYSTEM -> "system"
            }
            val isLastUser = index == messages.lastIndex && msg.role == MessageRole.USER
            val atts = if (isLastUser && currentAttachments.isNotEmpty()) currentAttachments else msg.attachments
            val docTexts = atts.filter { it.type != AttachmentType.IMAGE && !it.extractedText.isNullOrBlank() }
                .joinToString("\n\n") { "[Attachment: ${it.displayName}]\n${it.extractedText}" }
            val fullText = if (docTexts.isNotBlank()) "${msg.content}\n\n$docTexts" else msg.content
            val images = atts.filter { it.type == AttachmentType.IMAGE && !it.base64Data.isNullOrBlank() }
            val contentParts = JSONArray()
            if (fullText.isNotBlank()) {
                contentParts.put(JSONObject().put("type", "input_text").put("text", fullText))
            }
            images.forEach { img ->
                contentParts.put(
                    JSONObject()
                        .put("type", "input_image")
                        .put("image_url", "data:${img.mimeType};base64,${img.base64Data}")
                )
            }
            inputArray.put(JSONObject().put("role", roleStr).put("content", contentParts))
        }
        return JSONObject().apply {
            put("model", effectiveChatModel(profile, profile.baseUrl))
            put("input", inputArray)
            if (systemPrompt.isNotBlank()) put("instructions", systemPrompt)
            put("temperature", profile.temperature.toDouble())
            put("max_output_tokens", profile.maxOutputTokens)
            put("stream", profile.streamingEnabled)
        }
    }

    private fun parseChatCompletionsNonStream(raw: String): String {
        val json = JSONObject(raw)
        return json.optJSONArray("choices")
            ?.optJSONObject(0)
            ?.optJSONObject("message")
            ?.optString("content")
            .orEmpty()
    }

    private fun parseResponsesNonStream(raw: String): String {
        val json = JSONObject(raw)
        val direct = json.optString("output_text", "")
        if (direct.isNotBlank()) return direct
        val output = json.optJSONArray("output") ?: return ""
        val sb = StringBuilder()
        for (i in 0 until output.length()) {
            val contentArr = output.optJSONObject(i)?.optJSONArray("content") ?: continue
            for (j in 0 until contentArr.length()) {
                val text = contentArr.optJSONObject(j)?.optString("text").orEmpty()
                if (text.isNotEmpty()) sb.append(text)
            }
        }
        return sb.toString()
    }
}
