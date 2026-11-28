package com.zerodistance.app.ui.adapters

import android.content.res.ColorStateList
import android.view.LayoutInflater
import android.view.ViewGroup
import androidx.core.content.ContextCompat
import androidx.recyclerview.widget.RecyclerView
import com.zerodistance.core.data.User
import com.zerodistance.app.databinding.ItemUserBinding
import com.zerodistance.core.util.avatarColorFor
import com.zerodistance.core.util.initialOf
import com.zerodistance.core.util.roleLabel

class UserAdapter(
    private val onClick: (User) -> Unit,
) : RecyclerView.Adapter<UserAdapter.Holder>() {

    private val items = mutableListOf<User>()

    fun submit(list: List<User>) {
        items.clear()
        items.addAll(list)
        notifyDataSetChanged()
    }

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): Holder {
        val binding = ItemUserBinding.inflate(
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
        holder.binding.roleText.text = roleLabel(user.role)
        holder.binding.root.setOnClickListener { onClick(user) }
    }

    override fun getItemCount(): Int = items.size

    class Holder(val binding: ItemUserBinding) : RecyclerView.ViewHolder(binding.root)
}