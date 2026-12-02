package com.example.ui.apiconfig

import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import androidx.recyclerview.widget.DiffUtil
import androidx.recyclerview.widget.ListAdapter
import androidx.recyclerview.widget.RecyclerView
import com.example.R
import com.example.databinding.ItemApiProfileBinding
import com.example.domain.models.ApiProfile
import com.example.domain.models.ConnectionStatus

class ApiProfileAdapter(
    private val onSetDefault: (ApiProfile) -> Unit,
    private val onTest: (ApiProfile) -> Unit,
    private val onEdit: (ApiProfile) -> Unit,
    private val onDuplicate: (ApiProfile) -> Unit,
    private val onDelete: (ApiProfile) -> Unit
) : ListAdapter<ApiProfile, ApiProfileAdapter.ViewHolder>(DIFF) {

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): ViewHolder {
        val b = ItemApiProfileBinding.inflate(LayoutInflater.from(parent.context), parent, false)
        return ViewHolder(b)
    }

    override fun onBindViewHolder(holder: ViewHolder, position: Int) {
        holder.bind(getItem(position))
    }

    inner class ViewHolder(private val b: ItemApiProfileBinding) : RecyclerView.ViewHolder(b.root) {
        fun bind(profile: ApiProfile) {
            val ctx = b.root.context
            b.tvProfileName.text = profile.profileName
            b.tvProfileMeta.text = "${profile.providerType.displayName} • ${profile.modelName.ifBlank { "Manual model" }}"
            b.tvProfileEndpoint.text = if (profile.providerType == com.example.domain.models.ProviderType.FIREBASE_GEMINI) {
                "Built-in Firebase AI Logic (No API key required)"
            } else {
                profile.baseUrl.ifBlank { profile.providerType.defaultBaseUrl }
            }
            b.tvDefaultBadge.visibility = if (profile.isDefault) View.VISIBLE else View.GONE

            val statusLabel = when (profile.connectionStatus) {
                ConnectionStatus.CONNECTED -> "Connected"
                ConnectionStatus.ERROR -> "Error: ${profile.lastErrorMessage.take(60)}"
                ConnectionStatus.UNTESTED -> "Untested"
            }
            val keyLabel = when {
                profile.providerType == com.example.domain.models.ProviderType.FIREBASE_GEMINI -> "Firebase App Check"
                profile.hasApiKey -> profile.maskedKeyPreview
                else -> "No Key"
            }
            b.tvProfileStatus.text = "Status: $statusLabel • Auth: $keyLabel"
            b.tvProfileStatus.setTextColor(
                ctx.getColor(
                    when (profile.connectionStatus) {
                        ConnectionStatus.CONNECTED -> R.color.veax_green_accent
                        ConnectionStatus.ERROR -> R.color.veax_error_red
                        ConnectionStatus.UNTESTED -> R.color.veax_text_muted
                    }
                )
            )

            b.btnSetDefaultProfile.visibility = if (profile.isDefault) View.GONE else View.VISIBLE
            b.btnSetDefaultProfile.setOnClickListener { onSetDefault(profile) }
            b.btnTestProfile.setOnClickListener { onTest(profile) }
            b.btnEditProfile.setOnClickListener { onEdit(profile) }
            b.btnDuplicateProfile.setOnClickListener { onDuplicate(profile) }
            b.btnDeleteProfile.setOnClickListener { onDelete(profile) }
        }
    }

    companion object {
        private val DIFF = object : DiffUtil.ItemCallback<ApiProfile>() {
            override fun areItemsTheSame(oldItem: ApiProfile, newItem: ApiProfile) = oldItem.id == newItem.id
            override fun areContentsTheSame(oldItem: ApiProfile, newItem: ApiProfile) = oldItem == newItem
        }
    }
}
