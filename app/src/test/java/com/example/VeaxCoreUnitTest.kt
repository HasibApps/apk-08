package com.example

import com.example.data.api.ApiErrorMapper
import com.example.data.api.EndpointValidator
import com.example.domain.models.AiErrorType
import com.example.domain.models.ProviderType
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.net.SocketTimeoutException

class VeaxCoreUnitTest {

    @Test
    fun `endpoint validator enforces https only`() {
        assertEquals(
            "https://api.openai.com/v1/chat/completions",
            EndpointValidator.joinUrl("https://api.openai.com/v1/", "/chat/completions")
        )
        var rejected = false
        try {
            EndpointValidator.validateHttpsUrl("http://insecure.example.com")
        } catch (_: IllegalArgumentException) {
            rejected = true
        }
        assertTrue(rejected)
    }

    @Test
    fun `error mapper redacts secrets and maps statuses`() {
        val secret = "sk-test-secret-1234567890"
        val cleaned = ApiErrorMapper.sanitize("Failed with key $secret and Bearer abcdefghijklmnop", secret)
        assertFalse(cleaned.contains(secret))
        assertTrue(cleaned.contains("[REDACTED]"))

        val err401 = ApiErrorMapper.fromHttpStatus(401, null, secret)
        assertEquals(AiErrorType.INVALID_API_KEY, err401.type)

        val err429 = ApiErrorMapper.fromHttpStatus(429, null, secret)
        assertEquals(AiErrorType.RATE_LIMIT, err429.type)

        val timeoutErr = ApiErrorMapper.fromException(SocketTimeoutException("timed out"), secret)
        assertEquals(AiErrorType.TIMEOUT, timeoutErr.type)
    }

    @Test
    fun `provider defaults and capabilities are properly configured`() {
        assertFalse(ProviderType.FIREBASE_GEMINI.requiresApiKey)
        assertEquals("gemini-3.8-flash", ProviderType.FIREBASE_GEMINI.defaultModel)
        assertEquals("gemini-nano-banana-2.1", ProviderType.FIREBASE_GEMINI.defaultImageModel)
        assertTrue(ProviderType.FIREBASE_GEMINI.supportsImageGeneration)
        assertTrue(ProviderType.FIREBASE_GEMINI.supportsImageInput)

        assertTrue(ProviderType.OPENAI.supportsImageGeneration)
        assertTrue(ProviderType.GEMINI.supportsImageGeneration)
        assertFalse(ProviderType.ANTHROPIC.supportsImageGeneration)
        assertEquals("https://api.anthropic.com/v1", ProviderType.ANTHROPIC.defaultBaseUrl)
        assertEquals("2023-06-01", ProviderType.ANTHROPIC.defaultApiVersion)
    }

    @Test
    fun `gemini model normalizer replaces retired models and strips models prefix`() {
        assertEquals(
            "gemini-3.8-flash",
            com.example.data.api.GeminiModelNormalizer.normalizeChatModel("models/gemini-2.5-flash")
        )
        assertEquals(
            "gemini-3.8-flash",
            com.example.data.api.GeminiModelNormalizer.normalizeChatModel("gemini-2.0-flash")
        )
        assertEquals(
            "gemini-3.8-flash",
            com.example.data.api.GeminiModelNormalizer.normalizeChatModel("models/gemini-3.8-flash")
        )
        assertEquals(
            "gemini-nano-banana-2.1",
            com.example.data.api.GeminiModelNormalizer.normalizeImageModel("gemini-3.1-flash-image")
        )
        assertEquals(
            "https://generativelanguage.googleapis.com/v1beta/openai",
            com.example.data.api.GeminiModelNormalizer.normalizeOpenAiBaseUrl("https://generativelanguage.googleapis.com/v1beta/")
        )
        assertEquals(
            "https://generativelanguage.googleapis.com/v1beta",
            com.example.data.api.GeminiModelNormalizer.normalizeGeminiRestBaseUrl("https://generativelanguage.googleapis.com/v1beta/openai")
        )
    }
}
