package com.zerodistance.core.ui

import android.content.Context
import android.graphics.Matrix
import android.graphics.PointF
import android.graphics.drawable.Drawable
import android.util.AttributeSet
import android.view.GestureDetector
import android.view.MotionEvent
import android.view.ScaleGestureDetector
import androidx.appcompat.widget.AppCompatImageView
import kotlin.math.min

/**
 * ImageView with smooth pinch-to-zoom (follows fingers / focal point),
 * double-tap zoom (1x <-> 2.5x around the tap point) and bounded panning.
 * Uses a Matrix so zooming feels natural; dependency-free.
 */
class ZoomableImageView @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null,
    defStyleAttr: Int = 0,
) : AppCompatImageView(context, attrs, defStyleAttr) {

    private val matrix = Matrix()
    private val baseMatrix = Matrix()
    private val maxScale = 4.5f
    private var currentScale = 1f
    private val lastTouch = PointF()

    private val scaleDetector = ScaleGestureDetector(context, object : ScaleGestureDetector.SimpleOnScaleGestureListener() {
        override fun onScale(detector: ScaleGestureDetector): Boolean {
            val target = (currentScale * detector.scaleFactor).coerceIn(1f, maxScale)
            val factor = target / currentScale
            if (factor != 1f) {
                matrix.postScale(factor, factor, detector.focusX, detector.focusY)
                currentScale = target
                boundMatrix()
                imageMatrix = matrix
            }
            return true
        }
    })

    private val gestureDetector = GestureDetector(context, object : GestureDetector.SimpleOnGestureListener() {
        override fun onDown(e: MotionEvent): Boolean = true

        override fun onDoubleTap(e: MotionEvent): Boolean {
            val target = if (currentScale > 1.05f) 1f else 2.5f
            val factor = target / currentScale
            matrix.postScale(factor, factor, e.x, e.y)
            currentScale = target
            boundMatrix()
            imageMatrix = matrix
            return true
        }
    })

    init {
        super.setScaleType(ScaleType.MATRIX)
    }

    override fun setImageDrawable(drawable: Drawable?) {
        super.setImageDrawable(drawable)
        post { resetToFit() }
    }

    override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
        super.onSizeChanged(w, h, oldw, oldh)
        post { resetToFit() }
    }

    /** Reset to the fitted (fully visible) state. */
    fun resetZoom() = resetToFit()

    private fun resetToFit() {
        val d = drawable ?: return
        val vw = width.toFloat()
        val vh = height.toFloat()
        val dw = d.intrinsicWidth.toFloat()
        val dh = d.intrinsicHeight.toFloat()
        if (dw <= 0f || dh <= 0f || vw <= 0f || vh <= 0f) return

        val fit = min(vw / dw, vh / dh)
        baseMatrix.reset()
        baseMatrix.postScale(fit, fit)
        baseMatrix.postTranslate((vw - dw * fit) / 2f, (vh - dh * fit) / 2f)

        matrix.set(baseMatrix)
        imageMatrix = matrix
        currentScale = 1f
    }

    override fun onTouchEvent(event: MotionEvent): Boolean {
        scaleDetector.onTouchEvent(event)
        gestureDetector.onTouchEvent(event)

        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                lastTouch.set(event.x, event.y)
                parent?.requestDisallowInterceptTouchEvent(currentScale > 1f)
            }
            MotionEvent.ACTION_POINTER_DOWN -> {
                parent?.requestDisallowInterceptTouchEvent(true)
            }
            MotionEvent.ACTION_MOVE -> {
                if (!scaleDetector.isInProgress && currentScale > 1f && event.pointerCount == 1) {
                    val dx = event.x - lastTouch.x
                    val dy = event.y - lastTouch.y
                    matrix.postTranslate(dx, dy)
                    lastTouch.set(event.x, event.y)
                    boundMatrix()
                    imageMatrix = matrix
                }
            }
            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                parent?.requestDisallowInterceptTouchEvent(false)
            }
        }
        return true
    }

    private fun boundMatrix() {
        val d = drawable ?: return
        val values = FloatArray(9)
        matrix.getValues(values)
        val transX = values[Matrix.MTRANS_X]
        val transY = values[Matrix.MTRANS_Y]
        val scaleX = values[Matrix.MSCALE_X]
        val scaleY = values[Matrix.MSCALE_Y]

        val dw = d.intrinsicWidth * scaleX
        val dh = d.intrinsicHeight * scaleY
        val vw = width.toFloat()
        val vh = height.toFloat()

        var dx = 0f
        var dy = 0f
        if (dw <= vw) {
            dx = (vw - dw) / 2f - transX
        } else {
            if (transX > 0f) dx = -transX
            else if (transX + dw < vw) dx = vw - (transX + dw)
        }
        if (dh <= vh) {
            dy = (vh - dh) / 2f - transY
        } else {
            if (transY > 0f) dy = -transY
            else if (transY + dh < vh) dy = vh - (transY + dh)
        }
        if (dx != 0f || dy != 0f) {
            matrix.postTranslate(dx, dy)
        }
    }
}