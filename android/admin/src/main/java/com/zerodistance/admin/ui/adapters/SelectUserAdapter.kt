package com.zerodistance.admin.ui.adapters

import android.content.res.ColorStateList
import android.view.LayoutInflater
import android.view.ViewGroup
import androidx.core.content.ContextCompat
import androidx.recyclerview.widget.RecyclerView
import com.zerodistance.admin.data.AdminUser
import com.zerodistance.admin.databinding.ItemSelectUserBinding
import com.zerodistance.core.util.avatarColorFor
import com.zerodistance.core.util.initialOf
import com.zerodistance.core.util.roleLabel

class SelectUserAdapter : RecyclerView.Adapter<SelectUserAdapter.Holder>() {

    private val items = mutableListOf<AdminUser>()
    private val selected = linkedSetOf<Long>()

    fun submit(list: List<AdminUser>) {
        items.clear()
        items.addAll(list)
        selected.retainAll(items.map { it.id }.toSet())
        notifyDataSetChanged()
    }

    fun selectedIds(): List<Long> = selected.toList()

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): Holder {
        val binding = ItemSelectUserBinding.inflate(
            LayoutInflater.from(parent.context), parent, false
        )
        return Holder(binding)
    }

    override fun onBindViewHolder(holder: Holder, position: Int) {
        val user = items[position]
        holder.binding.avatarText.text = initialOf(user.nickname)
        holder.binding.avatarText.backgroundTintList = ColorStateList.valueOf(
            ContextCompat.getColor(holder.itemView.context, avatarColorFor(user.id))
        )
        holder.binding.nameText.text = user.nickname
        holder.binding.metaText.text = "${roleLabel(user.role)} · ID ${user.id}"
        holder.binding.checkBox.isChecked = selected.contains(user.id)
        holder.binding.root.setOnClickListener {
            if (selected.contains(user.id)) selected.remove(user.id) else selected.add(user.id)
            notifyItemChanged(position)
        }
    }

    override fun getItemCount(): Int = items.size

    class Holder(val binding: ItemSelectUserBinding) : RecyclerView.ViewHolder(binding.root)
}