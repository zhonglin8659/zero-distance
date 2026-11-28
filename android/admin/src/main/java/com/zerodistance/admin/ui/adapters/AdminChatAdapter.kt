package com.zerodistance.admin.ui.adapters

import android.view.Gravity
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import androidx.recyclerview.widget.RecyclerView
import coil.load
import com.zerodistance.admin.R
import com.zerodistance.admin.data.AdminMessage
import com.zerodistance.admin.databinding.ItemAdminChatBinding
import com.zerodistance.core.util.formatChatTime
import com.zerodistance.core.util.parseIsoMillis
import com.zerodistance.core.ui.ImagePreviewActivity
import com.zerodistance.core.util.fullImageUrl

class AdminChatAdapter(
    private val showSender: Boolean,
    private val onLongClick: (AdminMessage) -> Unit,
) : RecyclerView.Adapter<AdminChatAdapter.Holder>() {

    private val items = mutableListOf<AdminMessage>()

    fun submit(list: List<AdminMessage>) {
        items.clear()
        items.addAll(list)
        notifyDataSetChanged()
    }

    fun append(message: AdminMessage) {
        if (items.any { it.id == message.id }) return
        items.add(message)
        notifyItemInserted(items.size - 1)
    }

    fun markDeleted(messageId: Long) {
        val index = items.indexOfFirst { it.id == messageId }
        if (index < 0) return
        items[index] = items[index].copy(deleted = true)
        notifyItemChanged(index)
    }

    fun lastId(): Long? = items.lastOrNull()?.id

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): Holder {
        val binding = ItemAdminChatBinding.inflate(
            LayoutInflater.from(parent.context), parent, false
        )
        return Holder(binding)
    }

    override fun onBindViewHolder(holder: Holder, position: Int) {
        val message = items[position]
        val b = holder.binding
        val outgoing = message.senderPublicId == "platform_service"
        val system = message.senderPublicId == "system" || message.type == "system"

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

        b.senderText.visibility = if (!outgoing && !system && showSender) View.VISIBLE else View.GONE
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
            b.imageView.load(fullImageUrl(message.imageUrl)) { crossfade(true) }
            b.imageView.setOnClickListener {
                fullImageUrl(message.imageUrl)?.let { url ->
                    it.context.startActivity(ImagePreviewActivity.intent(it.context, url))
                }
            }
            b.imageView.setOnLongClickListener {
                onLongClick(message)
                true
            }
        } else {
            b.contentText.visibility = View.VISIBLE
            b.contentText.text = message.content.orEmpty()
        }

        b.root.setOnLongClickListener {
            onLongClick(message)
            true
        }
    }

    private fun shouldShowSeparator(position: Int): Boolean {
        val cur = parseIsoMillis(items[position].createdAt) ?: return false
        if (position == 0) return true
        val prev = parseIsoMillis(items[position - 1].createdAt) ?: return true
        return cur - prev >= 5 * 60 * 1000L
    }

    override fun getItemCount(): Int = items.size

    class Holder(val binding: ItemAdminChatBinding) : RecyclerView.ViewHolder(binding.root)
}