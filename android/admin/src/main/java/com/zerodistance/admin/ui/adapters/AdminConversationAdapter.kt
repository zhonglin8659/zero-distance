package com.zerodistance.admin.ui.adapters

import android.content.res.ColorStateList
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import androidx.core.content.ContextCompat
import androidx.recyclerview.widget.RecyclerView
import coil.load
import com.zerodistance.admin.R
import com.zerodistance.admin.databinding.ItemAdminConversationBinding
import com.zerodistance.core.data.Conversation
import com.zerodistance.core.util.avatarColorFor
import com.zerodistance.core.util.formatTime
import com.zerodistance.core.util.fullImageUrl
import com.zerodistance.core.util.initialOf
import com.zerodistance.core.util.messagePreview

class AdminConversationAdapter(
    private val onClick: (Conversation) -> Unit,
    private val onLongClick: (Conversation) -> Unit = {},
) : RecyclerView.Adapter<AdminConversationAdapter.Holder>() {

    private val items = mutableListOf<Conversation>()

    fun submit(list: List<Conversation>) {
        items.clear()
        items.addAll(list)
        notifyDataSetChanged()
    }

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): Holder {
        val binding = ItemAdminConversationBinding.inflate(
            LayoutInflater.from(parent.context), parent, false
        )
        return Holder(binding)
    }

    override fun onBindViewHolder(holder: Holder, position: Int) {
        val item = items[position]
        val b = holder.binding

        b.avatarText.text = initialOf(item.title)
        b.avatarText.backgroundTintList = ColorStateList.valueOf(
            ContextCompat.getColor(holder.itemView.context, avatarColorFor(item.id))
        )

        val avatarUrl = fullImageUrl(item.peer?.avatar_url)
        if (!avatarUrl.isNullOrBlank()) {
            b.avatarImage.visibility = View.VISIBLE
            b.avatarText.visibility = View.GONE
            b.avatarImage.load(avatarUrl) {
                crossfade(true)
                listener(onError = { _, _ ->
                    b.avatarImage.visibility = View.GONE
                    b.avatarText.visibility = View.VISIBLE
                })
            }
        } else {
            b.avatarImage.visibility = View.GONE
            b.avatarText.visibility = View.VISIBLE
        }

        b.titleText.text = item.title
        b.timeText.text = formatTime(item.lastMessage?.createdAt ?: item.createdAt)
        b.previewText.text = item.lastMessage?.let {
            messagePreview(it.type, it.content, it.deleted)
        } ?: "暂无消息"
        b.root.setOnClickListener { onClick(item) }
        b.root.setOnLongClickListener {
            onLongClick(item)
            true
        }
    }

    override fun getItemCount(): Int = items.size

    class Holder(val binding: ItemAdminConversationBinding) : RecyclerView.ViewHolder(binding.root)
}
