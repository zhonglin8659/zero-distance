package com.zerodistance.core.ui

import android.content.Context
import android.content.Intent
import android.graphics.Color
import android.os.Bundle
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import android.widget.ProgressBar
import androidx.appcompat.app.AppCompatActivity
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.PagerSnapHelper
import androidx.recyclerview.widget.RecyclerView
import coil.load
import com.zerodistance.core.databinding.ActivityImagePreviewBinding
import com.zerodistance.core.util.fullImageUrl

class ImagePreviewActivity : AppCompatActivity() {
    private lateinit var binding: ActivityImagePreviewBinding
    private lateinit var snapHelper: PagerSnapHelper

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        binding = ActivityImagePreviewBinding.inflate(layoutInflater)
        setContentView(binding.root)
        window.statusBarColor = Color.BLACK
        window.navigationBarColor = Color.BLACK

        applyCloseButtonInsets()

        val urls = intent.getStringArrayListExtra(EXTRA_URLS)
            ?.filterNotNull()
            ?.filter { it.isNotBlank() }
            ?: emptyList()
        if (urls.isEmpty()) {
            finish()
            return
        }
        val startIndex = intent.getIntExtra(EXTRA_INDEX, 0).coerceIn(0, urls.size - 1)

        binding.closeButton.setOnClickListener { finish() }
        binding.indicator.visibility = if (urls.size > 1) View.VISIBLE else View.GONE
        updateIndicator(startIndex, urls.size)

        snapHelper = PagerSnapHelper()
        val layoutManager = LinearLayoutManager(this, LinearLayoutManager.HORIZONTAL, false)
        binding.pager.layoutManager = layoutManager
        binding.pager.adapter = PagerAdapter(urls)
        binding.pager.itemAnimator = null
        snapHelper.attachToRecyclerView(binding.pager)
        binding.pager.addOnScrollListener(object : RecyclerView.OnScrollListener() {
            override fun onScrolled(recyclerView: RecyclerView, dx: Int, dy: Int) {
                val position = snapPosition(layoutManager)
                if (position >= 0) updateIndicator(position, urls.size)
            }
        })
        binding.pager.post { binding.pager.scrollToPosition(startIndex) }
    }

    private fun snapPosition(layoutManager: LinearLayoutManager): Int {
        val snapView = snapHelper.findSnapView(layoutManager)
        return if (snapView != null) {
            layoutManager.getPosition(snapView)
        } else {
            layoutManager.findFirstVisibleItemPosition()
        }
    }

    private fun updateIndicator(position: Int, total: Int) {
        binding.indicator.text = "${position + 1} / $total"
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

    private inner class PagerAdapter(
        private val urls: List<String>,
    ) : RecyclerView.Adapter<PagerAdapter.Holder>() {

        inner class Holder(
            container: FrameLayout,
            val image: ZoomableImageView,
            val progress: ProgressBar,
        ) : RecyclerView.ViewHolder(container)

        override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): Holder {
            val context = parent.context
            val container = FrameLayout(context)
            container.layoutParams = RecyclerView.LayoutParams(
                RecyclerView.LayoutParams.MATCH_PARENT,
                RecyclerView.LayoutParams.MATCH_PARENT,
            )
            val image = ZoomableImageView(context)
            container.addView(
                image,
                FrameLayout.LayoutParams(
                    FrameLayout.LayoutParams.MATCH_PARENT,
                    FrameLayout.LayoutParams.MATCH_PARENT,
                ),
            )
            val progress = ProgressBar(context)
            val size = (32 * context.resources.displayMetrics.density).toInt()
            container.addView(progress, FrameLayout.LayoutParams(size, size, Gravity.CENTER))
            return Holder(container, image, progress)
        }

        override fun onBindViewHolder(holder: Holder, position: Int) {
            holder.progress.visibility = View.VISIBLE
            holder.image.load(fullImageUrl(urls[position])) {
                crossfade(true)
                listener(
                    onSuccess = { _, _ -> holder.progress.visibility = View.GONE },
                    onError = { _, _ -> holder.progress.visibility = View.GONE },
                )
            }
        }

        override fun getItemCount(): Int = urls.size
    }

    companion object {
        private const val EXTRA_URLS = "image_urls"
        private const val EXTRA_INDEX = "image_index"

        fun intent(context: Context, url: String): Intent {
            return intent(context, listOf(url), 0)
        }

        fun intent(context: Context, urls: List<String>, startIndex: Int = 0): Intent {
            return Intent(context, ImagePreviewActivity::class.java).apply {
                putStringArrayListExtra(EXTRA_URLS, ArrayList(urls))
                putExtra(EXTRA_INDEX, startIndex)
            }
        }
    }
}
