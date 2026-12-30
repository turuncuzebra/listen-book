package com.umay.pdfreader.data

import android.content.Context
import org.json.JSONObject
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale

/** Okuma istatistikleri: dinlenen süre, bitirilen sayfa, günlük seri. */
object ReadingStats {
    private const val PREFS = "listenbook_stats"
    private const val KEY_TOTAL_SEC = "total_sec"
    private const val KEY_PAGES = "pages"
    private const val KEY_DAILY = "daily"

    private fun prefs(context: Context) =
        context.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    private const val KEY_BOOK = "book_sec"

    @Synchronized
    fun addBookListening(context: Context, bookId: String, seconds: Long) {
        if (seconds <= 0 || bookId.isBlank()) return
        val p = prefs(context)
        val o = try { JSONObject(p.getString(KEY_BOOK, "{}") ?: "{}") } catch (_: Throwable) { JSONObject() }
        o.put(bookId, o.optLong(bookId, 0L) + seconds)
        p.edit().putString(KEY_BOOK, o.toString()).apply()
    }

    fun bookSeconds(context: Context, bookId: String): Long {
        val raw = prefs(context).getString(KEY_BOOK, "{}") ?: "{}"
        return try { JSONObject(raw).optLong(bookId, 0L) } catch (_: Throwable) { 0L }
    }

    private fun dayKey(offsetDays: Int = 0): String {
        val cal = Calendar.getInstance()
        cal.add(Calendar.DAY_OF_YEAR, offsetDays)
        return SimpleDateFormat("yyyy-MM-dd", Locale.US).format(Date(cal.timeInMillis))
    }

    @Synchronized
    fun addListening(context: Context, seconds: Long) {
        if (seconds <= 0) return
        val p = prefs(context)
        val total = p.getLong(KEY_TOTAL_SEC, 0L) + seconds
        val daily = loadDaily(p)
        val today = dayKey()
        daily[today] = (daily[today] ?: 0L) + seconds
        p.edit()
            .putLong(KEY_TOTAL_SEC, total)
            .putString(KEY_DAILY, JSONObject(daily.mapValues { it.value }).toString())
            .apply()
    }

    @Synchronized
    fun addPage(context: Context) {
        val p = prefs(context)
        p.edit().putLong(KEY_PAGES, p.getLong(KEY_PAGES, 0L) + 1L).apply()
    }

    fun todaySeconds(context: Context): Long = loadDaily(prefs(context))[dayKey()] ?: 0L

    fun totalSeconds(context: Context): Long = prefs(context).getLong(KEY_TOTAL_SEC, 0L)

    fun totalPages(context: Context): Long = prefs(context).getLong(KEY_PAGES, 0L)

    /** Bugünden geriye doğru kaç gün üst üste okundu (bugün okunmadıysa dünden sayar). */
    fun streakDays(context: Context): Int {
        val daily = loadDaily(prefs(context))
        var offset = 0
        if ((daily[dayKey(0)] ?: 0L) <= 0L) offset = -1
        var streak = 0
        while (true) {
            val v = daily[dayKey(offset)] ?: 0L
            if (v <= 0L) break
            streak++
            offset--
        }
        return streak
    }

    private fun loadDaily(p: android.content.SharedPreferences): MutableMap<String, Long> {
        val out = HashMap<String, Long>()
        try {
            val o = JSONObject(p.getString(KEY_DAILY, "{}") ?: "{}")
            for (k in o.keys()) out[k] = o.optLong(k, 0L)
        } catch (_: Throwable) { }
        return out
    }
}

/** Okuma ekstraları tercihleri. */
object ReadingPrefs {
    private const val PREFS = "listenbook_reading"
    private const val KEY_SKIP_ARABIC = "skip_arabic"
    private const val KEY_AUTONEXT = "auto_next"
    private const val KEY_FONT_SCALE = "font_scale"
    private const val KEY_LANG = "book_lang"
    private const val KEY_GEMINI = "gemini_key"

    private fun prefs(context: Context) =
        context.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    fun skipArabic(context: Context): Boolean = prefs(context).getBoolean(KEY_SKIP_ARABIC, true)

    fun setSkipArabic(context: Context, value: Boolean) =
        prefs(context).edit().putBoolean(KEY_SKIP_ARABIC, value).apply()

    fun autoNext(context: Context): Boolean = prefs(context).getBoolean(KEY_AUTONEXT, true)

    fun setAutoNext(context: Context, value: Boolean) =
        prefs(context).edit().putBoolean(KEY_AUTONEXT, value).apply()

    fun fontScale(context: Context): Float = prefs(context).getFloat(KEY_FONT_SCALE, 1.0f).coerceIn(0.8f, 1.8f)

    fun setFontScale(context: Context, value: Float) =
        prefs(context).edit().putFloat(KEY_FONT_SCALE, value.coerceIn(0.8f, 1.8f)).apply()

    /** Okunacak kitabın dili: "auto" veya dil kodu (tr, en, ar, ru, zh, ja, es, fr, de, pt). */
    fun bookLanguage(context: Context): String = prefs(context).getString(KEY_LANG, "tr") ?: "tr"

    fun setBookLanguage(context: Context, code: String) =
        prefs(context).edit().putString(KEY_LANG, code).apply()

    /** Kullanıcının Gemini API anahtarı (AI özet için). */
    fun geminiKey(context: Context): String {
        val saved = prefs(context).getString(KEY_GEMINI, "") ?: ""
        return saved.ifBlank { com.umay.pdfreader.BuildConfig.GEMINI_KEY }
    }

    fun saveGeminiKey(context: Context, key: String) =
        prefs(context).edit().putString(KEY_GEMINI, key.trim()).apply()

}
