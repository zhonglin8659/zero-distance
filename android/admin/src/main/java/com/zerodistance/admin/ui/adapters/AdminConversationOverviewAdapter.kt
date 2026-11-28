package com.zerodistance.admin.ui.adapters

import android.content.res.ColorStateList
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import androidx.core.content.ContextCompat
import androidx.recyclerview.widget.RecyclerView
import coil.load
import com.zerodistance.admin.databinding.ItemAdminOverviewBinding
import com.zerodistance.admin.data.AdminConversationOverview
import com.zerodistance.core.util.avatarColorFor
import com.zerodistance.core.util.formatTime
import com.zerodistance.core.util.fullImageUrl
import com.zerodistance.core.util.initialOf
import com.zerodistance.core.util.messagePreview
import com.zerodistance.core.util.roleLabel

class AdminConversationOverviewAdapter(
    private val onClick: (AdminConversationOverview) -> Unit,
) : RecyclerView.Adapter<AdminConversationOverviewAdapter.Holder>() {

    private val items = mutableListOf<AdminConversationOverview>()

    fun submit(list: List<AdminConversationOverview>) {
        items.clear()
        items.addAll(list)
        notifyDataSetChanged()
    }

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): Holder {
        val binding = ItemAdminOverviewBinding.inflate(
            LayoutInflater.from(parent.context), parent, false
        )
        return Holder(binding)
    }

    override fun onBindViewHolder(holder: Holder, position: Int) {
        val item = items[position]
        val b = holder.binding
        val first = item.participants.firstOrNull()

        b.avatarText.text = initialOf(first?.nickname ?: item.title)
        b.avatarText.backgroundTintList = ColorStateList.valueOf(
            ContextCompat.getColor(holder.itemView.context, avatarColorFor(item.id))
        )
        val avatarUrl = fullImageUrl(first?.avatarUrl)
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
        b.roleText.text = item.participants.joinToString(" · ") { roleLabel(it.role) }
        b.timeText.text = formatTime(item.lastMessage?.createdAt ?: item.lastMessageAt ?: item.createdAt)
        b.previewText.text = item.lastMessage?.let {
            messagePreview(it.type, it.content, it.deleted)
        } ?: "暂无消息"
        b.root.setOnClickListener { onClick(item) }
    }

    override fun getItemCount(): Int = items.size

    class Holder(val binding: ItemAdminOverviewBinding) : RecyclerView.ViewHolder(binding.root)
}
