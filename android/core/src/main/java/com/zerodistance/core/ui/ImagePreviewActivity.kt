package com.zerodistance.core.ui

import android.content.Context
import android.content.Intent
import android.graphics.Color
import android.os.Bundle
import android.view.View
import android.widget.FrameLayout
import androidx.appcompat.app.AppCompatActivity
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import coil.load
import com.zerodistance.core.databinding.ActivityImagePreviewBinding
import com.zerodistance.core.util.fullImageUrl

class ImagePreviewActivity : AppCompatActivity() {
    private lateinit var binding: ActivityImagePreviewBinding

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        binding = ActivityImagePreviewBinding.inflate(layoutInflater)
        setContentView(binding.root)
        window.statusBarColor = Color.BLACK
        window.navigationBarColor = Color.BLACK

        applyCloseButtonInsets()

        val url = intent.getStringExtra(EXTRA_URL)
        if (url.isNullOrBlank()) {
            finish()
            return
        }

        binding.closeButton.setOnClickListener { finish() }
        binding.progress.visibility = View.VISIBLE
        binding.photo.load(fullImageUrl(url)) {
            crossfade(true)
            listener(
                onSuccess = { _, _ ->
                    binding.progress.visibility = View.GONE
                    binding.photo.resetZoom()
                },
                onError = { _, _ -> binding.progress.visibility = View.GONE },
            )
        }
    }

    /** Keep the close button clear of the status bar and easy to tap. */
    private fun applyCloseButtonInsets() {
        val density = resources.displayMetrics.density
        val baseTop = (14 * density).toInt()
        val baseEnd = (14 * density).toInt()
        ViewCompat.setOnApplyWindowInsetsListener(binding.closeButton) { view, insets ->
            val bars = insets.getInsets(WindowInsetsCompat.Type.systemBars())
            val lp = view.layoutParams as FrameLayout.LayoutParams
            lp.topMargin = baseTop + bars.top
            lp.marginEnd = baseEnd + bars.right
            view.layoutParams = lp
            insets
        }
        ViewCompat.requestApplyInsets(binding.root)
    }

    companion object {
        private const val EXTRA_URL = "image_url"

        fun intent(context: Context, url: String): Intent {
            return Intent(context, ImagePreviewActivity::class.java).putExtra(EXTRA_URL, url)
        }
    }
}