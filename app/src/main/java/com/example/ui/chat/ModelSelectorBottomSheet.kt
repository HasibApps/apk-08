package com.example.ui.chat

import android.os.Bundle
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.LinearLayout
import android.widget.TextView
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import com.example.R
import com.example.databinding.BottomSheetModelSelectorBinding
import com.example.domain.models.ApiProfile
import com.google.android.material.bottomsheet.BottomSheetDialogFragment

class ModelSelectorBottomSheet(
    private val profiles: List<ApiProfile>,
    private val onSelectProfile: (ApiProfile) -> Unit,
    private val onOpenApiConfig: () -> Unit
) : BottomSheetDialogFragment() {

    private var _binding: BottomSheetModelSelectorBinding? = null
    private val binding get() = _binding!!

    override fun onCreateView(
        inflater: LayoutInflater,
        container: ViewGroup?,
        savedInstanceState: Bundle?
    ): View {
        _binding = BottomSheetModelSelectorBinding.inflate(inflater, container, false)
        return binding.root
    }

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        super.onViewCreated(view, savedInstanceState)

        binding.rvSelectorProfiles.layoutManager = LinearLayoutManager(requireContext())
        binding.rvSelectorProfiles.adapter = ProfilePickerAdapter(profiles) { profile ->
            onSelectProfile(profile)
            dismiss()
        }

        if (profiles.isEmpty()) {
            binding.tvModelSelectorSubtitle.text =
                "No API profiles configured yet. Add your OpenAI, Gemini, Anthropic, or Custom API key."
        }

        binding.btnManageApisFromSheet.setOnClickListener {
            dismiss()
            onOpenApiConfig()
        }
    }

    override fun onDestroyView() {
        super.onDestroyView()
        _binding = null
    }

    private class ProfilePickerAdapter(
        private val items: List<ApiProfile>,
        private val onPick: (ApiProfile) -> Unit
    ) : RecyclerView.Adapter<ProfilePickerAdapter.Holder>() {

        class Holder(val card: LinearLayout) : RecyclerView.ViewHolder(card)

        override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): Holder {
            val layout = LinearLayout(parent.context).apply {
                orientation = LinearLayout.VERTICAL
                setBackgroundResource(R.drawable.bg_glass_card)
                setPadding(36, 26, 36, 26)
                layoutParams = RecyclerView.LayoutParams(
                    RecyclerView.LayoutParams.MATCH_PARENT,
                    RecyclerView.LayoutParams.WRAP_CONTENT
                ).apply { bottomMargin = 18 }
            }
            return Holder(layout)
        }

        override fun onBindViewHolder(holder: Holder, position: Int) {
            val profile = items[position]
            val context = holder.card.context
            holder.card.removeAllViews()

            val title = TextView(context).apply {
                text = if (profile.isDefault) "${profile.profileName} (Active)" else profile.profileName
                setTextColor(
                    context.getColor(
                        if (profile.isDefault) R.color.veax_cyan_accent else R.color.veax_text_primary
                    )
                )
                textSize = 15f
                setTypeface(null, android.graphics.Typeface.BOLD)
            }

            val subtitle = TextView(context).apply {
                text = "${profile.providerType.displayName} • ${profile.modelName.ifBlank { "Manual model" }}"
                setTextColor(context.getColor(R.color.veax_text_secondary))
                textSize = 12f
            }

            holder.card.addView(title)
            holder.card.addView(subtitle)
            holder.card.setOnClickListener { onPick(profile) }
        }

        override fun getItemCount(): Int = items.size
    }
}
