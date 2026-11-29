package com.zerodistance.app.ui

import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.text.InputType
import android.view.View
import android.widget.EditText
import android.widget.FrameLayout
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.app.AppCompatActivity
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.lifecycleScope
import androidx.core.widget.doAfterTextChanged
import androidx.lifecycle.repeatOnLifecycle
import androidx.recyclerview.widget.GridLayoutManager
import androidx.recyclerview.widget.LinearLayoutManager
import coil.load
import com.google.android.material.textfield.TextInputEditText
import com.zerodistance.app.R
import com.zerodistance.app.databinding.ActivityMainBinding
import com.zerodistance.app.ui.adapters.CityAdapter
import com.zerodistance.app.ui.adapters.ConversationAdapter
import com.zerodistance.core.data.ApiClient
import com.zerodistance.core.data.AuthRepository
import com.zerodistance.core.data.Conversation
import com.zerodistance.core.data.PlatformCard
import com.zerodistance.core.data.ProfileUpdateRequest
import com.zerodistance.core.data.RealtimeClient
import com.zerodistance.core.data.SessionStore
import com.zerodistance.core.data.User
import com.zerodistance.core.data.UserProfile
import com.zerodistance.core.util.fullImageUrl
import com.zerodistance.core.util.initialOf
import com.zerodistance.core.util.roleLabel
import com.zerodistance.core.util.showToast
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import retrofit2.HttpException

class MainActivity : AppCompatActivity() {
    private enum class Tab { CHATS, GROUPS, LOCAL, ME }

    private lateinit var binding: ActivityMainBinding
    private lateinit var chatsAdapter: ConversationAdapter
    private lateinit var groupsAdapter: ConversationAdapter
    private lateinit var cityAdapter: CityAdapter
    private var tab = Tab.CHATS
    private var profile: UserProfile? = null
    private var cityGender: String? = null
    private var cityMinAge: Int? = null
    private var cityMaxAge: Int? = null
    private var citySearchJob: Job? = null
    private var conversationReloadJob: Job? = null
    private var conversationLoadInFlight = false
    private var conversationLoadPending = false

    private val pickAvatar = registerForActivityResult(ActivityResultContracts.GetContent()) { uri ->
        if (uri != null) uploadAvatar(uri)
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        binding = ActivityMainBinding.inflate(layoutInflater)
        setContentView(binding.root)

        chatsAdapter = ConversationAdapter(
            onClick = { openConversation(it) },
            onLongClick = { confirmDelete(it) },
            currentUserId = SessionStore.userId,
        )
        groupsAdapter = ConversationAdapter(
            onClick = { openConversation(it) },
            onLongClick = { confirmDelete(it) },
            currentUserId = SessionStore.userId,
        )
        binding.rvChats.layoutManager = LinearLayoutManager(this)
        binding.rvChats.adapter = chatsAdapter
        binding.rvGroups.layoutManager = LinearLayoutManager(this)
        binding.rvGroups.adapter = groupsAdapter

        cityAdapter = CityAdapter { openCityDetail(it) }
        binding.rvCity.layoutManager = GridLayoutManager(this, 2)
        binding.rvCity.adapter = cityAdapter

        binding.swipeChats.setOnRefreshListener { loadConversations() }
        binding.swipeGroups.setOnRefreshListener { loadConversations() }
        binding.citySwipe.setOnRefreshListener { loadCity() }

        setupCityFilters()
        setupMeRows()

        binding.navView.setOnItemSelectedListener { item ->
            selectTab(item.itemId)
            true
        }
        binding.navView.selectedItemId = R.id.tab_chats
        selectTab(R.id.tab_chats)
        applyRoleUi()
        startAnnouncementPolling()

        lifecycleScope.launch {
            repeatOnLifecycle(Lifecycle.State.STARTED) {
                RealtimeClient.events.collect { event ->
                    when (event.type) {
                        "message.new" -> {
                            val message = event.message
                            val applied = message != null &&
                                (chatsAdapter.applyMessage(message) || groupsAdapter.applyMessage(message))
                            if (!applied) scheduleConversationReload()
                        }
                        "message.deleted", "conversation.changed" -> scheduleConversationReload()
                        "transaction.new", "transaction.updated" -> {
                            val tx = event.transaction
                            if (tx != null) {
                                if (tx.payerId == SessionStore.userId &&
                                    (tx.status == "pending" || tx.status == "accepted")
                                ) {
                                    TransactionFlow.handleIncoming(this@MainActivity, tx)
                                } else if (tx.initiatorId == SessionStore.userId) {
                                    val hint = when (tx.status) {
                                        "accepted" -> "对方已接受交易，等待支付"
                                        "paid" -> "对方已支付完成"
                                        "rejected" -> "对方已拒绝本次交易"
                                        else -> null
                                    }
                                    if (hint != null) showToast(this@MainActivity, hint)
                                }
                            }
                        }
                        "user.banned" -> {
                            showToast(this@MainActivity, "账号已被封禁，请联系平台管理员")
                            AuthRepository.logout()
                            goSplash()
                        }
                        "role.changed" -> {
                            showToast(this@MainActivity, "账号角色已变更，正在重新登录")
                            RealtimeClient.disconnect()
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
    }

    override fun onResume() {
        super.onResume()
        if (SessionStore.token.isNullOrBlank()) {
            goSplash()
            return
        }
        applyRoleUi()
        refreshProfile()
        RealtimeClient.connect()
        loadConversations()
        loadPendingTransactions()
    }

    private fun applyRoleUi() {
        val isPlatform = SessionStore.isPlatform
        binding.navView.menu.findItem(R.id.tab_local)?.isVisible = !isPlatform
        val platformVisibility = if (isPlatform) View.VISIBLE else View.GONE
        listOf(
            binding.rowGender, binding.rowAge, binding.rowHeight,
            binding.rowWeight, binding.rowHobbies, binding.rowBio
        ).forEach { it.visibility = platformVisibility }
    }

    private fun setupMeRows() {
        binding.rowNickname.setOnClickListener {
            inputDialog("修改昵称", profile?.nickname ?: SessionStore.nickname, InputType.TYPE_CLASS_TEXT) { value ->
                if (value.isBlank()) showToast(this, "昵称不能为空")
                else saveProfile(ProfileUpdateRequest(nickname = value))
            }
        }
        binding.rowAvatar.setOnClickListener { pickAvatar.launch("image/*") }
        binding.rowPassword.setOnClickListener { showPasswordDialog() }
        binding.rowGender.setOnClickListener {
            val values = arrayOf("male", "female")
            val labels = arrayOf("男", "女")
            val current = values.indexOf(profile?.gender)
            AlertDialog.Builder(this)
                .setTitle("性别")
                .setSingleChoiceItems(labels, current) { dialog, which ->
                    dialog.dismiss()
                    saveProfile(ProfileUpdateRequest(gender = values[which]))
                }
                .show()
        }
        binding.rowAge.setOnClickListener {
            numberDialog("年龄", profile?.age) { saveProfile(ProfileUpdateRequest(age = it)) }
        }
        binding.rowHeight.setOnClickListener {
            numberDialog("身高（cm）", profile?.height) { saveProfile(ProfileUpdateRequest(height = it)) }
        }
        binding.rowWeight.setOnClickListener {
            numberDialog("体重（kg）", profile?.weight) { saveProfile(ProfileUpdateRequest(weight = it)) }
        }
        binding.rowHobbies.setOnClickListener {
            inputDialog("爱好", profile?.hobbies ?: "", InputType.TYPE_CLASS_TEXT) {
                saveProfile(ProfileUpdateRequest(hobbies = it))
            }
        }
        binding.rowBio.setOnClickListener {
            startActivity(Intent(this, BioActivity::class.java))
        }
        binding.logoutButton.setOnClickListener { confirmLogout() }
    }

    private fun confirmLogout() {
        AlertDialog.Builder(this)
            .setTitle("退出登录")
            .setMessage("确定退出当前账号吗？")
            .setPositiveButton("退出") { _, _ ->
                AuthRepository.logout()
                goSplash()
            }
            .setNegativeButton("取消", null)
            .show()
    }

    private fun startAnnouncementPolling() {
        binding.announcementText.isSelected = true
        lifecycleScope.launch {
            repeatOnLifecycle(Lifecycle.State.STARTED) {
                while (isActive) {
                    try {
                        val announcement = ApiClient.api.activeAnnouncement()
                        val content = announcement?.content?.trim().orEmpty()
                        if (content.isNotEmpty()) {
                            binding.announcementText.text = content
                            binding.announcementBanner.visibility = View.VISIBLE
                        } else {
                            binding.announcementBanner.visibility = View.GONE
                        }
                    } catch (_: Exception) {
                        // 公告接口失败不影响聊天主流程，保留当前显示
                    }
                    delay(30_000)
                }
            }
        }
    }

    private fun refreshProfile() {
        lifecycleScope.launch {
            try {
                val p = ApiClient.api.me()
                profile = p
                SessionStore.updateUser(User(p.id, p.nickname, p.avatarUrl, p.role))
                bindMe(p)
                applyRoleUi()
            } catch (e: HttpException) {
                if (e.code() == 401) {
                    AuthRepository.logout()
                    goSplash()
                }
            } catch (e: Exception) {
                // 网络异常时保留已缓存的显示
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
            binding.meAvatarImage.load(avatarUrl)
        } else {
            binding.meAvatarImage.visibility = View.GONE
            binding.meAvatar.visibility = View.VISIBLE
        }

        binding.valNickname.text = p.nickname
        binding.valAvatar.text = if (p.avatarUrl.isNullOrBlank()) "未设置" else "已设置"
        binding.valGender.text = when (p.gender) {
            "male" -> "男"
            "female" -> "女"
            else -> "未设置"
        }
        binding.valAge.text = p.age?.let { "$it 岁" } ?: "未设置"
        binding.valHeight.text = p.height?.let { "$it cm" } ?: "未设置"
        binding.valWeight.text = p.weight?.let { "$it kg" } ?: "未设置"
        binding.valHobbies.text = p.hobbies?.takeIf { it.isNotBlank() } ?: "未设置"
        val bioImages = p.bioImages
        binding.valBio.text = when {
            !bioImages.isNullOrEmpty() -> "含 ${bioImages.size} 张图片"
            !p.bio.isNullOrBlank() -> p.bio
            else -> "未设置"
        }
    }

    private fun saveProfile(request: ProfileUpdateRequest) {
        lifecycleScope.launch {
            AuthRepository.updateProfile(request)
                .onSuccess {
                    profile = it
                    bindMe(it)
                    showToast(this@MainActivity, "已保存")
                }
                .onFailure { showToast(this@MainActivity, AuthRepository.readableError(it)) }
        }
    }

    private fun uploadAvatar(uri: Uri) {
        lifecycleScope.launch {
            AuthRepository.uploadAvatar(this@MainActivity, uri)
                .onSuccess { url -> saveProfile(ProfileUpdateRequest(avatarUrl = url)) }
                .onFailure { showToast(this@MainActivity, AuthRepository.readableError(it)) }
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
            .setPositiveButton("确定", null)
            .setNegativeButton("取消", null)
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
                lifecycleScope.launch {
                    AuthRepository.changePassword(oldValue, newValue)
                        .onSuccess {
                            dialog.dismiss()
                            showToast(this@MainActivity, "密码已修改")
                        }
                        .onFailure { showToast(this@MainActivity, AuthRepository.readableError(it)) }
                }
            }
        }
        dialog.show()
    }

    private fun inputDialog(title: String, initial: String, inputType: Int, onOk: (String) -> Unit) {
        val edit = EditText(this)
        edit.inputType = inputType
        edit.setText(initial)
        edit.setSelection(initial.length)
        val container = FrameLayout(this)
        val pad = (20 * resources.displayMetrics.density).toInt()
        container.setPadding(pad, pad / 2, pad, 0)
        container.addView(edit)
        AlertDialog.Builder(this)
            .setTitle(title)
            .setView(container)
            .setPositiveButton("确定") { _, _ -> onOk(edit.text.toString().trim()) }
            .setNegativeButton("取消", null)
            .show()
    }

    private fun numberDialog(title: String, initial: Int?, onOk: (Int) -> Unit) {
        inputDialog(title, initial?.toString() ?: "", InputType.TYPE_CLASS_NUMBER) { value ->
            val number = value.toIntOrNull()
            if (number == null) showToast(this, "请输入数字") else onOk(number)
        }
    }

    private fun selectTab(itemId: Int) {
        tab = when (itemId) {
            R.id.tab_groups -> Tab.GROUPS
            R.id.tab_local -> Tab.LOCAL
            R.id.tab_me -> Tab.ME
            else -> Tab.CHATS
        }
        binding.swipeChats.visibility = if (tab == Tab.CHATS) View.VISIBLE else View.GONE
        binding.swipeGroups.visibility = if (tab == Tab.GROUPS) View.VISIBLE else View.GONE
        binding.localView.visibility = if (tab == Tab.LOCAL) View.VISIBLE else View.GONE
        binding.meView.visibility = if (tab == Tab.ME) View.VISIBLE else View.GONE

        binding.toolbar.title = when (tab) {
            Tab.CHATS -> getString(R.string.tab_chats)
            Tab.GROUPS -> getString(R.string.tab_groups)
            Tab.LOCAL -> getString(R.string.tab_local)
            Tab.ME -> getString(R.string.tab_me)
        }

        if (tab == Tab.ME) refreshProfile()
        if (tab == Tab.LOCAL) loadCity()
    }

    private fun setupCityFilters() {
        binding.citySearch.doAfterTextChanged {
            citySearchJob?.cancel()
            citySearchJob = lifecycleScope.launch {
                delay(300)
                loadCity()
            }
        }
        binding.genderGroup.addOnButtonCheckedListener { _, checkedId, isChecked ->
            if (!isChecked) return@addOnButtonCheckedListener
            cityGender = when (checkedId) {
                R.id.genderFemale -> "female"
                R.id.genderMale -> "male"
                else -> null
            }
            loadCity()
        }
        binding.ageGroup.addOnButtonCheckedListener { _, checkedId, isChecked ->
            if (!isChecked) return@addOnButtonCheckedListener
            when (checkedId) {
                R.id.age18 -> { cityMinAge = 18; cityMaxAge = 25 }
                R.id.age26 -> { cityMinAge = 26; cityMaxAge = 35 }
                else -> { cityMinAge = null; cityMaxAge = null }
            }
            loadCity()
        }
    }

    private fun loadCity() {
        if (!SessionStore.isNormal) return
        lifecycleScope.launch {
            try {
                val users = ApiClient.api.city(
                    q = binding.citySearch.text?.toString()?.trim()?.takeIf { it.isNotEmpty() },
                    gender = cityGender,
                    minAge = cityMinAge,
                    maxAge = cityMaxAge,
                )
                cityAdapter.submit(users)
                binding.emptyCity.visibility = if (users.isEmpty()) View.VISIBLE else View.GONE
            } catch (e: HttpException) {
                if (e.code() == 401) {
                    AuthRepository.logout()
                    goSplash()
                } else {
                    showToast(this@MainActivity, AuthRepository.readableError(e))
                }
            } catch (e: Exception) {
                showToast(this@MainActivity, AuthRepository.readableError(e))
            } finally {
                binding.citySwipe.isRefreshing = false
            }
        }
    }

    private fun openCityDetail(card: PlatformCard) {
        startActivity(PlatformDetailActivity.intent(this, card))
    }

    private fun scheduleConversationReload() {
        conversationReloadJob?.cancel()
        conversationReloadJob = lifecycleScope.launch {
            delay(400)
            loadConversations()
        }
    }

    private fun loadConversations() {
        if (conversationLoadInFlight) {
            conversationLoadPending = true
            return
        }
        conversationLoadInFlight = true
        lifecycleScope.launch {
            try {
                val conversations = ApiClient.api.conversations()
                val chats = conversations.filter { it.type == "dm" }
                val groups = conversations.filter { it.type == "group" }
                chatsAdapter.submit(chats)
                groupsAdapter.submit(groups)
                binding.emptyChats.visibility = if (chats.isEmpty()) View.VISIBLE else View.GONE
                binding.emptyGroups.visibility = if (groups.isEmpty()) View.VISIBLE else View.GONE
            } catch (e: HttpException) {
                if (e.code() == 401) {
                    AuthRepository.logout()
                    goSplash()
                } else {
                    showToast(this@MainActivity, AuthRepository.readableError(e))
                }
            } catch (e: Exception) {
                showToast(this@MainActivity, AuthRepository.readableError(e))
            } finally {
                binding.swipeChats.isRefreshing = false
                binding.swipeGroups.isRefreshing = false
                conversationLoadInFlight = false
                if (conversationLoadPending) {
                    conversationLoadPending = false
                    loadConversations()
                }
            }
        }
    }

    private fun openConversation(conversation: Conversation) {
        startActivity(
            ChatActivity.intent(
                this,
                conversation.id,
                conversation.title,
                conversation.type,
                conversation.memberCount,
                conversation.peer?.id ?: 0L,
                conversation.peer?.role
            )
        )
    }

    private fun confirmDelete(conversation: Conversation) {
        AlertDialog.Builder(this)
            .setTitle("删除聊天")
            .setMessage("确定删除与「${conversation.title}」的聊天记录吗？")
            .setPositiveButton("删除") { _, _ -> deleteConversation(conversation) }
            .setNegativeButton("取消", null)
            .show()
    }

    private fun deleteConversation(conversation: Conversation) {
        lifecycleScope.launch {
            try {
                ApiClient.api.deleteConversation(conversation.id)
                loadConversations()
                showToast(this@MainActivity, "已删除")
            } catch (e: HttpException) {
                if (e.code() == 401) {
                    AuthRepository.logout()
                    goSplash()
                } else {
                    showToast(this@MainActivity, AuthRepository.readableError(e))
                }
            } catch (e: Exception) {
                showToast(this@MainActivity, AuthRepository.readableError(e))
            }
        }
    }

    private fun loadPendingTransactions() {
        lifecycleScope.launch {
            try {
                ApiClient.api.pendingTransactions()
                    .forEach { TransactionFlow.handleIncoming(this@MainActivity, it) }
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
}