package com.zerodistance.app.ui

import android.content.Intent
import android.os.Bundle
import android.view.View
import androidx.appcompat.app.AppCompatActivity
import androidx.lifecycle.lifecycleScope
import com.zerodistance.app.databinding.ActivityLoginBinding
import com.zerodistance.core.data.AuthRepository
import com.zerodistance.core.data.SessionStore
import com.zerodistance.core.util.showToast
import kotlinx.coroutines.launch

class LoginActivity : AppCompatActivity() {
    private lateinit var binding: ActivityLoginBinding

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        binding = ActivityLoginBinding.inflate(layoutInflater)
        setContentView(binding.root)

        val saved = SessionStore.account
        if (saved.isNotBlank() && binding.accountEdit.text.isNullOrBlank()) {
            binding.accountEdit.setText(saved)
        }

        binding.registerLink.setOnClickListener {
            startActivity(Intent(this, RegisterActivity::class.java))
            finish()
        }
        binding.loginButton.setOnClickListener { doLogin() }
    }

    private fun doLogin() {
        val username = binding.accountEdit.text?.toString()?.trim().orEmpty()
        val password = binding.passwordEdit.text?.toString().orEmpty()
        if (username.isEmpty()) {
            showToast(this, "请输入账号")
            return
        }
        if (password.isEmpty()) {
            showToast(this, "请输入密码")
            return
        }
        binding.errorText.visibility = View.GONE
        binding.progressBar.visibility = View.VISIBLE
        binding.loginButton.isEnabled = false
        lifecycleScope.launch {
            AuthRepository.login(this@LoginActivity, username, password)
                .onSuccess {
                    binding.progressBar.visibility = View.GONE
                    enterMain()
                }
                .onFailure {
                    binding.progressBar.visibility = View.GONE
                    binding.loginButton.isEnabled = true
                    binding.errorText.visibility = View.VISIBLE
                    binding.errorText.text = AuthRepository.readableError(it)
                }
        }
    }

    private fun enterMain() {
        startActivity(
            Intent(this, MainActivity::class.java)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK)
        )
        finish()
    }
}