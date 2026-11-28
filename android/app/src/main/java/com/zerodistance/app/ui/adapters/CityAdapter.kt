package com.zerodistance.app.ui.adapters

import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import androidx.recyclerview.widget.RecyclerView
import coil.load
import com.zerodistance.app.databinding.ItemCityUserBinding
import com.zerodistance.core.data.PlatformCard
import com.zerodistance.core.util.fullImageUrl
import com.zerodistance.core.util.initialOf

class CityAdapter(
    private val onClick: (PlatformCard) -> Unit,
) : RecyclerView.Adapter<CityAdapter.Holder>() {

    private val items = mutableListOf<PlatformCard>()

    fun submit(list: List<PlatformCard>) {
        items.clear()
        items.addAll(list)
        notifyDataSetChanged()
    }

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): Holder {
        val binding = ItemCityUserBinding.inflate(
            LayoutInflater.from(parent.context), parent, false
        )
        return Holder(binding)
    }

    override fun onBindViewHolder(holder: Holder, position: Int) {
        val card = items[position]
        val b = holder.binding
        b.nameText.text = card.nickname
        b.placeholderInitial.text = initialOf(card.nickname)

        val genderText = when (card.gender) {
            "male" -> "男"
            "female" -> "女"
            else -> null
        }
        val badgeParts = buildList {
            genderText?.let { add(it) }
            card.age?.let { add("$it") }
        }
        if (badgeParts.isEmpty()) {
            b.badgeText.visibility = View.GONE
        } else {
            b.badgeText.visibility = View.VISIBLE
            b.badgeText.text = badgeParts.joinToString(" · ")
        }

        val sub = card.hobbies?.takeIf { it.isNotBlank() }
            ?: card.height?.let { "$it cm" }
            ?: card.bio?.takeIf { it.isNotBlank() }
        b.subText.text = sub.orEmpty()
        b.subText.visibility = if (sub.isNullOrBlank()) View.GONE else View.VISIBLE

        val cover = card.bioImages?.firstOrNull()?.let { fullImageUrl(it) }
            ?: fullImageUrl(card.avatarUrl)
        if (!cover.isNullOrBlank()) {
            b.coverImage.visibility = View.VISIBLE
            b.placeholderInitial.visibility = View.GONE
            b.coverImage.load(cover)
        } else {
            b.coverImage.visibility = View.GONE
            b.placeholderInitial.visibility = View.VISIBLE
        }
        b.root.setOnClickListener { onClick(card) }
    }

    override fun getItemCount(): Int = items.size

    class Holder(val binding: ItemCityUserBinding) : RecyclerView.ViewHolder(binding.root)
}