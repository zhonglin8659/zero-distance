package com.zerodistance.admin.ui

import android.os.Bundle
import androidx.appcompat.app.AppCompatActivity
import androidx.lifecycle.lifecycleScope
import androidx.recyclerview.widget.LinearLayoutManager
import com.zerodistance.admin.data.AdminRepository
import com.zerodistance.admin.data.AdminSessionStore
import com.zerodistance.admin.data.GroupCreateRequest
import com.zerodistance.admin.databinding.ActivityAdminGroupCreateBinding
import com.zerodistance.admin.ui.adapters.SelectUserAdapter
import com.zerodistance.core.util.showToast
import kotlinx.coroutines.launch

class AdminGroupCreateActivity : AppCompatActivity() {
    private lateinit var binding: ActivityAdminGroupCreateBinding
    private lateinit var adapter: SelectUserAdapter

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        if (!AdminSessionStore.isLoggedIn) {
            finish()
            return
        }
        binding = ActivityAdminGroupCreateBinding.inflate(layoutInflater)
        setContentView(binding.root)
        binding.toolbar.setNavigationOnClickListener { finish() }

        adapter = SelectUserAdapter()
        binding.recyclerView.layoutManager = LinearLayoutManager(this)
        binding.recyclerView.adapter = adapter
        binding.createButton.setOnClickListener { createGroup() }
        loadUsers()
    }

    private fun loadUsers() {
        val header = AdminSessionStore.adminHeader() ?: run {
            finish()
            return
        }
        lifecycleScope.launch {
            try {
                val users = AdminRepository.api
                    .adminUsers(header, status = "active", limit = 200)
                    .filter {
                        it.role in listOf("normal", "platform") &&
                            !it.isShadow &&
                            (it.role != "platform" || it.reviewStatus == "approved")
                    }
                adapter.submit(users)
            } catch (e: Exception) {
                if (AdminRepository.isSessionInvalid(e)) {
                    AdminRepository.logout()
                    showToast(this@AdminGroupCreateActivity, "管理员登录已失效")
                    finish()
                } else {
                    showToast(this@AdminGroupCreateActivity, AdminRepository.readableError(e))
                }
            }
        }
    }

    private fun createGroup() {
        val title = binding.titleEdit.text?.toString()?.trim().orEmpty()
        if (title.isEmpty()) {
            showToast(this, "请输入群名称")
            return
        }
        val header = AdminSessionStore.adminHeader() ?: return
        binding.createButton.isEnabled = false
        lifecycleScope.launch {
            try {
                AdminRepository.api.createGroup(
                    header,
                    GroupCreateRequest(title = title, memberIds = adapter.selectedIds())
                )
                showToast(this@AdminGroupCreateActivity, "群聊已创建")
                finish()
            } catch (e: Exception) {
                showToast(this@AdminGroupCreateActivity, AdminRepository.readableError(e))
            } finally {
                binding.createButton.isEnabled = true
            }
        }
    }
}