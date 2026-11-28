package com.zerodistance.admin.ui.adapters

import android.content.res.ColorStateList
import android.view.LayoutInflater
import android.view.ViewGroup
import androidx.core.content.ContextCompat
import androidx.recyclerview.widget.RecyclerView
import com.zerodistance.admin.databinding.ItemGroupBinding
import com.zerodistance.core.data.Conversation
import com.zerodistance.core.util.avatarColorFor
import com.zerodistance.core.util.initialOf

class GroupAdapter(
    private val onClick: (Conversation) -> Unit,
) : RecyclerView.Adapter<GroupAdapter.Holder>() {

    private val items = mutableListOf<Conversation>()

    fun submit(list: List<Conversation>) {
        items.clear()
        items.addAll(list)
        notifyDataSetChanged()
    }

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): Holder {
        val binding = ItemGroupBinding.inflate(
            LayoutInflater.from(parent.context), parent, false
        )
        return Holder(binding)
    }

    override fun onBindViewHolder(holder: Holder, position: Int) {
        val item = items[position]
        holder.binding.avatarText.text = initialOf(item.title)
        holder.binding.avatarText.backgroundTintList = ColorStateList.valueOf(
            ContextCompat.getColor(holder.itemView.context, avatarColorFor(item.id))
        )
        holder.binding.titleText.text = item.title
        holder.binding.metaText.text = "${item.memberCount} 人 · ID ${item.id}"
        holder.binding.root.setOnClickListener { onClick(item) }
    }

    override fun getItemCount(): Int = items.size

    class Holder(val binding: ItemGroupBinding) : RecyclerView.ViewHolder(binding.root)
}