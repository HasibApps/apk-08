package com.example.ui.apiconfig

import android.os.Bundle
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.AdapterView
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
import androidx.recyclerview.widget.LinearLayoutManager
import com.example.databinding.DialogApiConfigurationBinding
import com.example.databinding.FragmentApiSettingsBinding
import com.example.domain.models.ApiProfile
import com.example.domain.models.ProviderType
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import kotlinx.coroutines.launch
import java.util.Locale
import java.util.UUID

class ApiSettingsFragment : Fragment() {

    private var _binding: FragmentApiSettingsBinding? = null
    private val binding get() = _binding!!
    private val viewModel: ApiConfigViewModel by viewModels()
    private lateinit var adapter: ApiProfileAdapter

    override fun onCreateView(
        inflater: LayoutInflater,
        container: ViewGroup?,
        savedInstanceState: Bundle?
    ): View {
        _binding = FragmentApiSettingsBinding.inflate(inflater, container, false)
        return binding.root
    }

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        super.onViewCreated(view, savedInstanceState)
        ViewCompat.setOnApplyWindowInsetsListener(binding.apiSettingsRoot) { v, insets ->
            val bars = insets.getInsets(WindowInsetsCompat.Type.systemBars())
            v.updatePadding(top = bars.top, bottom = bars.bottom)
            insets
        }

        binding.btnApiBack.setOnClickListener { parentFragmentManager.popBackStack() }
        binding.btnAddApiProfile.setOnClickListener { showProfileDialog(null) }

        adapter = ApiProfileAdapter(
            onSetDefault = { viewModel.setDefaultProfile(it.id) },
            onTest = { testExistingProfile(it) },
            onEdit = { showProfileDialog(it) },
            onDuplicate = { viewModel.duplicateProfile(it.id) },
            onDelete = { confirmDelete(it) }
        )

        binding.rvApiProfiles.apply {
            layoutManager = LinearLayoutManager(requireContext())
            adapter = this@ApiSettingsFragment.adapter
        }

        viewLifecycleOwner.lifecycleScope.launch {
            viewLifecycleOwner.repeatOnLifecycle(Lifecycle.State.STARTED) {
                launch {
                    viewModel.profiles.collect { list ->
                        adapter.submitList(list)
                        binding.llApiEmpty.visibility = if (list.isEmpty()) View.VISIBLE else View.GONE
                    }
                }
                launch {
                    viewModel.events.collect { msg ->
                        Toast.makeText(requireContext(), msg, Toast.LENGTH_SHORT).show()
                    }
                }
            }
        }
    }

    private fun testExistingProfile(profile: ApiProfile) {
        Toast.makeText(requireContext(), "Testing ${profile.profileName}…", Toast.LENGTH_SHORT).show()
        viewLifecycleOwner.lifecycleScope.launch {
            val res = viewModel.testConnection(profile)
            Toast.makeText(requireContext(), res.message, Toast.LENGTH_LONG).show()
        }
    }

    private fun confirmDelete(profile: ApiProfile) {
        MaterialAlertDialogBuilder(requireContext())
            .setTitle("Delete API Profile")
            .setMessage("Delete '${profile.profileName}' and its encrypted API key?")
            .setNegativeButton("Cancel", null)
            .setPositiveButton("Delete") { _, _ ->
                viewModel.deleteProfile(profile.id)
            }
            .show()
    }

    private fun showProfileDialog(existing: ApiProfile?) {
        val db = DialogApiConfigurationBinding.inflate(layoutInflater)
        val providers = ProviderType.entries
        val spinnerAdapter = ArrayAdapter(
            requireContext(),
            android.R.layout.simple_spinner_item,
            providers.map { it.displayName }
        ).apply {
            setDropDownViewResource(android.R.layout.simple_spinner_dropdown_item)
        }
        db.spinnerProviderType.adapter = spinnerAdapter

        val initialType = existing?.providerType ?: ProviderType.OPENAI
        db.spinnerProviderType.setSelection(providers.indexOf(initialType))

        val profileId = existing?.id ?: UUID.randomUUID().toString()
        var userEditedBaseUrl = existing != null
        var userEditedModel = existing != null

        if (existing != null) {
            db.tvDialogApiTitle.text = "Edit API Profile"
            db.etProfileName.setText(existing.profileName)
            val existingKey = viewModel.getDecryptedKey(existing.id)
            if (existingKey.isNotEmpty()) db.etApiKey.setText(existingKey)
            db.etBaseUrl.setText(existing.baseUrl)
            db.etModelName.setText(existing.modelName)
            db.etApiVersion.setText(existing.apiVersion)
            db.etCustomHeaders.setText(existing.customHeadersJson)
            db.etTimeoutSec.setText(existing.timeoutSeconds.toString())
            db.etMaxTokens.setText(existing.maxOutputTokens.toString())
            db.sliderTemperature.value = existing.temperature.coerceIn(0f, 2f)
            db.switchStreaming.isChecked = existing.streamingEnabled
            db.switchSetDefault.isChecked = existing.isDefault
            db.etCustomMethod.setText(existing.customHttpMethod)
            db.etCustomEndpointPath.setText(existing.customEndpointPath)
            db.etCustomAuthHeader.setText(existing.customAuthHeaderName)
            db.etCustomAuthPrefix.setText(existing.customAuthPrefix)
            db.etCustomRequestTemplate.setText(existing.customRequestTemplate)
            db.etCustomResponsePath.setText(existing.customResponseJsonPath)
            db.etCustomStreamPath.setText(existing.customStreamJsonPath)
        } else {
            db.tvDialogApiTitle.text = "Add API Profile"
            db.etProfileName.setText("${initialType.displayName} Profile")
            db.etBaseUrl.setText(initialType.defaultBaseUrl)
            db.etModelName.setText(initialType.defaultModel)
            db.etTimeoutSec.setText("60")
            db.etMaxTokens.setText("2048")
            db.sliderTemperature.value = 0.7f
            db.switchStreaming.isChecked = true
            db.switchSetDefault.isChecked = viewModel.profiles.value.isEmpty()
            db.etCustomRequestTemplate.setText(ApiProfile.DEFAULT_CUSTOM_REQUEST_TEMPLATE)
        }

        db.tvTemperatureValue.text = String.format(Locale.US, "Temperature: %.2f", db.sliderTemperature.value)
        db.sliderTemperature.addOnChangeListener { _, value, _ ->
            db.tvTemperatureValue.text = String.format(Locale.US, "Temperature: %.2f", value)
        }

        db.spinnerProviderType.onItemSelectedListener = object : AdapterView.OnItemSelectedListener {
            override fun onItemSelected(parent: AdapterView<*>?, view: View?, pos: Int, id: Long) {
                val chosen = providers[pos]
                val isBuiltInGemini = chosen == ProviderType.FIREBASE_GEMINI
                db.llCustomApiSection.visibility =
                    if (chosen == ProviderType.CUSTOM) View.VISIBLE else View.GONE
                db.btnFetchModels.isEnabled = chosen.supportsModelFetch
                db.etApiKey.isEnabled = !isBuiltInGemini
                db.etBaseUrl.isEnabled = !isBuiltInGemini
                if (isBuiltInGemini) {
                    db.etApiKey.setText("")
                    db.etApiKey.hint = "No API key needed (Firebase App Check)"
                } else {
                    db.etApiKey.hint = null
                }
                if (!userEditedBaseUrl && existing == null) {
                    db.etBaseUrl.setText(chosen.defaultBaseUrl)
                    db.etProfileName.setText("${chosen.displayName} Profile")
                } else if (isBuiltInGemini) {
                    db.etBaseUrl.setText(chosen.defaultBaseUrl)
                }
                if (!userEditedModel && existing == null) {
                    db.etModelName.setText(chosen.defaultModel)
                    if (chosen.defaultApiVersion.isNotBlank()) {
                        db.etApiVersion.setText(chosen.defaultApiVersion)
                    }
                }
            }

            override fun onNothingSelected(parent: AdapterView<*>?) = Unit
        }

        val dialog = MaterialAlertDialogBuilder(requireContext())
            .setView(db.root)
            .create()

        fun buildProfileFromFields(): ApiProfile {
            val chosenProvider = providers[db.spinnerProviderType.selectedItemPosition]
            val name = db.etProfileName.text?.toString()?.trim().orEmpty()
                .ifBlank { "${chosenProvider.displayName} Profile" }
            val baseUrl = db.etBaseUrl.text?.toString()?.trim().orEmpty()
                .ifBlank { chosenProvider.defaultBaseUrl }
            val model = db.etModelName.text?.toString()?.trim().orEmpty()
                .ifBlank { chosenProvider.defaultModel }

            return ApiProfile(
                id = profileId,
                profileName = name,
                providerType = chosenProvider,
                baseUrl = baseUrl,
                modelName = model,
                customHeadersJson = db.etCustomHeaders.text?.toString()?.trim().orEmpty(),
                apiVersion = db.etApiVersion.text?.toString()?.trim().orEmpty(),
                timeoutSeconds = db.etTimeoutSec.text?.toString()?.toIntOrNull()?.coerceIn(10, 300) ?: 60,
                maxOutputTokens = db.etMaxTokens.text?.toString()?.toIntOrNull()?.coerceIn(64, 65536) ?: 2048,
                temperature = db.sliderTemperature.value,
                streamingEnabled = db.switchStreaming.isChecked,
                isDefault = db.switchSetDefault.isChecked,
                customHttpMethod = db.etCustomMethod.text?.toString()?.trim().orEmpty().ifBlank { "POST" },
                customEndpointPath = db.etCustomEndpointPath.text?.toString()?.trim().orEmpty().ifBlank { "/chat/completions" },
                customAuthHeaderName = db.etCustomAuthHeader.text?.toString()?.trim().orEmpty(),
                customAuthPrefix = db.etCustomAuthPrefix.text?.toString().orEmpty(),
                customRequestTemplate = db.etCustomRequestTemplate.text?.toString().orEmpty()
                    .ifBlank { ApiProfile.DEFAULT_CUSTOM_REQUEST_TEMPLATE },
                customResponseJsonPath = db.etCustomResponsePath.text?.toString()?.trim().orEmpty()
                    .ifBlank { "choices[0].message.content" },
                customStreamJsonPath = db.etCustomStreamPath.text?.toString()?.trim().orEmpty()
                    .ifBlank { "choices[0].delta.content" },
                customSupportStreaming = db.switchStreaming.isChecked
            )
        }

        db.btnFetchModels.setOnClickListener {
            val draft = buildProfileFromFields()
            val key = db.etApiKey.text?.toString()?.trim().orEmpty()
            db.tvDialogTestResult.visibility = View.VISIBLE
            db.tvDialogTestResult.text = "Fetching available models…"
            viewLifecycleOwner.lifecycleScope.launch {
                val res = viewModel.fetchModels(draft, key)
                res.onSuccess { models ->
                    if (models.isEmpty()) {
                        db.tvDialogTestResult.text = "No models returned. Enter model name manually."
                    } else {
                        db.tvDialogTestResult.text = "Loaded ${models.size} models."
                        MaterialAlertDialogBuilder(requireContext())
                            .setTitle("Select Model")
                            .setItems(models.toTypedArray()) { _, idx ->
                                userEditedModel = true
                                db.etModelName.setText(models[idx])
                            }
                            .show()
                    }
                }.onFailure { err ->
                    db.tvDialogTestResult.text = err.message ?: "Failed to fetch models."
                }
            }
        }

        db.btnDialogTestConnection.setOnClickListener {
            val draft = buildProfileFromFields()
            val key = db.etApiKey.text?.toString()?.trim().orEmpty()
            db.tvDialogTestResult.visibility = View.VISIBLE
            db.tvDialogTestResult.text = "Testing HTTPS connection…"
            viewLifecycleOwner.lifecycleScope.launch {
                val res = viewModel.testConnection(draft, key)
                db.tvDialogTestResult.text = res.message
            }
        }

        db.btnDialogCancel.setOnClickListener { dialog.dismiss() }

        db.btnDialogSave.setOnClickListener {
            val draft = buildProfileFromFields()
            if (draft.providerType != ProviderType.FIREBASE_GEMINI &&
                !draft.baseUrl.startsWith("https://", ignoreCase = true)
            ) {
                Toast.makeText(requireContext(), "Base URL must use HTTPS (https://).", Toast.LENGTH_SHORT).show()
                return@setOnClickListener
            }
            val enteredKey = db.etApiKey.text?.toString()?.trim()
            viewModel.saveProfile(draft, enteredKey)
            dialog.dismiss()
        }

        dialog.show()
    }

    override fun onDestroyView() {
        super.onDestroyView()
        _binding = null
    }
}
