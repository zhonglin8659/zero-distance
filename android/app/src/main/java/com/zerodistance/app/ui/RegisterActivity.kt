package com.zerodistance.app.ui

import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.view.View
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AppCompatActivity
import androidx.lifecycle.lifecycleScope
import com.zerodistance.app.R
import com.zerodistance.app.databinding.ActivityRegisterBinding
import com.zerodistance.core.data.AuthRepository
import com.zerodistance.core.util.showToast
import kotlinx.coroutines.launch

class RegisterActivity : AppCompatActivity() {
    private lateinit var binding: ActivityRegisterBinding
    private var frontUri: Uri? = null
    private var backUri: Uri? = null

    private val pickFront = registerForActivityResult(ActivityResultContracts.GetContent()) { uri ->
        if (uri != null) {
            frontUri = uri
            binding.frontPreview.setImageURI(uri)
            binding.frontHint.text = "已选择，注册时自动上传"
        }
    }

    private val pickBack = registerForActivityResult(ActivityResultContracts.GetContent()) { uri ->
        if (uri != null) {
            backUri = uri
            binding.backPreview.setImageURI(uri)
            binding.backHint.text = "已选择，注册时自动上传"
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        binding = ActivityRegisterBinding.inflate(layoutInflater)
        setContentView(binding.root)

        binding.roleGroup.setOnCheckedChangeListener { _, checkedId ->
            binding.platformSection.visibility =
                if (checkedId == R.id.radioPlatform) View.VISIBLE else View.GONE
        }
        binding.btnPickFront.setOnClickListener { pickFront.launch("image/*") }
        binding.btnPickBack.setOnClickListener { pickBack.launch("image/*") }
        binding.loginLink.setOnClickListener {
            startActivity(Intent(this, LoginActivity::class.java))
            finish()
        }
        binding.registerButton.setOnClickListener { doRegister() }
    }

    private fun doRegister() {
        val nickname = binding.nicknameEdit.text?.toString()?.trim().orEmpty()
        val account = binding.accountEdit.text?.toString()?.trim().orEmpty()
        val password = binding.passwordEdit.text?.toString().orEmpty()
        val confirm = binding.confirmEdit.text?.toString().orEmpty()

        if (nickname.isEmpty()) {
            showToast(this, "请输入昵称")
            return
        }
        if (account.length < 3) {
            showToast(this, "账号至少 3 位")
            return
        }
        if (password.length < 6) {
            showToast(this, "密码至少 6 位")
            return
        }
        if (password != confirm) {
            showToast(this, "两次输入的密码不一致")
            return
        }

        val platform = binding.radioPlatform.isChecked
        var gender: String? = null
        var age: Int? = null
        if (platform) {
            gender = when {
                binding.radioMale.isChecked -> "male"
                binding.radioFemale.isChecked -> "female"
                else -> null
            }
            if (gender == null) {
                showToast(this, "请选择性别")
                return
            }
            age = binding.ageEdit.text?.toString()?.trim()?.toIntOrNull()
            if (age == null || age < 18 || age > 35) {
                showToast(this, "请输入正确的年龄（18-35 岁）")
                return
            }
            if (frontUri == null) {
                showToast(this, "请上传身份证正面照片")
                return
            }
            if (backUri == null) {
                showToast(this, "请上传身份证反面照片")
                return
            }
        }

        binding.errorText.visibility = View.GONE
        binding.progressBar.visibility = View.VISIBLE
        binding.registerButton.isEnabled = false
        lifecycleScope.launch {
            try {
                var frontUrl: String? = null
                var backUrl: String? = null
                if (platform) {
                    frontUrl = AuthRepository.uploadIdPhoto(this@RegisterActivity, frontUri!!).getOrThrow()
                    backUrl = AuthRepository.uploadIdPhoto(this@RegisterActivity, backUri!!).getOrThrow()
                }
                val response = AuthRepository.register(
                    context = this@RegisterActivity,
                    nickname = nickname,
                    username = account,
                    password = password,
                    role = if (platform) "platform" else "normal",
                    gender = gender,
                    age = age,
                    idCardFrontUrl = frontUrl,
                    idCardBackUrl = backUrl,
                ).getOrThrow()
                binding.progressBar.visibility = View.GONE
                showToast(this@RegisterActivity, response.message)
                goLogin()
            } catch (e: Exception) {
                binding.progressBar.visibility = View.GONE
                binding.registerButton.isEnabled = true
                binding.errorText.visibility = View.VISIBLE
                binding.errorText.text = AuthRepository.readableError(e)
            }
        }
    }

    private fun goLogin() {
        startActivity(
            Intent(this, LoginActivity::class.java)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK)
        )
        finish()
    }
}