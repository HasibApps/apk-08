package com.example.data.api

import android.content.Context
import com.example.adapters.anthropic.AnthropicAdapter
import com.example.adapters.custom.CustomApiAdapter
import com.example.adapters.gemini.FirebaseAiLogicAdapter
import com.example.adapters.gemini.GeminiAdapter
import com.example.adapters.openai.OpenAiCompatibleAdapter
import com.example.domain.models.ProviderType

class AdapterFactory(
    context: Context,
    private val okHttpProvider: OkHttpProvider
) {
    private val firebaseAiLogicAdapter = FirebaseAiLogicAdapter(context, okHttpProvider)
    private val openAiCompatibleAdapter = OpenAiCompatibleAdapter(context, okHttpProvider)
    private val geminiAdapter = GeminiAdapter(context, okHttpProvider)
    private val anthropicAdapter = AnthropicAdapter(okHttpProvider)
    private val customApiAdapter = CustomApiAdapter(okHttpProvider)

    fun getAdapter(providerType: ProviderType): ProviderAdapter {
        return when (providerType) {
            ProviderType.FIREBASE_GEMINI -> firebaseAiLogicAdapter
            ProviderType.OPENAI,
            ProviderType.OPENROUTER,
            ProviderType.DEEPSEEK,
            ProviderType.GROQ,
            ProviderType.MISTRAL,
            ProviderType.OPENAI_RESPONSES -> openAiCompatibleAdapter
            ProviderType.GEMINI -> geminiAdapter
            ProviderType.ANTHROPIC -> anthropicAdapter
            ProviderType.CUSTOM -> customApiAdapter
        }
    }
}
