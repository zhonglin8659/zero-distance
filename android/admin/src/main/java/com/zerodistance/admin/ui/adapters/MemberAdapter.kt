package com.zerodistance.admin.ui.adapters

import android.content.res.ColorStateList
import android.view.LayoutInflater
import android.view.ViewGroup
import androidx.core.content.ContextCompat
import androidx.recyclerview.widget.RecyclerView
import com.zerodistance.admin.databinding.ItemMemberBinding
import com.zerodistance.core.data.User
import com.zerodistance.core.util.avatarColorFor
import com.zerodistance.core.util.initialOf
import com.zerodistance.core.util.roleLabel

class MemberAdapter(
    private val onLongClick: ((User) -> Unit)? = null,
) : RecyclerView.Adapter<MemberAdapter.Holder>() {

    private val items = mutableListOf<User>()

    fun submit(list: List<User>) {
        items.clear()
        items.addAll(list)
        notifyDataSetChanged()
    }

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): Holder {
        val binding = ItemMemberBinding.inflate(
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
        holder.binding.root.setOnLongClickListener {
            onLongClick?.invoke(user)
            onLongClick != null
        }
    }

    override fun getItemCount(): Int = items.size

    class Holder(val binding: ItemMemberBinding) : RecyclerView.ViewHolder(binding.root)
}