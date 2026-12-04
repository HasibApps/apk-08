package com.example.ui.history

import android.content.Intent
import android.os.Bundle
import android.text.Editable
import android.text.TextWatcher
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.EditText
import android.widget.Toast
import androidx.activity.result.contract.ActivityResultContracts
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
import com.example.databinding.FragmentHistoryBinding
import com.example.domain.models.ChatSession
import com.example.ui.MainNavigator
import com.example.ui.chat.ChatViewModel
import com.example.ui.chat.HistoryFilter
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import kotlinx.coroutines.launch

class HistoryFragment : Fragment() {

    private var _binding: FragmentHistoryBinding? = null
    private val binding get() = _binding!!
    private val chatViewModel: ChatViewModel by activityViewModels()
    private lateinit var historyAdapter: HistoryAdapter

    private val importBackupLauncher = registerForActivityResult(
        ActivityResultContracts.OpenDocument()
    ) { uri ->
        if (uri != null) {
            try {
                val raw = requireContext().contentResolver.openInputStream(uri)?.bufferedReader()?.use {
                    it.readText()
                }.orEmpty()
                if (raw.isNotBlank()) chatViewModel.importChatsJson(raw)
            } catch (_: Exception) {
                Toast.makeText(requireContext(), "Unable to read backup file.", Toast.LENGTH_SHORT).show()
            }
        }
    }

    override fun onCreateView(
        inflater: LayoutInflater,
        container: ViewGroup?,
        savedInstanceState: Bundle?
    ): View {
        _binding = FragmentHistoryBinding.inflate(inflater, container, false)
        return binding.root
    }

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        super.onViewCreated(view, savedInstanceState)
        ViewCompat.setOnApplyWindowInsetsListener(binding.historyRoot) { v, insets ->
            val bars = insets.getInsets(WindowInsetsCompat.Type.systemBars())
            v.updatePadding(top = bars.top, bottom = bars.bottom)
            insets
        }

        val nav = activity as? MainNavigator
        binding.btnHistoryBack.setOnClickListener {
            parentFragmentManager.popBackStack()
        }

        historyAdapter = HistoryAdapter(
            onOpen = { session ->
                chatViewModel.openSession(session.id)
                nav?.navigateToChat(session.id)
            },
            onRename = { showRenameDialog(it) },
            onPin = { chatViewModel.togglePinSession(it.id) },
            onFavorite = { chatViewModel.toggleFavoriteSession(it.id) },
            onArchive = { chatViewModel.toggleArchiveSession(it.id) },
            onExport = { exportSingleSession(it) },
            onDelete = { confirmDeleteSession(it) }
        )

        binding.rvHistorySessions.apply {
            layoutManager = LinearLayoutManager(requireContext())
            adapter = historyAdapter
        }

        binding.etSearchHistory.addTextChangedListener(object : TextWatcher {
            override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) = Unit
            override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) = Unit
            override fun afterTextChanged(s: Editable?) {
                chatViewModel.setHistoryQuery(s?.toString().orEmpty())
            }
        })

        binding.chipFilterAll.setOnClickListener { chatViewModel.setHistoryFilter(HistoryFilter.ACTIVE) }
        binding.chipFilterFavorites.setOnClickListener { chatViewModel.setHistoryFilter(HistoryFilter.FAVORITES) }
        binding.chipFilterArchived.setOnClickListener { chatViewModel.setHistoryFilter(HistoryFilter.ARCHIVED) }

        binding.btnHistoryImport.setOnClickListener {
            importBackupLauncher.launch(arrayOf("application/json", "text/plain"))
        }

        binding.btnHistoryExportAll.setOnClickListener {
            viewLifecycleOwner.lifecycleScope.launch {
                val json = chatViewModel.exportAllChatsJson()
                val share = Intent(Intent.ACTION_SEND).apply {
                    type = "application/json"
                    putExtra(Intent.EXTRA_SUBJECT, "Veax AI Chat Backup")
                    putExtra(Intent.EXTRA_TEXT, json)
                }
                startActivity(Intent.createChooser(share, "Export Chat History Backup"))
            }
        }

        if (arguments?.getBoolean(ARG_FOCUS_SEARCH, false) == true) {
            binding.etSearchHistory.requestFocus()
        }

        viewLifecycleOwner.lifecycleScope.launch {
            viewLifecycleOwner.repeatOnLifecycle(Lifecycle.State.STARTED) {
                launch {
                    chatViewModel.historySessions.collect { sessions ->
                        historyAdapter.submitList(sessions)
                        binding.tvHistoryEmpty.visibility =
                            if (sessions.isEmpty()) View.VISIBLE else View.GONE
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

    private fun showRenameDialog(session: ChatSession) {
        val et = EditText(requireContext()).apply {
            setText(session.title)
            setTextColor(requireContext().getColor(R.color.veax_text_primary))
            setPadding(40, 28, 40, 28)
        }
        MaterialAlertDialogBuilder(requireContext())
            .setTitle("Rename Conversation")
            .setView(et)
            .setNegativeButton("Cancel", null)
            .setPositiveButton("Save") { _, _ ->
                chatViewModel.renameSession(session.id, et.text.toString())
            }
            .show()
    }

    private fun exportSingleSession(session: ChatSession) {
        viewLifecycleOwner.lifecycleScope.launch {
            val md = chatViewModel.exportSessionMarkdown(session.id)
            val intent = Intent(Intent.ACTION_SEND).apply {
                type = "text/plain"
                putExtra(Intent.EXTRA_SUBJECT, session.title)
                putExtra(Intent.EXTRA_TEXT, md)
            }
            startActivity(Intent.createChooser(intent, "Export Conversation"))
        }
    }

    private fun confirmDeleteSession(session: ChatSession) {
        MaterialAlertDialogBuilder(requireContext())
            .setTitle("Delete Conversation")
            .setMessage("Delete '${session.title}' permanently?")
            .setNegativeButton("Cancel", null)
            .setPositiveButton("Delete") { _, _ ->
                chatViewModel.deleteSession(session.id)
            }
            .show()
    }

    override fun onDestroyView() {
        super.onDestroyView()
        _binding = null
    }

    companion object {
        private const val ARG_FOCUS_SEARCH = "focus_search"
        fun newInstance(focusSearch: Boolean = false) = HistoryFragment().apply {
            arguments = Bundle().apply { putBoolean(ARG_FOCUS_SEARCH, focusSearch) }
        }
    }
}
