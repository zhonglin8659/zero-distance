package com.zerodistance.app.ui.adapters

import android.view.LayoutInflater
import android.view.ViewGroup
import androidx.recyclerview.widget.RecyclerView
import coil.load
import com.zerodistance.app.databinding.ItemCityPhotoBinding
import com.zerodistance.core.util.fullImageUrl

class CityPhotoAdapter(
    private val onClick: (Int) -> Unit,
) : RecyclerView.Adapter<CityPhotoAdapter.Holder>() {

    private val items = mutableListOf<String>()

    fun submit(list: List<String>) {
        items.clear()
        items.addAll(list)
        notifyDataSetChanged()
    }

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): Holder {
        val binding = ItemCityPhotoBinding.inflate(
            LayoutInflater.from(parent.context), parent, false
        )
        return Holder(binding)
    }

    override fun onBindViewHolder(holder: Holder, position: Int) {
        val url = items[position]
        holder.binding.root.load(fullImageUrl(url))
        holder.binding.root.setOnClickListener {
            val pos = holder.bindingAdapterPosition
            if (pos != RecyclerView.NO_POSITION) onClick(pos)
        }
    }

    override fun getItemCount(): Int = items.size

    class Holder(val binding: ItemCityPhotoBinding) : RecyclerView.ViewHolder(binding.root)
}
