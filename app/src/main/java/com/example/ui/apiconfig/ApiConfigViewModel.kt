package com.example.ui.apiconfig

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.example.VeaxApplication
import com.example.domain.models.ApiProfile
import com.example.domain.models.ConnectionTestResult
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

class ApiConfigViewModel(application: Application) : AndroidViewModel(application) {

    private val repo = (application as VeaxApplication).apiProfileRepository

    val profiles: StateFlow<List<ApiProfile>> = repo.allProfilesFlow
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    private val _events = MutableSharedFlow<String>(extraBufferCapacity = 4)
    val events = _events.asSharedFlow()

    fun getDecryptedKey(profileId: String): String = repo.getDecryptedApiKey(profileId)

    fun saveProfile(profile: ApiProfile, apiKey: String?) {
        viewModelScope.launch {
            repo.saveProfile(profile, apiKey)
            _events.tryEmit("Saved ${profile.profileName}")
        }
    }

    fun deleteProfile(profileId: String) {
        viewModelScope.launch {
            repo.deleteProfile(profileId)
            _events.tryEmit("Profile deleted")
        }
    }

    fun duplicateProfile(profileId: String) {
        viewModelScope.launch {
            repo.duplicateProfile(profileId)
            _events.tryEmit("Profile duplicated")
        }
    }

    fun setDefaultProfile(profileId: String) {
        viewModelScope.launch {
            repo.setDefaultProfile(profileId)
            _events.tryEmit("Default API updated")
        }
    }

    suspend fun testConnection(profile: ApiProfile, overrideKey: String? = null): ConnectionTestResult {
        return repo.testConnection(profile, overrideKey)
    }

    suspend fun fetchModels(profile: ApiProfile, overrideKey: String? = null): Result<List<String>> {
        return repo.fetchAvailableModels(profile, overrideKey)
    }
}
