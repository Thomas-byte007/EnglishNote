package cn.inkleaf.english

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Matrix
import android.graphics.RectF
import android.view.GestureDetector
import android.view.MotionEvent
import android.view.ScaleGestureDetector
import androidx.appcompat.widget.AppCompatImageView
import kotlin.math.min

class PdfImage(context: Context) : AppCompatImageView(context) {
    private val transform = Matrix()
    private var zoom = 1f
    private val pinch = ScaleGestureDetector(context, object : ScaleGestureDetector.SimpleOnScaleGestureListener() {
        override fun onScale(detector: ScaleGestureDetector): Boolean {
            scale(zoom * detector.scaleFactor, detector.focusX, detector.focusY)
            return true
        }
    })
    private val touch = GestureDetector(context, object : GestureDetector.SimpleOnGestureListener() {
        override fun onDown(e: MotionEvent) = true
        override fun onDoubleTap(e: MotionEvent): Boolean {
            scale(if (zoom > 1f) 1f else 2.5f, e.x, e.y)
            return true
        }
        override fun onScroll(e1: MotionEvent?, e2: MotionEvent, dx: Float, dy: Float): Boolean {
            if (!pinch.isInProgress && zoom > 1f) {
                transform.postTranslate(-dx, -dy)
                constrain()
            }
            return true
        }
    })

    init {
        scaleType = ScaleType.MATRIX
        contentDescription = "PDF 页面，双击或双指缩放"
        setBackgroundColor(0xffd5d8d6.toInt())
    }

    fun showBitmap(bitmap: Bitmap) {
        setImageBitmap(bitmap)
        fit()
    }

    override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
        super.onSizeChanged(w, h, oldw, oldh)
        fit()
    }

    private fun fit() {
        val d = drawable ?: return
        zoom = 1f
        val inset = context.dp(10) * 2
        val ratio = min((width - inset).coerceAtLeast(1).toFloat() / d.intrinsicWidth,
            (height - inset).coerceAtLeast(1).toFloat() / d.intrinsicHeight)
        transform.setScale(ratio, ratio)
        constrain()
    }

    private fun scale(target: Float, x: Float, y: Float) {
        val next = target.coerceIn(1f, 5f)
        val factor = next / zoom
        zoom = next
        transform.postScale(factor, factor, x, y)
        constrain()
    }

    private fun constrain() {
        val d = drawable ?: return
        val box = RectF(0f, 0f, d.intrinsicWidth.toFloat(), d.intrinsicHeight.toFloat())
        transform.mapRect(box)
        fun delta(start: Float, size: Float, limit: Int) = when {
            size <= limit -> (limit - size) / 2f - start
            start > 0 -> -start
            start + size < limit -> limit - start - size
            else -> 0f
        }
        transform.postTranslate(delta(box.left, box.width(), width), delta(box.top, box.height(), height))
        imageMatrix = transform
    }

    override fun onTouchEvent(event: MotionEvent): Boolean {
        pinch.onTouchEvent(event)
        touch.onTouchEvent(event)
        return true
    }
}
