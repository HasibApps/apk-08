package com.example.data.repository

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.floatPreferencesKey
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map

private val Context.dataStore: DataStore<Preferences> by preferencesDataStore(name = "veax_user_prefs")

enum class ThemeMode { DARK, LIGHT, SYSTEM }
enum class AccentTheme { PURPLE, CYAN, GREEN }
enum class FontSizeScale(val spMultiplier: Float) { SMALL(0.9f), MEDIUM(1.0f), LARGE(1.15f) }
enum class ChatBubbleStyle { MODERN_PILL, COMPACT_CARD, MINIMAL }

data class UserPreferences(
    val themeMode: ThemeMode = ThemeMode.DARK,
    val accentTheme: AccentTheme = AccentTheme.PURPLE,
    val fontSizeScale: FontSizeScale = FontSizeScale.MEDIUM,
    val chatBubbleStyle: ChatBubbleStyle = ChatBubbleStyle.MODERN_PILL,
    val defaultTemperature: Float = 0.7f,
    val defaultMaxTokens: Int = 2048,
    val defaultStreaming: Boolean = true,
    val systemInstructions: String = "You are Veax AI, a helpful, accurate, and thoughtful AI assistant.",
    val responseLanguage: String = "Auto",
    val saveChatHistory: Boolean = true,
    val autoScroll: Boolean = true,
    val enterToSend: Boolean = false,
    val markdownRendering: Boolean = true,
    val codeHighlighting: Boolean = true,
    val appLockEnabled: Boolean = false,
    val useBackendProxy: Boolean = false,
    val backendProxyUrl: String = "",
    val webSearchEnabled: Boolean = false,
    val webSearchEndpoint: String = "",
    val profileName: String = ""
)

class UserPreferencesRepository(private val context: Context) {

    private object Keys {
        val THEME_MODE = stringPreferencesKey("theme_mode")
        val ACCENT_THEME = stringPreferencesKey("accent_theme")
        val FONT_SIZE_SCALE = stringPreferencesKey("font_size_scale")
        val BUBBLE_STYLE = stringPreferencesKey("bubble_style")
        val DEFAULT_TEMP = floatPreferencesKey("default_temp")
        val DEFAULT_MAX_TOKENS = intPreferencesKey("default_max_tokens")
        val DEFAULT_STREAMING = booleanPreferencesKey("default_streaming")
        val SYSTEM_INSTRUCTIONS = stringPreferencesKey("system_instructions")
        val RESPONSE_LANGUAGE = stringPreferencesKey("response_language")
        val SAVE_HISTORY = booleanPreferencesKey("save_history")
        val AUTO_SCROLL = booleanPreferencesKey("auto_scroll")
        val ENTER_TO_SEND = booleanPreferencesKey("enter_to_send")
        val MARKDOWN = booleanPreferencesKey("markdown_rendering")
        val CODE_HIGHLIGHT = booleanPreferencesKey("code_highlighting")
        val APP_LOCK = booleanPreferencesKey("app_lock_enabled")
        val USE_PROXY = booleanPreferencesKey("use_backend_proxy")
        val PROXY_URL = stringPreferencesKey("backend_proxy_url")
        val WEB_SEARCH_ENABLED = booleanPreferencesKey("web_search_enabled")
        val WEB_SEARCH_ENDPOINT = stringPreferencesKey("web_search_endpoint")
        val PROFILE_NAME = stringPreferencesKey("profile_name")
    }

    val preferencesFlow: Flow<UserPreferences> = context.dataStore.data.map { p ->
        UserPreferences(
            themeMode = runCatching { ThemeMode.valueOf(p[Keys.THEME_MODE] ?: "DARK") }.getOrDefault(ThemeMode.DARK),
            accentTheme = runCatching { AccentTheme.valueOf(p[Keys.ACCENT_THEME] ?: "PURPLE") }.getOrDefault(AccentTheme.PURPLE),
            fontSizeScale = runCatching { FontSizeScale.valueOf(p[Keys.FONT_SIZE_SCALE] ?: "MEDIUM") }.getOrDefault(FontSizeScale.MEDIUM),
            chatBubbleStyle = runCatching { ChatBubbleStyle.valueOf(p[Keys.BUBBLE_STYLE] ?: "MODERN_PILL") }.getOrDefault(ChatBubbleStyle.MODERN_PILL),
            defaultTemperature = p[Keys.DEFAULT_TEMP] ?: 0.7f,
            defaultMaxTokens = p[Keys.DEFAULT_MAX_TOKENS] ?: 2048,
            defaultStreaming = p[Keys.DEFAULT_STREAMING] ?: true,
            systemInstructions = p[Keys.SYSTEM_INSTRUCTIONS]
                ?: "You are Veax AI, a helpful, accurate, and thoughtful AI assistant.",
            responseLanguage = p[Keys.RESPONSE_LANGUAGE] ?: "Auto",
            saveChatHistory = p[Keys.SAVE_HISTORY] ?: true,
            autoScroll = p[Keys.AUTO_SCROLL] ?: true,
            enterToSend = p[Keys.ENTER_TO_SEND] ?: false,
            markdownRendering = p[Keys.MARKDOWN] ?: true,
            codeHighlighting = p[Keys.CODE_HIGHLIGHT] ?: true,
            appLockEnabled = p[Keys.APP_LOCK] ?: false,
            useBackendProxy = p[Keys.USE_PROXY] ?: false,
            backendProxyUrl = p[Keys.PROXY_URL] ?: "",
            webSearchEnabled = p[Keys.WEB_SEARCH_ENABLED] ?: false,
            webSearchEndpoint = p[Keys.WEB_SEARCH_ENDPOINT] ?: "",
            profileName = p[Keys.PROFILE_NAME] ?: ""
        )
    }

    suspend fun getSnapshot(): UserPreferences = preferencesFlow.first()

    suspend fun update(transform: (UserPreferences) -> UserPreferences) {
        val current = getSnapshot()
        val next = transform(current)
        context.dataStore.edit { p ->
            p[Keys.THEME_MODE] = next.themeMode.name
            p[Keys.ACCENT_THEME] = next.accentTheme.name
            p[Keys.FONT_SIZE_SCALE] = next.fontSizeScale.name
            p[Keys.BUBBLE_STYLE] = next.chatBubbleStyle.name
            p[Keys.DEFAULT_TEMP] = next.defaultTemperature
            p[Keys.DEFAULT_MAX_TOKENS] = next.defaultMaxTokens
            p[Keys.DEFAULT_STREAMING] = next.defaultStreaming
            p[Keys.SYSTEM_INSTRUCTIONS] = next.systemInstructions
            p[Keys.RESPONSE_LANGUAGE] = next.responseLanguage
            p[Keys.SAVE_HISTORY] = next.saveChatHistory
            p[Keys.AUTO_SCROLL] = next.autoScroll
            p[Keys.ENTER_TO_SEND] = next.enterToSend
            p[Keys.MARKDOWN] = next.markdownRendering
            p[Keys.CODE_HIGHLIGHT] = next.codeHighlighting
            p[Keys.APP_LOCK] = next.appLockEnabled
            p[Keys.USE_PROXY] = next.useBackendProxy
            p[Keys.PROXY_URL] = next.backendProxyUrl
            p[Keys.WEB_SEARCH_ENABLED] = next.webSearchEnabled
            p[Keys.WEB_SEARCH_ENDPOINT] = next.webSearchEndpoint
            p[Keys.PROFILE_NAME] = next.profileName
        }
    }

    suspend fun resetToDefaults() {
        context.dataStore.edit { it.clear() }
    }
}
