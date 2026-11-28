package com.zerodistance.admin.ui.adapters

import android.content.res.ColorStateList
import android.view.View
import coil.load
import android.view.LayoutInflater
import android.view.ViewGroup
import androidx.core.content.ContextCompat
import androidx.recyclerview.widget.RecyclerView
import com.zerodistance.admin.R
import com.zerodistance.admin.data.AdminUser
import com.zerodistance.admin.databinding.ItemAdminUserBinding
import com.zerodistance.core.util.avatarColorFor
import com.zerodistance.core.util.fullImageUrl
import com.zerodistance.core.util.initialOf
import com.zerodistance.core.util.roleLabel
import com.zerodistance.core.util.statusLabel

class AdminUserAdapter(
    private val onClick: (AdminUser) -> Unit,
    private val onLongClick: (AdminUser) -> Unit,
) : RecyclerView.Adapter<AdminUserAdapter.Holder>() {

    private val items = mutableListOf<AdminUser>()

    fun submit(list: List<AdminUser>) {
        items.clear()
        items.addAll(list)
        notifyDataSetChanged()
    }

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): Holder {
        val binding = ItemAdminUserBinding.inflate(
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
        val avatarUrl = fullImageUrl(user.avatarUrl)
        if (!avatarUrl.isNullOrBlank()) {
            holder.binding.avatarImage.visibility = View.VISIBLE
            holder.binding.avatarText.visibility = View.GONE
            holder.binding.avatarImage.load(avatarUrl) {
                crossfade(true)
                listener(onError = { _, _ ->
                    holder.binding.avatarImage.visibility = View.GONE
                    holder.binding.avatarText.visibility = View.VISIBLE
                })
            }
        } else {
            holder.binding.avatarImage.visibility = View.GONE
            holder.binding.avatarText.visibility = View.VISIBLE
        }
        holder.binding.nameText.text = user.nickname
        holder.binding.nameText.setTextColor(
            holder.itemView.context.getColor(
                if (user.status == "banned") R.color.danger else R.color.colorOnSurface
            )
        )
        val review = if (user.role == "platform" && user.reviewStatus == "pending") " · 待审核" else ""
        holder.binding.metaText.text = "${roleLabel(user.role)} · ${statusLabel(user.status)}$review · ID ${user.id}"
        holder.binding.root.setOnClickListener { onClick(user) }
        holder.binding.root.setOnLongClickListener {
            onLongClick(user)
            true
        }
    }

    override fun getItemCount(): Int = items.size

    class Holder(val binding: ItemAdminUserBinding) : RecyclerView.ViewHolder(binding.root)
}