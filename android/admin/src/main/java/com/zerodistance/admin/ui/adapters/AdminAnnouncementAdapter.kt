package com.zerodistance.admin.ui.adapters

import android.content.res.ColorStateList
import android.view.LayoutInflater
import android.view.ViewGroup
import androidx.core.content.ContextCompat
import androidx.recyclerview.widget.RecyclerView
import com.zerodistance.admin.R
import com.zerodistance.admin.databinding.ItemAdminAnnouncementBinding
import com.zerodistance.core.data.Announcement
import com.zerodistance.core.util.formatTime

class AdminAnnouncementAdapter(
    private val onEdit: (Announcement) -> Unit,
    private val onDelete: (Announcement) -> Unit,
    private val onTogglePublish: (Announcement) -> Unit,
) : RecyclerView.Adapter<AdminAnnouncementAdapter.Holder>() {

    private val items = mutableListOf<Announcement>()

    fun submit(list: List<Announcement>) {
        items.clear()
        items.addAll(list)
        notifyDataSetChanged()
    }

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): Holder {
        val binding = ItemAdminAnnouncementBinding.inflate(
            LayoutInflater.from(parent.context), parent, false
        )
        return Holder(binding)
    }

    override fun onBindViewHolder(holder: Holder, position: Int) {
        val item = items[position]
        val b = holder.binding
        val published = item.status == "published"
        b.statusText.text = if (published) "发布中" else "未发布"
        if (published) {
            b.statusText.setTextColor(ContextCompat.getColor(holder.itemView.context, R.color.white))
            b.statusText.backgroundTintList = ColorStateList.valueOf(
                ContextCompat.getColor(holder.itemView.context, R.color.success)
            )
        } else {
            b.statusText.setTextColor(ContextCompat.getColor(holder.itemView.context, R.color.colorPrimary))
            b.statusText.backgroundTintList = ColorStateList.valueOf(
                ContextCompat.getColor(holder.itemView.context, R.color.bubbleOut)
            )
        }
        b.contentText.text = item.content
        b.timeText.text = formatTime(item.publishedAt ?: item.createdAt)
        b.toggleButton.text = if (published) "停止发布" else "发布"
        b.editButton.setOnClickListener { onEdit(item) }
        b.deleteButton.setOnClickListener { onDelete(item) }
        b.toggleButton.setOnClickListener { onTogglePublish(item) }
    }

    override fun getItemCount(): Int = items.size

    class Holder(val binding: ItemAdminAnnouncementBinding) : RecyclerView.ViewHolder(binding.root)
}
