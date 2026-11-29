package com.zerodistance.admin.ui

import android.os.Bundle
import android.text.InputType
import android.view.View
import android.widget.EditText
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.app.AppCompatActivity
import androidx.lifecycle.lifecycleScope
import androidx.recyclerview.widget.LinearLayoutManager
import com.zerodistance.admin.R
import com.zerodistance.admin.data.AdminRepository
import com.zerodistance.admin.data.AdminSessionStore
import com.zerodistance.admin.data.AnnouncementCreateRequest
import com.zerodistance.admin.data.AnnouncementUpdateRequest
import com.zerodistance.admin.databinding.ActivityAdminAnnouncementBinding
import com.zerodistance.admin.ui.adapters.AdminAnnouncementAdapter
import com.zerodistance.core.data.Announcement
import com.zerodistance.core.util.showToast
import kotlinx.coroutines.launch

class AdminAnnouncementActivity : AppCompatActivity() {
    private lateinit var binding: ActivityAdminAnnouncementBinding
    private lateinit var adapter: AdminAnnouncementAdapter
    private var audience = "normal"

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        if (!AdminSessionStore.isLoggedIn) {
            finish()
            return
        }
        binding = ActivityAdminAnnouncementBinding.inflate(layoutInflater)
        setContentView(binding.root)
        binding.toolbar.setNavigationOnClickListener { finish() }

        adapter = AdminAnnouncementAdapter(
            onEdit = { showEditDialog(it) },
            onDelete = { confirmDelete(it) },
            onTogglePublish = { togglePublish(it) },
        )
        binding.recyclerView.layoutManager = LinearLayoutManager(this)
        binding.recyclerView.adapter = adapter

        binding.audienceGroup.addOnButtonCheckedListener { _, checkedId, isChecked ->
            if (!isChecked) return@addOnButtonCheckedListener
            audience = if (checkedId == R.id.audiencePlatform) "platform" else "normal"
            load()
        }
        binding.fabCreate.setOnClickListener { showCreateDialog() }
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
                val list = AdminRepository.api.announcements(header, audience)
                adapter.submit(list)
                binding.emptyText.visibility = if (list.isEmpty()) View.VISIBLE else View.GONE
            } catch (e: Exception) {
                handleError(e)
            }
        }
    }

    private fun showCreateDialog() {
        val input = EditText(this).apply {
            hint = "输入公告内容（最多 500 字）"
            inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_MULTI_LINE
            minLines = 3
            maxLines = 6
        }
        val title = if (audience == "normal") "新建普通用户公告" else "新建平台用户公告"
        AlertDialog.Builder(this)
            .setTitle(title)
            .setView(input)
            .setNegativeButton("取消", null)
            .setPositiveButton("创建") { _, _ ->
                val content = input.text?.toString()?.trim().orEmpty()
                if (content.isEmpty()) {
                    showToast(this, "公告内容不能为空")
                    return@setPositiveButton
                }
                if (content.length > 500) {
                    showToast(this, "公告内容不能超过 500 字")
                    return@setPositiveButton
                }
                create(content)
            }
            .show()
    }

    private fun create(content: String) {
        val header = AdminSessionStore.adminHeader() ?: return
        lifecycleScope.launch {
            try {
                AdminRepository.api.createAnnouncement(
                    header,
                    AnnouncementCreateRequest(audience, content),
                )
                showToast(this@AdminAnnouncementActivity, "公告已创建，可点击公告进行发布")
                load()
            } catch (e: Exception) {
                showToast(this@AdminAnnouncementActivity, AdminRepository.readableError(e))
            }
        }
    }

    private fun togglePublish(item: Announcement) {
        if (item.status == "published") stop(item) else publish(item)
    }

    private fun showEditDialog(item: Announcement) {
        val input = EditText(this).apply {
            setText(item.content)
            setSelection(item.content.length)
            inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_MULTI_LINE
            minLines = 3
            maxLines = 6
        }
        AlertDialog.Builder(this)
            .setTitle("编辑公告内容")
            .setView(input)
            .setNegativeButton("取消", null)
            .setPositiveButton("保存") { _, _ ->
                val content = input.text?.toString()?.trim().orEmpty()
                if (content.isEmpty()) {
                    showToast(this, "公告内容不能为空")
                    return@setPositiveButton
                }
                if (content.length > 500) {
                    showToast(this, "公告内容不能超过 500 字")
                    return@setPositiveButton
                }
                updateContent(item, content)
            }
            .show()
    }

    private fun updateContent(item: Announcement, content: String) {
        val header = AdminSessionStore.adminHeader() ?: return
        lifecycleScope.launch {
            try {
                AdminRepository.api.updateAnnouncement(
                    header,
                    item.id,
                    AnnouncementUpdateRequest(content),
                )
                showToast(this@AdminAnnouncementActivity, "公告内容已更新")
                load()
            } catch (e: Exception) {
                showToast(this@AdminAnnouncementActivity, AdminRepository.readableError(e))
            }
        }
    }

    private fun confirmDelete(item: Announcement) {
        AlertDialog.Builder(this)
            .setTitle("删除公告")
            .setMessage("确定删除这条公告吗？删除后不可恢复。")
            .setNegativeButton("取消", null)
            .setPositiveButton("删除") { _, _ -> delete(item) }
            .show()
    }

    private fun delete(item: Announcement) {
        val header = AdminSessionStore.adminHeader() ?: return
        lifecycleScope.launch {
            try {
                AdminRepository.api.deleteAnnouncement(header, item.id)
                showToast(this@AdminAnnouncementActivity, "公告已删除")
                load()
            } catch (e: Exception) {
                showToast(this@AdminAnnouncementActivity, AdminRepository.readableError(e))
            }
        }
    }

    private fun publish(item: Announcement) {
        val header = AdminSessionStore.adminHeader() ?: return
        lifecycleScope.launch {
            try {
                AdminRepository.api.publishAnnouncement(header, item.id)
                showToast(this@AdminAnnouncementActivity, "已发布，该受众的其他公告会自动停止")
                load()
            } catch (e: Exception) {
                showToast(this@AdminAnnouncementActivity, AdminRepository.readableError(e))
            }
        }
    }

    private fun stop(item: Announcement) {
        val header = AdminSessionStore.adminHeader() ?: return
        lifecycleScope.launch {
            try {
                AdminRepository.api.stopAnnouncement(header, item.id)
                showToast(this@AdminAnnouncementActivity, "已停止发布")
                load()
            } catch (e: Exception) {
                showToast(this@AdminAnnouncementActivity, AdminRepository.readableError(e))
            }
        }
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
