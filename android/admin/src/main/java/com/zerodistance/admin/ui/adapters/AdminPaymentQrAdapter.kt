package com.zerodistance.admin.ui.adapters

import android.content.res.ColorStateList
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import androidx.core.content.ContextCompat
import androidx.recyclerview.widget.RecyclerView
import coil.load
import com.zerodistance.admin.R
import com.zerodistance.admin.data.PaymentQr
import com.zerodistance.admin.databinding.ItemAdminPaymentQrBinding
import com.zerodistance.core.util.fullImageUrl

class AdminPaymentQrAdapter(
    private val onEdit: (PaymentQr) -> Unit,
    private val onDelete: (PaymentQr) -> Unit,
    private val onToggle: (PaymentQr) -> Unit,
) : RecyclerView.Adapter<AdminPaymentQrAdapter.Holder>() {

    private val items = mutableListOf<PaymentQr>()

    fun submit(list: List<PaymentQr>) {
        items.clear()
        items.addAll(list)
        notifyDataSetChanged()
    }

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): Holder {
        val binding = ItemAdminPaymentQrBinding.inflate(
            LayoutInflater.from(parent.context), parent, false
        )
        return Holder(binding)
    }

    override fun onBindViewHolder(holder: Holder, position: Int) {
        val item = items[position]
        val b = holder.binding
        val context = holder.itemView.context

        b.noteText.text = item.note?.takeIf { it.isNotBlank() } ?: "未填写备注"
        b.statusText.text = if (item.enabled) "启用中" else "已停用"
        if (item.enabled) {
            b.statusText.setTextColor(ContextCompat.getColor(context, R.color.white))
            b.statusText.backgroundTintList =
                ColorStateList.valueOf(ContextCompat.getColor(context, R.color.success))
        } else {
            b.statusText.setTextColor(ContextCompat.getColor(context, R.color.colorPrimary))
            b.statusText.backgroundTintList =
                ColorStateList.valueOf(ContextCompat.getColor(context, R.color.bubbleOut))
        }
        b.toggleButton.text = if (item.enabled) "停用" else "启用"

        val url = fullImageUrl(item.imageUrl)
        if (!url.isNullOrBlank()) {
            b.qrImage.load(url) { crossfade(true) }
        }

        b.toggleButton.setOnClickListener { onToggle(item) }
        b.editButton.setOnClickListener { onEdit(item) }
        b.deleteButton.setOnClickListener { onDelete(item) }
    }

    override fun getItemCount(): Int = items.size

    class Holder(val binding: ItemAdminPaymentQrBinding) :
        RecyclerView.ViewHolder(binding.root)
}