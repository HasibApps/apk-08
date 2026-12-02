package com.example.ui.history

import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import androidx.recyclerview.widget.DiffUtil
import androidx.recyclerview.widget.ListAdapter
import androidx.recyclerview.widget.RecyclerView
import com.example.R
import com.example.databinding.ItemChatHistoryBinding
import com.example.domain.models.ChatSession
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

class HistoryAdapter(
    private val onOpen: (ChatSession) -> Unit,
    private val onRename: (ChatSession) -> Unit,
    private val onPin: (ChatSession) -> Unit,
    private val onFavorite: (ChatSession) -> Unit,
    private val onArchive: (ChatSession) -> Unit,
    private val onExport: (ChatSession) -> Unit,
    private val onDelete: (ChatSession) -> Unit
) : ListAdapter<ChatSession, HistoryAdapter.ViewHolder>(DIFF) {

    private val dateFmt = SimpleDateFormat("MMM d", Locale.getDefault())

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): ViewHolder {
        val b = ItemChatHistoryBinding.inflate(LayoutInflater.from(parent.context), parent, false)
        return ViewHolder(b)
    }

    override fun onBindViewHolder(holder: ViewHolder, position: Int) {
        holder.bind(getItem(position))
    }

    inner class ViewHolder(private val b: ItemChatHistoryBinding) : RecyclerView.ViewHolder(b.root) {
        fun bind(session: ChatSession) {
            val ctx = b.root.context
            b.tvHistoryTitle.text = session.title
            b.tvHistoryPreview.text = session.lastMessagePreview.ifBlank { "Empty conversation" }
            b.tvHistoryDate.text = dateFmt.format(Date(session.updatedAt))

            b.tvHistoryBadge.visibility = if (session.isPinned || session.isFavorite) View.VISIBLE else View.GONE
            b.tvHistoryBadge.text = when {
                session.isPinned -> "PINNED"
                session.isFavorite -> "FAVORITE"
                else -> ""
            }

            b.btnHistoryPin.alpha = if (session.isPinned) 1.0f else 0.45f
            b.btnHistoryFavorite.alpha = if (session.isFavorite) 1.0f else 0.45f
            b.btnHistoryArchive.alpha = if (session.isArchived) 1.0f else 0.55f

            b.root.setOnClickListener { onOpen(session) }
            b.root.setOnLongClickListener {
                onRename(session)
                true
            }
            b.btnHistoryPin.setOnClickListener { onPin(session) }
            b.btnHistoryFavorite.setOnClickListener { onFavorite(session) }
            b.btnHistoryArchive.setOnClickListener { onArchive(session) }
            b.btnHistoryExport.setOnClickListener { onExport(session) }
            b.btnHistoryDelete.setOnClickListener { onDelete(session) }
        }
    }

    companion object {
        private val DIFF = object : DiffUtil.ItemCallback<ChatSession>() {
            override fun areItemsTheSame(oldItem: ChatSession, newItem: ChatSession) = oldItem.id == newItem.id
            override fun areContentsTheSame(oldItem: ChatSession, newItem: ChatSession) = oldItem == newItem
        }
    }
}
