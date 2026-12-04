package com.example.ui.home

import android.Manifest
import android.app.Activity
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Bundle
import android.speech.RecognizerIntent
import android.text.Editable
import android.text.TextWatcher
import android.view.KeyEvent
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.view.inputmethod.EditorInfo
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
import com.example.databinding.FragmentHomeBinding
import com.example.ui.MainNavigator
import com.example.ui.chat.AttachmentBottomSheet
import com.example.ui.chat.AttachmentStripAdapter
import com.example.ui.chat.ChatViewModel
import com.example.ui.chat.ModelSelectorBottomSheet
import kotlinx.coroutines.launch

class HomeFragment : Fragment() {

    private var _binding: FragmentHomeBinding? = null
    private val binding get() = _binding!!
    private val chatViewModel: ChatViewModel by activityViewModels()
    private lateinit var attachmentAdapter: AttachmentStripAdapter

    private val speechLauncher = registerForActivityResult(
        ActivityResultContracts.StartActivityForResult()
    ) { result ->
        if (result.resultCode == Activity.RESULT_OK) {
            val matches = result.data?.getStringArrayListExtra(RecognizerIntent.EXTRA_RESULTS)
            val spoken = matches?.firstOrNull().orEmpty()
            if (spoken.isNotBlank()) {
                val existing = binding.etMessageHome.text?.toString().orEmpty()
                val combined = if (existing.isBlank()) spoken else "$existing $spoken"
                binding.etMessageHome.setText(combined)
                binding.etMessageHome.setSelection(combined.length)
            }
        }
    }

    private val audioPermLauncher = registerForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { granted ->
        if (granted) launchVoiceDictation()
        else Toast.makeText(requireContext(), "Microphone permission is required for dictation.", Toast.LENGTH_SHORT).show()
    }

    override fun onCreateView(
        inflater: LayoutInflater,
        container: ViewGroup?,
        savedInstanceState: Bundle?
    ): View {
        _binding = FragmentHomeBinding.inflate(inflater, container, false)
        return binding.root
    }

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        super.onViewCreated(view, savedInstanceState)
        setupInsets()
        setupAttachments()
        setupListeners()
        observeState()
    }

    private fun setupInsets() {
        ViewCompat.setOnApplyWindowInsetsListener(binding.homeRoot) { v, insets ->
            val sysBars = insets.getInsets(WindowInsetsCompat.Type.systemBars())
            val ime = insets.getInsets(WindowInsetsCompat.Type.ime())
            val bottom = maxOf(sysBars.bottom, ime.bottom)
            v.updatePadding(top = sysBars.top, bottom = bottom)
            insets
        }
    }

    private fun setupAttachments() {
        attachmentAdapter = AttachmentStripAdapter { id ->
            chatViewModel.removeAttachment(id)
        }
        binding.attachmentStripHome.apply {
            layoutManager = LinearLayoutManager(requireContext(), LinearLayoutManager.HORIZONTAL, false)
            adapter = attachmentAdapter
        }
    }

    private fun setupListeners() {
        val nav = activity as? MainNavigator

        binding.btnMenu.setOnClickListener {
            animatePress(it)
            nav?.openDrawer()
        }

        binding.btnUpgrade.setOnClickListener {
            animatePress(it)
            ModelSelectorBottomSheet(
                profiles = chatViewModel.allProfiles.value,
                onSelectProfile = { chatViewModel.switchDefaultProfile(it.id) },
                onOpenApiConfig = { nav?.navigateToApiSettings() }
            ).show(childFragmentManager, "model_selector")
        }

        binding.btnProfile.setOnClickListener {
            animatePress(it)
            nav?.navigateToProfile()
        }

        binding.btnNewChat.setOnClickListener {
            animatePress(it)
            chatViewModel.startNewChat()
            binding.etMessageHome.text?.clear()
            Toast.makeText(requireContext(), "Ready for a new conversation", Toast.LENGTH_SHORT).show()
        }

        binding.cardApiSetupHint.setOnClickListener {
            animatePress(it)
            nav?.navigateToApiSettings()
        }

        binding.btnQuickLearn.setOnClickListener {
            animatePress(it)
            nav?.navigateToTools(0)
        }

        binding.btnQuickCreateImage.setOnClickListener {
            animatePress(it)
            nav?.navigateToTools(1)
        }

        binding.btnQuickWriteEdit.setOnClickListener {
            animatePress(it)
            nav?.navigateToTools(2)
        }

        binding.btnAttachHome.setOnClickListener {
            animatePress(it)
            val supportsImages = chatViewModel.currentCapabilities()?.supportsImageInput ?: false
            AttachmentBottomSheet(supportsImages) { uri ->
                chatViewModel.addAttachment(uri)
            }.show(childFragmentManager, "attach_sheet")
        }

        binding.btnMicHome.setOnClickListener {
            animatePress(it)
            if (ContextCompat.checkSelfPermission(requireContext(), Manifest.permission.RECORD_AUDIO)
                == PackageManager.PERMISSION_GRANTED
            ) {
                launchVoiceDictation()
            } else {
                audioPermLauncher.launch(Manifest.permission.RECORD_AUDIO)
            }
        }

        binding.btnPrimaryHome.setOnClickListener {
            animatePress(it)
            val text = binding.etMessageHome.text?.toString().orEmpty()
            val hasContent = text.isNotBlank() || chatViewModel.pendingAttachments.value.isNotEmpty()
            if (hasContent) {
                submitAndOpenChat(text)
            } else {
                nav?.navigateToVoiceMode()
            }
        }

        binding.etMessageHome.addTextChangedListener(object : TextWatcher {
            override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) = Unit
            override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) = Unit
            override fun afterTextChanged(s: Editable?) {
                updatePrimaryButtonIcon()
            }
        })

        binding.etMessageHome.setOnEditorActionListener { _, actionId, _ ->
            if (actionId == EditorInfo.IME_ACTION_SEND) {
                val text = binding.etMessageHome.text?.toString().orEmpty()
                if (text.isNotBlank() || chatViewModel.pendingAttachments.value.isNotEmpty()) {
                    submitAndOpenChat(text)
                    true
                } else false
            } else false
        }

        binding.etMessageHome.setOnKeyListener { _, keyCode, event ->
            if (chatViewModel.preferences.value.enterToSend &&
                keyCode == KeyEvent.KEYCODE_ENTER &&
                event.action == KeyEvent.ACTION_DOWN &&
                !event.isShiftPressed
            ) {
                val text = binding.etMessageHome.text?.toString().orEmpty()
                if (text.isNotBlank() || chatViewModel.pendingAttachments.value.isNotEmpty()) {
                    submitAndOpenChat(text)
                    return@setOnKeyListener true
                }
            }
            false
        }
    }

    private fun submitAndOpenChat(text: String) {
        binding.etMessageHome.text?.clear()
        chatViewModel.sendMessage(text)
        (activity as? MainNavigator)?.navigateToChat(chatViewModel.activeSessionId.value)
    }

    private fun observeState() {
        viewLifecycleOwner.lifecycleScope.launch {
            viewLifecycleOwner.repeatOnLifecycle(Lifecycle.State.STARTED) {
                launch {
                    chatViewModel.pendingAttachments.collect { list ->
                        attachmentAdapter.submitList(list)
                        binding.attachmentStripHome.visibility =
                            if (list.isEmpty()) View.GONE else View.VISIBLE
                        updatePrimaryButtonIcon()
                    }
                }
                launch {
                    chatViewModel.activeProfile.collect { profile ->
                        val isConfigured = profile != null && (!profile.providerType.requiresApiKey || profile.hasApiKey)
                        if (!isConfigured) {
                            binding.cardApiSetupHint.visibility = View.VISIBLE
                            binding.tvUpgradeLabel.text = getString(R.string.upgrade)
                        } else {
                            binding.cardApiSetupHint.visibility = View.GONE
                            binding.tvUpgradeLabel.text = getString(R.string.upgrade)
                        }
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

    private fun updatePrimaryButtonIcon() {
        val hasTextOrAttachments = !binding.etMessageHome.text.isNullOrBlank() ||
            chatViewModel.pendingAttachments.value.isNotEmpty()
        if (hasTextOrAttachments) {
            binding.btnPrimaryHome.setImageResource(R.drawable.ic_send_arrow)
            binding.btnPrimaryHome.contentDescription = getString(R.string.cd_send_message)
        } else {
            binding.btnPrimaryHome.setImageResource(R.drawable.ic_voice_waveform)
            binding.btnPrimaryHome.contentDescription = getString(R.string.cd_voice_mode)
        }
    }

    private fun launchVoiceDictation() {
        try {
            val intent = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply {
                putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
                putExtra(RecognizerIntent.EXTRA_PROMPT, "Speak to Veax AI")
            }
            speechLauncher.launch(intent)
        } catch (_: Exception) {
            Toast.makeText(requireContext(), "Speech recognition service unavailable on this device.", Toast.LENGTH_SHORT).show()
        }
    }

    private fun animatePress(view: View) {
        view.animate().scaleX(0.95f).scaleY(0.95f).setDuration(80).withEndAction {
            view.animate().scaleX(1f).scaleY(1f).setDuration(100).start()
        }.start()
    }

    override fun onDestroyView() {
        super.onDestroyView()
        _binding = null
    }
}
