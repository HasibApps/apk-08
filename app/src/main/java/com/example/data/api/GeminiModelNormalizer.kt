package com.example.data.api

object GeminiModelNormalizer {

    private val deprecatedPrefixes = listOf(
        "gemini-1.0",
        "gemini-1.5",
        "gemini-2.0",
        "gemini-2.5",
        "gemini-pro",
        "gemini-3.1-flash-image"
    )

    fun isDeprecatedGeminiModel(rawModel: String): Boolean {
        val cleaned = rawModel.trim().removePrefix("models/").lowercase()
        if (cleaned.isBlank()) return false
        return deprecatedPrefixes.any { prefix ->
            cleaned == prefix ||
                cleaned.startsWith("$prefix-") ||
                cleaned.startsWith("${prefix}_")
        }
    }

    fun normalizeChatModel(rawModel: String, fallback: String = "gemini-3.8-flash"): String {
        val cleaned = rawModel.trim().removePrefix("models/")
        if (cleaned.isBlank()) return fallback
        return if (isDeprecatedGeminiModel(cleaned)) "gemini-3.8-flash" else cleaned
    }

    fun normalizeImageModel(rawModel: String, fallback: String = "gemini-nano-banana-2.1"): String {
        val cleaned = rawModel.trim().removePrefix("models/")
        if (cleaned.isBlank()) return fallback
        return if (isDeprecatedGeminiModel(cleaned)) "gemini-nano-banana-2.1" else cleaned
    }

    fun normalizeOpenAiBaseUrl(baseUrl: String): String {
        val trimmed = baseUrl.trim().trimEnd('/')
        if (trimmed.contains("generativelanguage.googleapis.com", ignoreCase = true) &&
            !trimmed.endsWith("/openai", ignoreCase = true)
        ) {
            return "$trimmed/openai"
        }
        return trimmed
    }

    fun normalizeGeminiRestBaseUrl(baseUrl: String): String {
        val trimmed = baseUrl.trim().trimEnd('/')
        if (trimmed.contains("generativelanguage.googleapis.com", ignoreCase = true) &&
            trimmed.endsWith("/openai", ignoreCase = true)
        ) {
            return trimmed.removeSuffix("/openai").removeSuffix("/OPENAI")
        }
        return trimmed
    }

    fun filterFetchedGeminiModels(models: List<String>): List<String> {
        val cleaned = models
            .map { it.trim().removePrefix("models/") }
            .filter { model ->
                model.isNotBlank() &&
                    !isDeprecatedGeminiModel(model) &&
                    !model.contains("embedding", ignoreCase = true) &&
                    !model.contains("aqa", ignoreCase = true)
            }
            .distinct()
        val preferred = listOf(
            "gemini-3.8-flash",
            "gemini-3.5-flash-lite",
            "gemini-4-argon",
            "gemini-nano-banana-2.1"
        )
        return (preferred.filter { it in cleaned || cleaned.isEmpty() } + cleaned).distinct()
    }
}
