package com.umay.pdfreader.ui

import android.animation.ValueAnimator
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.ColorFilter
import android.graphics.Paint
import android.graphics.Path
import android.graphics.PathMeasure
import android.graphics.PixelFormat
import android.graphics.Rect
import android.graphics.RectF
import android.graphics.drawable.Drawable
import android.view.animation.LinearInterpolator

/**
 * Kart çerçevesi: sabit ince kenarlık + çevrede periyodik dolaşan ışıklı parlama.
 * View.foreground olarak kullanılır; çizilirken animasyon kendiliğinden başlar.
 */
class GlowBorderDrawable(
    private var accent: Int,
    private var line: Int,
    private val strokeDp: Float = 1.4f
) : Drawable() {

    private var phase = 0f
    private var animator: ValueAnimator? = null
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val glowPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val path = Path()
    private val segPath = Path()
    private val measure = PathMeasure()
    private val pos = FloatArray(2)
    private val tan = FloatArray(2)
    private val rect = RectF()

    /** dp → px ölçeği (Activity'de resources.displayMetrics.density verilir). */
    var scale: Float = 2.5f

    fun setColors(accent: Int, line: Int) {
        this.accent = accent
        this.line = line
        invalidateSelf()
    }

    private fun ensureAnim() {
        if (animator?.isStarted == true) return
        animator = ValueAnimator.ofFloat(0f, 1f).apply {
            duration = 3200L
            repeatCount = ValueAnimator.INFINITE
            interpolator = LinearInterpolator()
            addUpdateListener {
                phase = it.animatedValue as Float
                invalidateSelf()
            }
            start()
        }
    }

    override fun draw(canvas: Canvas) {
        if (bounds.isEmpty) return
        ensureAnim()
        val r = 22f * scale
        rect.set(bounds.left + 1f, bounds.top + 1f, bounds.right - 1f, bounds.bottom - 1f)
        path.reset()
        path.addRoundRect(rect, r, r, Path.Direction.CW)
        measure.setPath(path, false)
        val len = measure.length
        if (len <= 0f) return

        // Sabit çerçeve
        paint.style = Paint.Style.STROKE
        paint.strokeWidth = strokeDp * scale * 0.6f
        paint.color = line
        canvas.drawPath(path, paint)

        // Dolaşan ışık: kuyruklu parlama
        val seg = len * 0.14f
        val head = phase * len
        val steps = 10
        glowPaint.style = Paint.Style.STROKE
        glowPaint.strokeCap = Paint.Cap.ROUND
        for (i in 0 until steps) {
            val t = i / (steps - 1f)
            val start = head - seg * t
            val s = ((start % len) + len) % len
            val e = s + seg / steps * 1.15f
            val a = (150 * (1f - t) + 20).toInt().coerceIn(0, 255)
            glowPaint.color = Color.argb(a, Color.red(accent), Color.green(accent), Color.blue(accent))
            glowPaint.strokeWidth = strokeDp * scale * (1.7f - 0.7f * t)
            measure.getPosTan(s, pos, tan)
            segPath.reset()
            segPath.moveTo(pos[0], pos[1])
            if (e <= len && s < e) {
                measure.getPosTan(e, pos, tan)
                segPath.lineTo(pos[0], pos[1])
            }
            canvas.drawPath(segPath, glowPaint)
        }
        // Tepe parlak noktası
        val hs = ((head % len) + len) % len
        measure.getPosTan(hs, pos, tan)
        glowPaint.color = Color.argb(235, 255, 255, 255)
        glowPaint.strokeWidth = strokeDp * scale * 0.8f
        canvas.drawPoint(pos[0], pos[1], glowPaint)
    }

    override fun setAlpha(alpha: Int) {
        paint.alpha = alpha
        glowPaint.alpha = alpha
    }

    override fun setColorFilter(colorFilter: ColorFilter?) {
        paint.colorFilter = colorFilter
        glowPaint.colorFilter = colorFilter
    }

    @Deprecated("Deprecated in Java")
    override fun getOpacity(): Int = PixelFormat.TRANSLUCENT
}
