package com.example.domain.models

enum class MessageRole {
    USER,
    ASSISTANT,
    SYSTEM
}

enum class AttachmentType {
    IMAGE,
    PDF,
    TEXT,
    DOCX
}

data class AttachmentItem(
    val id: String,
    val uriString: String,
    val displayName: String,
    val mimeType: String,
    val sizeBytes: Long,
    val type: AttachmentType,
    val extractedText: String? = null,
    val base64Data: String? = null,
    val isSupportedByCurrentModel: Boolean = true,
    val supportNote: String = ""
)

data class WebSource(
    val title: String,
    val url: String,
    val snippet: String
)

data class ChatMessage(
    val id: String,
    val sessionId: String,
    val role: MessageRole,
    val content: String,
    val timestamp: Long = System.currentTimeMillis(),
    val attachments: List<AttachmentItem> = emptyList(),
    val generatedImagePath: String? = null,
    val webSources: List<WebSource> = emptyList(),
    val modelUsed: String = "",
    val providerName: String = "",
    val isError: Boolean = false,
    val isStreaming: Boolean = false
)

data class ChatSession(
    val id: String,
    val title: String,
    val lastMessagePreview: String = "",
    val createdAt: Long = System.currentTimeMillis(),
    val updatedAt: Long = System.currentTimeMillis(),
    val isPinned: Boolean = false,
    val isFavorite: Boolean = false,
    val isArchived: Boolean = false,
    val profileId: String = "",
    val modelName: String = ""
)
