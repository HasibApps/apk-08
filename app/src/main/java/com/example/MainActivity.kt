package com.example

import android.app.KeyguardManager
import android.content.Context
import android.os.Bundle
import android.widget.TextView
import android.widget.Toast
import androidx.activity.OnBackPressedCallback
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.viewModels
import androidx.appcompat.app.AppCompatActivity
import androidx.appcompat.app.AppCompatDelegate
import androidx.core.view.GravityCompat
import androidx.fragment.app.Fragment
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import com.example.data.firebase.configureAppCheck
import com.example.data.repository.ThemeMode
import com.example.databinding.ActivityMainBinding
import com.example.ui.MainNavigator
import com.example.ui.apiconfig.ApiSettingsFragment
import com.example.ui.chat.ChatFragment
import com.example.ui.chat.ChatViewModel
import com.example.ui.history.HistoryFragment
import com.example.ui.history.SavedItemsFragment
import com.example.ui.home.HomeFragment
import com.example.ui.profile.ProfileFragment
import com.example.ui.settings.SettingsFragment
import com.example.ui.tools.ToolsFragment
import com.example.ui.voice.VoiceFragment
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch

class MainActivity : AppCompatActivity(), MainNavigator {

    private lateinit var binding: ActivityMainBinding
    private val chatViewModel: ChatViewModel by viewModels()
    private var unlockedThisSession = false

    private val lockLauncher = registerForActivityResult(
        ActivityResultContracts.StartActivityForResult()
    ) { result ->
        if (result.resultCode == RESULT_OK) {
            unlockedThisSession = true
        } else {
            Toast.makeText(this, "Authentication required to unlock Veax AI.", Toast.LENGTH_SHORT).show()
            finish()
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge()
        super.onCreate(savedInstanceState)

        // Configure Firebase App Check with launch intent before any UI, ViewModels, or Firebase operations.
        configureAppCheck(this, intent)

        binding = ActivityMainBinding.inflate(layoutInflater)
        setContentView(binding.root)

        if (savedInstanceState == null) {
            supportFragmentManager.beginTransaction()
                .replace(R.id.fragmentContainer, HomeFragment())
                .commit()
        }

        setupDrawer()
        setupBackNavigation()
        observeHeaderStatus()
        applyUserThemePreferences()
        checkAppLock()
    }

    private fun setupDrawer() {
        binding.navigationView.setNavigationItemSelectedListener { item ->
            binding.drawerLayout.closeDrawer(GravityCompat.START)
            when (item.itemId) {
                R.id.nav_new_chat -> {
                    chatViewModel.startNewChat()
                    navigateToHome()
                }
                R.id.nav_search_conversations -> navigateToHistory(focusSearch = true)
                R.id.nav_chat_history -> navigateToHistory(focusSearch = false)
                R.id.nav_explore_tools -> navigateToTools(0)
                R.id.nav_image_generation -> navigateToTools(1)
                R.id.nav_saved_items -> navigateToSavedItems()
                R.id.nav_profile -> navigateToProfile()
                R.id.nav_api_configuration -> navigateToApiSettings()
                R.id.nav_app_settings -> navigateToSettings()
                R.id.nav_help_feedback -> showHelpDialog()
                R.id.nav_about_app -> showAboutDialog()
            }
            true
        }
    }

    private fun setupBackNavigation() {
        onBackPressedDispatcher.addCallback(this, object : OnBackPressedCallback(true) {
            override fun handleOnBackPressed() {
                if (binding.drawerLayout.isDrawerOpen(GravityCompat.START)) {
                    binding.drawerLayout.closeDrawer(GravityCompat.START)
                } else if (supportFragmentManager.backStackEntryCount > 0) {
                    supportFragmentManager.popBackStack()
                } else {
                    isEnabled = false
                    onBackPressedDispatcher.onBackPressed()
                }
            }
        })
    }

    private fun observeHeaderStatus() {
        val headerView = binding.navigationView.getHeaderView(0)
        val tvActive = headerView.findViewById<TextView>(R.id.tvDrawerActiveProvider)
        val tvTitle = headerView.findViewById<TextView>(R.id.tvDrawerTitle)
        lifecycleScope.launch {
            repeatOnLifecycle(Lifecycle.State.STARTED) {
                (application as VeaxApplication).userPreferencesRepository.preferencesFlow.collect { prefs ->
                    tvTitle.text = prefs.profileName.ifBlank { getString(R.string.app_name) }
                }
            }
        }
        lifecycleScope.launch {
            repeatOnLifecycle(Lifecycle.State.STARTED) {
                chatViewModel.activeProfile.collect { profile ->
                    tvActive.text = if (profile == null) {
                        "Configure API Key"
                    } else {
                        "${profile.providerType.displayName} • ${profile.modelName.ifBlank { "Custom" }}"
                    }
                }
            }
        }
    }

    override fun applyUserThemePreferences() {
        lifecycleScope.launch {
            val prefs = (application as VeaxApplication).userPreferencesRepository.preferencesFlow.first()
            val mode = when (prefs.themeMode) {
                ThemeMode.DARK -> AppCompatDelegate.MODE_NIGHT_YES
                ThemeMode.LIGHT -> AppCompatDelegate.MODE_NIGHT_NO
                ThemeMode.SYSTEM -> AppCompatDelegate.MODE_NIGHT_FOLLOW_SYSTEM
            }
            AppCompatDelegate.setDefaultNightMode(mode)
        }
    }

    @Suppress("DEPRECATION")
    private fun checkAppLock() {
        if (unlockedThisSession) return
        lifecycleScope.launch {
            val prefs = (application as VeaxApplication).userPreferencesRepository.preferencesFlow.first()
            if (prefs.appLockEnabled) {
                val km = getSystemService(Context.KEYGUARD_SERVICE) as? KeyguardManager
                if (km?.isDeviceSecure == true) {
                    val intent = km.createConfirmDeviceCredentialIntent(
                        "Unlock Veax AI",
                        "Verify your device credential to access Veax AI"
                    )
                    if (intent != null) {
                        lockLauncher.launch(intent)
                        return@launch
                    }
                }
            }
            unlockedThisSession = true
        }
    }

    override fun openDrawer() {
        binding.drawerLayout.openDrawer(GravityCompat.START)
    }

    override fun navigateToHome() {
        supportFragmentManager.popBackStack(null, androidx.fragment.app.FragmentManager.POP_BACK_STACK_INCLUSIVE)
        supportFragmentManager.beginTransaction()
            .setCustomAnimations(android.R.anim.fade_in, android.R.anim.fade_out)
            .replace(R.id.fragmentContainer, HomeFragment())
            .commit()
    }

    override fun navigateToChat(sessionId: String?) {
        pushFragment(ChatFragment())
    }

    override fun navigateToHistory(focusSearch: Boolean) {
        pushFragment(HistoryFragment.newInstance(focusSearch))
    }

    override fun navigateToTools(initialTabIndex: Int) {
        pushFragment(ToolsFragment.newInstance(initialTabIndex))
    }

    override fun navigateToApiSettings() {
        pushFragment(ApiSettingsFragment())
    }

    override fun navigateToSettings() {
        pushFragment(SettingsFragment())
    }

    override fun navigateToVoiceMode() {
        pushFragment(VoiceFragment())
    }

    override fun navigateToSavedItems() {
        pushFragment(SavedItemsFragment())
    }

    override fun navigateToProfile() {
        pushFragment(ProfileFragment())
    }

    private fun pushFragment(fragment: Fragment) {
        supportFragmentManager.beginTransaction()
            .setCustomAnimations(
                android.R.anim.fade_in,
                android.R.anim.fade_out,
                android.R.anim.fade_in,
                android.R.anim.fade_out
            )
            .replace(R.id.fragmentContainer, fragment)
            .addToBackStack(fragment::class.java.simpleName)
            .commit()
    }

    private fun showHelpDialog() {
        MaterialAlertDialogBuilder(this)
            .setTitle("Help & Setup Guide")
            .setMessage(
                "1. Veax Gemini (Built-in via Firebase AI Logic) works out of the box with no API key required.\n\n" +
                    "2. Open API Configuration to switch models or add custom API keys (OpenAI, Gemini Custom Key, Anthropic, OpenRouter, DeepSeek, Groq, Mistral, or Custom).\n\n" +
                    "3. Use the '+' button to attach images, PDFs, DOCX, or code/text files, or tap the purple waveform button for Voice Mode."
            )
            .setPositiveButton("Configure API") { _, _ -> navigateToApiSettings() }
            .setNegativeButton("Close", null)
            .show()
    }

    private fun showAboutDialog() {
        MaterialAlertDialogBuilder(this)
            .setTitle("About Veax AI")
            .setMessage(
                "Veax AI v${BuildConfig.VERSION_NAME}\n\n" +
                    "Multi-provider AI assistant powered by Firebase AI Logic (Gemini) and custom provider adapters, built with Kotlin, Android XML Layouts, Material 3, Room, DataStore, and Android Keystore encryption."
            )
            .setPositiveButton("OK", null)
            .show()
    }
}
