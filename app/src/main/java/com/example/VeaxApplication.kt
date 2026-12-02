package com.example

import android.app.Application
import com.example.data.api.AdapterFactory
import com.example.data.api.OkHttpProvider
import com.example.data.api.WebSearchService
import com.example.data.database.VeaxDatabase
import com.example.data.repository.ApiProfileRepository
import com.example.data.repository.ChatRepository
import com.example.data.repository.UserPreferencesRepository
import com.example.data.security.ApiKeyVault

class VeaxApplication : Application() {

    lateinit var database: VeaxDatabase
        private set
    lateinit var apiKeyVault: ApiKeyVault
        private set
    lateinit var okHttpProvider: OkHttpProvider
        private set
    lateinit var adapterFactory: AdapterFactory
        private set
    lateinit var userPreferencesRepository: UserPreferencesRepository
        private set
    lateinit var apiProfileRepository: ApiProfileRepository
        private set
    lateinit var chatRepository: ChatRepository
        private set

    override fun onCreate() {
        super.onCreate()
        database = VeaxDatabase.getInstance(this)
        apiKeyVault = ApiKeyVault(this)
        okHttpProvider = OkHttpProvider(this)
        adapterFactory = AdapterFactory(this, okHttpProvider)
        userPreferencesRepository = UserPreferencesRepository(this)
        apiProfileRepository = ApiProfileRepository(
            dao = database.apiProfileDao(),
            keyVault = apiKeyVault,
            adapterFactory = adapterFactory
        )
        chatRepository = ChatRepository(
            chatDao = database.chatDao(),
            adapterFactory = adapterFactory,
            keyVault = apiKeyVault,
            prefsRepo = userPreferencesRepository,
            webSearchService = WebSearchService()
        )
    }
}
