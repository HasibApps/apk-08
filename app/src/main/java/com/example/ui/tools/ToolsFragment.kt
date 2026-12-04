package com.example.ui.tools

import android.content.ContentValues
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.Environment
import android.provider.MediaStore
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.ArrayAdapter
import android.widget.Toast
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.core.content.FileProvider
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.updatePadding
import androidx.fragment.app.Fragment
import androidx.fragment.app.activityViewModels
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import coil.load
import com.example.VeaxApplication
import com.example.databinding.FragmentToolsBinding
import com.example.ui.MainNavigator
import com.example.ui.chat.ChatViewModel
import kotlinx.coroutines.launch
import java.io.File

class ToolsFragment : Fragment() {

    private var _binding: FragmentToolsBinding? = null
    private val binding get() = _binding!!
    private val chatViewModel: ChatViewModel by activityViewModels()

    private var generatedImagePath: String? = null
    private var selectedVisionUri: Uri? = null
    private var selectedDocUri: Uri? = null

    private val pickVisionImage = registerForActivityResult(
        ActivityResultContracts.PickVisualMedia()
    ) { uri ->
        if (uri != null) {
            selectedVisionUri = uri
            binding.btnPickVisionImage.text = "Image Selected (Tap to change)"
        }
    }

    private val pickDocument = registerForActivityResult(
        ActivityResultContracts.OpenDocument()
    ) { uri ->
        if (uri != null) {
            selectedDocUri = uri
            binding.tvSelectedDocName.text = "Selected: ${uri.lastPathSegment ?: "Document"}"
        }
    }

    override fun onCreateView(
        inflater: LayoutInflater,
        container: ViewGroup?,
        savedInstanceState: Bundle?
    ): View {
        _binding = FragmentToolsBinding.inflate(inflater, container, false)
        return binding.root
    }

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        super.onViewCreated(view, savedInstanceState)
        ViewCompat.setOnApplyWindowInsetsListener(binding.toolsRoot) { v, insets ->
            val bars = insets.getInsets(WindowInsetsCompat.Type.systemBars())
            v.updatePadding(top = bars.top, bottom = bars.bottom)
            insets
        }

        binding.btnToolsBack.setOnClickListener { parentFragmentManager.popBackStack() }
        setupSpinners()
        setupTabs()
        setupActions()
        observeActiveProfile()

        val initialTab = arguments?.getInt(ARG_INITIAL_TAB, 0) ?: 0
        selectTab(initialTab)
    }

    private fun setupSpinners() {
        val depths = listOf(
            "Simple Explanation (ELI5)",
            "Detailed Explanation",
            "Step-by-Step Guide",
            "Examples & Analogies",
            "Study Quiz & Flashcards"
        )
        binding.spinnerLearnDepth.adapter = ArrayAdapter(
            requireContext(), android.R.layout.simple_spinner_dropdown_item, depths
        )

        val ratios = listOf("1:1", "16:9", "9:16", "3:2", "2:3")
        binding.spinnerAspectRatio.adapter = ArrayAdapter(
            requireContext(), android.R.layout.simple_spinner_dropdown_item, ratios
        )

        val writeTasks = listOf(
            "Grammar Correction",
            "Rewrite & Polish",
            "Draft Professional Email",
            "Write Detailed Paragraph",
            "Summarize Concisely",
            "Translate Text",
            "Improve Tone & Clarity"
        )
        binding.spinnerWriteTask.adapter = ArrayAdapter(
            requireContext(), android.R.layout.simple_spinner_dropdown_item, writeTasks
        )
    }

    private fun setupTabs() {
        binding.chipToolLearn.setOnClickListener { selectTab(0) }
        binding.chipToolImage.setOnClickListener { selectTab(1) }
        binding.chipToolWrite.setOnClickListener { selectTab(2) }
        binding.chipToolVision.setOnClickListener { selectTab(3) }
        binding.chipToolDoc.setOnClickListener { selectTab(4) }
    }

    private fun selectTab(idx: Int) {
        binding.chipToolLearn.isChecked = idx == 0
        binding.chipToolImage.isChecked = idx == 1
        binding.chipToolWrite.isChecked = idx == 2
        binding.chipToolVision.isChecked = idx == 3
        binding.chipToolDoc.isChecked = idx == 4

        binding.panelLearn.visibility = if (idx == 0) View.VISIBLE else View.GONE
        binding.panelImageGen.visibility = if (idx == 1) View.VISIBLE else View.GONE
        binding.panelWriteEdit.visibility = if (idx == 2) View.VISIBLE else View.GONE
        binding.panelVision.visibility = if (idx == 3) View.VISIBLE else View.GONE
        binding.panelDocument.visibility = if (idx == 4) View.VISIBLE else View.GONE
    }

    private fun setupActions() {
        val nav = activity as? MainNavigator

        binding.btnRunLearn.setOnClickListener {
            val topic = binding.etLearnTopic.text?.toString()?.trim().orEmpty()
            if (topic.isEmpty()) {
                Toast.makeText(requireContext(), "Enter a topic or question.", Toast.LENGTH_SHORT).show()
                return@setOnClickListener
            }
            val mode = binding.spinnerLearnDepth.selectedItem.toString()
            chatViewModel.startNewChat()
            chatViewModel.sendMessage(
                "[$mode]\nExplain: $topic",
                customSystemOverride = "You are an expert tutor. Teach using the '$mode' approach clearly with structured sections and examples."
            )
            nav?.navigateToChat(chatViewModel.activeSessionId.value)
        }

        binding.btnGenerateImage.setOnClickListener {
            val prompt = binding.etImagePrompt.text?.toString()?.trim().orEmpty()
            if (prompt.isEmpty()) {
                Toast.makeText(requireContext(), "Enter an image prompt.", Toast.LENGTH_SHORT).show()
                return@setOnClickListener
            }
            val profile = chatViewModel.activeProfile.value
            if (profile == null) {
                Toast.makeText(requireContext(), "Configure an OpenAI or Gemini API profile first.", Toast.LENGTH_SHORT).show()
                return@setOnClickListener
            }
            val model = binding.etImageModel.text?.toString()?.trim().orEmpty()
                .ifBlank { profile.providerType.defaultImageModel }
            val ratio = binding.spinnerAspectRatio.selectedItem.toString()

            binding.progressImageGen.visibility = View.VISIBLE
            binding.btnGenerateImage.isEnabled = false
            viewLifecycleOwner.lifecycleScope.launch {
                val app = requireActivity().application as VeaxApplication
                val res = app.chatRepository.generateImage(profile, prompt, model, ratio)
                binding.progressImageGen.visibility = View.GONE
                binding.btnGenerateImage.isEnabled = true
                res.onSuccess { imgRes ->
                    generatedImagePath = imgRes.localFilePath
                    binding.ivGeneratedPreview.visibility = View.VISIBLE
                    binding.llGeneratedImageActions.visibility = View.VISIBLE
                    binding.ivGeneratedPreview.load(File(imgRes.localFilePath)) { crossfade(true) }
                }.onFailure { err ->
                    Toast.makeText(requireContext(), err.message ?: "Image generation failed.", Toast.LENGTH_LONG).show()
                }
            }
        }

        binding.btnSaveGeneratedImage.setOnClickListener {
            val path = generatedImagePath ?: return@setOnClickListener
            saveImageToGallery(File(path))
        }

        binding.btnShareGeneratedImage.setOnClickListener {
            val path = generatedImagePath ?: return@setOnClickListener
            val uri = FileProvider.getUriForFile(
                requireContext(),
                "${requireContext().packageName}.fileprovider",
                File(path)
            )
            val share = Intent(Intent.ACTION_SEND).apply {
                type = "image/png"
                putExtra(Intent.EXTRA_STREAM, uri)
                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            }
            startActivity(Intent.createChooser(share, "Share Generated Image"))
        }

        binding.btnRunWrite.setOnClickListener {
            val text = binding.etWriteInput.text?.toString()?.trim().orEmpty()
            if (text.isEmpty()) {
                Toast.makeText(requireContext(), "Enter text or writing instructions.", Toast.LENGTH_SHORT).show()
                return@setOnClickListener
            }
            val task = binding.spinnerWriteTask.selectedItem.toString()
            chatViewModel.startNewChat()
            chatViewModel.sendMessage(
                "[$task]\n$text",
                customSystemOverride = "You are a professional editor and writer. Perform '$task' cleanly and accurately."
            )
            nav?.navigateToChat(chatViewModel.activeSessionId.value)
        }

        binding.btnPickVisionImage.setOnClickListener {
            pickVisionImage.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly))
        }

        binding.btnRunVision.setOnClickListener {
            val uri = selectedVisionUri
            if (uri == null) {
                Toast.makeText(requireContext(), "Pick an image first.", Toast.LENGTH_SHORT).show()
                return@setOnClickListener
            }
            val prompt = binding.etVisionPrompt.text?.toString()?.trim().orEmpty()
                .ifBlank { "Describe and analyze this image in detail." }
            chatViewModel.startNewChat()
            chatViewModel.addAttachment(uri)
            viewLifecycleOwner.lifecycleScope.launch {
                kotlinx.coroutines.delay(350)
                chatViewModel.sendMessage(prompt)
                nav?.navigateToChat(chatViewModel.activeSessionId.value)
            }
        }

        binding.btnPickDocument.setOnClickListener {
            pickDocument.launch(
                arrayOf(
                    "application/pdf",
                    "application/vnd.openxmlformats-officedocument.wordprocessingml.document",
                    "text/plain",
                    "text/*"
                )
            )
        }

        binding.btnRunDocumentAnalysis.setOnClickListener {
            val uri = selectedDocUri
            if (uri == null) {
                Toast.makeText(requireContext(), "Choose a PDF, DOCX, or TXT file first.", Toast.LENGTH_SHORT).show()
                return@setOnClickListener
            }
            val prompt = binding.etDocumentPrompt.text?.toString()?.trim().orEmpty()
                .ifBlank { "Summarize the key points of this document." }
            chatViewModel.startNewChat()
            chatViewModel.addAttachment(uri)
            viewLifecycleOwner.lifecycleScope.launch {
                kotlinx.coroutines.delay(350)
                chatViewModel.sendMessage(prompt)
                nav?.navigateToChat(chatViewModel.activeSessionId.value)
            }
        }
    }

    private fun observeActiveProfile() {
        viewLifecycleOwner.lifecycleScope.launch {
            viewLifecycleOwner.repeatOnLifecycle(Lifecycle.State.STARTED) {
                chatViewModel.activeProfile.collect { profile ->
                    val caps = chatViewModel.currentCapabilities()
                    val supportsImgGen = caps?.supportsImageGeneration == true
                    binding.btnGenerateImage.isEnabled = supportsImgGen
                    binding.tvImageGenCapabilityStatus.text = when {
                        profile == null -> "No AI profile active. Add Gemini or OpenAI in API Settings."
                        supportsImgGen -> "Enabled for ${profile.providerType.displayName}. Default model: ${profile.providerType.defaultImageModel}"
                        else -> "Disabled: ${profile.providerType.displayName} does not support image generation. Switch to Gemini (Built-in) or OpenAI."
                    }
                    if (profile != null && (binding.etImageModel.text.isNullOrBlank() ||
                            com.example.domain.models.ProviderType.entries.any {
                                it.defaultImageModel.isNotBlank() &&
                                    it.defaultImageModel == binding.etImageModel.text?.toString()?.trim()
                            })
                    ) {
                        binding.etImageModel.setText(profile.providerType.defaultImageModel)
                    }

                    val supportsVision = caps?.supportsImageInput == true
                    binding.btnRunVision.isEnabled = supportsVision
                    binding.tvVisionSupportStatus.text = when {
                        profile == null -> "Configure a vision-capable provider first."
                        supportsVision -> "Active model (${profile.modelName}) supports image analysis."
                        else -> "Disabled: ${profile.providerType.displayName} (${profile.modelName}) does not support image input."
                    }
                }
            }
        }
    }

    private fun saveImageToGallery(file: File) {
        try {
            val values = ContentValues().apply {
                put(MediaStore.Images.Media.DISPLAY_NAME, "VeaxAI_${System.currentTimeMillis()}.png")
                put(MediaStore.Images.Media.MIME_TYPE, "image/png")
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                    put(MediaStore.Images.Media.RELATIVE_PATH, Environment.DIRECTORY_PICTURES + "/VeaxAI")
                }
            }
            val resolver = requireContext().contentResolver
            val uri = resolver.insert(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, values)
            if (uri != null) {
                resolver.openOutputStream(uri)?.use { out ->
                    file.inputStream().use { it.copyTo(out) }
                }
                Toast.makeText(requireContext(), "Saved to Pictures/VeaxAI", Toast.LENGTH_SHORT).show()
            }
        } catch (_: Exception) {
            Toast.makeText(requireContext(), "Unable to save image.", Toast.LENGTH_SHORT).show()
        }
    }

    override fun onDestroyView() {
        super.onDestroyView()
        _binding = null
    }

    companion object {
        private const val ARG_INITIAL_TAB = "initial_tab"
        fun newInstance(initialTab: Int = 0) = ToolsFragment().apply {
            arguments = Bundle().apply { putInt(ARG_INITIAL_TAB, initialTab) }
        }
    }
}
