package com.umay.pdfreader.ui

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Shader
import android.util.AttributeSet
import android.view.View
import kotlin.math.abs
import kotlin.math.sin

/**
 * Konuşma sırasında canlı görünen ekolayzır çubukları.
 * [speaking] true iken ve [level] 0..1 (o an okunan cümlenin ilerlemesi) verilirken
 * sese eşlik eden ritmik bir görsel üretir; okuma duraklayınca çubuklar söner.
 */
class EqualizerView @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null
) : View(context, attrs) {

    private val barPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val capPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val bars = 22
    private var phase = 0f
    private var target = 0f
    private var amplitude = 0f
    private var speaking = false
    private var accent = Color.parseColor("#FF7A1A")
    private var speechProgress = 0f

    fun setAccent(color: Int) {
        accent = color
        capPaint.color = Color.WHITE
        invalidate()
    }

    fun setSpeaking(on: Boolean) {
        if (speaking == on) return
        speaking = on
        invalidate()
    }

    fun setSpeechProgress(p: Float) {
        speechProgress = p.coerceIn(0f, 1f)
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        val w = width.toFloat()
        val h = height.toFloat()
        if (w <= 0f || h <= 0f) return
        // Yumuşak yaklaşma: konuşurken yükselir, durunca söner.
        val targetAmp = if (speaking) 0.55f + 0.45f * abs(sin((speechProgress * 9f) + phase * 0.4f)) else 0f
        amplitude += (targetAmp - amplitude) * 0.18f
        phase += 0.16f

        val gap = w * 0.012f
        val barW = (w - gap * (bars + 1)) / bars
        val radius = barW / 2f
        val grad = LinearGradient(0f, h, 0f, 0f,
            intArrayOf(Color.argb(120, Color.red(accent), Color.green(accent), Color.blue(accent)), accent, Color.WHITE),
            floatArrayOf(0f, 0.55f, 1f), Shader.TileMode.CLAMP)
        barPaint.shader = grad
        for (i in 0 until bars) {
            val x = gap + i * (barW + gap) + barW / 2f
            // Dalga deseni: ortada yüksek, kenarlarda alçak + harmonikler
            val center = 1f - abs(i - bars / 2f) / (bars / 1.6f)
            val base = 0.16f + 0.10f * center
            val wave = abs(sin(phase * 0.9f + i * 0.55f)) * 0.5f +
                abs(sin(phase * 1.7f + i * 0.27f + speechProgress * 6f)) * 0.5f
            val level = (base + amplitude * wave * (0.35f + 0.65f * center)).coerceIn(0.04f, 1f)
            val bh = h * level
            val top = h - bh
            canvas.drawRoundRect(x - barW / 2f, top, x + barW / 2f, h, radius, radius, barPaint)
            // Tepe ışığı
            if (speaking && level > 0.35f) {
                capPaint.color = Color.argb(220, 255, 255, 255)
                canvas.drawCircle(x, top + radius * 0.3f, barW * 0.28f, capPaint)
            }
        }
        postInvalidateOnAnimation()
    }
}
