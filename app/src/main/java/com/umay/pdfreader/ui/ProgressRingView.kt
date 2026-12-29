package com.umay.pdfreader.ui

import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.Typeface
import android.util.AttributeSet
import android.view.View
import kotlin.math.min

/** Dairesel okuma yüzdesi rozeti: kapağın üzerinde "kaçta kaçı okundu" gösterir. */
class ProgressRingView @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null,
    defStyleAttr: Int = 0
) : View(context, attrs, defStyleAttr) {

    private var percent = 0
    private var accent = 0xFFFF8A1F.toInt()
    private var track = 0x55000000
    private var label = 0xFFFFFFFF.toInt()
    private val density = resources.displayMetrics.density

    private val trackPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = 3.2f * density
        strokeCap = Paint.Cap.ROUND
    }
    private val ringPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = 3.2f * density
        strokeCap = Paint.Cap.ROUND
    }
    private val discPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.FILL
        color = 0xE60A1730.toInt()
    }
    private val textPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        textAlign = Paint.Align.CENTER
        typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
    }
    private val rect = RectF()

    fun setPercent(value: Int) {
        val safe = value.coerceIn(0, 100)
        if (safe == percent) return
        percent = safe
        contentDescription = "%$safe okundu"
        invalidate()
    }

    fun setColors(accentColor: Int, trackColor: Int, textColor: Int) {
        accent = accentColor
        track = trackColor
        label = textColor
        invalidate()
    }

    private fun ringStroke(): Float = (min(width, height) * 0.085f).coerceAtLeast(2.2f * density)

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        val size = min(width, height).toFloat()
        if (size <= 0f) return
        val centerX = width / 2f
        val centerY = height / 2f
        val stroke = ringStroke()
        val radius = (size - stroke) / 2f - 1f * density
        canvas.drawCircle(centerX, centerY, radius - stroke * 0.2f, discPaint)

        rect.set(centerX - radius, centerY - radius, centerX + radius, centerY + radius)
        trackPaint.strokeWidth = stroke
        trackPaint.color = track
        ringPaint.strokeWidth = stroke
        ringPaint.color = accent

        canvas.drawArc(rect, -90f, 360f, false, trackPaint)
        if (percent > 0) {
            canvas.drawArc(rect, -90f, 360f * (percent.coerceIn(0, 100) / 100f), false, ringPaint)
        }

        val text = "%$percent"
        textPaint.color = label
        textPaint.textSize = radius * 0.78f
        val baseline = centerY - (textPaint.descent() + textPaint.ascent()) / 2f
        canvas.drawText(text, centerX, baseline, textPaint)
    }
}
