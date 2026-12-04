package com.example.ui.chat

import android.app.Application
import android.net.Uri
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.example.VeaxApplication
import com.example.data.database.SavedItemEntity
import com.example.data.repository.UserPreferences
import com.example.domain.models.ApiProfile
import com.example.domain.models.AttachmentItem
import com.example.domain.models.ChatMessage
import com.example.domain.models.ChatSession
import com.example.domain.models.MessageRole
import com.example.domain.models.ProviderCapabilities
import com.example.domain.models.StreamChunk
import com.example.domain.models.WebSource
import com.example.utils.AttachmentProcessor
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import java.util.UUID

enum class HistoryFilter { ACTIVE, FAVORITES, ARCHIVED }

class ChatViewModel(application: Application) : AndroidViewModel(application) {

    private val app = application as VeaxApplication
    private val chatRepo = app.chatRepository
    private val apiRepo = app.apiProfileRepository
    private val prefsRepo = app.userPreferencesRepository

    private val _activeSessionId = MutableStateFlow<String?>(null)
    val activeSessionId: StateFlow<String?> = _activeSessionId.asStateFlow()

    private val _inMemoryMessages = MutableStateFlow<List<ChatMessage>>(emptyList())

    val messages: StateFlow<List<ChatMessage>> = _activeSessionId
        .flatMapLatest { sid ->
            if (sid.isNullOrBlank()) flowOf(emptyList()) else chatRepo.observeMessages(sid)
        }
        .combine(_inMemoryMessages) { dbMsgs, memMsgs ->
            if (dbMsgs.isNotEmpty()) dbMsgs else memMsgs
        }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val allProfiles: StateFlow<List<ApiProfile>> = apiRepo.allProfilesFlow
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val activeProfile: StateFlow<ApiProfile?> = apiRepo.defaultProfileFlow
        .combine(allProfiles) { def, all -> def ?: all.firstOrNull() }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), null)

    val preferences: StateFlow<UserPreferences> = prefsRepo.preferencesFlow
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), UserPreferences())

    private val _pendingAttachments = MutableStateFlow<List<AttachmentItem>>(emptyList())
    val pendingAttachments: StateFlow<List<AttachmentItem>> = _pendingAttachments.asStateFlow()

    private val _isStreaming = MutableStateFlow(false)
    val isStreaming: StateFlow<Boolean> = _isStreaming.asStateFlow()

    private val _webSearchEnabled = MutableStateFlow(false)
    val webSearchEnabled: StateFlow<Boolean> = _webSearchEnabled.asStateFlow()

    private val _historySearchQuery = MutableStateFlow("")
    private val _historyFilter = MutableStateFlow(HistoryFilter.ACTIVE)

    val historySessions: StateFlow<List<ChatSession>> = combine(_historySearchQuery, _historyFilter) { q, f ->
        q.trim() to f
    }.flatMapLatest { (query, filter) ->
        if (query.isNotEmpty()) {
            chatRepo.searchSessions(query)
        } else {
            when (filter) {
                HistoryFilter.ACTIVE -> chatRepo.observeActiveSessions()
                HistoryFilter.FAVORITES -> chatRepo.observeFavoriteSessions()
                HistoryFilter.ARCHIVED -> chatRepo.observeArchivedSessions()
            }
        }
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val savedItems: StateFlow<List<SavedItemEntity>> = chatRepo.observeSavedItems()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    private val _toastEvent = MutableSharedFlow<String>(extraBufferCapacity = 4)
    val toastEvent = _toastEvent.asSharedFlow()

    private var streamJob: Job? = null

    init {
        viewModelScope.launch {
            apiRepo.ensureBuiltInGeminiProfile()
        }
    }

    fun currentCapabilities(): ProviderCapabilities? {
        val p = activeProfile.value ?: return null
        return apiRepo.getCapabilities(p)
    }

    fun startNewChat() {
        stopGeneration()
        _activeSessionId.value = null
        _inMemoryMessages.value = emptyList()
        _pendingAttachments.value = emptyList()
    }

    fun openSession(sessionId: String) {
        stopGeneration()
        _inMemoryMessages.value = emptyList()
        _activeSessionId.value = sessionId
    }

    fun setHistoryQuery(query: String) {
        _historySearchQuery.value = query
    }

    fun setHistoryFilter(filter: HistoryFilter) {
        _historyFilter.value = filter
    }

    fun toggleWebSearch() {
        val next = !_webSearchEnabled.value
        _webSearchEnabled.value = next
        if (next && preferences.value.webSearchEndpoint.isBlank()) {
            _toastEvent.tryEmit("Configure a Web Search API endpoint in Settings to fetch live sources.")
        }
    }

    fun addAttachment(uri: Uri) {
        viewModelScope.launch {
            val supportsImages = currentCapabilities()?.supportsImageInput ?: false
            val res = AttachmentProcessor.processUri(app, uri, supportsImages)
            res.onSuccess { item ->
                _pendingAttachments.value = _pendingAttachments.value + item
                if (item.supportNote.isNotBlank()) {
                    _toastEvent.tryEmit(item.supportNote)
                }
            }.onFailure { err ->
                _toastEvent.tryEmit(err.message ?: "Could not attach file.")
            }
        }
    }

    fun removeAttachment(id: String) {
        _pendingAttachments.value = _pendingAttachments.value.filterNot { it.id == id }
    }

    fun sendMessage(rawText: String, customSystemOverride: String? = null) {
        val trimmed = rawText.trim()
        val attachments = _pendingAttachments.value
        if (trimmed.isEmpty() && attachments.isEmpty()) return
        if (_isStreaming.value) return

        viewModelScope.launch {
            val profile = apiRepo.getActiveProfile()
            val prefs = prefsRepo.getSnapshot()
            val saveHistory = prefs.saveChatHistory

            val sessionId = if (saveHistory) {
                val session = chatRepo.createOrGetSession(
                    sessionId = _activeSessionId.value,
                    firstMessagePreview = trimmed.ifBlank { attachments.firstOrNull()?.displayName ?: "Attachment" },
                    profile = profile
                )
                _activeSessionId.value = session.id
                session.id
            } else {
                _activeSessionId.value ?: UUID.randomUUID().toString().also { _activeSessionId.value = it }
            }

            val userMsg = ChatMessage(
                id = UUID.randomUUID().toString(),
                sessionId = sessionId,
                role = MessageRole.USER,
                content = trimmed,
                timestamp = System.currentTimeMillis(),
                attachments = attachments
            )
            _pendingAttachments.value = emptyList()

            if (saveHistory) {
                chatRepo.insertMessage(userMsg, true)
            } else {
                _inMemoryMessages.value = _inMemoryMessages.value + userMsg
            }

            if (profile == null) {
                val errMsg = ChatMessage(
                    id = UUID.randomUUID().toString(),
                    sessionId = sessionId,
                    role = MessageRole.ASSISTANT,
                    content = "No API provider configured yet. Open API Configuration from the menu or tap Upgrade to add your OpenAI, Gemini, Anthropic, or Custom API key.",
                    timestamp = System.currentTimeMillis() + 1,
                    isError = true
                )
                if (saveHistory) chatRepo.insertMessage(errMsg, true)
                else _inMemoryMessages.value = _inMemoryMessages.value + errMsg
                return@launch
            }

            val historyForCall = if (saveHistory) chatRepo.getMessagesOnce(sessionId) else _inMemoryMessages.value
            executeAiStream(
                sessionId = sessionId,
                profile = profile,
                historyForCall = historyForCall,
                attachments = attachments,
                saveHistory = saveHistory,
                customSystemOverride = customSystemOverride
            )
        }
    }

    private fun executeAiStream(
        sessionId: String,
        profile: ApiProfile,
        historyForCall: List<ChatMessage>,
        attachments: List<AttachmentItem>,
        saveHistory: Boolean,
        customSystemOverride: String? = null
    ) {
        streamJob?.cancel()
        val assistantMsgId = UUID.randomUUID().toString()
        val initialAssistant = ChatMessage(
            id = assistantMsgId,
            sessionId = sessionId,
            role = MessageRole.ASSISTANT,
            content = "",
            timestamp = System.currentTimeMillis() + 2,
            modelUsed = profile.modelName,
            providerName = profile.providerType.displayName,
            isStreaming = true
        )

        _isStreaming.value = true
        streamJob = viewModelScope.launch {
            if (saveHistory) {
                chatRepo.insertMessage(initialAssistant, true)
            } else {
                _inMemoryMessages.value = _inMemoryMessages.value + initialAssistant
            }

            val contentBuilder = StringBuilder()
            var latestSources: List<WebSource> = emptyList()

            try {
                chatRepo.streamCompletion(
                    profile = profile,
                    history = historyForCall.filterNot { it.isError },
                    attachments = attachments,
                    useWebSearch = _webSearchEnabled.value,
                    customSystemOverride = customSystemOverride
                ).collect { chunk ->
                    when (chunk) {
                        is StreamChunk.Sources -> {
                            latestSources = chunk.sources
                        }
                        is StreamChunk.Delta -> {
                            contentBuilder.append(chunk.text)
                            val updated = initialAssistant.copy(
                                content = contentBuilder.toString(),
                                webSources = latestSources,
                                isStreaming = true
                            )
                            if (saveHistory) chatRepo.updateMessage(updated)
                            else replaceInMemory(updated)
                        }
                        is StreamChunk.Completed -> {
                            val finalMsg = initialAssistant.copy(
                                content = chunk.fullText,
                                webSources = latestSources,
                                isStreaming = false,
                                isError = false
                            )
                            if (saveHistory) chatRepo.updateMessage(finalMsg)
                            else replaceInMemory(finalMsg)
                        }
                        is StreamChunk.Failed -> {
                            val text = if (contentBuilder.isNotEmpty()) {
                                "${contentBuilder}\n\n[Interrupted: ${chunk.error.userMessage}]"
                            } else {
                                buildString {
                                    append(chunk.error.userMessage)
                                    if (chunk.error.actionHint.isNotBlank()) {
                                        append("\n\n").append(chunk.error.actionHint)
                                    }
                                }
                            }
                            val errMsg = initialAssistant.copy(
                                content = text,
                                webSources = latestSources,
                                isStreaming = false,
                                isError = true
                            )
                            if (saveHistory) chatRepo.updateMessage(errMsg)
                            else replaceInMemory(errMsg)
                        }
                    }
                }
            } finally {
                _isStreaming.value = false
            }
        }
    }

    fun stopGeneration() {
        streamJob?.cancel()
        streamJob = null
        _isStreaming.value = false
        val sid = _activeSessionId.value ?: return
        viewModelScope.launch {
            val msgs = if (prefsRepo.getSnapshot().saveChatHistory) chatRepo.getMessagesOnce(sid) else _inMemoryMessages.value
            msgs.filter { it.isStreaming }.forEach { streamingMsg ->
                val finalized = streamingMsg.copy(
                    content = streamingMsg.content.ifBlank { "[Generation stopped]" },
                    isStreaming = false
                )
                if (prefsRepo.getSnapshot().saveChatHistory) chatRepo.updateMessage(finalized)
                else replaceInMemory(finalized)
            }
        }
    }

    fun regenerateResponse(assistantMessageId: String) {
        val sid = _activeSessionId.value ?: return
        if (_isStreaming.value) return
        viewModelScope.launch {
            val profile = apiRepo.getActiveProfile() ?: return@launch
            val saveHistory = prefsRepo.getSnapshot().saveChatHistory
            val msgs = if (saveHistory) chatRepo.getMessagesOnce(sid) else _inMemoryMessages.value
            val targetIdx = msgs.indexOfFirst { it.id == assistantMessageId }
            if (targetIdx < 0) return@launch
            val precedingUser = msgs.take(targetIdx).lastOrNull { it.role == MessageRole.USER } ?: return@launch
            if (saveHistory) {
                chatRepo.deleteMessagesAfter(sid, precedingUser.timestamp)
            } else {
                _inMemoryMessages.value = msgs.filter { it.timestamp <= precedingUser.timestamp }
            }
            val updatedHistory = if (saveHistory) chatRepo.getMessagesOnce(sid) else _inMemoryMessages.value
            executeAiStream(sid, profile, updatedHistory, emptyList(), saveHistory)
        }
    }

    fun editAndResendUserMessage(userMessageId: String, newText: String) {
        val trimmed = newText.trim()
        val sid = _activeSessionId.value ?: return
        if (trimmed.isEmpty() || _isStreaming.value) return
        viewModelScope.launch {
            val profile = apiRepo.getActiveProfile() ?: return@launch
            val saveHistory = prefsRepo.getSnapshot().saveChatHistory
            val msgs = if (saveHistory) chatRepo.getMessagesOnce(sid) else _inMemoryMessages.value
            val target = msgs.firstOrNull { it.id == userMessageId } ?: return@launch
            val edited = target.copy(content = trimmed)
            if (saveHistory) {
                chatRepo.updateMessage(edited)
                chatRepo.deleteMessagesAfter(sid, target.timestamp)
            } else {
                _inMemoryMessages.value = msgs.filter { it.timestamp <= target.timestamp }
                    .map { if (it.id == userMessageId) edited else it }
            }
            val history = if (saveHistory) chatRepo.getMessagesOnce(sid) else _inMemoryMessages.value
            executeAiStream(sid, profile, history, emptyList(), saveHistory)
        }
    }

    fun deleteMessage(messageId: String) {
        viewModelScope.launch {
            chatRepo.deleteMessage(messageId)
            _inMemoryMessages.value = _inMemoryMessages.value.filterNot { it.id == messageId }
        }
    }

    fun saveBookmark(message: ChatMessage) {
        viewModelScope.launch {
            chatRepo.saveItem(
                title = message.content.lineSequence().firstOrNull()?.take(60) ?: "Saved AI Response",
                content = message.content,
                imagePath = message.generatedImagePath,
                modelUsed = message.modelUsed
            )
            _toastEvent.tryEmit("Saved to Saved Items")
        }
    }

    fun deleteSavedItem(id: String) {
        viewModelScope.launch { chatRepo.deleteSavedItem(id) }
    }

    fun renameSession(sessionId: String, title: String) {
        viewModelScope.launch { chatRepo.renameSession(sessionId, title) }
    }

    fun togglePinSession(sessionId: String) {
        viewModelScope.launch { chatRepo.togglePin(sessionId) }
    }

    fun toggleFavoriteSession(sessionId: String) {
        viewModelScope.launch { chatRepo.toggleFavorite(sessionId) }
    }

    fun toggleArchiveSession(sessionId: String) {
        viewModelScope.launch { chatRepo.toggleArchive(sessionId) }
    }

    fun deleteSession(sessionId: String) {
        viewModelScope.launch {
            if (_activeSessionId.value == sessionId) _activeSessionId.value = null
            chatRepo.deleteSession(sessionId)
        }
    }

    fun switchDefaultProfile(profileId: String) {
        viewModelScope.launch {
            apiRepo.setDefaultProfile(profileId)
            _toastEvent.tryEmit("Switched active API profile")
        }
    }

    suspend fun exportSessionMarkdown(sessionId: String): String =
        chatRepo.exportSessionMarkdown(sessionId)

    suspend fun exportAllChatsJson(): String = chatRepo.exportAllChatsJson()

    fun importChatsJson(rawJson: String) {
        viewModelScope.launch {
            chatRepo.importChatsJson(rawJson)
                .onSuccess { count -> _toastEvent.tryEmit("Imported $count conversations") }
                .onFailure { err -> _toastEvent.tryEmit(err.message ?: "Import failed") }
        }
    }

    private fun replaceInMemory(updated: ChatMessage) {
        _inMemoryMessages.value = _inMemoryMessages.value.map {
            if (it.id == updated.id) updated else it
        }
    }
}
