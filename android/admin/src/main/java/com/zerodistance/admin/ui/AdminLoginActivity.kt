package com.zerodistance.admin.ui

import android.content.Intent
import android.os.Bundle
import android.view.View
import androidx.appcompat.app.AppCompatActivity
import androidx.lifecycle.lifecycleScope
import com.zerodistance.admin.data.AdminRepository
import com.zerodistance.admin.data.AdminSessionStore
import com.zerodistance.admin.databinding.ActivityAdminLoginBinding
import com.zerodistance.core.util.showToast
import kotlinx.coroutines.launch

class AdminLoginActivity : AppCompatActivity() {
    private lateinit var binding: ActivityAdminLoginBinding

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        // 已保存登录状态：直接进入管理台（关闭 App 后无需重新登录）
        if (AdminSessionStore.isLoggedIn) {
            startActivity(Intent(this, AdminActivity::class.java))
            finish()
            return
        }

        binding = ActivityAdminLoginBinding.inflate(layoutInflater)
        setContentView(binding.root)
        binding.loginButton.setOnClickListener { login() }
    }

    private fun login() {
        val username = binding.usernameEdit.text?.toString()?.trim().orEmpty()
        val password = binding.passwordEdit.text?.toString().orEmpty()
        if (username.isEmpty() || password.isEmpty()) {
            showToast(this, "请输入管理员账号和密码")
            return
        }
        binding.errorText.visibility = View.GONE
        binding.progressBar.visibility = View.VISIBLE
        binding.loginButton.isEnabled = false
        lifecycleScope.launch {
            AdminRepository.login(username, password)
                .onSuccess {
                    binding.progressBar.visibility = View.GONE
                    startActivity(Intent(this@AdminLoginActivity, AdminActivity::class.java))
                    finish()
                }
                .onFailure {
                    binding.progressBar.visibility = View.GONE
                    binding.loginButton.isEnabled = true
                    binding.errorText.visibility = View.VISIBLE
                    binding.errorText.text = AdminRepository.readableError(it)
                }
        }
    }
}