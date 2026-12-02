package com.example.data.repository

import com.example.data.api.AdapterFactory
import com.example.data.api.WebSearchService
import com.example.data.database.ChatDao
import com.example.data.database.ChatMessageEntity
import com.example.data.database.ChatSessionEntity
import com.example.data.database.SavedItemEntity
import com.example.data.security.ApiKeyVault
import com.example.domain.models.AiError
import com.example.domain.models.AiErrorType
import com.example.domain.models.ApiProfile
import com.example.domain.models.AttachmentItem
import com.example.domain.models.AttachmentType
import com.example.domain.models.ChatMessage
import com.example.domain.models.ChatSession
import com.example.domain.models.GeneratedImageResult
import com.example.domain.models.MessageRole
import com.example.domain.models.StreamChunk
import com.example.domain.models.WebSource
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.map
import org.json.JSONArray
import org.json.JSONObject
import java.util.UUID

class ChatRepository(
    private val chatDao: ChatDao,
    private val adapterFactory: AdapterFactory,
    private val keyVault: ApiKeyVault,
    private val prefsRepo: UserPreferencesRepository,
    private val webSearchService: WebSearchService
) {

    fun observeActiveSessions(): Flow<List<ChatSession>> =
        chatDao.observeActiveSessions().map { list -> list.map { it.toDomain() } }

    fun observeArchivedSessions(): Flow<List<ChatSession>> =
        chatDao.observeArchivedSessions().map { list -> list.map { it.toDomain() } }

    fun observeFavoriteSessions(): Flow<List<ChatSession>> =
        chatDao.observeFavoriteSessions().map { list -> list.map { it.toDomain() } }

    fun searchSessions(query: String): Flow<List<ChatSession>> =
        chatDao.searchSessions(query).map { list -> list.map { it.toDomain() } }

    fun observeMessages(sessionId: String): Flow<List<ChatMessage>> =
        chatDao.observeMessages(sessionId).map { list -> list.map { it.toDomain() } }

    fun observeSavedItems(): Flow<List<SavedItemEntity>> = chatDao.observeSavedItems()

    suspend fun createOrGetSession(
        sessionId: String?,
        firstMessagePreview: String,
        profile: ApiProfile?
    ): ChatSession {
        if (!sessionId.isNullOrBlank()) {
            val existing = chatDao.getSessionById(sessionId)
            if (existing != null) return existing.toDomain()
        }
        val id = sessionId ?: UUID.randomUUID().toString()
        val now = System.currentTimeMillis()
        val title = firstMessagePreview.trim().lineSequence().firstOrNull()?.take(48)
            ?.ifBlank { "New Conversation" } ?: "New Conversation"
        val entity = ChatSessionEntity(
            id = id,
            title = title,
            lastMessagePreview = firstMessagePreview.take(120),
            createdAt = now,
            updatedAt = now,
            isPinned = false,
            isFavorite = false,
            isArchived = false,
            profileId = profile?.id ?: "",
            modelName = profile?.modelName ?: ""
        )
        chatDao.insertSession(entity)
        return entity.toDomain()
    }

    suspend fun insertMessage(message: ChatMessage, saveHistory: Boolean = true) {
        if (!saveHistory) return
        chatDao.insertMessage(message.toEntity())
        val session = chatDao.getSessionById(message.sessionId)
        if (session != null) {
            chatDao.updateSession(
                session.copy(
                    lastMessagePreview = message.content.replace("\n", " ").take(120),
                    updatedAt = message.timestamp,
                    modelName = message.modelUsed.ifBlank { session.modelName }
                )
            )
        }
    }

    suspend fun updateMessage(message: ChatMessage) {
        chatDao.updateMessage(message.toEntity())
        val session = chatDao.getSessionById(message.sessionId)
        if (session != null && message.content.isNotBlank()) {
            chatDao.updateSession(
                session.copy(
                    lastMessagePreview = message.content.replace("\n", " ").take(120),
                    updatedAt = System.currentTimeMillis()
                )
            )
        }
    }

    suspend fun deleteMessage(messageId: String) = chatDao.deleteMessageById(messageId)

    suspend fun deleteMessagesAfter(sessionId: String, timestamp: Long) =
        chatDao.deleteMessagesAfter(sessionId, timestamp)

    suspend fun getMessagesOnce(sessionId: String): List<ChatMessage> =
        chatDao.getMessagesOnce(sessionId).map { it.toDomain() }

    suspend fun renameSession(sessionId: String, newTitle: String) {
        val s = chatDao.getSessionById(sessionId) ?: return
        chatDao.updateSession(s.copy(title = newTitle.trim().ifBlank { s.title }))
    }

    suspend fun togglePin(sessionId: String) {
        val s = chatDao.getSessionById(sessionId) ?: return
        chatDao.updateSession(s.copy(isPinned = !s.isPinned))
    }

    suspend fun toggleFavorite(sessionId: String) {
        val s = chatDao.getSessionById(sessionId) ?: return
        chatDao.updateSession(s.copy(isFavorite = !s.isFavorite))
    }

    suspend fun toggleArchive(sessionId: String) {
        val s = chatDao.getSessionById(sessionId) ?: return
        chatDao.updateSession(s.copy(isArchived = !s.isArchived))
    }

    suspend fun deleteSession(sessionId: String) = chatDao.deleteSessionById(sessionId)

    suspend fun clearAllHistory() {
        chatDao.deleteAllSessions()
    }

    suspend fun saveItem(title: String, content: String, imagePath: String?, modelUsed: String) {
        chatDao.insertSavedItem(
            SavedItemEntity(
                id = UUID.randomUUID().toString(),
                title = title.take(80).ifBlank { "Saved AI Response" },
                content = content,
                imagePath = imagePath,
                modelUsed = modelUsed,
                savedAt = System.currentTimeMillis()
            )
        )
    }

    suspend fun deleteSavedItem(id: String) = chatDao.deleteSavedItem(id)

    fun streamCompletion(
        profile: ApiProfile,
        history: List<ChatMessage>,
        attachments: List<AttachmentItem>,
        useWebSearch: Boolean,
        customSystemOverride: String? = null
    ): Flow<StreamChunk> = flow {
        val apiKey = keyVault.getApiKey(profile.id)
        if (apiKey.isBlank() && profile.providerType.requiresApiKey) {
            emit(
                StreamChunk.Failed(
                    AiError(
                        AiErrorType.MISSING_CONFIGURATION,
                        "No API key configured for ${profile.profileName}.",
                        "Open API Settings to add your API key."
                    )
                )
            )
            return@flow
        }

        val prefs = prefsRepo.getSnapshot()
        var effectiveSystem = customSystemOverride ?: prefs.systemInstructions
        if (prefs.responseLanguage != "Auto" && prefs.responseLanguage.isNotBlank()) {
            effectiveSystem = "$effectiveSystem\nRespond in ${prefs.responseLanguage}."
        }

        var adjustedHistory = history
        if (useWebSearch && prefs.webSearchEndpoint.isNotBlank()) {
            val latestQuery = history.lastOrNull { it.role == MessageRole.USER }?.content.orEmpty()
            if (latestQuery.isNotBlank()) {
                val searchRes = webSearchService.search(
                    query = latestQuery,
                    endpointUrl = prefs.webSearchEndpoint,
                    apiKey = keyVault.getWebSearchApiKey()
                )
                searchRes.getOrNull()?.takeIf { it.isNotEmpty() }?.let { sources ->
                    emit(StreamChunk.Sources(sources))
                    val sourceBlock = sources.mapIndexed { i, src ->
                        "[${i + 1}] ${src.title} (${src.url}): ${src.snippet}"
                    }.joinToString("\n")
                    effectiveSystem = "$effectiveSystem\n\nWeb search results are provided below. Cite sources clearly and distinguish sourced facts from your own synthesis:\n$sourceBlock"
                }
            }
        }

        val adapter = adapterFactory.getAdapter(profile.providerType)
        adapter.streamChat(profile, apiKey, adjustedHistory, effectiveSystem, attachments)
            .collect { chunk -> emit(chunk) }
    }

    suspend fun generateImage(
        profile: ApiProfile,
        prompt: String,
        model: String,
        aspectRatio: String
    ): Result<GeneratedImageResult> {
        val apiKey = keyVault.getApiKey(profile.id)
        if (apiKey.isBlank() && profile.providerType.requiresApiKey) {
            return Result.failure(IllegalStateException("Configure an API key in API Settings first."))
        }
        val adapter = adapterFactory.getAdapter(profile.providerType)
        if (!adapter.capabilities(profile).supportsImageGeneration) {
            return Result.failure(
                UnsupportedOperationException(
                    "${profile.providerType.displayName} does not support image generation. Switch to Gemini (Built-in) or OpenAI."
                )
            )
        }
        return adapter.generateImage(profile, apiKey, prompt, model, aspectRatio)
    }

    suspend fun exportSessionMarkdown(sessionId: String): String {
        val session = chatDao.getSessionById(sessionId) ?: return ""
        val msgs = chatDao.getMessagesOnce(sessionId)
        val sb = StringBuilder()
        sb.append("# ${session.title}\n\n")
        for (m in msgs) {
            val label = if (m.role == MessageRole.USER.name) "**You**" else "**Veax AI (${m.modelUsed})**"
            sb.append("$label:\n\n${m.content}\n\n---\n\n")
        }
        return sb.toString()
    }

    suspend fun exportAllChatsJson(): String {
        val sessions = chatDao.getAllSessionsOnce()
        val root = JSONObject()
        root.put("app", "Veax AI")
        root.put("version", 1)
        root.put("exportedAt", System.currentTimeMillis())
        val sessionsArr = JSONArray()
        for (s in sessions) {
            val sObj = JSONObject().apply {
                put("id", s.id)
                put("title", s.title)
                put("lastMessagePreview", s.lastMessagePreview)
                put("createdAt", s.createdAt)
                put("updatedAt", s.updatedAt)
                put("isPinned", s.isPinned)
                put("isFavorite", s.isFavorite)
                put("isArchived", s.isArchived)
                put("modelName", s.modelName)
            }
            val msgsArr = JSONArray()
            for (m in chatDao.getMessagesOnce(s.id)) {
                msgsArr.put(
                    JSONObject().apply {
                        put("id", m.id)
                        put("role", m.role)
                        put("content", m.content)
                        put("timestamp", m.timestamp)
                        put("modelUsed", m.modelUsed)
                        put("providerName", m.providerName)
                    }
                )
            }
            sObj.put("messages", msgsArr)
            sessionsArr.put(sObj)
        }
        root.put("sessions", sessionsArr)
        return root.toString(2)
    }

    suspend fun importChatsJson(rawJson: String): Result<Int> {
        return try {
            val root = JSONObject(rawJson)
            val sessionsArr = root.optJSONArray("sessions")
                ?: return Result.failure(IllegalArgumentException("Unsupported backup format: missing sessions array."))
            var count = 0
            for (i in 0 until sessionsArr.length()) {
                val sObj = sessionsArr.optJSONObject(i) ?: continue
                val newSessionId = UUID.randomUUID().toString()
                val title = sObj.optString("title", "Imported Chat")
                val preview = sObj.optString("lastMessagePreview", "")
                val created = sObj.optLong("createdAt", System.currentTimeMillis())
                val updated = sObj.optLong("updatedAt", System.currentTimeMillis())
                chatDao.insertSession(
                    ChatSessionEntity(
                        id = newSessionId,
                        title = title,
                        lastMessagePreview = preview,
                        createdAt = created,
                        updatedAt = updated,
                        isPinned = sObj.optBoolean("isPinned", false),
                        isFavorite = sObj.optBoolean("isFavorite", false),
                        isArchived = sObj.optBoolean("isArchived", false),
                        profileId = "",
                        modelName = sObj.optString("modelName", "")
                    )
                )
                val msgsArr = sObj.optJSONArray("messages") ?: JSONArray()
                for (j in 0 until msgsArr.length()) {
                    val mObj = msgsArr.optJSONObject(j) ?: continue
                    chatDao.insertMessage(
                        ChatMessageEntity(
                            id = UUID.randomUUID().toString(),
                            sessionId = newSessionId,
                            role = mObj.optString("role", MessageRole.USER.name),
                            content = mObj.optString("content", ""),
                            timestamp = mObj.optLong("timestamp", System.currentTimeMillis()),
                            attachmentsJson = "[]",
                            generatedImagePath = null,
                            webSourcesJson = "[]",
                            modelUsed = mObj.optString("modelUsed", ""),
                            providerName = mObj.optString("providerName", ""),
                            isError = false,
                            isStreaming = false
                        )
                    )
                }
                count++
            }
            Result.success(count)
        } catch (e: Exception) {
            Result.failure(IllegalArgumentException("Failed to parse chat backup JSON."))
        }
    }

    private fun ChatSessionEntity.toDomain() = ChatSession(
        id = id,
        title = title,
        lastMessagePreview = lastMessagePreview,
        createdAt = createdAt,
        updatedAt = updatedAt,
        isPinned = isPinned,
        isFavorite = isFavorite,
        isArchived = isArchived,
        profileId = profileId,
        modelName = modelName
    )

    private fun ChatMessageEntity.toDomain() = ChatMessage(
        id = id,
        sessionId = sessionId,
        role = runCatching { MessageRole.valueOf(role) }.getOrDefault(MessageRole.USER),
        content = content,
        timestamp = timestamp,
        attachments = decodeAttachmentsMetadata(attachmentsJson),
        generatedImagePath = generatedImagePath,
        webSources = decodeSources(webSourcesJson),
        modelUsed = modelUsed,
        providerName = providerName,
        isError = isError,
        isStreaming = isStreaming
    )

    private fun ChatMessage.toEntity() = ChatMessageEntity(
        id = id,
        sessionId = sessionId,
        role = role.name,
        content = content,
        timestamp = timestamp,
        attachmentsJson = encodeAttachmentsMetadata(attachments),
        generatedImagePath = generatedImagePath,
        webSourcesJson = encodeSources(webSources),
        modelUsed = modelUsed,
        providerName = providerName,
        isError = isError,
        isStreaming = isStreaming
    )

    private fun encodeAttachmentsMetadata(list: List<AttachmentItem>): String {
        val arr = JSONArray()
        for (a in list) {
            arr.put(
                JSONObject().apply {
                    put("id", a.id)
                    put("uri", a.uriString)
                    put("name", a.displayName)
                    put("mime", a.mimeType)
                    put("size", a.sizeBytes)
                    put("type", a.type.name)
                }
            )
        }
        return arr.toString()
    }

    private fun decodeAttachmentsMetadata(json: String): List<AttachmentItem> {
        if (json.isBlank() || json == "[]") return emptyList()
        return try {
            val arr = JSONArray(json)
            buildList {
                for (i in 0 until arr.length()) {
                    val o = arr.optJSONObject(i) ?: continue
                    add(
                        AttachmentItem(
                            id = o.optString("id"),
                            uriString = o.optString("uri"),
                            displayName = o.optString("name"),
                            mimeType = o.optString("mime"),
                            sizeBytes = o.optLong("size"),
                            type = runCatching { AttachmentType.valueOf(o.optString("type")) }
                                .getOrDefault(AttachmentType.TEXT)
                        )
                    )
                }
            }
        } catch (_: Exception) {
            emptyList()
        }
    }

    private fun encodeSources(list: List<WebSource>): String {
        val arr = JSONArray()
        for (s in list) {
            arr.put(
                JSONObject().apply {
                    put("title", s.title)
                    put("url", s.url)
                    put("snippet", s.snippet)
                }
            )
        }
        return arr.toString()
    }

    private fun decodeSources(json: String): List<WebSource> {
        if (json.isBlank() || json == "[]") return emptyList()
        return try {
            val arr = JSONArray(json)
            buildList {
                for (i in 0 until arr.length()) {
                    val o = arr.optJSONObject(i) ?: continue
                    add(
                        WebSource(
                            title = o.optString("title"),
                            url = o.optString("url"),
                            snippet = o.optString("snippet")
                        )
                    )
                }
            }
        } catch (_: Exception) {
            emptyList()
        }
    }
}
