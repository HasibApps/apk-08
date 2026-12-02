package com.example.adapters.gemini

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.util.Base64
import android.util.Log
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
import com.google.firebase.Firebase
import com.google.firebase.ai.GenerativeModel
import com.google.firebase.ai.ai
import com.google.firebase.ai.type.AspectRatio
import com.google.firebase.ai.type.Content
import com.google.firebase.ai.type.ImageConfig
import com.google.firebase.ai.type.ImagePart
import com.google.firebase.ai.type.ImageSize
import com.google.firebase.ai.type.QuotaExceededException
import com.google.firebase.ai.type.ResponseModality
import com.google.firebase.ai.type.content
import com.google.firebase.ai.type.generationConfig
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout
import java.io.File
import java.io.FileOutputStream
import java.util.UUID

private const val TAG = "FirebaseAiLogicAdapter"

class FirebaseAiLogicAdapter(
    private val context: Context,
    private val okHttpProvider: OkHttpProvider
) : ProviderAdapter {

    private val defaultChatModel by lazy {
        Firebase.ai.generativeModel(DEFAULT_TEXT_MODEL)
    }

    private val defaultImageModel by lazy {
        Firebase.ai.generativeModel(
            modelName = DEFAULT_IMAGE_MODEL,
            generationConfig = generationConfig {
                responseModalities = listOf(ResponseModality.IMAGE)
            }
        )
    }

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
    ): Flow<StreamChunk> = flow {
        if (!okHttpProvider.isNetworkAvailable()) {
            emit(StreamChunk.Failed(AiError(AiErrorType.NETWORK_UNAVAILABLE, "No internet connection.")))
            return@flow
        }

        val modelName = GeminiModelNormalizer.normalizeChatModel(profile.modelName, DEFAULT_TEXT_MODEL)
        val model = buildChatModel(profile, modelName, systemPrompt)
        val contents = buildContents(messages, attachments)
        if (contents.isEmpty()) {
            emit(StreamChunk.Failed(AiError(AiErrorType.EMPTY_RESPONSE, "Prompt cannot be empty.")))
            return@flow
        }

        val timeoutMs = (profile.timeoutSeconds.coerceIn(30, 120)) * 1000L
        val accumulated = StringBuilder()

        try {
            if (profile.streamingEnabled) {
                withTimeout(timeoutMs) {
                    model.generateContentStream(contents).collect { chunk ->
                        val delta = chunk.text.orEmpty()
                        if (delta.isNotEmpty()) {
                            accumulated.append(delta)
                            emit(StreamChunk.Delta(delta))
                        }
                    }
                }
                if (accumulated.isBlank()) {
                    emit(StreamChunk.Failed(AiError(AiErrorType.EMPTY_RESPONSE, "Gemini returned an empty response.")))
                } else {
                    emit(StreamChunk.Completed(accumulated.toString()))
                }
            } else {
                val response = withTimeout(timeoutMs) {
                    model.generateContent(contents)
                }
                val text = response.text.orEmpty()
                if (text.isBlank()) {
                    emit(StreamChunk.Failed(AiError(AiErrorType.EMPTY_RESPONSE, "Gemini returned an empty response.")))
                } else {
                    emit(StreamChunk.Delta(text))
                    emit(StreamChunk.Completed(text))
                }
            }
        } catch (e: TimeoutCancellationException) {
            Log.e(TAG, "Firebase AI chat request timed out", e)
            if (accumulated.isNotEmpty()) {
                emit(StreamChunk.Completed(accumulated.toString()))
            } else {
                emit(
                    StreamChunk.Failed(
                        AiError(
                            AiErrorType.TIMEOUT,
                            "Gemini request timed out after ${timeoutMs / 1000} seconds. Please try again."
                        )
                    )
                )
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: QuotaExceededException) {
            Log.e(TAG, "Firebase AI quota exceeded", e)
            emit(
                StreamChunk.Failed(
                    AiError(
                        AiErrorType.RATE_LIMIT,
                        e.localizedMessage ?: "Gemini quota exceeded. Please try again later."
                    )
                )
            )
        } catch (e: Exception) {
            Log.e(TAG, "Firebase AI generation failed", e)
            if (accumulated.isNotEmpty()) {
                emit(StreamChunk.Completed(accumulated.toString()))
            } else {
                emit(
                    StreamChunk.Failed(
                        AiError(
                            AiErrorType.UNKNOWN,
                            e.localizedMessage ?: "Gemini request failed."
                        )
                    )
                )
            }
        }
    }.flowOn(Dispatchers.IO)

    override suspend fun testConnection(profile: ApiProfile, apiKey: String): ConnectionTestResult =
        withContext(Dispatchers.IO) {
            if (!okHttpProvider.isNetworkAvailable()) {
                return@withContext ConnectionTestResult(false, "No internet connection.")
            }
            val start = System.currentTimeMillis()
            try {
                val modelName = GeminiModelNormalizer.normalizeChatModel(profile.modelName, DEFAULT_TEXT_MODEL)
                val model = if (modelName == DEFAULT_TEXT_MODEL) {
                    defaultChatModel
                } else {
                    Firebase.ai.generativeModel(modelName)
                }
                val response = withTimeout(30_000L) {
                    model.generateContent("Reply with OK.")
                }
                val latency = System.currentTimeMillis() - start
                val reply = response.text.orEmpty().trim()
                if (reply.isNotEmpty()) {
                    ConnectionTestResult(
                        isSuccess = true,
                        message = "Connected to Firebase AI Logic ($modelName).",
                        latencyMs = latency,
                        detectedModelsCount = SUPPORTED_MODELS.size
                    )
                } else {
                    ConnectionTestResult(
                        isSuccess = false,
                        message = "Firebase AI returned an empty response.",
                        latencyMs = latency
                    )
                }
            } catch (e: TimeoutCancellationException) {
                Log.e(TAG, "Connection test timed out", e)
                ConnectionTestResult(false, "Connection test timed out after 30 seconds.")
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.e(TAG, "Firebase AI connection test failed", e)
                ConnectionTestResult(false, e.localizedMessage ?: "Firebase AI connection failed.")
            }
        }

    override suspend fun fetchModels(profile: ApiProfile, apiKey: String): Result<List<String>> =
        Result.success(SUPPORTED_MODELS)

    override suspend fun generateImage(
        profile: ApiProfile,
        apiKey: String,
        prompt: String,
        model: String,
        aspectRatio: String
    ): Result<GeneratedImageResult> = withContext(Dispatchers.IO) {
        if (!okHttpProvider.isNetworkAvailable()) {
            return@withContext Result.failure(IllegalStateException("No internet connection."))
        }
        try {
            val chosenModel = GeminiModelNormalizer.normalizeImageModel(model, DEFAULT_IMAGE_MODEL)
            val imageModel = buildImageModel(chosenModel, aspectRatio)
            val response = withTimeout(60_000L) {
                imageModel.generateContent(prompt)
            }
            val bitmap = response.candidates.firstOrNull()
                ?.content?.parts?.filterIsInstance<ImagePart>()
                ?.firstOrNull()?.image
                ?: return@withContext Result.failure(
                    IllegalStateException("No image was returned by the model ($chosenModel).")
                )

            val dir = File(context.filesDir, "generated").apply { mkdirs() }
            val file = File(dir, "veax_firebase_gemini_${UUID.randomUUID()}.png")
            FileOutputStream(file).use { bitmap.compress(Bitmap.CompressFormat.PNG, 100, it) }
            Result.success(GeneratedImageResult(file.absolutePath, prompt))
        } catch (e: TimeoutCancellationException) {
            Log.e(TAG, "Image generation timed out", e)
            Result.failure(IllegalStateException("Image generation timed out after 60 seconds."))
        } catch (e: QuotaExceededException) {
            Log.e(TAG, "Image generation quota exceeded", e)
            Result.failure(IllegalStateException("Rate limit or quota exceeded. Please try again later."))
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.e(TAG, "Image generation failed", e)
            Result.failure(IllegalStateException(e.localizedMessage ?: "Image generation failed."))
        }
    }

    private fun buildChatModel(
        profile: ApiProfile,
        modelName: String,
        systemPrompt: String
    ): GenerativeModel {
        val isDefaultConfig = modelName == DEFAULT_TEXT_MODEL &&
            systemPrompt.isBlank() &&
            profile.temperature == 0.7f &&
            profile.maxOutputTokens == 2048
        if (isDefaultConfig) return defaultChatModel

        val config = generationConfig {
            temperature = profile.temperature.coerceIn(0f, 2f)
            maxOutputTokens = profile.maxOutputTokens.coerceAtLeast(64)
        }
        val sysInstruction = if (systemPrompt.isNotBlank()) {
            content { text(systemPrompt) }
        } else {
            null
        }
        return Firebase.ai.generativeModel(
            modelName = modelName,
            generationConfig = config,
            systemInstruction = sysInstruction
        )
    }

    private fun buildImageModel(modelName: String, aspectRatio: String): GenerativeModel {
        val mappedAspectRatio = when (aspectRatio.trim()) {
            "16:9" -> AspectRatio.LANDSCAPE_16x9
            "9:16" -> AspectRatio.PORTRAIT_9x16
            "3:2" -> AspectRatio.LANDSCAPE_3x2
            "2:3" -> AspectRatio.PORTRAIT_2x3
            else -> null
        }
        if (modelName == DEFAULT_IMAGE_MODEL && mappedAspectRatio == null) {
            return defaultImageModel
        }
        val config = generationConfig {
            responseModalities = listOf(ResponseModality.IMAGE)
            if (mappedAspectRatio != null) {
                imageConfig = ImageConfig.builder()
                    .setAspectRatio(mappedAspectRatio)
                    .setImageSize(ImageSize.SIZE_1K)
                    .build()
            }
        }
        return Firebase.ai.generativeModel(
            modelName = modelName,
            generationConfig = config
        )
    }

    private fun buildContents(
        messages: List<ChatMessage>,
        currentAttachments: List<AttachmentItem>
    ): List<Content> {
        val result = mutableListOf<Content>()
        messages.forEachIndexed { index, msg ->
            if (msg.role == MessageRole.SYSTEM) return@forEachIndexed
            val role = if (msg.role == MessageRole.ASSISTANT) "model" else "user"
            val isLastUser = index == messages.lastIndex && msg.role == MessageRole.USER
            val atts = if (isLastUser && currentAttachments.isNotEmpty()) {
                currentAttachments
            } else {
                msg.attachments
            }

            val docText = atts
                .filter { it.type != AttachmentType.IMAGE && !it.extractedText.isNullOrBlank() }
                .joinToString("\n\n") { "[Attachment: ${it.displayName}]\n${it.extractedText}" }
            val combinedText = if (docText.isNotBlank()) {
                "${msg.content}\n\n$docText".trim()
            } else {
                msg.content.trim()
            }

            val bitmaps = atts
                .filter { it.type == AttachmentType.IMAGE && !it.base64Data.isNullOrBlank() }
                .mapNotNull { decodeBitmapUnderLimit(it.base64Data!!) }

            if (combinedText.isBlank() && bitmaps.isEmpty()) return@forEachIndexed

            result += content(role) {
                for (bmp in bitmaps) {
                    image(bmp)
                }
                if (combinedText.isNotBlank()) {
                    text(combinedText)
                }
            }
        }
        return result
    }

    private fun decodeBitmapUnderLimit(base64Data: String): Bitmap? {
        return try {
            val bytes = Base64.decode(base64Data, Base64.DEFAULT)
            val raw = BitmapFactory.decodeByteArray(bytes, 0, bytes.size) ?: return null
            val maxDim = maxOf(raw.width, raw.height)
            if (maxDim <= 1536) return raw
            val scale = 1536f / maxDim.toFloat()
            val w = (raw.width * scale).toInt().coerceAtLeast(1)
            val h = (raw.height * scale).toInt().coerceAtLeast(1)
            Bitmap.createScaledBitmap(raw, w, h, true)
        } catch (_: Exception) {
            null
        }
    }

    companion object {
        const val DEFAULT_TEXT_MODEL = "gemini-3.8-flash"
        const val DEFAULT_IMAGE_MODEL = "gemini-nano-banana-2.1"
        val SUPPORTED_MODELS = listOf(
            "gemini-3.8-flash",
            "gemini-3.5-flash-lite",
            "gemini-4-argon",
            "gemini-nano-banana-2.1",
            "gemini-3-pro-image",
            "gemini-3.1-flash-lite-image"
        )
    }
}
