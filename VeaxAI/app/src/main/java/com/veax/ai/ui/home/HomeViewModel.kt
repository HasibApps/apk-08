package com.veax.ai.ui.home

import androidx.annotation.StringRes
import androidx.lifecycle.ViewModel
import com.veax.ai.R
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.flow.update

/** The three shortcut workflows on the home screen. */
enum class QuickMode(@StringRes val hintRes: Int) {
    LEARN(R.string.hint_learn),
    IMAGE(R.string.hint_image),
    WRITE(R.string.hint_write)
}

data class HomeUiState(val mode: QuickMode? = null)

sealed interface HomeEvent {
    /** Tell the user which roadmap phase delivers a feature that is not built yet. */
    data class PhasePending(@StringRes val featureRes: Int, val phase: Int) : HomeEvent
    data object FocusInput : HomeEvent
    data object ClearInput : HomeEvent
}

/**
 * Activity-scoped so the navigation drawer (MainActivity) and HomeFragment share one instance.
 * Features that belong to later phases emit [HomeEvent.PhasePending] instead of faking a result.
 */
class HomeViewModel : ViewModel() {

    private val _state = MutableStateFlow(HomeUiState())
    val state: StateFlow<HomeUiState> = _state.asStateFlow()

    private val _events = Channel<HomeEvent>(Channel.BUFFERED)
    val events = _events.receiveAsFlow()

    fun onQuickAction(mode: QuickMode) {
        val selecting = _state.value.mode != mode
        _state.update { it.copy(mode = if (selecting) mode else null) }
        if (selecting) _events.trySend(HomeEvent.FocusInput)
    }

    fun onNewChat() {
        _state.value = HomeUiState()
        _events.trySend(HomeEvent.ClearInput)
    }

    // ---- Wired to real implementations in later phases ----
    fun onSendRequested() = pending(R.string.feature_chat_engine, 3)
    fun onAttachRequested() = pending(R.string.feature_attachments, 5)
    fun onVoiceModeRequested() = pending(R.string.feature_voice_mode, 6)
    fun onUpgradeRequested() = pending(R.string.feature_api_config, 2)

    fun onDrawerItem(itemId: Int) {
        when (itemId) {
            R.id.nav_new_chat -> onNewChat()
            R.id.nav_search, R.id.nav_history, R.id.nav_saved -> pending(R.string.feature_history, 4)
            R.id.nav_tools -> pending(R.string.feature_tools, 7)
            R.id.nav_image_generation -> pending(R.string.feature_image_generation, 7)
            R.id.nav_api_config -> pending(R.string.feature_api_config, 2)
            R.id.nav_settings -> pending(R.string.feature_settings, 8)
            R.id.nav_help -> pending(R.string.feature_help, 8)
            R.id.nav_about -> pending(R.string.feature_about, 8)
        }
    }

    private fun pending(@StringRes featureRes: Int, phase: Int) {
        _events.trySend(HomeEvent.PhasePending(featureRes, phase))
    }
}
