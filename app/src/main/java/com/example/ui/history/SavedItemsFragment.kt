package com.example.ui.history

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.os.Bundle
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.Toast
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.updatePadding
import androidx.fragment.app.Fragment
import androidx.fragment.app.activityViewModels
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import androidx.recyclerview.widget.DiffUtil
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.ListAdapter
import androidx.recyclerview.widget.RecyclerView
import com.example.data.database.SavedItemEntity
import com.example.databinding.FragmentSavedItemsBinding
import com.example.databinding.ItemSavedItemBinding
import com.example.ui.chat.ChatViewModel
import kotlinx.coroutines.launch

class SavedItemsFragment : Fragment() {

    private var _binding: FragmentSavedItemsBinding? = null
    private val binding get() = _binding!!
    private val chatViewModel: ChatViewModel by activityViewModels()

    override fun onCreateView(
        inflater: LayoutInflater,
        container: ViewGroup?,
        savedInstanceState: Bundle?
    ): View {
        _binding = FragmentSavedItemsBinding.inflate(inflater, container, false)
        return binding.root
    }

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        super.onViewCreated(view, savedInstanceState)
        ViewCompat.setOnApplyWindowInsetsListener(binding.savedRoot) { v, insets ->
            val bars = insets.getInsets(WindowInsetsCompat.Type.systemBars())
            v.updatePadding(top = bars.top, bottom = bars.bottom)
            insets
        }

        binding.btnSavedBack.setOnClickListener { parentFragmentManager.popBackStack() }

        val adapter = SavedAdapter(
            onCopy = { item ->
                val cm = requireContext().getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                cm.setPrimaryClip(ClipData.newPlainText("Saved Item", item.content))
                Toast.makeText(requireContext(), "Copied", Toast.LENGTH_SHORT).show()
            },
            onDelete = { item -> chatViewModel.deleteSavedItem(item.id) }
        )

        binding.rvSavedItems.layoutManager = LinearLayoutManager(requireContext())
        binding.rvSavedItems.adapter = adapter

        viewLifecycleOwner.lifecycleScope.launch {
            viewLifecycleOwner.repeatOnLifecycle(Lifecycle.State.STARTED) {
                chatViewModel.savedItems.collect { list ->
                    adapter.submitList(list)
                    binding.tvSavedEmpty.visibility = if (list.isEmpty()) View.VISIBLE else View.GONE
                }
            }
        }
    }

    override fun onDestroyView() {
        super.onDestroyView()
        _binding = null
    }

    private class SavedAdapter(
        private val onCopy: (SavedItemEntity) -> Unit,
        private val onDelete: (SavedItemEntity) -> Unit
    ) : ListAdapter<SavedItemEntity, SavedAdapter.VH>(DIFF) {

        override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): VH {
            return VH(ItemSavedItemBinding.inflate(LayoutInflater.from(parent.context), parent, false))
        }

        override fun onBindViewHolder(holder: VH, position: Int) = holder.bind(getItem(position))

        inner class VH(private val b: ItemSavedItemBinding) : RecyclerView.ViewHolder(b.root) {
            fun bind(item: SavedItemEntity) {
                b.tvSavedTitle.text = item.title
                b.tvSavedContent.text = item.content
                b.btnSavedCopy.setOnClickListener { onCopy(item) }
                b.btnSavedDelete.setOnClickListener { onDelete(item) }
            }
        }

        companion object {
            private val DIFF = object : DiffUtil.ItemCallback<SavedItemEntity>() {
                override fun areItemsTheSame(a: SavedItemEntity, b: SavedItemEntity) = a.id == b.id
                override fun areContentsTheSame(a: SavedItemEntity, b: SavedItemEntity) = a == b
            }
        }
    }
}
