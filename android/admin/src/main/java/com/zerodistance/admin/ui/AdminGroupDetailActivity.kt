package com.zerodistance.admin.ui

import android.content.Context
import android.content.Intent
import android.os.Bundle
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.app.AppCompatActivity
import androidx.lifecycle.lifecycleScope
import androidx.recyclerview.widget.LinearLayoutManager
import com.zerodistance.admin.data.AdminRepository
import com.zerodistance.admin.data.AdminSessionStore
import com.zerodistance.admin.data.AdminUser
import com.zerodistance.admin.data.MemberAddRequest
import com.zerodistance.admin.databinding.ActivityAdminGroupDetailBinding
import com.zerodistance.admin.ui.adapters.MemberAdapter
import com.zerodistance.core.data.User
import com.zerodistance.core.util.showToast
import kotlinx.coroutines.launch

class AdminGroupDetailActivity : AppCompatActivity() {
    private lateinit var binding: ActivityAdminGroupDetailBinding
    private lateinit var adapter: MemberAdapter
    private var conversationId: Long = 0
    private var groupTitle: String = ""
    private var isDefaultGroup: Boolean = false
    private val memberIds = linkedSetOf<Long>()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        if (!AdminSessionStore.isLoggedIn) {
            finish()
            return
        }
        binding = ActivityAdminGroupDetailBinding.inflate(layoutInflater)
        setContentView(binding.root)

        conversationId = intent.getLongExtra(EXTRA_ID, 0L)
        groupTitle = intent.getStringExtra(EXTRA_TITLE) ?: "群聊"
        isDefaultGroup = intent.getBooleanExtra(EXTRA_IS_DEFAULT, false)
        binding.toolbar.title = groupTitle
        binding.toolbar.setNavigationOnClickListener { finish() }
        binding.dissolveButton.visibility = if (isDefaultGroup) android.view.View.GONE else android.view.View.VISIBLE
        binding.dissolveButton.setOnClickListener { confirmDissolve() }

        adapter = MemberAdapter { member -> confirmRemove(member) }
        binding.recyclerView.layoutManager = LinearLayoutManager(this)
        binding.recyclerView.adapter = adapter
        binding.viewMessagesButton.setOnClickListener {
            startActivity(AdminChatActivity.forConversation(this, conversationId, groupTitle))
        }
        binding.addMembersButton.setOnClickListener { showAddMembers() }
        loadMembers()
    }

    override fun onResume() {
        super.onResume()
        if (AdminSessionStore.isLoggedIn) loadMembers()
    }

    private fun loadMembers() {
        val header = AdminSessionStore.adminHeader() ?: run {
            finish()
            return
        }
        lifecycleScope.launch {
            try {
                val members = AdminRepository.api.members(header, conversationId)
                memberIds.clear()
                memberIds.addAll(members.map { it.id })
                adapter.submit(members)
            } catch (e: Exception) {
                if (AdminRepository.isSessionInvalid(e)) {
                    AdminRepository.logout()
                    showToast(this@AdminGroupDetailActivity, "管理员登录已失效")
                    finish()
                } else {
                    showToast(this@AdminGroupDetailActivity, AdminRepository.readableError(e))
                }
            }
        }
    }

    private fun showAddMembers() {
        val header = AdminSessionStore.adminHeader() ?: return
        lifecycleScope.launch {
            try {
                val candidates = AdminRepository.api
                    .adminUsers(header, status = "active", limit = 200)
                    .filter {
                        it.role in listOf("normal", "platform") &&
                            !it.isShadow &&
                            (it.role != "platform" || it.reviewStatus == "approved") &&
                            it.id !in memberIds
                    }
                if (candidates.isEmpty()) {
                    showToast(this@AdminGroupDetailActivity, "没有可添加的普通用户")
                    return@launch
                }
                showMemberPicker(candidates)
            } catch (e: Exception) {
                showToast(this@AdminGroupDetailActivity, AdminRepository.readableError(e))
            }
        }
    }

    private fun showMemberPicker(users: List<AdminUser>) {
        val checked = BooleanArray(users.size)
        AlertDialog.Builder(this)
            .setTitle("添加成员")
            .setMultiChoiceItems(
                users.map { it.nickname }.toTypedArray(),
                checked
            ) { _, which, isChecked -> checked[which] = isChecked }
            .setNegativeButton("取消", null)
            .setPositiveButton("添加") { _, _ ->
                val ids = users.filterIndexed { index, _ -> checked[index] }.map { it.id }
                if (ids.isNotEmpty()) addMembers(ids)
            }
            .show()
    }

    private fun addMembers(ids: List<Long>) {
        val header = AdminSessionStore.adminHeader() ?: return
        lifecycleScope.launch {
            try {
                AdminRepository.api.addMembers(header, conversationId, MemberAddRequest(ids))
                showToast(this@AdminGroupDetailActivity, "成员已添加")
                loadMembers()
            } catch (e: Exception) {
                showToast(this@AdminGroupDetailActivity, AdminRepository.readableError(e))
            }
        }
    }

    private fun confirmRemove(member: User) {
        AlertDialog.Builder(this)
            .setTitle("移除成员")
            .setMessage("确定把 ${member.nickname} 移出群聊吗？")
            .setNegativeButton("取消", null)
            .setPositiveButton("移除") { _, _ -> removeMember(member.id) }
            .show()
    }

    private fun removeMember(userId: Long) {
        val header = AdminSessionStore.adminHeader() ?: return
        lifecycleScope.launch {
            try {
                AdminRepository.api.removeMember(header, conversationId, userId)
                showToast(this@AdminGroupDetailActivity, "成员已移除")
                loadMembers()
            } catch (e: Exception) {
                showToast(this@AdminGroupDetailActivity, AdminRepository.readableError(e))
            }
        }
    }

    private fun confirmDissolve() {
        AlertDialog.Builder(this)
            .setTitle("解散群聊")
            .setMessage("解散后该群及其聊天记录将被删除，所有成员都将退出。是否继续？")
            .setNegativeButton("取消", null)
            .setPositiveButton("解散") { _, _ -> dissolveGroup() }
            .show()
    }

    private fun dissolveGroup() {
        val header = AdminSessionStore.adminHeader() ?: return
        lifecycleScope.launch {
            try {
                AdminRepository.api.dissolveGroup(header, conversationId)
                showToast(this@AdminGroupDetailActivity, "群聊已解散")
                finish()
            } catch (e: Exception) {
                if (AdminRepository.isSessionInvalid(e)) {
                    AdminRepository.logout()
                    showToast(this@AdminGroupDetailActivity, "管理员登录已失效")
                    finish()
                } else {
                    showToast(this@AdminGroupDetailActivity, AdminRepository.readableError(e))
                }
            }
        }
    }

    companion object {
        private const val EXTRA_ID = "conversation_id"
        private const val EXTRA_TITLE = "conversation_title"
        private const val EXTRA_IS_DEFAULT = "is_default"

        fun intent(context: Context, conversationId: Long, title: String, isDefault: Boolean = false): Intent {
            return Intent(context, AdminGroupDetailActivity::class.java).apply {
                putExtra(EXTRA_ID, conversationId)
                putExtra(EXTRA_TITLE, title)
                putExtra(EXTRA_IS_DEFAULT, isDefault)
            }
        }
    }
}