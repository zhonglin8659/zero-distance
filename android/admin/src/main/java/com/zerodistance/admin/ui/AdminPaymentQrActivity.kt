package com.zerodistance.admin.ui

import android.net.Uri
import android.os.Bundle
import android.view.View
import android.widget.EditText
import android.widget.ImageView
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.app.AppCompatActivity
import androidx.lifecycle.lifecycleScope
import androidx.recyclerview.widget.LinearLayoutManager
import coil.load
import com.google.android.material.button.MaterialButton
import com.zerodistance.admin.R
import com.zerodistance.admin.data.AdminRepository
import com.zerodistance.admin.data.AdminSessionStore
import com.zerodistance.admin.data.PaymentQr
import com.zerodistance.admin.data.PaymentQrCreateRequest
import com.zerodistance.admin.data.PaymentQrUpdateRequest
import com.zerodistance.admin.databinding.ActivityAdminPaymentQrBinding
import com.zerodistance.admin.ui.adapters.AdminPaymentQrAdapter
import com.zerodistance.core.util.ImageCompressor
import com.zerodistance.core.util.fullImageUrl
import com.zerodistance.core.util.showToast
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import okhttp3.MediaType.Companion.toMediaTypeOrNull
import okhttp3.MultipartBody
import okhttp3.RequestBody.Companion.toRequestBody

class AdminPaymentQrActivity : AppCompatActivity() {
    private lateinit var binding: ActivityAdminPaymentQrBinding
    private lateinit var adapter: AdminPaymentQrAdapter
    private var method = "wechat"
    private var pendingOnPicked: ((Uri) -> Unit)? = null

    private val imagePicker =
        registerForActivityResult(ActivityResultContracts.GetContent()) { uri ->
            val cb = pendingOnPicked
            pendingOnPicked = null
            if (uri != null) cb?.invoke(uri)
        }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        if (!AdminSessionStore.isLoggedIn) {
            finish()
            return
        }
        binding = ActivityAdminPaymentQrBinding.inflate(layoutInflater)
        setContentView(binding.root)
        binding.toolbar.setNavigationOnClickListener { finish() }

        adapter = AdminPaymentQrAdapter(
            onEdit = { showEditDialog(it) },
            onDelete = { confirmDelete(it) },
            onToggle = { toggle(it) },
        )
        binding.recyclerView.layoutManager = LinearLayoutManager(this)
        binding.recyclerView.adapter = adapter

        binding.methodGroup.addOnButtonCheckedListener { _, checkedId, isChecked ->
            if (!isChecked) return@addOnButtonCheckedListener
            method = when (checkedId) {
                R.id.methodAlipay -> "alipay"
                R.id.methodOther -> "other"
                else -> "wechat"
            }
            load()
        }
        binding.fabAdd.setOnClickListener { showCreateDialog() }
        load()
    }

    private fun load() {
        val header = AdminSessionStore.adminHeader() ?: run { finish(); return }
        lifecycleScope.launch {
            try {
                val list = AdminRepository.api.paymentQrs(header, method)
                adapter.submit(list)
                binding.emptyText.visibility = if (list.isEmpty()) View.VISIBLE else View.GONE
            } catch (e: Exception) {
                handleError(e)
            }
        }
    }

    private fun launchPicker(cb: (Uri) -> Unit) {
        pendingOnPicked = cb
        imagePicker.launch("image/*")
    }

    private fun showCreateDialog() {
        val view = layoutInflater.inflate(R.layout.dialog_payment_qr, null)
        val preview = view.findViewById<ImageView>(R.id.qrPreview)
        val noteEdit = view.findViewById<EditText>(R.id.noteEdit)
        val choose = view.findViewById<MaterialButton>(R.id.chooseImage)
        var picked: Uri? = null
        choose.setOnClickListener {
            launchPicker { uri ->
                picked = uri
                preview.load(uri)
            }
        }
        val dialog = AlertDialog.Builder(this)
            .setTitle("新增收款码")
            .setView(view)
            .setNegativeButton("取消", null)
            .setPositiveButton("保存", null)
            .create()
        dialog.setOnShowListener {
            dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener {
                val uri = picked
                if (uri == null) {
                    showToast(this, "请选择收款码图片")
                    return@setOnClickListener
                }
                val header = AdminSessionStore.adminHeader() ?: return@setOnClickListener
                dialog.getButton(AlertDialog.BUTTON_POSITIVE).isEnabled = false
                lifecycleScope.launch {
                    try {
                        val url = uploadQrImage(header, uri)
                        val note = noteEdit.text?.toString()?.trim()?.takeIf { it.isNotEmpty() }
                        AdminRepository.api.createPaymentQr(
                            header,
                            PaymentQrCreateRequest(method, url, note),
                        )
                        showToast(this@AdminPaymentQrActivity, "已新增收款码")
                        dialog.dismiss()
                        load()
                    } catch (e: Exception) {
                        dialog.getButton(AlertDialog.BUTTON_POSITIVE).isEnabled = true
                        showToast(this@AdminPaymentQrActivity, AdminRepository.readableError(e))
                    }
                }
            }
        }
        dialog.show()
    }

    private fun showEditDialog(item: PaymentQr) {
        val view = layoutInflater.inflate(R.layout.dialog_payment_qr, null)
        val preview = view.findViewById<ImageView>(R.id.qrPreview)
        val noteEdit = view.findViewById<EditText>(R.id.noteEdit)
        val choose = view.findViewById<MaterialButton>(R.id.chooseImage)
        val currentUrl = fullImageUrl(item.imageUrl)
        if (!currentUrl.isNullOrBlank()) preview.load(currentUrl)
        noteEdit.setText(item.note ?: "")
        var picked: Uri? = null
        choose.setOnClickListener {
            launchPicker { uri ->
                picked = uri
                preview.load(uri)
            }
        }
        val dialog = AlertDialog.Builder(this)
            .setTitle("编辑收款码")
            .setView(view)
            .setNegativeButton("取消", null)
            .setPositiveButton("保存", null)
            .create()
        dialog.setOnShowListener {
            dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener {
                val header = AdminSessionStore.adminHeader() ?: return@setOnClickListener
                dialog.getButton(AlertDialog.BUTTON_POSITIVE).isEnabled = false
                lifecycleScope.launch {
                    try {
                        val newUrl = picked?.let { uploadQrImage(header, it) }
                        val note = noteEdit.text?.toString()?.trim().orEmpty()
                        AdminRepository.api.updatePaymentQr(
                            header,
                            item.id,
                            PaymentQrUpdateRequest(imageUrl = newUrl, note = note),
                        )
                        showToast(this@AdminPaymentQrActivity, "已保存")
                        dialog.dismiss()
                        load()
                    } catch (e: Exception) {
                        dialog.getButton(AlertDialog.BUTTON_POSITIVE).isEnabled = true
                        showToast(this@AdminPaymentQrActivity, AdminRepository.readableError(e))
                    }
                }
            }
        }
        dialog.show()
    }

    private fun toggle(item: PaymentQr) {
        val header = AdminSessionStore.adminHeader() ?: return
        lifecycleScope.launch {
            try {
                AdminRepository.api.updatePaymentQr(
                    header,
                    item.id,
                    PaymentQrUpdateRequest(enabled = !item.enabled),
                )
                load()
            } catch (e: Exception) {
                showToast(this@AdminPaymentQrActivity, AdminRepository.readableError(e))
            }
        }
    }

    private fun confirmDelete(item: PaymentQr) {
        AlertDialog.Builder(this)
            .setTitle("删除收款码")
            .setMessage("确定删除该收款码吗？删除后不可恢复。")
            .setNegativeButton("取消", null)
            .setPositiveButton("删除") { _, _ -> delete(item) }
            .show()
    }

    private fun delete(item: PaymentQr) {
        val header = AdminSessionStore.adminHeader() ?: return
        lifecycleScope.launch {
            try {
                AdminRepository.api.deletePaymentQr(header, item.id)
                showToast(this@AdminPaymentQrActivity, "已删除")
                load()
            } catch (e: Exception) {
                showToast(this@AdminPaymentQrActivity, AdminRepository.readableError(e))
            }
        }
    }

    private suspend fun uploadQrImage(header: String, uri: Uri): String {
        val bytes = withContext(Dispatchers.IO) {
            contentResolver.openInputStream(uri)?.use { it.readBytes() }
        } ?: throw IllegalStateException("无法读取图片")
        if (bytes.size > 10 * 1024 * 1024) {
            throw IllegalStateException("图片不能超过 10MB")
        }
        val compressed = withContext(Dispatchers.IO) { ImageCompressor.compress(bytes) }
        val part = MultipartBody.Part.createFormData(
            "file",
            "qr_${System.currentTimeMillis()}.jpg",
            compressed.toRequestBody("image/jpeg".toMediaTypeOrNull()),
        )
        return AdminRepository.api.uploadImage(header, part).url
    }

    private fun handleError(e: Exception) {
        if (AdminRepository.isSessionInvalid(e)) {
            AdminRepository.logout()
            showToast(this, "管理员登录已失效")
            finish()
        } else {
            showToast(this, AdminRepository.readableError(e))
        }
    }
}