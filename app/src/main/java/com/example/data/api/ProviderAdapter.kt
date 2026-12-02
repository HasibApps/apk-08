package com.example.data.api

import com.example.domain.models.ApiProfile
import com.example.domain.models.AttachmentItem
import com.example.domain.models.ChatMessage
import com.example.domain.models.ConnectionTestResult
import com.example.domain.models.GeneratedImageResult
import com.example.domain.models.ProviderCapabilities
import com.example.domain.models.StreamChunk
import kotlinx.coroutines.flow.Flow

interface ProviderAdapter {
    fun capabilities(profile: ApiProfile): ProviderCapabilities

    fun streamChat(
        profile: ApiProfile,
        apiKey: String,
        messages: List<ChatMessage>,
        systemPrompt: String,
        attachments: List<AttachmentItem>
    ): Flow<StreamChunk>

    suspend fun testConnection(profile: ApiProfile, apiKey: String): ConnectionTestResult

    suspend fun fetchModels(profile: ApiProfile, apiKey: String): Result<List<String>>

    suspend fun generateImage(
        profile: ApiProfile,
        apiKey: String,
        prompt: String,
        model: String,
        aspectRatio: String
    ): Result<GeneratedImageResult>
}
