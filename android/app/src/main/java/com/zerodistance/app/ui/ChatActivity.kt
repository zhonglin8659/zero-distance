package com.zerodistance.app.ui

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.view.View
import android.widget.TextView
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AppCompatActivity
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import com.zerodistance.core.data.ApiClient
import com.zerodistance.core.data.AuthRepository
import com.zerodistance.core.data.LastReadRequest
import com.zerodistance.core.data.RealtimeClient
import com.zerodistance.core.data.SendMessageRequest
import com.zerodistance.core.data.SessionStore
import com.zerodistance.app.R
import com.zerodistance.app.databinding.ActivityChatBinding
import com.zerodistance.app.ui.adapters.MessageAdapter
import com.zerodistance.core.util.ImageCompressor
import com.zerodistance.core.util.showToast
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import okhttp3.MediaType.Companion.toMediaTypeOrNull
import okhttp3.MultipartBody
import okhttp3.RequestBody.Companion.toRequestBody
import retrofit2.HttpException
import java.util.UUID

class ChatActivity : AppCompatActivity() {
    private lateinit var binding: ActivityChatBinding
    private lateinit var adapter: MessageAdapter
    private lateinit var layoutManager: LinearLayoutManager
    private var conversationId: Long = 0
    private var conversationType: String = "dm"
    private var beforeId: Long? = null
    private var loadingOlder = false
    private var sending = false
    private var openingProfile = false

    private val imagePicker = registerForActivityResult(ActivityResultContracts.GetContent()) { uri ->
        if (uri != null) uploadAndSend(uri)
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        if (SessionStore.token.isNullOrBlank()) {
            goSplash()
            return
        }
        binding = ActivityChatBinding.inflate(layoutInflater)
        setContentView(binding.root)

        conversationId = intent.getLongExtra(EXTRA_ID, 0L)
        conversationType = intent.getStringExtra(EXTRA_TYPE) ?: "dm"
        val title = intent.getStringExtra(EXTRA_TITLE) ?: "会话"
        val memberCount = intent.getIntExtra(EXTRA_MEMBER_COUNT, 0)
        val peerId = intent.getLongExtra(EXTRA_PEER_ID, 0L)
        val peerRole = intent.getStringExtra(EXTRA_PEER_ROLE)

        binding.toolbar.title = title
        binding.toolbar.subtitle = if (conversationType == "group") {
            "群聊 · ${memberCount}人"
        } else {
            ""
        }
        binding.toolbar.setNavigationOnClickListener { finish() }
        setupPeerProfileLink(peerId, peerRole)
        setupTransactionMenu(peerRole)

        layoutManager = LinearLayoutManager(this)
        adapter = MessageAdapter(SessionStore.userId, conversationType == "group")
        binding.recyclerView.layoutManager = layoutManager
        binding.recyclerView.adapter = adapter

        binding.sendButton.setOnClickListener { sendText() }
        binding.imageButton.setOnClickListener { imagePicker.launch("image/*") }

        binding.recyclerView.addOnScrollListener(object : RecyclerView.OnScrollListener() {
            override fun onScrolled(recyclerView: RecyclerView, dx: Int, dy: Int) {
                if (dy < 0 && layoutManager.findFirstVisibleItemPosition() == 0) {
                    loadOlder()
                }
            }
        })

        lifecycleScope.launch {
            repeatOnLifecycle(Lifecycle.State.STARTED) {
                RealtimeClient.events.collect { event ->
                    when (event.type) {
                        "message.new" -> {
                            val message = event.message
                            if (message != null && message.conversationId == conversationId) {
                                adapter.append(message)
                                scrollToBottom()
                                markRead()
                            }
                        }
                        "message.deleted" -> {
                            val mid = event.messageId
                            if (event.conversationId == conversationId && mid != null) {
                                adapter.markDeleted(mid)
                            }
                        }
                        "transaction.new", "transaction.updated" -> {
                            val tx = event.transaction
                            if (tx != null && tx.conversationId == conversationId) {
                                if (tx.payerId == SessionStore.userId) {
                                    TransactionFlow.handleIncoming(this@ChatActivity, tx)
                                } else if (tx.initiatorId == SessionStore.userId) {
                                    val hint = when (tx.status) {
                                        "accepted" -> "对方已接受交易，等待支付"
                                        "paid" -> "对方已支付完成"
                                        "rejected" -> "对方已拒绝本次交易"
                                        else -> null
                                    }
                                    if (hint != null) showToast(this@ChatActivity, hint)
                                }
                            }
                        }
                        "user.banned" -> {
                            showToast(this@ChatActivity, "账号已被封禁，请联系平台管理员")
                            AuthRepository.logout()
                            goSplash()
                        }
                        "auth.failed" -> {
                            AuthRepository.logout()
                            goSplash()
                        }
                    }
                }
            }
        }

        loadInitial()
    }

    private fun loadInitial() {
        lifecycleScope.launch {
            try {
                val messages = ApiClient.api.messages(conversationId, null, 50)
                adapter.setMessages(messages)
                beforeId = messages.firstOrNull()?.id
                scrollToBottom()
                markRead()
                loadPendingTransactions()
            } catch (e: HttpException) {
                if (e.code() == 401) {
                    AuthRepository.logout()
                    goSplash()
                } else {
                    showToast(this@ChatActivity, AuthRepository.readableError(e))
                }
            } catch (e: Exception) {
                showToast(this@ChatActivity, AuthRepository.readableError(e))
            }
        }
    }

    private fun loadOlder() {
        if (loadingOlder) return
        val cursor = beforeId ?: return
        loadingOlder = true
        lifecycleScope.launch {
            try {
                val older = ApiClient.api.messages(conversationId, cursor, 50)
                if (older.isEmpty()) {
                    beforeId = null
                } else {
                    val firstVisible = layoutManager.findFirstVisibleItemPosition()
                    val offset = binding.recyclerView.getChildAt(0)?.top ?: 0
                    adapter.prepend(older)
                    beforeId = older.first().id
                    binding.recyclerView.post {
                        layoutManager.scrollToPositionWithOffset(firstVisible + older.size, offset)
                    }
                }
            } catch (_: Exception) {
                // A failed pagination request should not interrupt the chat.
            } finally {
                loadingOlder = false
            }
        }
    }

    private fun sendText() {
        if (sending) return
        val text = binding.inputEdit.text?.toString()?.trim().orEmpty()
        if (text.isEmpty()) return
        sending = true
        binding.sendButton.isEnabled = false
        binding.sendProgress.visibility = View.VISIBLE
        lifecycleScope.launch {
            try {
                val message = ApiClient.api.sendMessage(
                    conversationId,
                    SendMessageRequest(
                        type = "text",
                        content = text,
                        clientMsgId = UUID.randomUUID().toString()
                    )
                )
                binding.inputEdit.setText("")
                adapter.append(message)
                scrollToBottom()
                markRead()
            } catch (e: Exception) {
                showToast(this@ChatActivity, AuthRepository.readableError(e))
            } finally {
                sending = false
                binding.sendProgress.visibility = View.GONE
                binding.sendButton.isEnabled = true
            }
        }
    }

    private fun uploadAndSend(uri: Uri) {
        if (sending) return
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
                    showToast(this@ChatActivity, "图片不能超过 10MB")
                    return@launch
                }
                val compressed = withContext(Dispatchers.IO) { ImageCompressor.compress(bytes) }
                val part = MultipartBody.Part.createFormData(
                    "file",
                    "zd_${System.currentTimeMillis()}.jpg",
                    compressed.toRequestBody("image/jpeg".toMediaTypeOrNull())
                )
                val upload = ApiClient.api.uploadImage(part)
                val message = ApiClient.api.sendMessage(
                    conversationId,
                    SendMessageRequest(
                        type = "image",
                        imageUrl = upload.url,
                        thumbUrl = upload.thumbUrl,
                        clientMsgId = UUID.randomUUID().toString()
                    )
                )
                adapter.append(message)
                scrollToBottom()
                markRead()
            } catch (e: Exception) {
                showToast(this@ChatActivity, AuthRepository.readableError(e))
            } finally {
                sending = false
                binding.sendProgress.visibility = View.GONE
                binding.sendButton.isEnabled = true
                binding.imageButton.isEnabled = true
            }
        }
    }

    private fun markRead() {
        val lastId = adapter.lastMessageId() ?: return
        lifecycleScope.launch {
            runCatching { ApiClient.api.markRead(conversationId, LastReadRequest(lastId)) }
        }
    }

    private fun scrollToBottom() {
        binding.recyclerView.post {
            if (adapter.itemCount > 0) {
                layoutManager.scrollToPosition(adapter.itemCount - 1)
            }
        }
    }

    private fun setupPeerProfileLink(peerId: Long, peerRole: String?) {
        if (conversationType != "dm" || peerRole != "platform" || peerId <= 0L) return
        // Toolbar 的标题 TextView 并不会带 androidx.appcompat.R.id.title 这个 id，
        // 因此不能用 findViewById 取，改为遍历子 View 精确匹配标题文本。
        val titleView = findToolbarTitleView() ?: return
        titleView.isClickable = true
        titleView.isFocusable = true
        titleView.setOnClickListener { openPeerProfile(peerId) }
    }

    private fun findToolbarTitleView(): TextView? {
        val target = binding.toolbar.title?.toString().orEmpty()
        for (i in 0 until binding.toolbar.childCount) {
            val child = binding.toolbar.getChildAt(i)
            if (child is TextView && target.isNotEmpty() && child.text?.toString() == target) {
                return child
            }
        }
        for (i in 0 until binding.toolbar.childCount) {
            val child = binding.toolbar.getChildAt(i)
            if (child is TextView && !child.text.isNullOrEmpty()) {
                return child
            }
        }
        return null
    }

    private fun openPeerProfile(peerId: Long) {
        if (openingProfile) return
        openingProfile = true
        lifecycleScope.launch {
            try {
                val card = ApiClient.api.platformCard(peerId)
                startActivity(PlatformDetailActivity.intent(this@ChatActivity, card, fromChat = true))
            } catch (e: Exception) {
                showToast(this@ChatActivity, AuthRepository.readableError(e))
            } finally {
                openingProfile = false
            }
        }
    }

    private fun setupTransactionMenu(peerRole: String?) {
        if (!SessionStore.isPlatform || conversationType != "dm" || peerRole != "normal") return
        binding.toolbar.inflateMenu(R.menu.menu_chat)
        binding.toolbar.setOnMenuItemClickListener { item ->
            if (item.itemId == R.id.action_transaction) {
                TransactionFlow.createDialog(this, conversationId)
                true
            } else {
                false
            }
        }
    }

    private fun loadPendingTransactions() {
        lifecycleScope.launch {
            try {
                ApiClient.api.pendingTransactions()
                    .filter { it.conversationId == conversationId }
                    .forEach { TransactionFlow.handleIncoming(this@ChatActivity, it) }
            } catch (_: Exception) {
            }
        }
    }

    private fun goSplash() {
        startActivity(
            Intent(this, SplashActivity::class.java)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK)
        )
        finish()
    }

    companion object {
        private const val EXTRA_ID = "conversation_id"
        private const val EXTRA_TITLE = "conversation_title"
        private const val EXTRA_TYPE = "conversation_type"
        private const val EXTRA_MEMBER_COUNT = "member_count"
        private const val EXTRA_PEER_ID = "peer_id"
        private const val EXTRA_PEER_ROLE = "peer_role"

        fun intent(
            context: Context,
            conversationId: Long,
            title: String,
            type: String,
            memberCount: Int,
            peerId: Long = 0L,
            peerRole: String? = null,
        ): Intent {
            return Intent(context, ChatActivity::class.java).apply {
                putExtra(EXTRA_ID, conversationId)
                putExtra(EXTRA_TITLE, title)
                putExtra(EXTRA_TYPE, type)
                putExtra(EXTRA_MEMBER_COUNT, memberCount)
                putExtra(EXTRA_PEER_ID, peerId)
                putExtra(EXTRA_PEER_ROLE, peerRole)
            }
        }
    }
}