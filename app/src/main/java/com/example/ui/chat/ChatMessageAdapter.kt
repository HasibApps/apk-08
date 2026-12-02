package com.example.ui.chat

import android.net.Uri
import android.view.Gravity
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.LinearLayout
import android.widget.TextView
import androidx.recyclerview.widget.DiffUtil
import androidx.recyclerview.widget.ListAdapter
import androidx.recyclerview.widget.RecyclerView
import coil.load
import com.example.R
import com.example.data.repository.ChatBubbleStyle
import com.example.data.repository.UserPreferences
import com.example.databinding.ItemChatMessageBinding
import com.example.domain.models.AttachmentType
import com.example.domain.models.ChatMessage
import com.example.domain.models.MessageRole
import com.example.ui.components.MarkdownRenderer
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

class ChatMessageAdapter(
    private val onCopy: (ChatMessage) -> Unit,
    private val onSpeak: (ChatMessage) -> Unit,
    private val onRegenerate: (ChatMessage) -> Unit,
    private val onEdit: (ChatMessage) -> Unit,
    private val onSave: (ChatMessage) -> Unit,
    private val onShare: (ChatMessage) -> Unit,
    private val onDelete: (ChatMessage) -> Unit,
    private val onRetry: (ChatMessage) -> Unit
) : ListAdapter<ChatMessage, ChatMessageAdapter.MessageViewHolder>(DIFF) {

    private var preferences: UserPreferences = UserPreferences()
    private val timeFormat = SimpleDateFormat("HH:mm", Locale.getDefault())

    fun updatePreferences(prefs: UserPreferences) {
        if (preferences != prefs) {
            preferences = prefs
            notifyDataSetChanged()
        }
    }

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): MessageViewHolder {
        val binding = ItemChatMessageBinding.inflate(
            LayoutInflater.from(parent.context), parent, false
        )
        return MessageViewHolder(binding)
    }

    override fun onBindViewHolder(holder: MessageViewHolder, position: Int) {
        holder.bind(getItem(position))
    }

    inner class MessageViewHolder(private val b: ItemChatMessageBinding) : RecyclerView.ViewHolder(b.root) {
        fun bind(msg: ChatMessage) {
            val ctx = b.root.context
            val isUser = msg.role == MessageRole.USER

            b.tvSenderLabel.text = if (isUser) {
                "You"
            } else {
                val modelTag = msg.modelUsed.ifBlank { "Veax AI" }
                if (msg.providerName.isNotBlank()) "${msg.providerName} • $modelTag" else modelTag
            }
            b.tvSenderLabel.setTextColor(
                ctx.getColor(
                    when {
                        msg.isError -> R.color.veax_error_red
                        isUser -> R.color.veax_purple_neon
                        else -> R.color.veax_cyan_accent
                    }
                )
            )
            b.tvTimestamp.text = timeFormat.format(Date(msg.timestamp))

            val lp = b.bubbleContainer.layoutParams as LinearLayout.LayoutParams
            if (isUser) {
                b.bubbleContainer.setBackgroundResource(
                    if (preferences.chatBubbleStyle == ChatBubbleStyle.MINIMAL) R.drawable.bg_glass_card
                    else R.drawable.bg_bubble_user
                )
                lp.gravity = Gravity.END
                lp.marginStart = dpToPx(ctx, 44)
                lp.marginEnd = 0
            } else {
                b.bubbleContainer.setBackgroundResource(R.drawable.bg_bubble_ai)
                lp.gravity = Gravity.START
                lp.marginStart = 0
                lp.marginEnd = dpToPx(ctx, 20)
            }
            b.bubbleContainer.layoutParams = lp

            // Attachments preview
            b.llMessageAttachments.removeAllViews()
            if (msg.attachments.isNotEmpty()) {
                b.llMessageAttachments.visibility = View.VISIBLE
                msg.attachments.forEach { att ->
                    val label = TextView(ctx).apply {
                        text = if (att.type == AttachmentType.IMAGE) "Image: ${att.displayName}" else "File: ${att.displayName}"
                        setTextColor(ctx.getColor(R.color.veax_text_secondary))
                        textSize = 12f
                    }
                    b.llMessageAttachments.addView(label)
                }
            } else {
                b.llMessageAttachments.visibility = View.GONE
            }

            // Web sources clearly distinguished
            if (msg.webSources.isNotEmpty()) {
                b.llWebSources.visibility = View.VISIBLE
                b.tvWebSourcesBody.text = msg.webSources.mapIndexed { idx, s ->
                    "[${idx + 1}] ${s.title}\n${s.url}"
                }.joinToString("\n\n")
            } else {
                b.llWebSources.visibility = View.GONE
            }

            // Rich markdown / code / table / LaTeX rendering
            val contentText = if (msg.isStreaming && msg.content.isEmpty()) "…" else msg.content
            MarkdownRenderer.render(
                context = ctx,
                container = b.llMarkdownBlocks,
                markdown = contentText,
                enableMarkdown = preferences.markdownRendering,
                enableCodeHighlight = preferences.codeHighlighting,
                fontScale = preferences.fontSizeScale.spMultiplier
            )

            // Generated image
            if (!msg.generatedImagePath.isNullOrBlank()) {
                b.ivGeneratedOutput.visibility = View.VISIBLE
                val file = File(msg.generatedImagePath)
                if (file.exists()) {
                    b.ivGeneratedOutput.load(file) { crossfade(true) }
                } else {
                    b.ivGeneratedOutput.load(Uri.parse(msg.generatedImagePath)) { crossfade(true) }
                }
            } else {
                b.ivGeneratedOutput.visibility = View.GONE
            }

            b.btnRetryError.visibility = if (msg.isError) View.VISIBLE else View.GONE
            b.btnRetryError.setOnClickListener { onRetry(msg) }

            // Actions bar
            b.hsvMessageActions.visibility = if (msg.isStreaming) View.GONE else View.VISIBLE
            b.btnRegenerateMsg.visibility = if (!isUser) View.VISIBLE else View.GONE
            b.btnSpeakMsg.visibility = if (!isUser) View.VISIBLE else View.GONE
            b.btnEditMsg.visibility = if (isUser) View.VISIBLE else View.GONE

            b.btnCopyMsg.setOnClickListener { onCopy(msg) }
            b.btnSpeakMsg.setOnClickListener { onSpeak(msg) }
            b.btnRegenerateMsg.setOnClickListener { onRegenerate(msg) }
            b.btnEditMsg.setOnClickListener { onEdit(msg) }
            b.btnSaveMsg.setOnClickListener { onSave(msg) }
            b.btnShareMsg.setOnClickListener { onShare(msg) }
            b.btnDeleteMsg.setOnClickListener { onDelete(msg) }
        }

        private fun dpToPx(context: android.content.Context, dp: Int): Int =
            (dp * context.resources.displayMetrics.density).toInt()
    }

    companion object {
        private val DIFF = object : DiffUtil.ItemCallback<ChatMessage>() {
            override fun areItemsTheSame(oldItem: ChatMessage, newItem: ChatMessage) = oldItem.id == newItem.id
            override fun areContentsTheSame(oldItem: ChatMessage, newItem: ChatMessage) = oldItem == newItem
        }
    }
}
