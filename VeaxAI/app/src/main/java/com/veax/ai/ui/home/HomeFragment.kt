package com.veax.ai.ui.home

import android.app.Activity
import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.os.Bundle
import android.speech.RecognizerIntent
import android.text.InputType
import android.view.View
import android.view.inputmethod.EditorInfo
import android.view.inputmethod.InputMethodManager
import androidx.activity.result.contract.ActivityResultContracts
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.isVisible
import androidx.core.view.updatePadding
import androidx.core.widget.doAfterTextChanged
import androidx.fragment.app.Fragment
import androidx.fragment.app.activityViewModels
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import com.google.android.material.snackbar.Snackbar
import com.veax.ai.MainActivity
import com.veax.ai.R
import com.veax.ai.databinding.FragmentHomeBinding
import com.veax.ai.utils.applyPressAnimation
import com.veax.ai.utils.crossfade
import kotlinx.coroutines.launch
import java.util.Locale
import kotlin.math.max

class HomeFragment : Fragment(R.layout.fragment_home) {

    private var _binding: FragmentHomeBinding? = null
    private val binding get() = _binding!!

    private val viewModel: HomeViewModel by activityViewModels()

    private val speechLauncher =
        registerForActivityResult(ActivityResultContracts.StartActivityForResult()) { result ->
            if (result.resultCode != Activity.RESULT_OK) return@registerForActivityResult
            val spoken = result.data
                ?.getStringArrayListExtra(RecognizerIntent.EXTRA_RESULTS)
                ?.firstOrNull()
                ?.trim()
            val field = _binding?.inputField ?: return@registerForActivityResult
            if (!spoken.isNullOrEmpty()) {
                val current = field.text?.toString().orEmpty()
                val merged = if (current.isBlank()) spoken else "$current $spoken"
                field.setText(merged)
                field.setSelection(merged.length)
            }
        }

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        super.onViewCreated(view, savedInstanceState)
        _binding = FragmentHomeBinding.bind(view)

        setupInsets()
        setupTopBar()
        setupQuickActions()
        setupInput()
        observeViewModel()
    }

    // ---------------------------------------------------------------- insets

    private fun setupInsets() {
        ViewCompat.setOnApplyWindowInsetsListener(binding.homeRoot) { v, insets ->
            val bars = insets.getInsets(WindowInsetsCompat.Type.systemBars())
            val ime = insets.getInsets(WindowInsetsCompat.Type.ime())
            v.updatePadding(top = bars.top, bottom = max(bars.bottom, ime.bottom))
            // Hide the shortcut chips while the keyboard is open so the input never feels cramped.
            binding.quickActions.isVisible = !insets.isVisible(WindowInsetsCompat.Type.ime())
            insets
        }
    }

    // ---------------------------------------------------------------- top bar

    private fun setupTopBar() = with(binding) {
        listOf(btnMenu, btnUpgrade, btnNewChat, btnPlus, btnVoiceMode, btnSend).forEach {
            it.applyPressAnimation()
        }
        btnMenu.setOnClickListener { (activity as? MainActivity)?.openDrawer() }
        btnUpgrade.setOnClickListener { viewModel.onUpgradeRequested() }
        btnNewChat.setOnClickListener { viewModel.onNewChat() }
    }

    // ---------------------------------------------------------------- quick actions

    private fun setupQuickActions() = with(binding) {
        chipLearn.setOnClickListener { viewModel.onQuickAction(QuickMode.LEARN) }
        chipImage.setOnClickListener { viewModel.onQuickAction(QuickMode.IMAGE) }
        chipWrite.setOnClickListener { viewModel.onQuickAction(QuickMode.WRITE) }
        listOf(chipLearn, chipImage, chipWrite).forEach { it.applyPressAnimation(0.97f) }
    }

    // ---------------------------------------------------------------- input bar

    private fun setupInput() = with(binding) {
        // Keep soft-wrapped multi-line text, but show a "Send" key on the keyboard.
        inputField.setRawInputType(InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_CAP_SENTENCES)
        inputField.imeOptions = EditorInfo.IME_ACTION_SEND
        inputField.setOnEditorActionListener { _, actionId, _ ->
            if (actionId == EditorInfo.IME_ACTION_SEND) {
                submit()
                true
            } else {
                false
            }
        }

        var sendShown = false
        inputField.doAfterTextChanged { text ->
            val hasText = !text.isNullOrBlank()
            btnMic.isVisible = !hasText
            if (hasText != sendShown) {
                sendShown = hasText
                if (hasText) crossfade(show = btnSend, hide = btnVoiceMode)
                else crossfade(show = btnVoiceMode, hide = btnSend)
            }
        }

        btnSend.setOnClickListener { submit() }
        btnPlus.setOnClickListener { viewModel.onAttachRequested() }
        btnVoiceMode.setOnClickListener { viewModel.onVoiceModeRequested() }
        btnMic.setOnClickListener { startSpeechInput() }
    }

    private fun submit() {
        val text = binding.inputField.text?.toString()?.trim().orEmpty()
        if (text.isEmpty()) return
        // The text stays in the field: nothing is sent until the chat engine exists (Phase 3).
        viewModel.onSendRequested()
    }

    private fun startSpeechInput() {
        val intent = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply {
            putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
            putExtra(RecognizerIntent.EXTRA_LANGUAGE, Locale.getDefault())
            putExtra(RecognizerIntent.EXTRA_PROMPT, getString(R.string.speech_prompt))
        }
        try {
            speechLauncher.launch(intent)
        } catch (_: ActivityNotFoundException) {
            showMessage(getString(R.string.speech_unavailable))
        }
    }

    // ---------------------------------------------------------------- state / events

    private fun observeViewModel() {
        viewLifecycleOwner.lifecycleScope.launch {
            viewLifecycleOwner.repeatOnLifecycle(Lifecycle.State.STARTED) {
                launch { viewModel.state.collect(::render) }
                launch { viewModel.events.collect(::handleEvent) }
            }
        }
    }

    private fun render(state: HomeUiState) = with(binding) {
        chipLearn.isSelected = state.mode == QuickMode.LEARN
        chipImage.isSelected = state.mode == QuickMode.IMAGE
        chipWrite.isSelected = state.mode == QuickMode.WRITE
        inputField.setHint(state.mode?.hintRes ?: R.string.ask_hint)
    }

    private fun handleEvent(event: HomeEvent) {
        when (event) {
            is HomeEvent.PhasePending -> showMessage(
                getString(R.string.phase_notice, getString(event.featureRes), event.phase)
            )

            HomeEvent.FocusInput -> {
                binding.inputField.requestFocus()
                val imm = requireContext().getSystemService(Context.INPUT_METHOD_SERVICE) as InputMethodManager
                imm.showSoftInput(binding.inputField, InputMethodManager.SHOW_IMPLICIT)
            }

            HomeEvent.ClearInput -> binding.inputField.text?.clear()
        }
    }

    private fun showMessage(message: String) {
        Snackbar.make(binding.homeRoot, message, Snackbar.LENGTH_SHORT)
            .setAnchorView(binding.inputBar)
            .setBackgroundTint(requireContext().getColor(R.color.surface))
            .setTextColor(requireContext().getColor(R.color.text_primary))
            .show()
    }

    override fun onDestroyView() {
        _binding = null
        super.onDestroyView()
    }
}
