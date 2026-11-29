package com.zerodistance.app.ui

import android.content.Context
import android.content.Intent
import android.os.Bundle
import android.view.View
import androidx.appcompat.app.AppCompatActivity
import androidx.lifecycle.lifecycleScope
import androidx.recyclerview.widget.LinearLayoutManager
import coil.load
import com.zerodistance.app.databinding.ActivityPlatformDetailBinding
import com.zerodistance.app.ui.adapters.CityPhotoAdapter
import com.zerodistance.core.data.ApiClient
import com.zerodistance.core.data.AuthRepository
import com.zerodistance.core.data.DMCreateRequest
import com.zerodistance.core.data.PlatformCard
import com.zerodistance.core.ui.ImagePreviewActivity
import com.zerodistance.core.util.fullImageUrl
import com.zerodistance.core.util.initialOf
import com.zerodistance.core.util.showToast
import kotlinx.coroutines.launch

class PlatformDetailActivity : AppCompatActivity() {
    private lateinit var binding: ActivityPlatformDetailBinding
    private lateinit var photoAdapter: CityPhotoAdapter
    private var targetId: Long = 0
    private var nickname: String = ""
    private var images: List<String> = emptyList()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        binding = ActivityPlatformDetailBinding.inflate(layoutInflater)
        setContentView(binding.root)
        binding.toolbar.setNavigationOnClickListener { finish() }

        targetId = intent.getLongExtra("id", 0L)
        nickname = intent.getStringExtra("nickname").orEmpty()
        images = intent.getStringArrayListExtra("images")?.toList() ?: emptyList()
        val fromChat = intent.getBooleanExtra("from_chat", false)
        if (fromChat) binding.chatBar.visibility = View.GONE

        bind()

        photoAdapter = CityPhotoAdapter { index ->
            startActivity(ImagePreviewActivity.intent(this, images, index))
        }
        binding.photoList.layoutManager = LinearLayoutManager(this, LinearLayoutManager.HORIZONTAL, false)
        binding.photoList.adapter = photoAdapter
        if (images.isEmpty()) {
            binding.photoList.visibility = View.GONE
            binding.noPhoto.visibility = View.VISIBLE
        } else {
            binding.photoList.visibility = View.VISIBLE
            binding.noPhoto.visibility = View.GONE
            photoAdapter.submit(images)
        }

        binding.chatButton.setOnClickListener { openChat() }
    }

    private fun bind() {
        binding.nameText.text = nickname
        binding.placeholderInitial.text = initialOf(nickname)

        val gender = intent.getStringExtra("gender")
        val age = intent.getIntExtra("age", -1)
        val height = intent.getIntExtra("height", -1)
        val weight = intent.getIntExtra("weight", -1)
        val hobbies = intent.getStringExtra("hobbies")
        val bio = intent.getStringExtra("bio")
        val avatar = intent.getStringExtra("avatar")

        val genderText = when (gender) {
            "male" -> "男"
            "female" -> "女"
            else -> null
        }
        val metaParts = mutableListOf<String>()
        genderText?.let { metaParts.add(it) }
        if (age > 0) metaParts.add("$age 岁")
        if (height > 0) metaParts.add("$height cm")
        if (weight > 0) metaParts.add("$weight kg")
        binding.metaText.text = if (metaParts.isEmpty()) "" else metaParts.joinToString(" · ")

        bindChip(binding.chipGender, genderText)
        bindChip(binding.chipAge, if (age > 0) "$age 岁" else null)
        bindChip(binding.chipHeight, if (height > 0) "$height cm" else null)
        bindChip(binding.chipWeight, if (weight > 0) "$weight kg" else null)

        if (hobbies.isNullOrBlank()) {
            binding.hobbiesCard.visibility = View.GONE
        } else {
            binding.hobbiesCard.visibility = View.VISIBLE
            binding.hobbiesText.text = hobbies
        }

        binding.bioText.text = bio?.takeIf { it.isNotBlank() } ?: "这个人很神秘，什么都没写~"

        val cover = images.firstOrNull()?.let { fullImageUrl(it) } ?: fullImageUrl(avatar)
        if (!cover.isNullOrBlank()) {
            binding.coverImage.visibility = View.VISIBLE
            binding.placeholderInitial.visibility = View.GONE
            binding.coverImage.load(cover)
        } else {
            binding.coverImage.visibility = View.GONE
            binding.placeholderInitial.visibility = View.VISIBLE
        }
    }

    private fun bindChip(view: android.widget.TextView, text: String?) {
        if (text.isNullOrBlank()) {
            view.visibility = View.GONE
        } else {
            view.visibility = View.VISIBLE
            view.text = text
        }
    }

    private fun openChat() {
        if (targetId <= 0L) return
        binding.chatButton.isEnabled = false
        lifecycleScope.launch {
            try {
                val conversation = ApiClient.api.createDm(DMCreateRequest(targetId))
                startActivity(
                    ChatActivity.intent(
                        this@PlatformDetailActivity,
                        conversation.id,
                        conversation.title.ifBlank { nickname },
                        conversation.type,
                        conversation.memberCount,
                        conversation.peer?.id ?: targetId,
                        conversation.peer?.role ?: "platform"
                    )
                )
                binding.chatButton.isEnabled = true
            } catch (e: Exception) {
                binding.chatButton.isEnabled = true
                showToast(this@PlatformDetailActivity, AuthRepository.readableError(e))
            }
        }
    }

    companion object {
        fun intent(context: Context, card: PlatformCard, fromChat: Boolean = false): Intent {
            val intent = Intent(context, PlatformDetailActivity::class.java)
            intent.putExtra("id", card.id)
            intent.putExtra("nickname", card.nickname)
            intent.putExtra("avatar", card.avatarUrl)
            intent.putExtra("gender", card.gender)
            intent.putExtra("age", card.age ?: -1)
            intent.putExtra("height", card.height ?: -1)
            intent.putExtra("weight", card.weight ?: -1)
            intent.putExtra("hobbies", card.hobbies)
            intent.putExtra("bio", card.bio)
            intent.putStringArrayListExtra("images", ArrayList(card.bioImages ?: emptyList()))
            intent.putExtra("from_chat", fromChat)
            return intent
        }
    }
}