package com.zerodistance.app.ui.adapters

import android.content.res.ColorStateList
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import androidx.core.content.ContextCompat
import androidx.recyclerview.widget.RecyclerView
import coil.load
import com.zerodistance.app.R
import com.zerodistance.core.data.Conversation
import com.zerodistance.core.data.Message
import com.zerodistance.app.databinding.ItemConversationBinding
import com.zerodistance.core.util.avatarColorFor
import com.zerodistance.core.util.formatTime
import com.zerodistance.core.util.fullImageUrl
import com.zerodistance.core.util.initialOf
import com.zerodistance.core.util.messagePreview

class ConversationAdapter(
    private val onClick: (Conversation) -> Unit,
    private val onLongClick: (Conversation) -> Unit = {},
    private val currentUserId: Long = 0,
) : RecyclerView.Adapter<ConversationAdapter.Holder>() {

    private val items = mutableListOf<Conversation>()

    fun submit(list: List<Conversation>) {
        items.clear()
        items.addAll(list)
        notifyDataSetChanged()
    }

    /** Applies a WebSocket message locally instead of reloading the whole list. */
    fun applyMessage(message: Message): Boolean {
        val index = items.indexOfFirst { it.id == message.conversationId }
        if (index < 0) return false
        val current = items[index]
        val unread = if (message.senderId == null || message.senderId == currentUserId) {
            current.unreadCount
        } else {
            current.unreadCount + 1
        }
        val updated = current.copy(lastMessage = message, unreadCount = unread)
        if (index == 0) {
            items[0] = updated
            notifyItemChanged(0)
        } else {
            items.removeAt(index)
            items.add(0, updated)
            notifyItemMoved(index, 0)
            notifyItemChanged(0)
        }
        return true
    }

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): Holder {
        val binding = ItemConversationBinding.inflate(
            LayoutInflater.from(parent.context), parent, false
        )
        return Holder(binding)
    }

    override fun onBindViewHolder(holder: Holder, position: Int) {
        val item = items[position]
        val b = holder.binding

        // 兜底：默认显示昵称首字 + 纯色圆形
        b.avatarText.text = initialOf(item.title)
        b.avatarText.backgroundTintList = ColorStateList.valueOf(
            ContextCompat.getColor(holder.itemView.context, avatarColorFor(item.id))
        )

        // 好友/平台用户已设置头像时优先显示头像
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
        if (item.unreadCount > 0) {
            b.unreadText.visibility = View.VISIBLE
            b.unreadText.text = if (item.unreadCount > 99) "99+" else item.unreadCount.toString()
        } else {
            b.unreadText.visibility = View.GONE
        }
        b.root.setOnClickListener { onClick(item) }
        b.root.setOnLongClickListener {
            onLongClick(item)
            true
        }
    }

    override fun getItemCount(): Int = items.size

    class Holder(val binding: ItemConversationBinding) : RecyclerView.ViewHolder(binding.root)
}