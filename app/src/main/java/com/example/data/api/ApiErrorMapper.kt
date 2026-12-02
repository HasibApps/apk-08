package com.example.data.api

import com.example.domain.models.AiError
import com.example.domain.models.AiErrorType
import org.json.JSONException
import org.json.JSONObject
import java.io.IOException
import java.net.MalformedURLException
import java.net.SocketTimeoutException
import java.net.UnknownHostException
import javax.net.ssl.SSLException

object ApiErrorMapper {

    fun sanitize(text: String?, secretKey: String = ""): String {
        if (text.isNullOrBlank()) return ""
        var cleaned = text
        if (secretKey.isNotBlank() && secretKey.length >= 6) {
            cleaned = cleaned.replace(secretKey, "[REDACTED]")
        }
        // Also redact common key patterns if echoed back by upstream server
        cleaned = cleaned.replace(Regex("(sk-[A-Za-z0-9_-]{10,}|AIza[A-Za-z0-9_-]{10,}|Bearer\\s+[A-Za-z0-9._-]{10,})"), "[REDACTED]")
        return cleaned.take(260)
    }

    fun fromHttpStatus(
        statusCode: Int,
        rawBody: String?,
        secretKey: String = ""
    ): AiError {
        val parsedMsg = extractUpstreamMessage(rawBody, secretKey)
        return when (statusCode) {
            400 -> {
                val lower = parsedMsg.lowercase()
                when {
                    lower.contains("image") || lower.contains("vision") || lower.contains("multimodal") ->
                        AiError(
                            AiErrorType.UNSUPPORTED_IMAGE_INPUT,
                            "This model does not support image input.",
                            "Switch to a vision-capable model or remove image attachments.",
                            statusCode
                        )
                    lower.contains("model") ->
                        AiError(
                            AiErrorType.UNSUPPORTED_MODEL,
                            "The selected model is not supported for this request.",
                            parsedMsg.ifEmpty { "Verify the model name in API Settings." },
                            statusCode
                        )
                    lower.contains("api key") || lower.contains("key not valid") ->
                        AiError(
                            AiErrorType.INVALID_API_KEY,
                            "Invalid API key.",
                            "Check your API key in API Configuration.",
                            statusCode
                        )
                    else ->
                        AiError(
                            AiErrorType.MALFORMED_JSON,
                            parsedMsg.ifEmpty { "Invalid request format (HTTP 400)." },
                            "Verify endpoint, model name, and request parameters.",
                            statusCode
                        )
                }
            }
            401 -> AiError(
                AiErrorType.INVALID_API_KEY,
                "Invalid or expired API key (HTTP 401).",
                "Update your API key in API Configuration.",
                statusCode
            )
            402 -> AiError(
                AiErrorType.INSUFFICIENT_CREDITS,
                "Insufficient credits or billing quota reached (HTTP 402).",
                "Check your provider billing and usage balance.",
                statusCode
            )
            403 -> AiError(
                AiErrorType.UNAUTHORIZED,
                "Access denied for this API key or model (HTTP 403).",
                parsedMsg.ifEmpty { "Verify key permissions and regional availability." },
                statusCode
            )
            404 -> AiError(
                AiErrorType.MODEL_NOT_FOUND,
                "Endpoint or model not found (HTTP 404).",
                parsedMsg.ifEmpty { "Check Base URL and Model Name in API Configuration." },
                statusCode
            )
            408 -> AiError(
                AiErrorType.TIMEOUT,
                "The server timed out while processing the request.",
                "Try again or increase Request Timeout in API Settings.",
                statusCode
            )
            429 -> {
                val lower = parsedMsg.lowercase()
                if (lower.contains("quota") || lower.contains("billing") || lower.contains("credit")) {
                    AiError(
                        AiErrorType.INSUFFICIENT_CREDITS,
                        "API quota or credit limit exceeded (HTTP 429).",
                        "Check your provider account balance or rate plan.",
                        statusCode
                    )
                } else {
                    AiError(
                        AiErrorType.RATE_LIMIT,
                        "Rate limit exceeded (HTTP 429). Please wait a moment and retry.",
                        parsedMsg,
                        statusCode
                    )
                }
            }
            in 500..599 -> AiError(
                AiErrorType.SERVER_ERROR,
                "Provider server error (HTTP $statusCode).",
                "The AI provider is experiencing issues. Please retry shortly.",
                statusCode
            )
            else -> AiError(
                AiErrorType.UNKNOWN,
                parsedMsg.ifEmpty { "Request failed with HTTP $statusCode." },
                "",
                statusCode
            )
        }
    }

    fun fromException(throwable: Throwable, secretKey: String = ""): AiError {
        val safeMsg = sanitize(throwable.message, secretKey)
        return when (throwable) {
            is SocketTimeoutException -> AiError(
                AiErrorType.TIMEOUT,
                "Request timed out.",
                "Increase timeout in API Configuration or shorten your prompt."
            )
            is UnknownHostException -> AiError(
                AiErrorType.NETWORK_UNAVAILABLE,
                "Unable to reach API host. Check your internet connection and Base URL.",
                safeMsg
            )
            is SSLException -> AiError(
                AiErrorType.INVALID_ENDPOINT,
                "Secure HTTPS connection failed (SSL verification error).",
                "Verify the endpoint supports valid HTTPS certificates."
            )
            is MalformedURLException, is IllegalArgumentException -> AiError(
                AiErrorType.INVALID_ENDPOINT,
                safeMsg.ifEmpty { "Invalid API endpoint URL." },
                "Endpoint must start with https://"
            )
            is JSONException -> AiError(
                AiErrorType.MALFORMED_JSON,
                "Received unexpected or malformed JSON from the provider.",
                safeMsg
            )
            is IOException -> AiError(
                AiErrorType.NETWORK_UNAVAILABLE,
                "Network connection interrupted.",
                safeMsg
            )
            else -> AiError(
                AiErrorType.UNKNOWN,
                safeMsg.ifEmpty { "An unexpected error occurred." },
                ""
            )
        }
    }

    private fun extractUpstreamMessage(rawBody: String?, secretKey: String): String {
        if (rawBody.isNullOrBlank()) return ""
        val trimmed = rawBody.trim()
        return try {
            val json = if (trimmed.startsWith("[")) {
                org.json.JSONArray(trimmed).optJSONObject(0)
            } else {
                JSONObject(trimmed)
            }
            val errObj = json?.optJSONObject("error")
            val msg = errObj?.optString("message")
                ?.ifBlank { json.optString("message") }
                ?: json?.optString("message")?.ifBlank { json.optString("detail") }
                ?: ""
            sanitize(msg, secretKey)
        } catch (_: Exception) {
            sanitize(trimmed.take(180), secretKey)
        }
    }
}
