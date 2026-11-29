package com.zerodistance.app.ui

import android.os.Bundle
import android.view.View
import androidx.appcompat.app.AppCompatActivity
import androidx.core.widget.doAfterTextChanged
import androidx.lifecycle.lifecycleScope
import androidx.recyclerview.widget.LinearLayoutManager
import com.zerodistance.core.data.ApiClient
import com.zerodistance.core.data.AuthRepository
import com.zerodistance.core.data.DMCreateRequest
import com.zerodistance.core.data.SessionStore
import com.zerodistance.app.databinding.ActivityDirectoryBinding
import com.zerodistance.app.ui.adapters.UserAdapter
import com.zerodistance.core.util.showToast
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import retrofit2.HttpException

class DirectoryActivity : AppCompatActivity() {
    private lateinit var binding: ActivityDirectoryBinding
    private lateinit var adapter: UserAdapter
    private var searchJob: Job? = null

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        if (!SessionStore.isNormal) {
            finish()
            return
        }
        binding = ActivityDirectoryBinding.inflate(layoutInflater)
        setContentView(binding.root)
        binding.toolbar.setNavigationOnClickListener { finish() }
        binding.toolbar.subtitle = "选择要联系的用户"

        adapter = UserAdapter { user ->
            createConversation(user.id, user.nickname)
        }
        binding.recyclerView.layoutManager = LinearLayoutManager(this)
        binding.recyclerView.adapter = adapter

        binding.searchEdit.doAfterTextChanged { editable ->
            searchJob?.cancel()
            searchJob = lifecycleScope.launch {
                delay(300)
                load(editable?.toString()?.trim()?.takeIf { it.isNotEmpty() })
            }
        }
        load(null)
    }

    private fun load(query: String?) {
        lifecycleScope.launch {
            try {
                val users = ApiClient.api.directory(query)
                adapter.submit(users)
                binding.emptyText.visibility = if (users.isEmpty()) View.VISIBLE else View.GONE
            } catch (e: HttpException) {
                if (e.code() == 401) {
                    AuthRepository.logout()
                    finishAffinity()
                } else {
                    showToast(this@DirectoryActivity, AuthRepository.readableError(e))
                }
            } catch (e: Exception) {
                showToast(this@DirectoryActivity, AuthRepository.readableError(e))
            }
        }
    }

    private fun createConversation(userId: Long, nickname: String) {
        lifecycleScope.launch {
            try {
                val conversation = ApiClient.api.createDm(DMCreateRequest(userId))
                startActivity(
                    ChatActivity.intent(
                        this@DirectoryActivity,
                        conversation.id,
                        conversation.title.ifBlank { nickname },
                        conversation.type,
                        conversation.memberCount,
                        conversation.peer?.id ?: 0L,
                        conversation.peer?.role
                    )
                )
            } catch (e: Exception) {
                showToast(this@DirectoryActivity, AuthRepository.readableError(e))
            }
        }
    }
}