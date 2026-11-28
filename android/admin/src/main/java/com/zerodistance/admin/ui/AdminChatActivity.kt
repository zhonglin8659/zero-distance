package com.zerodistance.admin.ui

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.view.View
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.app.AppCompatActivity
import androidx.lifecycle.lifecycleScope
import androidx.recyclerview.widget.LinearLayoutManager
import com.zerodistance.admin.data.AdminMessage
import com.zerodistance.admin.data.AdminMessageCreateRequest
import com.zerodistance.admin.data.AdminRepository
import com.zerodistance.admin.data.AdminSessionStore
import com.zerodistance.admin.databinding.ActivityAdminChatBinding
import com.zerodistance.admin.ui.adapters.AdminChatAdapter
import com.zerodistance.core.util.ImageCompressor
import com.zerodistance.core.util.showToast
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import okhttp3.MediaType.Companion.toMediaTypeOrNull
import okhttp3.MultipartBody
import okhttp3.RequestBody.Companion.toRequestBody

class AdminChatActivity : AppCompatActivity() {
    private lateinit var binding: ActivityAdminChatBinding
    private lateinit var adapter: AdminChatAdapter
    private lateinit var layoutManager: LinearLayoutManager

    private var mode: String = MODE_USER
    private var userId: Long = 0
    private var conversationId: Long? = null
    private var sending = false

    private val imagePicker = registerForActivityResult(ActivityResultContracts.GetContent()) { uri ->
        if (uri != null) {
            if (mode == MODE_USER) uploadAndSend(uri)
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        if (!AdminSessionStore.isLoggedIn) {
            finish()
            return
        }
        mode = intent.getStringExtra(EXTRA_MODE) ?: MODE_USER

        binding = ActivityAdminChatBinding.inflate(layoutInflater)
        setContentView(binding.root)
        binding.toolbar.setNavigationOnClickListener { finish() }

        adapter = AdminChatAdapter(showSender = mode != MODE_USER) { confirmDelete(it) }
        layoutManager = LinearLayoutManager(this).apply { stackFromEnd = true }
        binding.recyclerView.layoutManager = layoutManager
        binding.recyclerView.adapter = adapter

        if (mode == MODE_USER) {
            userId = intent.getLongExtra(EXTRA_USER_ID, 0L)
            binding.toolbar.title = intent.getStringExtra(EXTRA_TITLE) ?: "聊天"
            binding.toolbar.subtitle = "与用户对话"
            binding.inputBar.visibility = View.VISIBLE
            binding.sendButton.setOnClickListener { sendText() }
            binding.imageButton.setOnClickListener { imagePicker.launch("image/*") }
            resolveUserConversation()
        } else {
            conversationId = intent.getLongExtra(EXTRA_CONVERSATION_ID, 0L)
            binding.toolbar.title = intent.getStringExtra(EXTRA_TITLE) ?: "会话"
            binding.toolbar.subtitle = "会话记录"
            binding.inputBar.visibility = View.GONE
            loadMessages()
        }
    }

    private fun resolveUserConversation() {
        val header = AdminSessionStore.adminHeader() ?: run { finish(); return }
        lifecycleScope.launch {
            try {
                val conversations = AdminRepository.api.adminUserConversations(header, userId)
                val dm = conversations.firstOrNull { it.type == "dm" && it.peer?.id == userId }
                conversationId = dm?.id
                if (dm != null) {
                    loadMessages()
                } else {
                    adapter.submit(emptyList())
                }
            } catch (e: Exception) {
                if (AdminRepository.isSessionInvalid(e)) {
                    AdminRepository.logout()
                    showToast(this@AdminChatActivity, "管理员登录已失效")
                    finish()
                } else {
                    showToast(this@AdminChatActivity, AdminRepository.readableError(e))
                }
            }
        }
    }

    private fun loadMessages() {
        val convId = conversationId ?: return
        val header = AdminSessionStore.adminHeader() ?: return
        lifecycleScope.launch {
            try {
                val messages = AdminRepository.api.adminMessages(header, convId, limit = 200)
                adapter.submit(messages)
                scrollToBottom()
            } catch (e: Exception) {
                if (AdminRepository.isSessionInvalid(e)) {
                    AdminRepository.logout()
                    showToast(this@AdminChatActivity, "管理员登录已失效")
                    finish()
                } else {
                    showToast(this@AdminChatActivity, AdminRepository.readableError(e))
                }
            }
        }
    }

    private fun sendText() {
        if (sending) return
        val text = binding.inputEdit.text?.toString()?.trim().orEmpty()
        if (text.isEmpty()) return
        val header = AdminSessionStore.adminHeader() ?: return
        sending = true
        binding.sendButton.isEnabled = false
        binding.sendProgress.visibility = View.VISIBLE
        lifecycleScope.launch {
            try {
                val message = AdminRepository.api.sendAdminMessage(
                    header,
                    userId,
                    AdminMessageCreateRequest(type = "text", content = text)
                )
                conversationId = message.conversationId
                binding.inputEdit.setText("")
                adapter.append(message)
                scrollToBottom()
            } catch (e: Exception) {
                showToast(this@AdminChatActivity, AdminRepository.readableError(e))
            } finally {
                sending = false
                binding.sendProgress.visibility = View.GONE
                binding.sendButton.isEnabled = true
            }
        }
    }

    private fun uploadAndSend(uri: Uri) {
        if (sending) return
        val header = AdminSessionStore.adminHeader() ?: return
        sending = true
        binding.sendButton.isEnabled = false
        binding.imageButton.isEnabled = false
        binding.sendProgress.visibility = View.VISIBLE
        lifecycleScope.launch {
            try {
                val resolver = contentResolver
                val bytes = withContext(Dispatchers.IO) {
                    resolver.openInputStream(uri)?.use { it.readBytes() }
                } ?: throw IllegalStateException("无法读取图片")
                if (bytes.size > 10 * 1024 * 1024) {
                    showToast(this@AdminChatActivity, "图片不能超过 10MB")
                    return@launch
                }
                val compressed = withContext(Dispatchers.IO) { ImageCompressor.compress(bytes) }
                val part = MultipartBody.Part.createFormData(
                    "file",
                    "zd_${System.currentTimeMillis()}.jpg",
                    compressed.toRequestBody("image/jpeg".toMediaTypeOrNull())
                )
                val upload = AdminRepository.api.uploadImage(header, part)
                val message = AdminRepository.api.sendAdminMessage(
                    header,
                    userId,
                    AdminMessageCreateRequest(type = "image", imageUrl = upload.url)
                )
                conversationId = message.conversationId
                adapter.append(message)
                scrollToBottom()
            } catch (e: Exception) {
                showToast(this@AdminChatActivity, AdminRepository.readableError(e))
            } finally {
                sending = false
                binding.sendProgress.visibility = View.GONE
                binding.sendButton.isEnabled = true
                binding.imageButton.isEnabled = true
            }
        }
    }

    private fun confirmDelete(message: AdminMessage) {
        if (message.deleted) return
        AlertDialog.Builder(this)
            .setTitle("删除消息")
            .setMessage("删除后双方都不再看到这条消息。是否继续？")
            .setNegativeButton("取消", null)
            .setPositiveButton("删除") { _, _ -> delete(message) }
            .show()
    }

    private fun delete(message: AdminMessage) {
        val header = AdminSessionStore.adminHeader() ?: return
        lifecycleScope.launch {
            try {
                AdminRepository.api.deleteMessage(header, message.id, silent = true)
                adapter.markDeleted(message.id)
                showToast(this@AdminChatActivity, "消息已删除")
            } catch (e: Exception) {
                showToast(this@AdminChatActivity, AdminRepository.readableError(e))
            }
        }
    }

    private fun scrollToBottom() {
        binding.recyclerView.post {
            if (adapter.itemCount > 0) {
                layoutManager.scrollToPosition(adapter.itemCount - 1)
            }
        }
    }

    companion object {
        private const val MODE_USER = "user"
        private const val MODE_CONVERSATION = "conversation"
        private const val EXTRA_MODE = "mode"
        private const val EXTRA_USER_ID = "user_id"
        private const val EXTRA_CONVERSATION_ID = "conversation_id"
        private const val EXTRA_TITLE = "title"

        fun forUser(context: Context, userId: Long, title: String): Intent {
            return Intent(context, AdminChatActivity::class.java).apply {
                putExtra(EXTRA_MODE, MODE_USER)
                putExtra(EXTRA_USER_ID, userId)
                putExtra(EXTRA_TITLE, title)
            }
        }

        fun forConversation(context: Context, conversationId: Long, title: String): Intent {
            return Intent(context, AdminChatActivity::class.java).apply {
                putExtra(EXTRA_MODE, MODE_CONVERSATION)
                putExtra(EXTRA_CONVERSATION_ID, conversationId)
                putExtra(EXTRA_TITLE, title)
            }
        }
    }
}