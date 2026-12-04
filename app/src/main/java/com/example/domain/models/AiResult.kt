package com.example.domain.models

enum class AiErrorType {
    INVALID_API_KEY,
    UNAUTHORIZED,
    RATE_LIMIT,
    INSUFFICIENT_CREDITS,
    MODEL_NOT_FOUND,
    UNSUPPORTED_MODEL,
    INVALID_ENDPOINT,
    NETWORK_UNAVAILABLE,
    TIMEOUT,
    SERVER_ERROR,
    MALFORMED_JSON,
    EMPTY_RESPONSE,
    UNSUPPORTED_IMAGE_INPUT,
    UNSUPPORTED_STREAMING,
    UNSUPPORTED_IMAGE_GENERATION,
    FILE_UPLOAD_FAILURE,
    MISSING_CONFIGURATION,
    UNKNOWN
}

data class AiError(
    val type: AiErrorType,
    val userMessage: String,
    val actionHint: String = "",
    val httpCode: Int? = null
)

sealed class AiResult<out T> {
    data object Loading : AiResult<Nothing>()
    data class Success<T>(val data: T) : AiResult<T>()
    data class Error(val error: AiError) : AiResult<Nothing>()
}

sealed class StreamChunk {
    data class Delta(val text: String) : StreamChunk()
    data class Sources(val sources: List<WebSource>) : StreamChunk()
    data class Completed(val fullText: String) : StreamChunk()
    data class Failed(val error: AiError) : StreamChunk()
}

data class ConnectionTestResult(
    val isSuccess: Boolean,
    val message: String,
    val latencyMs: Long = 0L,
    val detectedModelsCount: Int = 0
)

data class GeneratedImageResult(
    val localFilePath: String,
    val revisedPrompt: String = ""
)
