package com.example.ui.chat

import android.net.Uri
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import androidx.recyclerview.widget.DiffUtil
import androidx.recyclerview.widget.ListAdapter
import androidx.recyclerview.widget.RecyclerView
import coil.load
import com.example.R
import com.example.databinding.ItemAttachmentChipBinding
import com.example.domain.models.AttachmentItem
import com.example.domain.models.AttachmentType

class AttachmentStripAdapter(
    private val onRemove: (String) -> Unit
) : ListAdapter<AttachmentItem, AttachmentStripAdapter.ViewHolder>(DIFF) {

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): ViewHolder {
        val binding = ItemAttachmentChipBinding.inflate(
            LayoutInflater.from(parent.context), parent, false
        )
        return ViewHolder(binding)
    }

    override fun onBindViewHolder(holder: ViewHolder, position: Int) {
        holder.bind(getItem(position))
    }

    inner class ViewHolder(private val b: ItemAttachmentChipBinding) : RecyclerView.ViewHolder(b.root) {
        fun bind(item: AttachmentItem) {
            b.tvAttachmentName.text = item.displayName
            if (item.type == AttachmentType.IMAGE) {
                b.ivAttachmentThumb.load(Uri.parse(item.uriString)) {
                    crossfade(true)
                    placeholder(R.drawable.ic_image_outline)
                }
            } else if (item.type == AttachmentType.PDF) {
                b.ivAttachmentThumb.setImageResource(R.drawable.ic_pdf)
            } else {
                b.ivAttachmentThumb.setImageResource(R.drawable.ic_document)
            }

            if (!item.isSupportedByCurrentModel) {
                b.tvAttachmentWarning.visibility = View.VISIBLE
                b.tvAttachmentWarning.text = item.supportNote.ifBlank { "Unsupported by model" }
            } else {
                b.tvAttachmentWarning.visibility = View.GONE
            }

            b.btnRemoveAttachment.setOnClickListener { onRemove(item.id) }
        }
    }

    companion object {
        private val DIFF = object : DiffUtil.ItemCallback<AttachmentItem>() {
            override fun areItemsTheSame(oldItem: AttachmentItem, newItem: AttachmentItem) = oldItem.id == newItem.id
            override fun areContentsTheSame(oldItem: AttachmentItem, newItem: AttachmentItem) = oldItem == newItem
        }
    }
}
