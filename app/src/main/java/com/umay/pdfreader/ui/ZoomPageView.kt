package com.umay.pdfreader.ui

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Paint
import android.util.AttributeSet
import android.view.GestureDetector
import android.view.MotionEvent
import android.view.ScaleGestureDetector
import android.view.View
import kotlin.math.max
import kotlin.math.min

/** Tek PDF sayfasını gösterir; iki parmakla yakınlaştırma ve sürükleme destekler. */
class ZoomPageView @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null,
    defStyleAttr: Int = 0
) : View(context, attrs, defStyleAttr) {

    private var bitmap: Bitmap? = null
    private var baseScale = 1f
    private var zoom = 1f
    private var offsetX = 0f
    private var offsetY = 0f

    private val paint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)

    private val scaleDetector = ScaleGestureDetector(
        context,
        object : ScaleGestureDetector.SimpleOnScaleGestureListener() {
            override fun onScale(detector: ScaleGestureDetector): Boolean {
                val next = (zoom * detector.scaleFactor).coerceIn(1f, MAX_ZOOM)
                zoom = next
                if (zoom <= 1.001f) {
                    zoom = 1f
                    offsetX = 0f
                    offsetY = 0f
                }
                clampOffsets()
                invalidate()
                return true
            }
        }
    )

    private val gestureDetector = GestureDetector(
        context,
        object : GestureDetector.SimpleOnGestureListener() {
            override fun onDown(e: MotionEvent): Boolean = true

            override fun onScroll(e1: MotionEvent?, e2: MotionEvent, distanceX: Float, distanceY: Float): Boolean {
                if (zoom > 1.001f) {
                    offsetX -= distanceX
                    offsetY -= distanceY
                    clampOffsets()
                    invalidate()
                    return true
                }
                return false
            }

            override fun onDoubleTap(e: MotionEvent): Boolean {
                if (bitmap == null) return false
                zoom = if (zoom > 1.2f) 1f else 2.25f
                offsetX = 0f
                offsetY = 0f
                clampOffsets()
                invalidate()
                return true
            }
        }
    )

    init {
        isClickable = true
    }

    fun setPageBitmap(value: Bitmap?) {
        bitmap = value
        zoom = 1f
        offsetX = 0f
        offsetY = 0f
        computeBaseScale()
        invalidate()
    }

    override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
        super.onSizeChanged(w, h, oldw, oldh)
        computeBaseScale()
        clampOffsets()
    }

    private fun computeBaseScale() {
        val b = bitmap
        if (b == null || width <= 0 || height <= 0) {
            baseScale = 1f
            return
        }
        baseScale = min(width / b.width.toFloat(), height / b.height.toFloat())
    }

    private fun clampOffsets() {
        val b = bitmap ?: return
        val displayWidth = b.width * baseScale * zoom
        val displayHeight = b.height * baseScale * zoom
        val maxX = max(0f, (displayWidth - width) / 2f)
        val maxY = max(0f, (displayHeight - height) / 2f)
        offsetX = offsetX.coerceIn(-maxX, maxX)
        offsetY = offsetY.coerceIn(-maxY, maxY)
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        val b = bitmap ?: return
        if (baseScale <= 0f) return
        val scale = baseScale * zoom
        val drawWidth = b.width * scale
        val drawHeight = b.height * scale
        val left = (width - drawWidth) / 2f + offsetX
        val top = (height - drawHeight) / 2f + offsetY
        canvas.save()
        canvas.translate(left, top)
        canvas.scale(scale, scale)
        canvas.drawBitmap(b, 0f, 0f, paint)
        canvas.restore()
    }

    override fun onTouchEvent(event: MotionEvent): Boolean {
        scaleDetector.onTouchEvent(event)
        if (!scaleDetector.isInProgress) {
            gestureDetector.onTouchEvent(event)
        }
        if (event.actionMasked == MotionEvent.ACTION_UP) {
            performClick()
        }
        return true
    }

    override fun performClick(): Boolean {
        super.performClick()
        return true
    }

    private companion object {
        const val MAX_ZOOM = 5f
    }
}
