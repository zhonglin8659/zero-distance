package com.zerodistance.app.ui.adapters

import android.view.Gravity
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import androidx.recyclerview.widget.RecyclerView
import coil.load
import com.zerodistance.app.R
import com.zerodistance.app.databinding.ItemMessageBinding
import com.zerodistance.core.data.Message
import com.zerodistance.core.util.formatChatTime
import com.zerodistance.core.util.parseIsoMillis
import com.zerodistance.core.ui.ImagePreviewActivity
import com.zerodistance.core.util.fullImageUrl

class MessageAdapter(
    private val currentUserId: Long,
    private val isGroup: Boolean,
) : RecyclerView.Adapter<MessageAdapter.Holder>() {

    private val items = mutableListOf<Message>()

    fun setMessages(list: List<Message>) {
        items.clear()
        items.addAll(list)
        notifyDataSetChanged()
    }

    fun append(message: Message) {
        if (items.any { it.id == message.id }) return
        items.add(message)
        notifyItemInserted(items.size - 1)
    }

    fun prepend(list: List<Message>) {
        val existing = items.map { it.id }.toSet()
        val newItems = list.filter { it.id !in existing }
        if (newItems.isEmpty()) return
        items.addAll(0, newItems)
        notifyItemRangeInserted(0, newItems.size)
        if (newItems.size < items.size) notifyItemChanged(newItems.size)
    }

    fun markDeleted(messageId: Long) {
        val index = items.indexOfFirst { it.id == messageId }
        if (index < 0) return
        items[index] = items[index].copy(deleted = true, content = null, imageUrl = null)
        notifyItemChanged(index)
    }

    fun lastMessageId(): Long? = items.lastOrNull()?.id

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): Holder {
        val binding = ItemMessageBinding.inflate(
            LayoutInflater.from(parent.context), parent, false
        )
        return Holder(binding)
    }

    override fun onBindViewHolder(holder: Holder, position: Int) {
        val message = items[position]
        val b = holder.binding
        val outgoing = message.senderId != null && message.senderId == currentUserId
        val system = message.type == "system"

        b.messageRow.gravity = when {
            system -> Gravity.CENTER_HORIZONTAL
            outgoing -> Gravity.END
            else -> Gravity.START
        }

        when {
            system -> b.bubbleContainer.setBackgroundResource(0)
            outgoing -> b.bubbleContainer.setBackgroundResource(R.drawable.bg_chat_out)
            else -> b.bubbleContainer.setBackgroundResource(R.drawable.bg_chat_in)
        }

        val textColor = when {
            system -> R.color.colorOnSurfaceVariant
            outgoing -> R.color.white
            else -> R.color.colorOnSurface
        }
        b.contentText.setTextColor(holder.itemView.context.getColor(textColor))

        b.senderText.visibility =
            if (!outgoing && !system && (isGroup || message.senderName == "平台客服")) View.VISIBLE else View.GONE
        b.senderText.text = message.senderName

        val showSeparator = shouldShowSeparator(position)
        b.timeSeparator.visibility = if (showSeparator) View.VISIBLE else View.GONE
        if (showSeparator) {
            b.timeSeparator.text = formatChatTime(message.createdAt)
        }

        b.imageView.visibility = View.GONE
        if (message.deleted) {
            b.contentText.visibility = View.VISIBLE
            b.contentText.text = "消息已删除"
            b.contentText.setTextColor(
                holder.itemView.context.getColor(R.color.colorOnSurfaceVariant)
            )
        } else if (message.type == "image") {
            b.contentText.visibility = View.GONE
            b.imageView.visibility = View.VISIBLE
            b.imageView.load(fullImageUrl(message.thumbUrl ?: message.imageUrl)) { crossfade(true) }
            b.imageView.setOnClickListener {
                fullImageUrl(message.imageUrl)?.let { url ->
                    it.context.startActivity(ImagePreviewActivity.intent(it.context, url))
                }
            }
        } else {
            b.contentText.visibility = View.VISIBLE
            b.contentText.text = message.content.orEmpty()
        }
    }

    private fun shouldShowSeparator(position: Int): Boolean {
        val cur = parseIsoMillis(items[position].createdAt) ?: return false
        if (position == 0) return true
        val prev = parseIsoMillis(items[position - 1].createdAt) ?: return true
        return cur - prev >= 5 * 60 * 1000L
    }

    override fun getItemCount(): Int = items.size

    class Holder(val binding: ItemMessageBinding) : RecyclerView.ViewHolder(binding.root)
}