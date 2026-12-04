package com.example.data.repository

import com.example.data.api.AdapterFactory
import com.example.data.api.GeminiModelNormalizer
import com.example.data.database.ApiProfileDao
import com.example.data.database.ApiProfileEntity
import com.example.data.security.ApiKeyVault
import com.example.domain.models.ApiProfile
import com.example.domain.models.ConnectionStatus
import com.example.domain.models.ConnectionTestResult
import com.example.domain.models.ProviderCapabilities
import com.example.domain.models.ProviderType
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import java.util.UUID

class ApiProfileRepository(
    private val dao: ApiProfileDao,
    private val keyVault: ApiKeyVault,
    private val adapterFactory: AdapterFactory
) {

    val allProfilesFlow: Flow<List<ApiProfile>> = dao.observeAllProfiles().map { list ->
        list.map { it.toDomain() }
    }

    val defaultProfileFlow: Flow<ApiProfile?> = dao.observeDefaultProfile().map { entity ->
        entity?.toDomain()
    }

    suspend fun getActiveProfile(): ApiProfile? {
        val def = dao.getDefaultProfileOnce() ?: dao.getAllProfilesOnce().firstOrNull()
        return def?.toDomain()
    }

    suspend fun ensureBuiltInGeminiProfile() {
        val existing = dao.getAllProfilesOnce()
        for (entity in existing) {
            val provider = ProviderType.fromName(entity.providerType)
            val isGemini = provider == ProviderType.GEMINI ||
                provider == ProviderType.FIREBASE_GEMINI ||
                entity.modelName.contains("gemini", ignoreCase = true) ||
                entity.baseUrl.contains("generativelanguage.googleapis.com", ignoreCase = true)
            if (isGemini) {
                val fixedModel = GeminiModelNormalizer.normalizeChatModel(entity.modelName)
                val fixedBase = when (provider) {
                    ProviderType.OPENAI, ProviderType.OPENAI_RESPONSES ->
                        GeminiModelNormalizer.normalizeOpenAiBaseUrl(entity.baseUrl)
                    ProviderType.GEMINI ->
                        GeminiModelNormalizer.normalizeGeminiRestBaseUrl(entity.baseUrl)
                    else -> entity.baseUrl
                }
                if (fixedModel != entity.modelName || fixedBase != entity.baseUrl) {
                    dao.updateProfile(
                        entity.copy(
                            modelName = fixedModel,
                            baseUrl = fixedBase,
                            connectionStatus = ConnectionStatus.UNTESTED.name,
                            lastErrorMessage = "",
                            updatedAt = System.currentTimeMillis()
                        )
                    )
                }
            }
        }

        if (existing.none { it.id == ApiProfile.BUILTIN_GEMINI_ID }) {
            val builtIn = ApiProfile(
                id = ApiProfile.BUILTIN_GEMINI_ID,
                profileName = "Veax Gemini (Built-in)",
                providerType = ProviderType.FIREBASE_GEMINI,
                baseUrl = ProviderType.FIREBASE_GEMINI.defaultBaseUrl,
                modelName = ProviderType.FIREBASE_GEMINI.defaultModel,
                isDefault = existing.isEmpty(),
                streamingEnabled = true,
                connectionStatus = ConnectionStatus.CONNECTED
            )
            dao.insertProfile(builtIn.toEntity())
        }
    }

    suspend fun getProfileById(id: String): ApiProfile? = dao.getProfileById(id)?.toDomain()

    fun getDecryptedApiKey(profileId: String): String = keyVault.getApiKey(profileId)

    suspend fun saveProfile(profile: ApiProfile, newApiKey: String?) {
        val existingCount = dao.getAllProfilesOnce().size
        val shouldBeDefault = profile.isDefault || existingCount == 0
        if (shouldBeDefault) {
            dao.clearDefaultFlags()
        }
        val isGemini = profile.providerType == ProviderType.GEMINI ||
            profile.providerType == ProviderType.FIREBASE_GEMINI ||
            profile.modelName.contains("gemini", ignoreCase = true) ||
            profile.baseUrl.contains("generativelanguage.googleapis.com", ignoreCase = true)
        val normalizedModel = if (isGemini) {
            GeminiModelNormalizer.normalizeChatModel(profile.modelName)
        } else {
            profile.modelName
        }
        val normalizedBase = when (profile.providerType) {
            ProviderType.OPENAI, ProviderType.OPENAI_RESPONSES ->
                GeminiModelNormalizer.normalizeOpenAiBaseUrl(profile.baseUrl)
            ProviderType.GEMINI ->
                GeminiModelNormalizer.normalizeGeminiRestBaseUrl(profile.baseUrl)
            else -> profile.baseUrl
        }
        val entity = profile.copy(
            modelName = normalizedModel,
            baseUrl = normalizedBase,
            isDefault = shouldBeDefault,
            updatedAt = System.currentTimeMillis()
        ).toEntity()
        dao.insertProfile(entity)
        if (newApiKey != null) {
            if (newApiKey.isNotBlank()) {
                keyVault.saveApiKey(profile.id, newApiKey)
            }
        }
    }

    suspend fun clearApiKey(profileId: String) {
        keyVault.deleteApiKey(profileId)
    }

    suspend fun deleteProfile(profileId: String) {
        keyVault.deleteApiKey(profileId)
        dao.deleteProfileById(profileId)
        val remaining = dao.getAllProfilesOnce()
        if (remaining.isNotEmpty() && remaining.none { it.isDefault }) {
            dao.setDefaultProfile(remaining.first().id)
        }
    }

    suspend fun duplicateProfile(profileId: String) {
        val original = dao.getProfileById(profileId) ?: return
        val newId = UUID.randomUUID().toString()
        val copy = original.copy(
            id = newId,
            profileName = "${original.profileName} (Copy)",
            isDefault = false,
            connectionStatus = ConnectionStatus.UNTESTED.name,
            lastErrorMessage = "",
            updatedAt = System.currentTimeMillis()
        )
        dao.insertProfile(copy)
        val key = keyVault.getApiKey(profileId)
        if (key.isNotBlank()) {
            keyVault.saveApiKey(newId, key)
        }
    }

    suspend fun setDefaultProfile(profileId: String) {
        dao.setDefaultProfile(profileId)
    }

    suspend fun testConnection(profile: ApiProfile, overrideApiKey: String? = null): ConnectionTestResult {
        val key = overrideApiKey?.takeIf { it.isNotBlank() } ?: keyVault.getApiKey(profile.id)
        val adapter = adapterFactory.getAdapter(profile.providerType)
        val result = adapter.testConnection(profile, key)
        val existing = dao.getProfileById(profile.id)
        if (existing != null) {
            dao.updateProfile(
                existing.copy(
                    connectionStatus = if (result.isSuccess) ConnectionStatus.CONNECTED.name else ConnectionStatus.ERROR.name,
                    lastErrorMessage = if (result.isSuccess) "" else result.message,
                    updatedAt = System.currentTimeMillis()
                )
            )
        }
        return result
    }

    suspend fun fetchAvailableModels(profile: ApiProfile, overrideApiKey: String? = null): Result<List<String>> {
        val key = overrideApiKey?.takeIf { it.isNotBlank() } ?: keyVault.getApiKey(profile.id)
        if (key.isBlank() && profile.providerType.requiresApiKey) {
            return Result.failure(IllegalStateException("Enter an API key first to fetch models."))
        }
        return adapterFactory.getAdapter(profile.providerType).fetchModels(profile, key)
    }

    fun getCapabilities(profile: ApiProfile): ProviderCapabilities {
        return adapterFactory.getAdapter(profile.providerType).capabilities(profile)
    }

    suspend fun deleteAllProfilesAndKeys() {
        keyVault.clearAllCredentials()
        dao.deleteAllProfiles()
    }

    private fun ApiProfileEntity.toDomain(): ApiProfile {
        return ApiProfile(
            id = id,
            profileName = profileName,
            providerType = ProviderType.fromName(providerType),
            baseUrl = baseUrl,
            modelName = modelName,
            customHeadersJson = customHeadersJson,
            apiVersion = apiVersion,
            timeoutSeconds = timeoutSeconds,
            maxOutputTokens = maxOutputTokens,
            temperature = temperature,
            streamingEnabled = streamingEnabled,
            isDefault = isDefault,
            connectionStatus = runCatching { ConnectionStatus.valueOf(connectionStatus) }
                .getOrDefault(ConnectionStatus.UNTESTED),
            lastErrorMessage = lastErrorMessage,
            customHttpMethod = customHttpMethod,
            customEndpointPath = customEndpointPath,
            customAuthHeaderName = customAuthHeaderName,
            customAuthPrefix = customAuthPrefix,
            customRequestTemplate = customRequestTemplate,
            customResponseJsonPath = customResponseJsonPath,
            customStreamJsonPath = customStreamJsonPath,
            customSupportStreaming = customSupportStreaming,
            hasApiKey = keyVault.hasApiKey(id),
            maskedKeyPreview = keyVault.getMaskedPreview(id),
            updatedAt = updatedAt
        )
    }

    private fun ApiProfile.toEntity(): ApiProfileEntity {
        return ApiProfileEntity(
            id = id,
            profileName = profileName,
            providerType = providerType.name,
            baseUrl = baseUrl,
            modelName = modelName,
            customHeadersJson = customHeadersJson,
            apiVersion = apiVersion,
            timeoutSeconds = timeoutSeconds,
            maxOutputTokens = maxOutputTokens,
            temperature = temperature,
            streamingEnabled = streamingEnabled,
            isDefault = isDefault,
            connectionStatus = connectionStatus.name,
            lastErrorMessage = lastErrorMessage,
            customHttpMethod = customHttpMethod,
            customEndpointPath = customEndpointPath,
            customAuthHeaderName = customAuthHeaderName,
            customAuthPrefix = customAuthPrefix,
            customRequestTemplate = customRequestTemplate,
            customResponseJsonPath = customResponseJsonPath,
            customStreamJsonPath = customStreamJsonPath,
            customSupportStreaming = customSupportStreaming,
            updatedAt = updatedAt
        )
    }
}
