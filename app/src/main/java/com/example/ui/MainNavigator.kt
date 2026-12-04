package com.example.ui

interface MainNavigator {
    fun openDrawer()
    fun navigateToHome()
    fun navigateToChat(sessionId: String? = null)
    fun navigateToHistory(focusSearch: Boolean = false)
    fun navigateToTools(initialTabIndex: Int = 0)
    fun navigateToApiSettings()
    fun navigateToSettings()
    fun navigateToVoiceMode()
    fun navigateToSavedItems()
    fun navigateToProfile()
    fun applyUserThemePreferences()
}
