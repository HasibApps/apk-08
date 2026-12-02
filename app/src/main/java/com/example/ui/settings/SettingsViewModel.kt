package com.example.ui.settings

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.example.VeaxApplication
import com.example.data.repository.UserPreferences
import com.example.domain.models.ApiProfile
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

class SettingsViewModel(application: Application) : AndroidViewModel(application) {

    private val app = application as VeaxApplication
    private val prefsRepo = app.userPreferencesRepository
    private val chatRepo = app.chatRepository
    private val apiRepo = app.apiProfileRepository
    private val vault = app.apiKeyVault

    val preferences: StateFlow<UserPreferences> = prefsRepo.preferencesFlow
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), UserPreferences())

    val activeProfile: StateFlow<ApiProfile?> = apiRepo.defaultProfileFlow
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), null)

    fun updatePreferences(transform: (UserPreferences) -> UserPreferences) {
        viewModelScope.launch {
            prefsRepo.update(transform)
        }
    }

    fun saveWebSearchApiKey(key: String) {
        vault.saveWebSearchApiKey(key)
    }

    fun getWebSearchApiKey(): String = vault.getWebSearchApiKey()

    fun deleteChatHistory() {
        viewModelScope.launch {
            chatRepo.clearAllHistory()
        }
    }

    fun clearAllLocalData() {
        viewModelScope.launch {
            chatRepo.clearAllHistory()
            apiRepo.deleteAllProfilesAndKeys()
            prefsRepo.resetToDefaults()
        }
    }

    suspend fun exportAllChatsJson(): String = chatRepo.exportAllChatsJson()
}
