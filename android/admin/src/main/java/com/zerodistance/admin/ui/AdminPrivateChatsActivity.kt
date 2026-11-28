package com.zerodistance.admin.ui

import android.os.Bundle
import android.view.View
import androidx.appcompat.app.AppCompatActivity
import androidx.core.widget.doAfterTextChanged
import androidx.lifecycle.lifecycleScope
import androidx.recyclerview.widget.LinearLayoutManager
import com.zerodistance.admin.data.AdminRepository
import com.zerodistance.admin.data.AdminSessionStore
import com.zerodistance.admin.databinding.ActivityAdminPrivateChatsBinding
import com.zerodistance.admin.ui.adapters.AdminConversationOverviewAdapter
import com.zerodistance.core.util.showToast
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

class AdminPrivateChatsActivity : AppCompatActivity() {
    private lateinit var binding: ActivityAdminPrivateChatsBinding
    private lateinit var adapter: AdminConversationOverviewAdapter
    private var searchJob: Job? = null

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        if (!AdminSessionStore.isLoggedIn) {
            finish()
            return
        }
        binding = ActivityAdminPrivateChatsBinding.inflate(layoutInflater)
        setContentView(binding.root)
        binding.toolbar.setNavigationOnClickListener { finish() }

        adapter = AdminConversationOverviewAdapter { item ->
            startActivity(AdminChatActivity.forConversation(this, item.id, item.title))
        }
        binding.recyclerView.layoutManager = LinearLayoutManager(this)
        binding.recyclerView.adapter = adapter

        binding.searchEdit.doAfterTextChanged {
            searchJob?.cancel()
            searchJob = lifecycleScope.launch {
                delay(300)
                load()
            }
        }
        load()
    }

    private fun load() {
        val header = AdminSessionStore.adminHeader() ?: run { finish(); return }
        val query = binding.searchEdit.text?.toString()?.trim()?.takeIf { it.isNotEmpty() }
        lifecycleScope.launch {
            try {
                val items = AdminRepository.api.dmConversations(header, query)
                adapter.submit(items)
                binding.emptyText.visibility = if (items.isEmpty()) View.VISIBLE else View.GONE
            } catch (e: Exception) {
                if (AdminRepository.isSessionInvalid(e)) {
                    AdminRepository.logout()
                    showToast(this@AdminPrivateChatsActivity, "管理员登录已失效")
                    finish()
                } else {
                    showToast(this@AdminPrivateChatsActivity, AdminRepository.readableError(e))
                }
            }
        }
    }
}
