package com.example.ui.chat

import android.Manifest
import android.animation.ObjectAnimator
import android.animation.ValueAnimator
import android.app.Activity
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Bundle
import android.speech.RecognizerIntent
import android.speech.tts.TextToSpeech
import android.text.Editable
import android.text.TextWatcher
import android.view.KeyEvent
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.view.inputmethod.EditorInfo
import android.widget.EditText
import android.widget.Toast
import androidx.activity.result.contract.ActivityResultContracts
import androidx.core.content.ContextCompat
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.updatePadding
import androidx.fragment.app.Fragment
import androidx.fragment.app.activityViewModels
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import androidx.recyclerview.widget.LinearLayoutManager
import com.example.R
import com.example.databinding.FragmentChatBinding
import com.example.domain.models.ChatMessage
import com.example.ui.MainNavigator
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import kotlinx.coroutines.launch
import java.util.Locale

class ChatFragment : Fragment(), TextToSpeech.OnInitListener {

    private var _binding: FragmentChatBinding? = null
    private val binding get() = _binding!!
    private val chatViewModel: ChatViewModel by activityViewModels()

    private lateinit var messageAdapter: ChatMessageAdapter
    private lateinit var attachmentAdapter: AttachmentStripAdapter
    private var tts: TextToSpeech? = null
    private var ttsReady = false
    private val dotAnimators = mutableListOf<ObjectAnimator>()

    private val speechLauncher = registerForActivityResult(
        ActivityResultContracts.StartActivityForResult()
    ) { result ->
        if (result.resultCode == Activity.RESULT_OK) {
            val spoken = result.data?.getStringArrayListExtra(RecognizerIntent.EXTRA_RESULTS)?.firstOrNull().orEmpty()
            if (spoken.isNotBlank()) {
                val existing = binding.etMessageChat.text?.toString().orEmpty()
                val next = if (existing.isBlank()) spoken else "$existing $spoken"
                binding.etMessageChat.setText(next)
                binding.etMessageChat.setSelection(next.length)
            }
        }
    }

    private val audioPermLauncher = registerForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { granted ->
        if (granted) launchDictation()
        else Toast.makeText(requireContext(), "Microphone permission required.", Toast.LENGTH_SHORT).show()
    }

    override fun onCreateView(
        inflater: LayoutInflater,
        container: ViewGroup?,
        savedInstanceState: Bundle?
    ): View {
        _binding = FragmentChatBinding.inflate(inflater, container, false)
        return binding.root
    }

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        super.onViewCreated(view, savedInstanceState)
        tts = TextToSpeech(requireContext().applicationContext, this)
        setupInsets()
        setupRecyclerViews()
        setupListeners()
        observeState()
    }

    override fun onInit(status: Int) {
        if (status == TextToSpeech.SUCCESS) {
            tts?.language = Locale.getDefault()
            ttsReady = true
        }
    }

    private fun setupInsets() {
        ViewCompat.setOnApplyWindowInsetsListener(binding.chatRoot) { v, insets ->
            val sysBars = insets.getInsets(WindowInsetsCompat.Type.systemBars())
            val ime = insets.getInsets(WindowInsetsCompat.Type.ime())
            v.updatePadding(top = sysBars.top, bottom = maxOf(sysBars.bottom, ime.bottom))
            insets
        }
    }

    private fun setupRecyclerViews() {
        messageAdapter = ChatMessageAdapter(
            onCopy = { copyText(it.content) },
            onSpeak = { speakText(it.content) },
            onRegenerate = { chatViewModel.regenerateResponse(it.id) },
            onEdit = { showEditMessageDialog(it) },
            onSave = { chatViewModel.saveBookmark(it) },
            onShare = { shareText(it.content) },
            onDelete = { chatViewModel.deleteMessage(it.id) },
            onRetry = { chatViewModel.regenerateResponse(it.id) }
        )

        binding.rvMessages.apply {
            layoutManager = LinearLayoutManager(requireContext()).apply { stackFromEnd = true }
            adapter = messageAdapter
            itemAnimator = null
        }

        attachmentAdapter = AttachmentStripAdapter { id -> chatViewModel.removeAttachment(id) }
        binding.attachmentStripChat.apply {
            layoutManager = LinearLayoutManager(requireContext(), LinearLayoutManager.HORIZONTAL, false)
            adapter = attachmentAdapter
        }
    }

    private fun setupListeners() {
        val nav = activity as? MainNavigator

        binding.btnChatMenu.setOnClickListener { nav?.openDrawer() }

        binding.btnChatNew.setOnClickListener {
            chatViewModel.startNewChat()
            nav?.navigateToHome()
        }

        binding.btnModelSelectorChip.setOnClickListener {
            ModelSelectorBottomSheet(
                profiles = chatViewModel.allProfiles.value,
                onSelectProfile = { chatViewModel.switchDefaultProfile(it.id) },
                onOpenApiConfig = { nav?.navigateToApiSettings() }
            ).show(childFragmentManager, "chat_model_selector")
        }

        binding.btnWebSearchToggle.setOnClickListener {
            chatViewModel.toggleWebSearch()
        }

        binding.btnAttachChat.setOnClickListener {
            val supportsImages = chatViewModel.currentCapabilities()?.supportsImageInput ?: false
            AttachmentBottomSheet(supportsImages) { uri ->
                chatViewModel.addAttachment(uri)
            }.show(childFragmentManager, "chat_attach")
        }

        binding.btnMicChat.setOnClickListener {
            if (ContextCompat.checkSelfPermission(requireContext(), Manifest.permission.RECORD_AUDIO)
                == PackageManager.PERMISSION_GRANTED
            ) {
                launchDictation()
            } else {
                audioPermLauncher.launch(Manifest.permission.RECORD_AUDIO)
            }
        }

        binding.btnPrimaryChat.setOnClickListener {
            if (chatViewModel.isStreaming.value) {
                chatViewModel.stopGeneration()
            } else {
                val text = binding.etMessageChat.text?.toString().orEmpty()
                if (text.isNotBlank() || chatViewModel.pendingAttachments.value.isNotEmpty()) {
                    binding.etMessageChat.text?.clear()
                    chatViewModel.sendMessage(text)
                } else {
                    nav?.navigateToVoiceMode()
                }
            }
        }

        binding.etMessageChat.addTextChangedListener(object : TextWatcher {
            override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) = Unit
            override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) = Unit
            override fun afterTextChanged(s: Editable?) {
                updateActionButton()
            }
        })

        binding.etMessageChat.setOnEditorActionListener { _, actionId, _ ->
            if (actionId == EditorInfo.IME_ACTION_SEND && !chatViewModel.isStreaming.value) {
                val text = binding.etMessageChat.text?.toString().orEmpty()
                if (text.isNotBlank() || chatViewModel.pendingAttachments.value.isNotEmpty()) {
                    binding.etMessageChat.text?.clear()
                    chatViewModel.sendMessage(text)
                    return@setOnEditorActionListener true
                }
            }
            false
        }

        binding.etMessageChat.setOnKeyListener { _, keyCode, event ->
            if (chatViewModel.preferences.value.enterToSend &&
                keyCode == KeyEvent.KEYCODE_ENTER &&
                event.action == KeyEvent.ACTION_DOWN &&
                !event.isShiftPressed &&
                !chatViewModel.isStreaming.value
            ) {
                val text = binding.etMessageChat.text?.toString().orEmpty()
                if (text.isNotBlank() || chatViewModel.pendingAttachments.value.isNotEmpty()) {
                    binding.etMessageChat.text?.clear()
                    chatViewModel.sendMessage(text)
                    return@setOnKeyListener true
                }
            }
            false
        }
    }

    private fun observeState() {
        viewLifecycleOwner.lifecycleScope.launch {
            viewLifecycleOwner.repeatOnLifecycle(Lifecycle.State.STARTED) {
                launch {
                    chatViewModel.messages.collect { list ->
                        messageAdapter.submitList(list) {
                            if (list.isNotEmpty() && chatViewModel.preferences.value.autoScroll) {
                                binding.rvMessages.scrollToPosition(list.lastIndex)
                            }
                        }
                    }
                }
                launch {
                    chatViewModel.preferences.collect { prefs ->
                        messageAdapter.updatePreferences(prefs)
                    }
                }
                launch {
                    chatViewModel.pendingAttachments.collect { list ->
                        attachmentAdapter.submitList(list)
                        binding.attachmentStripChat.visibility =
                            if (list.isEmpty()) View.GONE else View.VISIBLE
                        updateActionButton()
                    }
                }
                launch {
                    chatViewModel.isStreaming.collect { streaming ->
                        updateActionButton()
                        if (streaming) startTypingAnimation() else stopTypingAnimation()
                    }
                }
                launch {
                    chatViewModel.activeProfile.collect { profile ->
                        binding.tvActiveModelHeader.text = if (profile == null) {
                            "Configure API Key"
                        } else {
                            "${profile.providerType.displayName} • ${profile.modelName.ifBlank { "Custom" }}"
                        }
                    }
                }
                launch {
                    chatViewModel.webSearchEnabled.collect { enabled ->
                        binding.btnWebSearchToggle.alpha = if (enabled) 1.0f else 0.5f
                    }
                }
                launch {
                    chatViewModel.toastEvent.collect { msg ->
                        Toast.makeText(requireContext(), msg, Toast.LENGTH_SHORT).show()
                    }
                }
            }
        }
    }

    private fun updateActionButton() {
        when {
            chatViewModel.isStreaming.value -> {
                binding.btnPrimaryChat.setImageResource(R.drawable.ic_stop_square)
                binding.btnPrimaryChat.contentDescription = getString(R.string.cd_stop_generation)
            }
            !binding.etMessageChat.text.isNullOrBlank() || chatViewModel.pendingAttachments.value.isNotEmpty() -> {
                binding.btnPrimaryChat.setImageResource(R.drawable.ic_send_arrow)
                binding.btnPrimaryChat.contentDescription = getString(R.string.cd_send_message)
            }
            else -> {
                binding.btnPrimaryChat.setImageResource(R.drawable.ic_voice_waveform)
                binding.btnPrimaryChat.contentDescription = getString(R.string.cd_voice_mode)
            }
        }
    }

    private fun startTypingAnimation() {
        binding.typingIndicatorLayout.visibility = View.VISIBLE
        if (dotAnimators.isNotEmpty()) return
        val dots = listOf(binding.dot1, binding.dot2, binding.dot3)
        dots.forEachIndexed { idx, dot ->
            val anim = ObjectAnimator.ofFloat(dot, View.ALPHA, 0.25f, 1.0f).apply {
                duration = 500
                startDelay = idx * 140L
                repeatMode = ValueAnimator.REVERSE
                repeatCount = ValueAnimator.INFINITE
                start()
            }
            dotAnimators.add(anim)
        }
    }

    private fun stopTypingAnimation() {
        binding.typingIndicatorLayout.visibility = View.GONE
        dotAnimators.forEach { it.cancel() }
        dotAnimators.clear()
    }

    private fun showEditMessageDialog(message: ChatMessage) {
        val edit = EditText(requireContext()).apply {
            setText(message.content)
            setTextColor(requireContext().getColor(R.color.veax_text_primary))
            setPadding(40, 28, 40, 28)
        }
        MaterialAlertDialogBuilder(requireContext())
            .setTitle("Edit & Resend")
            .setView(edit)
            .setNegativeButton("Cancel", null)
            .setPositiveButton("Resend") { _, _ ->
                chatViewModel.editAndResendUserMessage(message.id, edit.text.toString())
            }
            .show()
    }

    private fun copyText(text: String) {
        val cm = requireContext().getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
        cm.setPrimaryClip(ClipData.newPlainText("Veax AI", text))
        Toast.makeText(requireContext(), "Copied to clipboard", Toast.LENGTH_SHORT).show()
    }

    private fun speakText(text: String) {
        if (!ttsReady) {
            Toast.makeText(requireContext(), "Text-to-speech engine initializing…", Toast.LENGTH_SHORT).show()
            return
        }
        tts?.speak(text.take(3500), TextToSpeech.QUEUE_FLUSH, null, "veax_msg_tts")
    }

    private fun shareText(text: String) {
        val intent = Intent(Intent.ACTION_SEND).apply {
            type = "text/plain"
            putExtra(Intent.EXTRA_TEXT, text)
        }
        startActivity(Intent.createChooser(intent, "Share AI Response"))
    }

    private fun launchDictation() {
        try {
            val intent = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply {
                putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
                putExtra(RecognizerIntent.EXTRA_PROMPT, "Dictate prompt")
            }
            speechLauncher.launch(intent)
        } catch (_: Exception) {
            Toast.makeText(requireContext(), "Speech recognition unavailable.", Toast.LENGTH_SHORT).show()
        }
    }

    override fun onDestroyView() {
        stopTypingAnimation()
        tts?.stop()
        tts?.shutdown()
        tts = null
        super.onDestroyView()
        _binding = null
    }
}
