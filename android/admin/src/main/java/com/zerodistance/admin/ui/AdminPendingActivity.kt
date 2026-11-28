package com.zerodistance.admin.ui

import android.os.Bundle
import android.view.View
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.app.AppCompatActivity
import androidx.lifecycle.lifecycleScope
import androidx.recyclerview.widget.LinearLayoutManager
import com.zerodistance.admin.data.AdminRepository
import com.zerodistance.admin.data.AdminSessionStore
import com.zerodistance.admin.data.AdminUser
import com.zerodistance.admin.databinding.ActivityAdminPendingBinding
import com.zerodistance.admin.ui.adapters.AdminUserAdapter
import com.zerodistance.core.util.showToast
import kotlinx.coroutines.launch

class AdminPendingActivity : AppCompatActivity() {
    private lateinit var binding: ActivityAdminPendingBinding
    private lateinit var adapter: AdminUserAdapter

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        if (!AdminSessionStore.isLoggedIn) {
            finish()
            return
        }
        binding = ActivityAdminPendingBinding.inflate(layoutInflater)
        setContentView(binding.root)
        binding.toolbar.setNavigationOnClickListener { finish() }

        adapter = AdminUserAdapter(
            onClick = { showActions(it) },
            onLongClick = { showActions(it) },
        )
        binding.recyclerView.layoutManager = LinearLayoutManager(this)
        binding.recyclerView.adapter = adapter
        load()
    }

    override fun onResume() {
        super.onResume()
        if (AdminSessionStore.isLoggedIn && ::binding.isInitialized) load()
    }

    private fun load() {
        val header = AdminSessionStore.adminHeader() ?: run { finish(); return }
        lifecycleScope.launch {
            try {
                val pending = AdminRepository.api.adminUsers(header, role = "platform")
                    .filter { it.role == "platform" && !it.isShadow && it.reviewStatus == "pending" }
                adapter.submit(pending)
                binding.emptyText.visibility = if (pending.isEmpty()) View.VISIBLE else View.GONE
            } catch (e: Exception) {
                if (AdminRepository.isSessionInvalid(e)) {
                    AdminRepository.logout()
                    showToast(this@AdminPendingActivity, "管理员登录已失效")
                    finish()
                } else {
                    showToast(this@AdminPendingActivity, AdminRepository.readableError(e))
                }
            }
        }
    }

    private fun showActions(user: AdminUser) {
        val labels = arrayOf("通过审核", "驳回审核", "打开聊天")
        AlertDialog.Builder(this)
            .setTitle(user.nickname)
            .setItems(labels) { _, which ->
                when (which) {
                    0 -> approve(user)
                    1 -> reject(user)
                    else -> startActivity(AdminChatActivity.forUser(this, user.id, user.nickname))
                }
            }
            .setNegativeButton("取消", null)
            .show()
    }

    private fun approve(user: AdminUser) {
        val header = AdminSessionStore.adminHeader() ?: return
        lifecycleScope.launch {
            try {
                AdminRepository.api.approveUser(header, user.id)
                showToast(this@AdminPendingActivity, "已通过 ${user.nickname} 的审核")
                load()
            } catch (e: Exception) {
                showToast(this@AdminPendingActivity, AdminRepository.readableError(e))
            }
        }
    }

    private fun reject(user: AdminUser) {
        val header = AdminSessionStore.adminHeader() ?: return
        lifecycleScope.launch {
            try {
                AdminRepository.api.rejectUser(header, user.id)
                showToast(this@AdminPendingActivity, "已驳回 ${user.nickname} 的审核")
                load()
            } catch (e: Exception) {
                showToast(this@AdminPendingActivity, AdminRepository.readableError(e))
            }
        }
    }
}
