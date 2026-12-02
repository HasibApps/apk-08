package com.example.data.database

import androidx.room.Entity
import androidx.room.ForeignKey
import androidx.room.Index
import androidx.room.PrimaryKey

@Entity(tableName = "api_profiles")
data class ApiProfileEntity(
    @PrimaryKey val id: String,
    val profileName: String,
    val providerType: String,
    val baseUrl: String,
    val modelName: String,
    val customHeadersJson: String,
    val apiVersion: String,
    val timeoutSeconds: Int,
    val maxOutputTokens: Int,
    val temperature: Float,
    val streamingEnabled: Boolean,
    val isDefault: Boolean,
    val connectionStatus: String,
    val lastErrorMessage: String,
    val customHttpMethod: String,
    val customEndpointPath: String,
    val customAuthHeaderName: String,
    val customAuthPrefix: String,
    val customRequestTemplate: String,
    val customResponseJsonPath: String,
    val customStreamJsonPath: String,
    val customSupportStreaming: Boolean,
    val updatedAt: Long
)

@Entity(tableName = "chat_sessions")
data class ChatSessionEntity(
    @PrimaryKey val id: String,
    val title: String,
    val lastMessagePreview: String,
    val createdAt: Long,
    val updatedAt: Long,
    val isPinned: Boolean,
    val isFavorite: Boolean,
    val isArchived: Boolean,
    val profileId: String,
    val modelName: String
)

@Entity(
    tableName = "chat_messages",
    foreignKeys = [
        ForeignKey(
            entity = ChatSessionEntity::class,
            parentColumns = ["id"],
            childColumns = ["sessionId"],
            onDelete = ForeignKey.CASCADE
        )
    ],
    indices = [Index("sessionId")]
)
data class ChatMessageEntity(
    @PrimaryKey val id: String,
    val sessionId: String,
    val role: String,
    val content: String,
    val timestamp: Long,
    val attachmentsJson: String,
    val generatedImagePath: String?,
    val webSourcesJson: String,
    val modelUsed: String,
    val providerName: String,
    val isError: Boolean,
    val isStreaming: Boolean
)

@Entity(tableName = "saved_items")
data class SavedItemEntity(
    @PrimaryKey val id: String,
    val title: String,
    val content: String,
    val imagePath: String?,
    val modelUsed: String,
    val savedAt: Long
)
