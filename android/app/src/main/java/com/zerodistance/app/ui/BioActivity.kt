package com.zerodistance.app.ui

import android.graphics.Color
import android.net.Uri
import android.os.Bundle
import android.view.Gravity
import android.view.View
import android.widget.Button
import android.widget.ImageView
import android.widget.LinearLayout
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AppCompatActivity
import androidx.lifecycle.lifecycleScope
import coil.load
import com.zerodistance.app.R
import com.zerodistance.app.databinding.ActivityBioBinding
import com.zerodistance.core.data.ApiClient
import com.zerodistance.core.data.AuthRepository
import com.zerodistance.core.data.ProfileUpdateRequest
import com.zerodistance.core.util.fullImageUrl
import com.zerodistance.core.util.showToast
import kotlinx.coroutines.launch

class BioActivity : AppCompatActivity() {
    private lateinit var binding: ActivityBioBinding
    private val images = mutableListOf<String>()

    private val pickImage = registerForActivityResult(ActivityResultContracts.GetContent()) { uri ->
        if (uri != null) uploadImage(uri)
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        binding = ActivityBioBinding.inflate(layoutInflater)
        setContentView(binding.root)
        binding.toolbar.setNavigationOnClickListener { finish() }
        binding.addImageBtn.setOnClickListener { pickImage.launch("image/*") }
        binding.saveBtn.setOnClickListener { save() }
        loadProfile()
    }

    private fun loadProfile() {
        lifecycleScope.launch {
            try {
                val profile = ApiClient.api.me()
                binding.bioEdit.setText(profile.bio ?: "")
                images.clear()
                images.addAll(profile.bioImages ?: emptyList())
                renderImages()
            } catch (e: Exception) {
                showToast(this@BioActivity, AuthRepository.readableError(e))
            }
        }
    }

    private fun renderImages() {
        binding.bioImageList.removeAllViews()
        images.forEachIndexed { index, url ->
            val row = LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                setPadding(0, dp(6), 0, dp(6))
            }
            val iv = ImageView(this)
            iv.layoutParams = LinearLayout.LayoutParams(dp(96), dp(96))
            iv.scaleType = ImageView.ScaleType.CENTER_CROP
            iv.load(fullImageUrl(url))
            row.addView(iv)

            val spacer = View(this)
            spacer.layoutParams = LinearLayout.LayoutParams(0, 1, 1f)
            row.addView(spacer)

            val del = Button(this)
            del.text = "删除"
            del.setBackgroundColor(Color.TRANSPARENT)
            del.setTextColor(getColor(R.color.danger))
            del.setOnClickListener {
                if (index in images.indices) {
                    images.removeAt(index)
                    renderImages()
                }
            }
            row.addView(del)
            binding.bioImageList.addView(row)
        }
    }

    private fun uploadImage(uri: Uri) {
        lifecycleScope.launch {
            AuthRepository.uploadAvatar(this@BioActivity, uri)
                .onSuccess {
                    images.add(it)
                    renderImages()
                }
                .onFailure { showToast(this@BioActivity, AuthRepository.readableError(it)) }
        }
    }

    private fun save() {
        val bio = binding.bioEdit.text?.toString()?.trim().orEmpty()
        binding.saveBtn.isEnabled = false
        lifecycleScope.launch {
            AuthRepository.updateProfile(
                ProfileUpdateRequest(bio = bio, bioImages = images.toList())
            ).onSuccess {
                showToast(this@BioActivity, "简介已保存")
                finish()
            }.onFailure {
                binding.saveBtn.isEnabled = true
                showToast(this@BioActivity, AuthRepository.readableError(it))
            }
        }
    }

    private fun dp(value: Int): Int = (value * resources.displayMetrics.density).toInt()
}