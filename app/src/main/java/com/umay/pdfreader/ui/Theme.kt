package com.umay.pdfreader.ui

import android.app.Activity
import android.content.Context
import android.graphics.Color
import android.graphics.drawable.GradientDrawable
import android.view.View
import android.widget.ProgressBar
import android.widget.TextView
import androidx.core.view.WindowCompat

/** Uygulamanın anlık renk paleti: gece/gündüz + neon vurgu rengi. */
data class UiTheme(
    val dark: Boolean,
    val mode: String,
    val accentId: String,
    val bgTop: Int,
    val bgBottom: Int,
    val surface: Int,
    val surfaceSoft: Int,
    val line: Int,
    val text: Int,
    val dim: Int,
    val accent: Int,
    val accentSoft: Int,
    val onAccent: Int
) {
    val signature: String get() = "$mode:$accentId"
}

object ThemeManager {
    const val PREFS = "listenbook_theme"
    const val KEY_MODE = "mode"
    const val KEY_ACCENT = "accent"

    const val MODE_DARK = "dark"
    const val MODE_LIGHT = "light"

    const val ACCENT_ORANGE = "orange"
    const val ACCENT_GREEN = "green"
    const val ACCENT_BLUE = "blue"
    const val ACCENT_GOLD = "gold"

    fun mode(context: Context): String =
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getString(KEY_MODE, MODE_DARK) ?: MODE_DARK

    fun accentId(context: Context): String =
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getString(KEY_ACCENT, ACCENT_ORANGE) ?: ACCENT_ORANGE

    fun setMode(context: Context, mode: String) {
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().putString(KEY_MODE, mode).apply()
    }

    fun setAccent(context: Context, accent: String) {
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().putString(KEY_ACCENT, accent).apply()
    }

    fun theme(context: Context): UiTheme {
        val dark = mode(context) != MODE_LIGHT
        val accentId = accentId(context)
        val accent: Int
        val accentSoft: Int
        val onAccent: Int
        if (dark) {
            accent = when (accentId) {
                ACCENT_GREEN -> Color.parseColor("#2DFF8C")
                ACCENT_BLUE -> Color.parseColor("#22C4FF")
                ACCENT_GOLD -> Color.parseColor("#E2C17C")
                else -> Color.parseColor("#FF8A1F")
            }
            accentSoft = Color.argb(38, Color.red(accent), Color.green(accent), Color.blue(accent))
            onAccent = Color.parseColor("#04101F")
        } else {
            accent = when (accentId) {
                ACCENT_GREEN -> Color.parseColor("#008A52")
                ACCENT_BLUE -> Color.parseColor("#006FC4")
                ACCENT_GOLD -> Color.parseColor("#9C7118")
                else -> Color.parseColor("#D95800")
            }
            accentSoft = Color.argb(30, Color.red(accent), Color.green(accent), Color.blue(accent))
            onAccent = Color.WHITE
        }
        return if (dark) {
            UiTheme(
                dark = true,
                mode = MODE_DARK,
                accentId = accentId,
                bgTop = Color.parseColor("#050A16"),
                bgBottom = Color.parseColor("#0B1A38"),
                surface = Color.parseColor("#0F1D38"),
                surfaceSoft = Color.parseColor("#16294C"),
                line = Color.parseColor("#2B4573"),
                text = Color.parseColor("#F4F8FF"),
                dim = Color.parseColor("#A0B4D4"),
                accent = accent,
                accentSoft = accentSoft,
                onAccent = onAccent
            )
        } else {
            UiTheme(
                dark = false,
                mode = MODE_LIGHT,
                accentId = accentId,
                bgTop = Color.parseColor("#F7FAFF"),
                bgBottom = Color.parseColor("#E4ECF9"),
                surface = Color.parseColor("#FFFFFF"),
                surfaceSoft = Color.parseColor("#EDF3FC"),
                line = Color.parseColor("#C6D4EA"),
                text = Color.parseColor("#0A1730"),
                dim = Color.parseColor("#536480"),
                accent = accent,
                accentSoft = accentSoft,
                onAccent = onAccent
            )
        }
    }

    fun accentColor(context: Context, id: String): Int {
        val dark = mode(context) != MODE_LIGHT
        return if (dark) {
            when (id) {
                ACCENT_GREEN -> Color.parseColor("#2DFF8C")
                ACCENT_BLUE -> Color.parseColor("#22C4FF")
                ACCENT_GOLD -> Color.parseColor("#E2C17C")
                else -> Color.parseColor("#FF8A1F")
            }
        } else {
            when (id) {
                ACCENT_GREEN -> Color.parseColor("#008A52")
                ACCENT_BLUE -> Color.parseColor("#006FC4")
                ACCENT_GOLD -> Color.parseColor("#9C7118")
                else -> Color.parseColor("#D95800")
            }
        }
    }
}

object Ui {
    fun dp(context: Context, value: Float): Int =
        (value * context.resources.displayMetrics.density).toInt().coerceAtLeast(0)

    fun rounded(fill: Int, radiusPx: Float, strokeColor: Int? = null, strokePx: Int = 0): GradientDrawable =
        GradientDrawable().apply {
            shape = GradientDrawable.RECTANGLE
            setColor(fill)
            cornerRadius = radiusPx
            if (strokeColor != null && strokePx > 0) setStroke(strokePx, strokeColor)
        }

    fun appBackground(view: View, t: UiTheme) {
        view.background = GradientDrawable(
            GradientDrawable.Orientation.TL_BR,
            intArrayOf(t.bgTop, t.bgBottom)
        )
    }

    fun applySystemBars(activity: Activity, root: View, t: UiTheme) {
        WindowCompat.getInsetsController(activity.window, root).apply {
            isAppearanceLightStatusBars = !t.dark
            isAppearanceLightNavigationBars = !t.dark
        }
        runCatching { activity.window.navigationBarColor = t.bgBottom }
    }

    fun pill(view: View, t: UiTheme, fill: Int, radiusPx: Float = 1000f, stroke: Int? = null) {
        view.background = rounded(fill, radiusPx, stroke, if (stroke != null) dp(view.context, 1f) else 0)
    }

    fun text(view: TextView, color: Int) {
        view.setTextColor(color)
    }

    fun progressTint(pb: ProgressBar, color: Int) {
        runCatching { pb.progressTintList = android.content.res.ColorStateList.valueOf(color) }
        runCatching { pb.indeterminateTintList = android.content.res.ColorStateList.valueOf(color) }
    }
}
