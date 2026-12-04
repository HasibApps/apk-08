package com.example.domain.models

enum class ProviderType(
    val displayName: String,
    val defaultBaseUrl: String,
    val defaultModel: String,
    val defaultApiVersion: String = "",
    val supportsImageInput: Boolean = true,
    val supportsImageGeneration: Boolean = false,
    val supportsModelFetch: Boolean = true,
    val defaultImageModel: String = "",
    val requiresApiKey: Boolean = true
) {
    FIREBASE_GEMINI(
        displayName = "Gemini (Built-in)",
        defaultBaseUrl = "https://firebase.google.com",
        defaultModel = "gemini-3.8-flash",
        supportsImageInput = true,
        supportsImageGeneration = true,
        supportsModelFetch = true,
        defaultImageModel = "gemini-nano-banana-2.1",
        requiresApiKey = false
    ),
    OPENAI(
        displayName = "OpenAI",
        defaultBaseUrl = "https://api.openai.com/v1",
        defaultModel = "gpt-4o-mini",
        supportsImageInput = true,
        supportsImageGeneration = true,
        supportsModelFetch = true,
        defaultImageModel = "dall-e-3"
    ),
    GEMINI(
        displayName = "Google Gemini (Custom Key)",
        defaultBaseUrl = "https://generativelanguage.googleapis.com/v1beta",
        defaultModel = "gemini-3.8-flash",
        supportsImageInput = true,
        supportsImageGeneration = true,
        supportsModelFetch = true,
        defaultImageModel = "gemini-nano-banana-2.1"
    ),
    ANTHROPIC(
        displayName = "Anthropic Claude",
        defaultBaseUrl = "https://api.anthropic.com/v1",
        defaultModel = "claude-3-5-sonnet-latest",
        defaultApiVersion = "2023-06-01",
        supportsImageInput = true,
        supportsImageGeneration = false,
        supportsModelFetch = true
    ),
    OPENROUTER(
        displayName = "OpenRouter",
        defaultBaseUrl = "https://openrouter.ai/api/v1",
        defaultModel = "openai/gpt-4o-mini",
        supportsImageInput = true,
        supportsImageGeneration = false,
        supportsModelFetch = true
    ),
    DEEPSEEK(
        displayName = "DeepSeek",
        defaultBaseUrl = "https://api.deepseek.com/v1",
        defaultModel = "deepseek-chat",
        supportsImageInput = false,
        supportsImageGeneration = false,
        supportsModelFetch = true
    ),
    GROQ(
        displayName = "Groq",
        defaultBaseUrl = "https://api.groq.com/openai/v1",
        defaultModel = "llama-3.3-70b-versatile",
        supportsImageInput = false,
        supportsImageGeneration = false,
        supportsModelFetch = true
    ),
    MISTRAL(
        displayName = "Mistral AI",
        defaultBaseUrl = "https://api.mistral.ai/v1",
        defaultModel = "mistral-large-latest",
        supportsImageInput = true,
        supportsImageGeneration = false,
        supportsModelFetch = true
    ),
    OPENAI_RESPONSES(
        displayName = "OpenAI Responses API",
        defaultBaseUrl = "https://api.openai.com/v1",
        defaultModel = "gpt-4o-mini",
        supportsImageInput = true,
        supportsImageGeneration = false,
        supportsModelFetch = true
    ),
    CUSTOM(
        displayName = "Universal Custom API",
        defaultBaseUrl = "",
        defaultModel = "",
        supportsImageInput = false,
        supportsImageGeneration = false,
        supportsModelFetch = false,
        requiresApiKey = false
    );

    companion object {
        fun fromName(name: String): ProviderType =
            entries.firstOrNull { it.name.equals(name, ignoreCase = true) } ?: FIREBASE_GEMINI
    }
}

enum class ConnectionStatus {
    UNTESTED,
    CONNECTED,
    ERROR
}

data class ApiProfile(
    val id: String,
    val profileName: String,
    val providerType: ProviderType,
    val baseUrl: String,
    val modelName: String,
    val customHeadersJson: String = "",
    val apiVersion: String = "",
    val timeoutSeconds: Int = 60,
    val maxOutputTokens: Int = 2048,
    val temperature: Float = 0.7f,
    val streamingEnabled: Boolean = true,
    val isDefault: Boolean = false,
    val connectionStatus: ConnectionStatus = ConnectionStatus.UNTESTED,
    val lastErrorMessage: String = "",
    // Universal Custom API configuration fields
    val customHttpMethod: String = "POST",
    val customEndpointPath: String = "/chat/completions",
    val customAuthHeaderName: String = "Authorization",
    val customAuthPrefix: String = "Bearer ",
    val customRequestTemplate: String = DEFAULT_CUSTOM_REQUEST_TEMPLATE,
    val customResponseJsonPath: String = "choices[0].message.content",
    val customStreamJsonPath: String = "choices[0].delta.content",
    val customSupportStreaming: Boolean = true,
    // Runtime status (derived from ApiKeyVault, never stored in DB)
    val hasApiKey: Boolean = false,
    val maskedKeyPreview: String = "",
    val updatedAt: Long = System.currentTimeMillis()
) {
    companion object {
        const val BUILTIN_GEMINI_ID = "builtin_firebase_gemini"

        const val DEFAULT_CUSTOM_REQUEST_TEMPLATE = """{
  "model": "{{model}}",
  "messages": {{messages}},
  "temperature": {{temperature}},
  "max_tokens": {{max_tokens}},
  "stream": {{stream}}
}"""
    }
}

data class ProviderCapabilities(
    val supportsStreaming: Boolean,
    val supportsImageInput: Boolean,
    val supportsImageGeneration: Boolean,
    val supportsModelFetch: Boolean,
    val supportsRealtimeVoice: Boolean = false
)
