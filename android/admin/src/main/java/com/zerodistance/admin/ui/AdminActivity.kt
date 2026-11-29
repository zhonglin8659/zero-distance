package com.zerodistance.admin.ui

import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.text.InputType
import android.view.View
import android.widget.EditText
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.app.AppCompatActivity
import androidx.core.widget.doAfterTextChanged
import androidx.lifecycle.lifecycleScope
import androidx.recyclerview.widget.LinearLayoutManager
import coil.load
import com.google.android.material.textfield.TextInputEditText
import com.zerodistance.admin.R
import com.zerodistance.admin.data.AdminRepository
import com.zerodistance.admin.data.AdminSessionStore
import com.zerodistance.admin.data.AdminUser
import com.zerodistance.admin.data.BanRequest
import com.zerodistance.admin.data.ServiceTerminateRequest
import com.zerodistance.admin.databinding.ActivityAdminBinding
import com.zerodistance.admin.ui.adapters.AdminConversationAdapter
import com.zerodistance.admin.ui.adapters.AdminUserAdapter
import com.zerodistance.admin.ui.adapters.GroupAdapter
import com.zerodistance.core.data.Conversation
import com.zerodistance.core.data.PasswordChangeRequest
import com.zerodistance.core.data.ProfileUpdateRequest
import com.zerodistance.core.data.UserProfile
import com.zerodistance.core.util.ImageCompressor
import com.zerodistance.core.util.fullImageUrl
import com.zerodistance.core.util.initialOf
import com.zerodistance.core.util.roleLabel
import com.zerodistance.core.util.showToast
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import okhttp3.MediaType.Companion.toMediaTypeOrNull
import okhttp3.MultipartBody
import okhttp3.RequestBody.Companion.toRequestBody

class AdminActivity : AppCompatActivity() {
    private enum class Tab { CHATS, GROUPS, USERS, ME }

    private lateinit var binding: ActivityAdminBinding
    private lateinit var chatAdapter: AdminConversationAdapter
    private lateinit var userAdapter: AdminUserAdapter
    private lateinit var groupAdapter: GroupAdapter
    private var tab = Tab.CHATS
    private var roleFilter: String? = null
    private var searchJob: Job? = null
    private var profile: UserProfile? = null
    private var serviceTerminated = false

    private val pickAvatar = registerForActivityResult(ActivityResultContracts.GetContent()) { uri ->
        if (uri != null) uploadAvatar(uri)
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        if (!AdminSessionStore.isLoggedIn) {
            goLogin()
            return
        }
        binding = ActivityAdminBinding.inflate(layoutInflater)
        setContentView(binding.root)

        chatAdapter = AdminConversationAdapter(
            onClick = { conversation ->
                val peer = conversation.peer
                if (peer != null) {
                    startActivity(AdminChatActivity.forUser(this, peer.id, peer.nickname))
                } else {
                    startActivity(AdminChatActivity.forConversation(this, conversation.id, conversation.title))
                }
            },
            onLongClick = { conversation -> confirmDeleteConversation(conversation) },
        )
        groupAdapter = GroupAdapter { group ->
            startActivity(AdminGroupDetailActivity.intent(this, group.id, group.title))
        }
        userAdapter = AdminUserAdapter(
            onClick = { user ->
                if (user.role == "platform" && user.reviewStatus == "pending") {
                    showUserActions(user)
                } else {
                    startActivity(AdminChatActivity.forUser(this, user.id, user.nickname))
                }
            },
            onLongClick = { user -> showUserActions(user) },
        )

        binding.rvChats.layoutManager = LinearLayoutManager(this)
        binding.rvChats.adapter = chatAdapter
        binding.rvGroups.layoutManager = LinearLayoutManager(this)
        binding.rvGroups.adapter = groupAdapter
        binding.rvUsers.layoutManager = LinearLayoutManager(this)
        binding.rvUsers.adapter = userAdapter

        binding.navView.setOnItemSelectedListener { item ->
            val target = when (item.itemId) {
                R.id.nav_groups -> Tab.GROUPS
                R.id.nav_users -> Tab.USERS
                R.id.nav_me -> Tab.ME
                else -> Tab.CHATS
            }
            selectTab(target)
            true
        }

        binding.roleGroup.addOnButtonCheckedListener { _, checkedId, isChecked ->
            if (!isChecked) return@addOnButtonCheckedListener
            roleFilter = when (checkedId) {
                R.id.roleNormal -> "normal"
                R.id.rolePlatform -> "platform"
                else -> null
            }
            if (tab == Tab.USERS) loadUsers()
        }

        binding.searchEdit.doAfterTextChanged {
            if (tab != Tab.USERS) return@doAfterTextChanged
            searchJob?.cancel()
            searchJob = lifecycleScope.launch {
                delay(300)
                loadUsers()
            }
        }

        binding.fabCreateGroup.setOnClickListener {
            startActivity(Intent(this, AdminGroupCreateActivity::class.java))
        }

        binding.rowPrivateChats.setOnClickListener {
            startActivity(Intent(this, AdminPrivateChatsActivity::class.java))
        }

        setupMe()
        binding.navView.selectedItemId = R.id.nav_chats
        selectTab(Tab.CHATS)
    }

    override fun onResume() {
        super.onResume()
        if (!AdminSessionStore.isLoggedIn) return
        if (!::binding.isInitialized) return
        when (tab) {
            Tab.CHATS -> loadChats()
            Tab.GROUPS -> loadGroups()
            Tab.USERS -> loadUsers()
            Tab.ME -> {
                loadMe()
                loadPendingCount()
                loadServiceStatus()
            }
        }
    }

    private fun selectTab(target: Tab) {
        tab = target
        binding.chatSection.visibility = if (target == Tab.CHATS) View.VISIBLE else View.GONE
        binding.groupSection.visibility = if (target == Tab.GROUPS) View.VISIBLE else View.GONE
        binding.usersSection.visibility = if (target == Tab.USERS) View.VISIBLE else View.GONE
        binding.meSection.visibility = if (target == Tab.ME) View.VISIBLE else View.GONE
        binding.toolbar.title = when (target) {
            Tab.CHATS -> "聊天"
            Tab.GROUPS -> "群聊"
            Tab.USERS -> "用户"
            Tab.ME -> "我"
        }
        when (target) {
            Tab.CHATS -> loadChats()
            Tab.GROUPS -> loadGroups()
            Tab.USERS -> loadUsers()
            Tab.ME -> {
                loadMe()
                loadPendingCount()
                loadServiceStatus()
            }
        }
    }

    private fun loadChats() {
        val header = AdminSessionStore.adminHeader() ?: run { goLogin(); return }
        lifecycleScope.launch {
            try {
                val conversations = AdminRepository.api.conversations(header)
                    .filter { it.type == "dm" }
                chatAdapter.submit(conversations)
                binding.emptyChats.visibility = if (conversations.isEmpty()) View.VISIBLE else View.GONE
            } catch (e: Exception) {
                handleError(e)
            }
        }
    }

    private fun confirmDeleteConversation(conversation: Conversation) {
        AlertDialog.Builder(this)
            .setTitle("删除对话")
            .setMessage("删除后该对话将从你的聊天列表中移除，对方不受影响。是否继续？")
            .setNegativeButton("取消", null)
            .setPositiveButton("删除") { _, _ -> deleteConversation(conversation) }
            .show()
    }

    private fun deleteConversation(conversation: Conversation) {
        val header = AdminSessionStore.adminHeader() ?: return
        lifecycleScope.launch {
            try {
                AdminRepository.api.deleteConversation(header, conversation.id)
                showToast(this@AdminActivity, "对话已删除")
                loadChats()
            } catch (e: Exception) {
                handleError(e)
            }
        }
    }

    private fun loadGroups() {
        val header = AdminSessionStore.adminHeader() ?: run { goLogin(); return }
        lifecycleScope.launch {
            try {
                val groups = AdminRepository.api.adminGroups(header)
                groupAdapter.submit(groups)
                binding.emptyGroups.visibility = if (groups.isEmpty()) View.VISIBLE else View.GONE
            } catch (e: Exception) {
                handleError(e)
            }
        }
    }

    private fun loadUsers() {
        val header = AdminSessionStore.adminHeader() ?: run { goLogin(); return }
        val query = binding.searchEdit.text?.toString()?.trim()?.takeIf { it.isNotEmpty() }
        lifecycleScope.launch {
            try {
                val users = AdminRepository.api.adminUsers(
                    header,
                    query = query,
                    role = roleFilter,
                ).filter {
                    it.role != "super_admin" && !it.isShadow &&
                        (it.role != "platform" || it.reviewStatus == "approved")
                }
                userAdapter.submit(users)
                binding.emptyUsers.visibility = if (users.isEmpty()) View.VISIBLE else View.GONE
            } catch (e: Exception) {
                handleError(e)
            }
        }
    }

    private fun loadMe() {
        val header = AdminSessionStore.adminHeader() ?: run { goLogin(); return }
        lifecycleScope.launch {
            try {
                val p = AdminRepository.api.me(header)
                profile = p
                bindMe(p)
            } catch (e: Exception) {
                handleError(e)
            }
        }
    }

    private fun loadPendingCount() {
        val header = AdminSessionStore.adminHeader() ?: return
        lifecycleScope.launch {
            try {
                val count = AdminRepository.api.adminUsers(header, role = "platform")
                    .count { it.role == "platform" && !it.isShadow && it.reviewStatus == "pending" }
                binding.valPending.text = if (count > 0) "$count 人待审核" else "暂无待审核"
            } catch (_: Exception) {
                binding.valPending.text = "去审核"
            }
        }
    }

    private fun bindMe(p: UserProfile) {
        binding.meName.text = p.nickname
        binding.meRole.text = roleLabel(p.role)
        binding.meAvatar.text = initialOf(p.nickname)
        val avatarUrl = fullImageUrl(p.avatarUrl)
        if (!avatarUrl.isNullOrBlank()) {
            binding.meAvatarImage.visibility = View.VISIBLE
            binding.meAvatar.visibility = View.GONE
            binding.meAvatarImage.load(avatarUrl) {
                crossfade(true)
                listener(onError = { _, _ ->
                    binding.meAvatarImage.visibility = View.GONE
                    binding.meAvatar.visibility = View.VISIBLE
                })
            }
        } else {
            binding.meAvatarImage.visibility = View.GONE
            binding.meAvatar.visibility = View.VISIBLE
        }
        binding.valNickname.text = p.nickname
        binding.valAvatar.text = if (p.avatarUrl.isNullOrBlank()) "未设置" else "已设置"
    }

    private fun setupMe() {
        binding.rowNickname.setOnClickListener {
            val current = profile?.nickname.orEmpty()
            val input = EditText(this).apply {
                setText(current)
                setSelection(current.length)
                inputType = InputType.TYPE_CLASS_TEXT
            }
            AlertDialog.Builder(this)
                .setTitle("修改昵称")
                .setView(input)
                .setNegativeButton("取消", null)
                .setPositiveButton("保存") { _, _ ->
                    val value = input.text?.toString()?.trim().orEmpty()
                    if (value.isEmpty()) {
                        showToast(this, "昵称不能为空")
                    } else {
                        saveProfile(ProfileUpdateRequest(nickname = value))
                    }
                }
                .show()
        }
        binding.rowAvatar.setOnClickListener { pickAvatar.launch("image/*") }
        binding.rowPassword.setOnClickListener { showPasswordDialog() }
        binding.rowPending.setOnClickListener {
            startActivity(Intent(this, AdminPendingActivity::class.java))
        }
        binding.rowAnnouncement.setOnClickListener {
            startActivity(Intent(this, AdminAnnouncementActivity::class.java))
        }
        binding.rowFund.setOnClickListener {
            startActivity(Intent(this, AdminFundActivity::class.java))
        }
        binding.rowTerminate.setOnClickListener {
            if (serviceTerminated) confirmRestoreService() else confirmTerminateService()
        }
        binding.logoutButton.setOnClickListener { confirmLogout() }
    }

    private fun saveProfile(request: ProfileUpdateRequest) {
        val header = AdminSessionStore.adminHeader() ?: return
        lifecycleScope.launch {
            try {
                val p = AdminRepository.api.updateMe(header, request)
                profile = p
                bindMe(p)
                showToast(this@AdminActivity, "已保存")
            } catch (e: Exception) {
                showToast(this@AdminActivity, AdminRepository.readableError(e))
            }
        }
    }

    private fun uploadAvatar(uri: Uri) {
        val header = AdminSessionStore.adminHeader() ?: return
        lifecycleScope.launch {
            try {
                val bytes = withContext(Dispatchers.IO) {
                    contentResolver.openInputStream(uri)?.use { it.readBytes() }
                } ?: throw IllegalStateException("无法读取图片")
                if (bytes.size > 10 * 1024 * 1024) {
                    showToast(this@AdminActivity, "图片不能超过 10MB")
                    return@launch
                }
                val compressed = withContext(Dispatchers.IO) { ImageCompressor.compress(bytes) }
                val part = MultipartBody.Part.createFormData(
                    "file",
                    "admin_avatar_${System.currentTimeMillis()}.jpg",
                    compressed.toRequestBody("image/jpeg".toMediaTypeOrNull())
                )
                val upload = AdminRepository.api.uploadImage(header, part)
                saveProfile(ProfileUpdateRequest(avatarUrl = upload.url))
            } catch (e: Exception) {
                showToast(this@AdminActivity, AdminRepository.readableError(e))
            }
        }
    }

    private fun showPasswordDialog() {
        val view = layoutInflater.inflate(R.layout.dialog_change_password, null)
        val oldPwd = view.findViewById<TextInputEditText>(R.id.oldPwd)
        val newPwd = view.findViewById<TextInputEditText>(R.id.newPwd)
        val confirmPwd = view.findViewById<TextInputEditText>(R.id.confirmPwd)
        val dialog = AlertDialog.Builder(this)
            .setTitle("修改密码")
            .setView(view)
            .setNegativeButton("取消", null)
            .setPositiveButton("确定", null)
            .create()
        dialog.setOnShowListener {
            dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener {
                val oldValue = oldPwd.text?.toString().orEmpty()
                val newValue = newPwd.text?.toString().orEmpty()
                val confirmValue = confirmPwd.text?.toString().orEmpty()
                if (oldValue.isEmpty()) {
                    showToast(this, "请输入原密码"); return@setOnClickListener
                }
                if (newValue.length < 6) {
                    showToast(this, "新密码至少 6 位"); return@setOnClickListener
                }
                if (newValue != confirmValue) {
                    showToast(this, "两次输入的新密码不一致"); return@setOnClickListener
                }
                val header = AdminSessionStore.adminHeader() ?: return@setOnClickListener
                lifecycleScope.launch {
                    try {
                        AdminRepository.api.changePassword(
                            header,
                            PasswordChangeRequest(oldValue, newValue),
                        )
                        dialog.dismiss()
                        showToast(this@AdminActivity, "密码已修改")
                    } catch (e: Exception) {
                        showToast(this@AdminActivity, AdminRepository.readableError(e))
                    }
                }
            }
        }
        dialog.show()
    }

    private fun confirmLogout() {
        AlertDialog.Builder(this)
            .setTitle("退出登录")
            .setMessage("确定要退出当前管理员账号吗？")
            .setNegativeButton("取消", null)
            .setPositiveButton("退出") { _, _ ->
                AdminRepository.logout()
                goLogin()
            }
            .show()
    }

    private fun showUserActions(user: AdminUser) {
        val labels = mutableListOf<String>()
        val actions = mutableListOf<() -> Unit>()

        if (user.role == "platform" && user.reviewStatus == "pending") {
            labels += "通过审核"
            actions += { approveUser(user) }
            labels += "驳回审核"
            actions += { rejectUser(user) }
        }

        labels += "打开聊天"
        actions += {
            startActivity(AdminChatActivity.forUser(this, user.id, user.nickname))
        }
        if (user.status == "active") {
            labels += "封禁账号"
            actions += { banUser(user) }
        } else {
            labels += "解封账号"
            actions += { unbanUser(user) }
        }

        AlertDialog.Builder(this)
            .setTitle(user.nickname)
            .setItems(labels.toTypedArray()) { _, which -> actions[which]() }
            .setNegativeButton("取消", null)
            .show()
    }

    private fun banUser(user: AdminUser) {
        AlertDialog.Builder(this)
            .setTitle("封禁账号")
            .setMessage("确定要封禁「${user.nickname}」吗？\n封禁后该用户将被强制下线且无法登录。")
            .setNegativeButton("取消", null)
            .setPositiveButton("封禁") { _, _ -> performBan(user) }
            .show()
    }

    private fun performBan(user: AdminUser) {
        val header = AdminSessionStore.adminHeader() ?: return
        lifecycleScope.launch {
            try {
                AdminRepository.api.banUser(header, user.id, BanRequest("违反平台规定"))
                showToast(this@AdminActivity, "已封禁 ${user.nickname}")
                loadUsers()
            } catch (e: Exception) {
                showToast(this@AdminActivity, AdminRepository.readableError(e))
            }
        }
    }

    private fun unbanUser(user: AdminUser) {
        val header = AdminSessionStore.adminHeader() ?: return
        lifecycleScope.launch {
            try {
                AdminRepository.api.unbanUser(header, user.id)
                showToast(this@AdminActivity, "已解封 ${user.nickname}")
                loadUsers()
            } catch (e: Exception) {
                showToast(this@AdminActivity, AdminRepository.readableError(e))
            }
        }
    }


    private fun approveUser(user: AdminUser) {
        val header = AdminSessionStore.adminHeader() ?: return
        lifecycleScope.launch {
            try {
                AdminRepository.api.approveUser(header, user.id)
                showToast(this@AdminActivity, "已通过 ${user.nickname} 的审核")
                loadUsers()
                loadPendingCount()
            } catch (e: Exception) {
                showToast(this@AdminActivity, AdminRepository.readableError(e))
            }
        }
    }

    private fun rejectUser(user: AdminUser) {
        val header = AdminSessionStore.adminHeader() ?: return
        lifecycleScope.launch {
            try {
                AdminRepository.api.rejectUser(header, user.id)
                showToast(this@AdminActivity, "已驳回 ${user.nickname} 的审核")
                loadUsers()
                loadPendingCount()
            } catch (e: Exception) {
                showToast(this@AdminActivity, AdminRepository.readableError(e))
            }
        }
    }


    private fun loadServiceStatus() {
        val header = AdminSessionStore.adminHeader() ?: return
        lifecycleScope.launch {
            try {
                val status = AdminRepository.api.serviceStatus(header)
                bindTerminateRow(status.terminated)
            } catch (_: Exception) {
            }
        }
    }

    private fun bindTerminateRow(terminated: Boolean) {
        serviceTerminated = terminated
        binding.terminateLabel.text = if (terminated) "恢复平台服务" else "平台服务终止"
        binding.valTerminate.text = if (terminated) "已终止 · 点击恢复" else "未启动"
        binding.valTerminate.setTextColor(
            getColor(if (terminated) R.color.danger else R.color.colorOnSurfaceVariant)
        )
    }

    private fun confirmTerminateService() {
        AlertDialog.Builder(this)
            .setTitle("平台服务终止")
            .setMessage("此操作将封禁除管理员以外的所有用户，强制其下线，并使其无法再登录。\n\n该操作影响全部用户，请谨慎执行。确定继续吗？")
            .setNegativeButton("取消", null)
            .setPositiveButton("继续") { _, _ -> showServicePasswordDialog(true) }
            .show()
    }

    private fun confirmRestoreService() {
        AlertDialog.Builder(this)
            .setTitle("恢复平台服务")
            .setMessage("恢复后用户可重新登录，因本次终止被封禁的用户将自动解封。确定继续吗？")
            .setNegativeButton("取消", null)
            .setPositiveButton("继续") { _, _ -> showServicePasswordDialog(false) }
            .show()
    }

    private fun showServicePasswordDialog(terminate: Boolean) {
        val input = EditText(this).apply {
            hint = "请输入管理员密码"
            inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_PASSWORD
            setSingleLine()
            setPadding(48, 32, 48, 32)
        }
        val dialog = AlertDialog.Builder(this)
            .setTitle(if (terminate) "执行平台服务终止" else "恢复平台服务")
            .setMessage(if (terminate) "请输入管理员密码以确认终止" else "请输入管理员密码以确认恢复")
            .setView(input)
            .setNegativeButton("取消", null)
            .setPositiveButton("确定", null)
            .create()
        dialog.setOnShowListener {
            dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener {
                val password = input.text?.toString().orEmpty()
                if (password.isEmpty()) {
                    showToast(this, "请输入管理员密码")
                    return@setOnClickListener
                }
                dialog.dismiss()
                performServiceChange(terminate, password)
            }
        }
        dialog.show()
    }

    private fun performServiceChange(terminate: Boolean, password: String) {
        val header = AdminSessionStore.adminHeader() ?: return
        lifecycleScope.launch {
            try {
                val status = if (terminate)
                    AdminRepository.api.terminateService(header, ServiceTerminateRequest(password))
                else
                    AdminRepository.api.restoreService(header, ServiceTerminateRequest(password))
                bindTerminateRow(status.terminated)
                showToast(
                    this@AdminActivity,
                    if (status.terminated) "平台服务已终止" else "平台服务已恢复",
                )
            } catch (e: Exception) {
                showToast(this@AdminActivity, AdminRepository.readableError(e))
            }
        }
    }

    private fun handleError(e: Exception) {
        if (AdminRepository.isSessionInvalid(e)) {
            AdminRepository.logout()
            showToast(this, "管理员登录已失效，请重新登录")
            goLogin()
        } else {
            showToast(this, AdminRepository.readableError(e))
        }
    }

    private fun goLogin() {
        startActivity(
            Intent(this, AdminLoginActivity::class.java)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK)
        )
        finish()
    }
}
