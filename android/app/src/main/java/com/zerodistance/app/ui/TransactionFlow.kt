package com.zerodistance.app.ui

import android.text.InputType
import android.view.LayoutInflater
import android.view.View
import android.widget.EditText
import android.widget.ImageView
import android.widget.TextView
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.app.AppCompatActivity
import androidx.lifecycle.lifecycleScope
import coil.load
import com.zerodistance.app.R
import com.zerodistance.core.data.ApiClient
import com.zerodistance.core.data.AuthRepository
import com.zerodistance.core.data.Transaction
import com.zerodistance.core.data.TransactionAcceptRequest
import com.zerodistance.core.util.formatYuan
import com.zerodistance.core.util.fullImageUrl
import com.zerodistance.core.util.showToast
import kotlinx.coroutines.launch

/** 处理普通用户收到的交易请求：接受/拒绝、选择收款方式、扫码支付、确认已支付。 */
object TransactionFlow {
    private val activeIds = mutableSetOf<Long>()

    private val METHOD_LABELS = arrayOf("微信", "支付宝", "其他")
    private val METHOD_VALUES = arrayOf("wechat", "alipay", "other")

    fun handleIncoming(activity: AppCompatActivity, tx: Transaction) {
        if (tx.payerId <= 0L) return
        if (tx.id in activeIds) return
        when (tx.status) {
            "pending" -> promptAcceptReject(activity, tx)
            "accepted" -> showPayment(activity, tx)
        }
    }

    /** 平台用户发起交易时输入金额后调用。 */
    fun createDialog(activity: AppCompatActivity, conversationId: Long) {
        val edit = EditText(activity).apply {
            hint = "请输入交易金额（元）"
            inputType = InputType.TYPE_CLASS_NUMBER or InputType.TYPE_NUMBER_FLAG_DECIMAL
            setSingleLine()
            setPadding(48, 32, 48, 32)
        }
        val dialog = AlertDialog.Builder(activity)
            .setTitle("发起交易")
            .setMessage("与对方确认好价格后，输入交易金额发起。")
            .setView(edit)
            .setNegativeButton("取消", null)
            .setPositiveButton("确认", null)
            .create()
        dialog.setOnShowListener {
            dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener {
                val cents = com.zerodistance.core.util.parseYuanToCents(
                    edit.text?.toString().orEmpty()
                )
                if (cents == null) {
                    showToast(activity, "请输入正确的金额")
                    return@setOnClickListener
                }
                dialog.getButton(AlertDialog.BUTTON_POSITIVE).isEnabled = false
                activity.lifecycleScope.launch {
                    try {
                        ApiClient.api.createTransaction(
                            com.zerodistance.core.data.TransactionCreateRequest(conversationId, cents)
                        )
                        showToast(activity, "已发起交易，等待对方确认")
                        dialog.dismiss()
                    } catch (e: Exception) {
                        dialog.getButton(AlertDialog.BUTTON_POSITIVE).isEnabled = true
                        showToast(activity, AuthRepository.readableError(e))
                    }
                }
            }
        }
        dialog.show()
    }

    private fun promptAcceptReject(activity: AppCompatActivity, tx: Transaction) {
        activeIds.add(tx.id)
        val dialog = AlertDialog.Builder(activity)
            .setTitle("交易请求")
            .setMessage(
                "「${tx.initiatorNickname}」发起了一笔交易\n" +
                    "金额：¥${formatYuan(tx.amountCents)}\n\n是否接受？"
            )
            .setPositiveButton("接受", null)
            .setNegativeButton("拒绝", null)
            .create()
        dialog.setOnDismissListener { activeIds.remove(tx.id) }
        dialog.show()
        dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener {
            dialog.dismiss()
            chooseMethod(activity, tx)
        }
        dialog.getButton(AlertDialog.BUTTON_NEGATIVE).setOnClickListener {
            dialog.dismiss()
            reject(activity, tx)
        }
    }

    private fun chooseMethod(activity: AppCompatActivity, tx: Transaction) {
        AlertDialog.Builder(activity)
            .setTitle("选择收款方式")
            .setItems(METHOD_LABELS) { _, which -> accept(activity, tx, METHOD_VALUES[which]) }
            .setNegativeButton("取消", null)
            .show()
    }

    private fun accept(activity: AppCompatActivity, tx: Transaction, method: String) {
        activity.lifecycleScope.launch {
            try {
                val updated = ApiClient.api.acceptTransaction(
                    tx.id,
                    TransactionAcceptRequest(method),
                )
                showPayment(activity, updated)
            } catch (e: Exception) {
                showToast(activity, AuthRepository.readableError(e))
            }
        }
    }

    private fun reject(activity: AppCompatActivity, tx: Transaction) {
        activity.lifecycleScope.launch {
            try {
                ApiClient.api.rejectTransaction(tx.id)
                showToast(activity, "已拒绝该交易")
            } catch (e: Exception) {
                showToast(activity, AuthRepository.readableError(e))
            }
        }
    }

    private fun showPayment(activity: AppCompatActivity, tx: Transaction) {
        if (tx.id in activeIds) return
        activeIds.add(tx.id)
        val view = LayoutInflater.from(activity)
            .inflate(R.layout.dialog_transaction_payment, null)
        val amountText = view.findViewById<TextView>(R.id.txAmount)
        val methodText = view.findViewById<TextView>(R.id.txMethod)
        val noteText = view.findViewById<TextView>(R.id.txNote)
        val qrImage = view.findViewById<ImageView>(R.id.txQr)
        val noQr = view.findViewById<TextView>(R.id.txNoQr)

        amountText.text = "¥${formatYuan(tx.amountCents)}"
        methodText.text = "收款方式：${methodLabel(tx.paymentMethod)}"
        val note = tx.qrNote?.takeIf { it.isNotBlank() }
        noteText.text = note ?: ""
        noteText.visibility = if (note != null) View.VISIBLE else View.GONE

        val qrUrl = fullImageUrl(tx.qrImageUrl)
        if (qrUrl.isNullOrBlank()) {
            qrImage.visibility = View.GONE
            noQr.visibility = View.VISIBLE
        } else {
            qrImage.visibility = View.VISIBLE
            noQr.visibility = View.GONE
            qrImage.load(qrUrl) { crossfade(true) }
        }

        // 支付完成前不允许关闭该窗口。
        val dialog = AlertDialog.Builder(activity)
            .setTitle("扫码支付")
            .setView(view)
            .setCancelable(false)
            .setPositiveButton("已支付", null)
            .create()
        dialog.setCanceledOnTouchOutside(false)
        dialog.setOnDismissListener { activeIds.remove(tx.id) }
        dialog.show()
        dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener {
            dialog.getButton(AlertDialog.BUTTON_POSITIVE).isEnabled = false
            activity.lifecycleScope.launch {
                try {
                    ApiClient.api.payTransaction(tx.id)
                    showToast(activity, "已提交，感谢支付")
                    dialog.dismiss()
                } catch (e: Exception) {
                    dialog.getButton(AlertDialog.BUTTON_POSITIVE).isEnabled = true
                    showToast(activity, AuthRepository.readableError(e))
                }
            }
        }
    }

    fun methodLabel(method: String?): String = when (method) {
        "wechat" -> "微信"
        "alipay" -> "支付宝"
        "other" -> "其他"
        else -> "收款"
    }
}