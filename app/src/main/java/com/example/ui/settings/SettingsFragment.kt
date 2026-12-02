package com.example.ui.settings

import android.content.Intent
import android.os.Bundle
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.ArrayAdapter
import android.widget.Toast
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.updatePadding
import androidx.fragment.app.Fragment
import androidx.fragment.app.viewModels
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import com.example.BuildConfig
import com.example.data.repository.AccentTheme
import com.example.data.repository.ChatBubbleStyle
import com.example.data.repository.FontSizeScale
import com.example.data.repository.ThemeMode
import com.example.databinding.FragmentSettingsBinding
import com.example.ui.MainNavigator
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import kotlinx.coroutines.launch

class SettingsFragment : Fragment() {

    private var _binding: FragmentSettingsBinding? = null
    private val binding get() = _binding!!
    private val viewModel: SettingsViewModel by viewModels()
    private var loadedInitial = false

    override fun onCreateView(
        inflater: LayoutInflater,
        container: ViewGroup?,
        savedInstanceState: Bundle?
    ): View {
        _binding = FragmentSettingsBinding.inflate(inflater, container, false)
        return binding.root
    }

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        super.onViewCreated(view, savedInstanceState)
        ViewCompat.setOnApplyWindowInsetsListener(binding.settingsRoot) { v, insets ->
            val bars = insets.getInsets(WindowInsetsCompat.Type.systemBars())
            v.updatePadding(top = bars.top, bottom = bars.bottom)
            insets
        }

        val nav = activity as? MainNavigator
        binding.btnSettingsBack.setOnClickListener { parentFragmentManager.popBackStack() }
        binding.btnOpenApiCredentials.setOnClickListener { nav?.navigateToApiSettings() }

        binding.spinnerThemeMode.adapter = ArrayAdapter(
            requireContext(),
            android.R.layout.simple_spinner_dropdown_item,
            listOf("Dark Theme", "Light Theme", "System Default")
        )
        binding.spinnerAccentColor.adapter = ArrayAdapter(
            requireContext(),
            android.R.layout.simple_spinner_dropdown_item,
            listOf("Neon Purple", "Electric Cyan", "Emerald Green")
        )
        binding.spinnerFontSize.adapter = ArrayAdapter(
            requireContext(),
            android.R.layout.simple_spinner_dropdown_item,
            listOf("Small", "Medium", "Large")
        )
        binding.spinnerBubbleStyle.adapter = ArrayAdapter(
            requireContext(),
            android.R.layout.simple_spinner_dropdown_item,
            listOf("Modern Pill", "Compact Card", "Minimal Glass")
        )

        binding.tvAppVersionInfo.text = "Veax AI v${BuildConfig.VERSION_NAME} • Native Android XML + Kotlin"

        binding.btnSaveSettings.setOnClickListener {
            saveAllSettings(nav)
        }

        binding.btnExportAllData.setOnClickListener {
            viewLifecycleOwner.lifecycleScope.launch {
                val json = viewModel.exportAllChatsJson()
                val share = Intent(Intent.ACTION_SEND).apply {
                    type = "application/json"
                    putExtra(Intent.EXTRA_SUBJECT, "Veax AI Export")
                    putExtra(Intent.EXTRA_TEXT, json)
                }
                startActivity(Intent.createChooser(share, "Export Chat Data"))
            }
        }

        binding.btnDeleteChatHistory.setOnClickListener {
            MaterialAlertDialogBuilder(requireContext())
                .setTitle("Delete Chat History")
                .setMessage("Delete all saved conversations from this device?")
                .setNegativeButton("Cancel", null)
                .setPositiveButton("Delete All") { _, _ ->
                    viewModel.deleteChatHistory()
                    Toast.makeText(requireContext(), "Chat history deleted", Toast.LENGTH_SHORT).show()
                }
                .show()
        }

        binding.btnClearAllLocalData.setOnClickListener {
            MaterialAlertDialogBuilder(requireContext())
                .setTitle("Clear All Local Data")
                .setMessage("This removes all chat history, API profiles, preferences, and encrypted API keys.")
                .setNegativeButton("Cancel", null)
                .setPositiveButton("Erase Everything") { _, _ ->
                    viewModel.clearAllLocalData()
                    Toast.makeText(requireContext(), "All local data cleared", Toast.LENGTH_SHORT).show()
                }
                .show()
        }

        binding.btnOpenLicenses.setOnClickListener {
            MaterialAlertDialogBuilder(requireContext())
                .setTitle("Open Source Licenses")
                .setMessage(
                    "• AndroidX & Material Components (Apache 2.0)\n" +
                        "• Kotlin Coroutines & Room (Apache 2.0)\n" +
                        "• OkHttp & Retrofit & Moshi (Apache 2.0)\n" +
                        "• Coil Image Loader (Apache 2.0)"
                )
                .setPositiveButton("Close", null)
                .show()
        }

        viewLifecycleOwner.lifecycleScope.launch {
            viewLifecycleOwner.repeatOnLifecycle(Lifecycle.State.STARTED) {
                launch {
                    viewModel.preferences.collect { prefs ->
                        if (!loadedInitial) {
                            loadedInitial = true
                            binding.spinnerThemeMode.setSelection(prefs.themeMode.ordinal)
                            binding.spinnerAccentColor.setSelection(prefs.accentTheme.ordinal)
                            binding.spinnerFontSize.setSelection(prefs.fontSizeScale.ordinal)
                            binding.spinnerBubbleStyle.setSelection(prefs.chatBubbleStyle.ordinal)
                            binding.etSystemInstructions.setText(prefs.systemInstructions)
                            binding.etResponseLanguage.setText(prefs.responseLanguage)
                            binding.switchPrefStreaming.isChecked = prefs.defaultStreaming
                            binding.switchSaveHistory.isChecked = prefs.saveChatHistory
                            binding.switchAutoScroll.isChecked = prefs.autoScroll
                            binding.switchEnterToSend.isChecked = prefs.enterToSend
                            binding.switchMarkdown.isChecked = prefs.markdownRendering
                            binding.switchCodeHighlight.isChecked = prefs.codeHighlighting
                            binding.etWebSearchEndpoint.setText(prefs.webSearchEndpoint)
                            binding.etWebSearchApiKey.setText(viewModel.getWebSearchApiKey())
                            binding.etBackendProxyUrl.setText(prefs.backendProxyUrl)
                            binding.switchAppLock.isChecked = prefs.appLockEnabled
                        }
                    }
                }
                launch {
                    viewModel.activeProfile.collect { profile ->
                        binding.tvActiveProviderSummary.text = if (profile == null) {
                            "Active Provider: Not configured"
                        } else {
                            "Active: ${profile.profileName} (${profile.providerType.displayName} • ${profile.modelName})"
                        }
                    }
                }
            }
        }
    }

    private fun saveAllSettings(nav: MainNavigator?) {
        val searchUrl = binding.etWebSearchEndpoint.text?.toString()?.trim().orEmpty()
        if (searchUrl.isNotEmpty() && !searchUrl.startsWith("https://", ignoreCase = true)) {
            Toast.makeText(requireContext(), "Search endpoint must use https://", Toast.LENGTH_SHORT).show()
            return
        }
        val proxyUrl = binding.etBackendProxyUrl.text?.toString()?.trim().orEmpty()
        if (proxyUrl.isNotEmpty() && !proxyUrl.startsWith("https://", ignoreCase = true)) {
            Toast.makeText(requireContext(), "Backend proxy URL must use https://", Toast.LENGTH_SHORT).show()
            return
        }

        viewModel.saveWebSearchApiKey(binding.etWebSearchApiKey.text?.toString().orEmpty())

        val themeMode = ThemeMode.entries[binding.spinnerThemeMode.selectedItemPosition]
        val accent = AccentTheme.entries[binding.spinnerAccentColor.selectedItemPosition]
        val fontSize = FontSizeScale.entries[binding.spinnerFontSize.selectedItemPosition]
        val bubble = ChatBubbleStyle.entries[binding.spinnerBubbleStyle.selectedItemPosition]

        viewModel.updatePreferences { cur ->
            cur.copy(
                themeMode = themeMode,
                accentTheme = accent,
                fontSizeScale = fontSize,
                chatBubbleStyle = bubble,
                systemInstructions = binding.etSystemInstructions.text?.toString()?.trim().orEmpty()
                    .ifBlank { cur.systemInstructions },
                responseLanguage = binding.etResponseLanguage.text?.toString()?.trim().orEmpty()
                    .ifBlank { "Auto" },
                defaultStreaming = binding.switchPrefStreaming.isChecked,
                saveChatHistory = binding.switchSaveHistory.isChecked,
                autoScroll = binding.switchAutoScroll.isChecked,
                enterToSend = binding.switchEnterToSend.isChecked,
                markdownRendering = binding.switchMarkdown.isChecked,
                codeHighlighting = binding.switchCodeHighlight.isChecked,
                webSearchEndpoint = searchUrl,
                webSearchEnabled = searchUrl.isNotEmpty(),
                backendProxyUrl = proxyUrl,
                useBackendProxy = proxyUrl.isNotEmpty(),
                appLockEnabled = binding.switchAppLock.isChecked
            )
        }
        nav?.applyUserThemePreferences()
        Toast.makeText(requireContext(), "Settings saved", Toast.LENGTH_SHORT).show()
    }

    override fun onDestroyView() {
        super.onDestroyView()
        _binding = null
    }
}
