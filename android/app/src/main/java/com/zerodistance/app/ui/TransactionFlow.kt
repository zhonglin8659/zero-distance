package com.zerodistance.app.ui

import android.Manifest
import android.content.ContentValues
import android.content.Context
import android.content.pm.PackageManager
import android.media.MediaScannerConnection
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import android.text.InputType
import android.view.LayoutInflater
import android.view.View
import android.widget.EditText
import android.widget.ImageView
import android.widget.TextView
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.app.AppCompatActivity
import androidx.core.app.ActivityCompat
import androidx.core.content.ContextCompat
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
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.File

/** 处理普通用户收到的交易请求：接受/拒绝、选择收款方式、扫码支付、确认已支付。 */
object TransactionFlow {
    private val activeIds = mutableSetOf<Long>()

    private val METHOD_LABELS = arrayOf("微信", "支付宝", "其他")
    private val METHOD_VALUES = arrayOf("wechat", "alipay", "other")

    private const val SAVE_PERMISSION_REQ = 9001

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
        val saveBtn = view.findViewById<TextView>(R.id.txSave)

        amountText.text = "¥${formatYuan(tx.amountCents)}"
        methodText.text = "收款方式：${methodLabel(tx.paymentMethod)}"
        val note = tx.qrNote?.takeIf { it.isNotBlank() }
        noteText.text = note ?: ""
        noteText.visibility = if (note != null) View.VISIBLE else View.GONE

        val qrUrl = fullImageUrl(tx.qrImageUrl)
        if (qrUrl.isNullOrBlank()) {
            qrImage.visibility = View.GONE
            noQr.visibility = View.VISIBLE
            saveBtn.visibility = View.GONE
        } else {
            qrImage.visibility = View.VISIBLE
            noQr.visibility = View.GONE
            qrImage.load(qrUrl) { crossfade(true) }
            saveBtn.visibility = View.VISIBLE
            saveBtn.setOnClickListener { saveQrToGallery(activity, qrUrl, saveBtn) }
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

    /** 保存收款码图片到本地相册。 */
    private fun saveQrToGallery(activity: AppCompatActivity, url: String, button: TextView) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.Q &&
            ContextCompat.checkSelfPermission(
                activity,
                Manifest.permission.WRITE_EXTERNAL_STORAGE,
            ) != PackageManager.PERMISSION_GRANTED
        ) {
            ActivityCompat.requestPermissions(
                activity,
                arrayOf(Manifest.permission.WRITE_EXTERNAL_STORAGE),
                SAVE_PERMISSION_REQ,
            )
            showToast(activity, "请允许存储权限后再次点击保存")
            return
        }
        if (!button.isEnabled) return
        button.isEnabled = false
        val original = button.text
        button.text = "保存中…"
        activity.lifecycleScope.launch {
            val ok = withContext(Dispatchers.IO) { downloadAndSave(activity, url) }
            button.isEnabled = true
            button.text = original
            showToast(activity, if (ok) "已保存到相册" else "保存失败，请稍后重试")
        }
    }

    private fun downloadAndSave(context: Context, url: String): Boolean {
        return try {
            val client = OkHttpClient()
            val request = Request.Builder().url(url).build()
            val bytes = client.newCall(request).execute().use { resp ->
                if (!resp.isSuccessful) return false
                resp.body?.bytes() ?: return false
            }
            val fileName = "zd_pay_${System.currentTimeMillis()}.jpg"
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                val resolver = context.contentResolver
                val values = ContentValues().apply {
                    put(MediaStore.Images.Media.DISPLAY_NAME, fileName)
                    put(MediaStore.Images.Media.MIME_TYPE, "image/jpeg")
                    put(
                        MediaStore.Images.Media.RELATIVE_PATH,
                        Environment.DIRECTORY_PICTURES + "/ZeroDistance",
                    )
                    put(MediaStore.Images.Media.IS_PENDING, 1)
                }
                val uri = resolver.insert(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, values)
                    ?: return false
                resolver.openOutputStream(uri)?.use { it.write(bytes) } ?: return false
                values.clear()
                values.put(MediaStore.Images.Media.IS_PENDING, 0)
                resolver.update(uri, values, null, null)
                true
            } else {
                val dir = File(
                    Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_PICTURES),
                    "ZeroDistance",
                )
                if (!dir.exists()) dir.mkdirs()
                val file = File(dir, fileName)
                file.writeBytes(bytes)
                MediaScannerConnection.scanFile(
                    context,
                    arrayOf(file.absolutePath),
                    arrayOf("image/jpeg"),
                    null,
                )
                true
            }
        } catch (e: Exception) {
            false
        }
    }

    fun methodLabel(method: String?): String = when (method) {
        "wechat" -> "微信"
        "alipay" -> "支付宝"
        "other" -> "其他"
        else -> "收款"
    }
}