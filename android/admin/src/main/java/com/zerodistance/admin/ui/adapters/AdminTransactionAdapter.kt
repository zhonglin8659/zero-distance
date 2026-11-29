package com.zerodistance.admin.ui.adapters

import android.content.res.ColorStateList
import android.view.LayoutInflater
import android.view.ViewGroup
import androidx.core.content.ContextCompat
import androidx.recyclerview.widget.RecyclerView
import com.zerodistance.admin.R
import com.zerodistance.admin.data.AdminTransaction
import com.zerodistance.admin.databinding.ItemAdminTransactionBinding
import com.zerodistance.core.util.formatTime
import com.zerodistance.core.util.formatYuan

class AdminTransactionAdapter : RecyclerView.Adapter<AdminTransactionAdapter.Holder>() {

    private val items = mutableListOf<AdminTransaction>()

    fun submit(list: List<AdminTransaction>) {
        items.clear()
        items.addAll(list)
        notifyDataSetChanged()
    }

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): Holder {
        val binding = ItemAdminTransactionBinding.inflate(
            LayoutInflater.from(parent.context), parent, false
        )
        return Holder(binding)
    }

    override fun onBindViewHolder(holder: Holder, position: Int) {
        val item = items[position]
        val b = holder.binding
        val context = holder.itemView.context

        b.peopleText.text = "${item.initiatorNickname} → ${item.payerNickname}"
        b.amountText.text = "¥${formatYuan(item.amountCents)}"
        b.methodText.text = methodLabel(item.paymentMethod)
        b.timeText.text = formatTime(item.paidAt ?: item.acceptedAt ?: item.createdAt)

        val (label, color) = when (item.status) {
            "paid" -> "已完成" to R.color.success
            "accepted" -> "待支付" to R.color.avatarOrange
            "rejected" -> "已驳回" to R.color.danger
            else -> "待确认" to R.color.colorPrimary
        }
        b.statusText.text = label
        b.statusText.setTextColor(ContextCompat.getColor(context, R.color.white))
        b.statusText.backgroundTintList =
            ColorStateList.valueOf(ContextCompat.getColor(context, color))
    }

    private fun methodLabel(method: String?): String = when (method) {
        "wechat" -> "微信"
        "alipay" -> "支付宝"
        "other" -> "其他"
        else -> ""
    }

    override fun getItemCount(): Int = items.size

    class Holder(val binding: ItemAdminTransactionBinding) :
        RecyclerView.ViewHolder(binding.root)
}