package com.example.ui.voice

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Bundle
import android.speech.RecognitionListener
import android.speech.RecognizerIntent
import android.speech.SpeechRecognizer
import android.speech.tts.TextToSpeech
import android.speech.tts.UtteranceProgressListener
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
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
import com.example.R
import com.example.databinding.FragmentVoiceBinding
import com.example.domain.models.MessageRole
import com.example.ui.chat.ChatViewModel
import kotlinx.coroutines.launch
import java.util.Locale

class VoiceFragment : Fragment(), TextToSpeech.OnInitListener {

    private var _binding: FragmentVoiceBinding? = null
    private val binding get() = _binding!!
    private val chatViewModel: ChatViewModel by activityViewModels()

    private var speechRecognizer: SpeechRecognizer? = null
    private var tts: TextToSpeech? = null
    private var ttsReady = false
    private var isMuted = false
    private var isListening = false
    private var awaitingReplyId: String? = null

    private val audioPermissionLauncher = registerForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { granted ->
        if (granted) startListening()
        else Toast.makeText(requireContext(), "Microphone permission required for Voice Mode.", Toast.LENGTH_SHORT).show()
    }

    override fun onCreateView(
        inflater: LayoutInflater,
        container: ViewGroup?,
        savedInstanceState: Bundle?
    ): View {
        _binding = FragmentVoiceBinding.inflate(inflater, container, false)
        return binding.root
    }

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        super.onViewCreated(view, savedInstanceState)
        ViewCompat.setOnApplyWindowInsetsListener(binding.voiceRoot) { v, insets ->
            val bars = insets.getInsets(WindowInsetsCompat.Type.systemBars())
            v.updatePadding(top = bars.top, bottom = bars.bottom)
            insets
        }

        tts = TextToSpeech(requireContext().applicationContext, this)
        setupRecognizer()

        binding.voiceOrbView.setOnClickListener { toggleListening() }
        binding.btnVoiceListen.setOnClickListener { toggleListening() }

        binding.btnVoiceMute.setOnClickListener {
            isMuted = !isMuted
            binding.btnVoiceMute.alpha = if (isMuted) 1.0f else 0.6f
            if (isMuted) {
                stopListening()
                tts?.stop()
                binding.tvVoiceStatus.text = "Muted"
                binding.voiceOrbView.setMode(VoiceOrbView.Mode.IDLE)
            } else {
                binding.tvVoiceStatus.text = getString(R.string.voice_tap_to_speak)
            }
        }

        binding.btnVoiceEnd.setOnClickListener {
            stopListening()
            tts?.stop()
            chatViewModel.stopGeneration()
            parentFragmentManager.popBackStack()
        }

        observeResponses()
    }

    override fun onInit(status: Int) {
        if (status == TextToSpeech.SUCCESS) {
            tts?.language = Locale.getDefault()
            ttsReady = true
            tts?.setOnUtteranceProgressListener(object : UtteranceProgressListener() {
                override fun onStart(utteranceId: String?) {
                    activity?.runOnUiThread {
                        _binding?.let {
                            it.tvVoiceStatus.text = getString(R.string.voice_speaking)
                            it.voiceOrbView.setMode(VoiceOrbView.Mode.SPEAKING)
                        }
                    }
                }

                override fun onDone(utteranceId: String?) {
                    activity?.runOnUiThread {
                        _binding?.let {
                            it.tvVoiceStatus.text = getString(R.string.voice_tap_to_speak)
                            it.voiceOrbView.setMode(VoiceOrbView.Mode.IDLE)
                        }
                    }
                }

                @Deprecated("Deprecated in Java")
                override fun onError(utteranceId: String?) {
                    activity?.runOnUiThread {
                        _binding?.voiceOrbView?.setMode(VoiceOrbView.Mode.IDLE)
                    }
                }
            })
        }
    }

    private fun setupRecognizer() {
        if (!SpeechRecognizer.isRecognitionAvailable(requireContext())) {
            binding.tvVoiceStatus.text = "Speech recognition unavailable on this device"
            return
        }
        speechRecognizer = SpeechRecognizer.createSpeechRecognizer(requireContext()).apply {
            setRecognitionListener(object : RecognitionListener {
                override fun onReadyForSpeech(params: Bundle?) {
                    _binding?.let {
                        it.tvVoiceStatus.text = getString(R.string.voice_listening)
                        it.voiceOrbView.setMode(VoiceOrbView.Mode.LISTENING)
                    }
                }

                override fun onBeginningOfSpeech() = Unit
                override fun onRmsChanged(rmsdB: Float) {
                    _binding?.voiceOrbView?.setAudioLevel(rmsdB)
                }

                override fun onBufferReceived(buffer: ByteArray?) = Unit
                override fun onEndOfSpeech() {
                    isListening = false
                }

                override fun onError(error: Int) {
                    isListening = false
                    _binding?.let {
                        it.tvVoiceStatus.text = getString(R.string.voice_tap_to_speak)
                        it.voiceOrbView.setMode(VoiceOrbView.Mode.IDLE)
                    }
                }

                override fun onResults(results: Bundle?) {
                    isListening = false
                    val spoken = results?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)?.firstOrNull().orEmpty()
                    if (spoken.isNotBlank()) {
                        _binding?.tvVoiceTranscript?.text = spoken
                        _binding?.tvVoiceStatus?.text = getString(R.string.voice_thinking)
                        _binding?.voiceOrbView?.setMode(VoiceOrbView.Mode.THINKING)
                        awaitingReplyId = "pending"
                        chatViewModel.sendMessage(spoken)
                    } else {
                        _binding?.voiceOrbView?.setMode(VoiceOrbView.Mode.IDLE)
                    }
                }

                override fun onPartialResults(partialResults: Bundle?) {
                    val partial = partialResults?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)?.firstOrNull().orEmpty()
                    if (partial.isNotBlank()) _binding?.tvVoiceTranscript?.text = partial
                }

                override fun onEvent(eventType: Int, params: Bundle?) = Unit
            })
        }
    }

    private fun toggleListening() {
        if (isMuted) {
            isMuted = false
            binding.btnVoiceMute.alpha = 0.6f
        }
        if (isListening) {
            stopListening()
        } else {
            if (ContextCompat.checkSelfPermission(requireContext(), Manifest.permission.RECORD_AUDIO)
                == PackageManager.PERMISSION_GRANTED
            ) {
                startListening()
            } else {
                audioPermissionLauncher.launch(Manifest.permission.RECORD_AUDIO)
            }
        }
    }

    private fun startListening() {
        val sr = speechRecognizer ?: run {
            Toast.makeText(requireContext(), "Speech recognizer unavailable.", Toast.LENGTH_SHORT).show()
            return
        }
        tts?.stop()
        isListening = true
        val intent = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply {
            putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
            putExtra(RecognizerIntent.EXTRA_PARTIAL_RESULTS, true)
        }
        sr.startListening(intent)
    }

    private fun stopListening() {
        isListening = false
        speechRecognizer?.stopListening()
        _binding?.voiceOrbView?.setMode(VoiceOrbView.Mode.IDLE)
    }

    private fun observeResponses() {
        viewLifecycleOwner.lifecycleScope.launch {
            viewLifecycleOwner.repeatOnLifecycle(Lifecycle.State.STARTED) {
                launch {
                    chatViewModel.activeProfile.collect { profile ->
                        val realtime = profile?.let { chatViewModel.currentCapabilities()?.supportsRealtimeVoice } == true
                        binding.tvVoiceModeBadge.text = if (realtime) {
                            "${profile?.providerType?.displayName} • STT + TTS Voice Mode"
                        } else {
                            getString(R.string.voice_fallback_notice)
                        }
                    }
                }
                launch {
                    chatViewModel.messages.collect { msgs ->
                        val last = msgs.lastOrNull() ?: return@collect
                        if (last.role == MessageRole.ASSISTANT && !last.isStreaming && awaitingReplyId != null && last.id != awaitingReplyId) {
                            awaitingReplyId = last.id
                            binding.tvVoiceTranscript.text = last.content
                            if (!isMuted && ttsReady) {
                                tts?.speak(last.content.take(2500), TextToSpeech.QUEUE_FLUSH, null, last.id)
                            } else {
                                binding.tvVoiceStatus.text = getString(R.string.voice_tap_to_speak)
                                binding.voiceOrbView.setMode(VoiceOrbView.Mode.IDLE)
                            }
                        }
                    }
                }
            }
        }
    }

    override fun onDestroyView() {
        speechRecognizer?.destroy()
        speechRecognizer = null
        tts?.stop()
        tts?.shutdown()
        tts = null
        super.onDestroyView()
        _binding = null
    }
}
