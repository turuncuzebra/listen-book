package com.umay.pdfreader.tts

import android.content.Context
import android.media.AudioAttributes
import android.media.AudioManager
import android.media.MediaPlayer
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.speech.tts.TextToSpeech
import android.speech.tts.UtteranceProgressListener
import android.speech.tts.Voice
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull
import java.io.File
import java.security.MessageDigest
import com.umay.pdfreader.data.ReadingPrefs
import java.util.Locale
import kotlin.math.roundToInt

/**
 * Kitap Dinle ses motoru.
 *  - "edge": ücretsiz çevrimiçi doğal ses (internet gerekir).
 *  - "builtin": cihazın Android TTS motoru (çevrimdışı çalışır).
 *  - "auto": internet varsa doğal ses, yoksa ya da hata olursa yerleşik ses.
 *
 * Üretilen doğal ses dosyaları `cache/tts/` altında saklanır. Sıradaki cümleler
 * [prefetch] ile arka planda hazırlanır; böylece okuma sırasında bekleme olmaz.
 */
class TtsManager(
    context: Context,
    private val onReady: (Boolean) -> Unit,
    private val onDone: (String) -> Unit,
    private val onError: (String?) -> Unit
) {
    private val appContext = context.applicationContext
    private val prefs = appContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
    private val main = Handler(Looper.getMainLooper())
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    private var builtin: TextToSpeech? = null
    @Volatile private var builtinReady = false
    private var edgeJob: Job? = null
    private var player: MediaPlayer? = null
    @Volatile private var stopped = false
    @Volatile private var currentId: String? = null
    @Volatile private var currentText: String = ""
    private var watchdog: Runnable? = null

    // Ön hazırlık kuyruğu (yalnız doğal ses / Edge).
    private val prefetchLock = Any()
    private val prefetchQueue = ArrayDeque<String>()
    private var prefetchActive: String? = null
    private var prefetchJob: Job? = null

    @Volatile var rate: Float = prefs.getFloat(KEY_RATE, 1.0f)
        private set
    @Volatile var pitch: Float = prefs.getFloat(KEY_PITCH, 1.0f)
        private set
    @Volatile var voiceMode: String = prefs.getString(KEY_VOICE, "female") ?: "female"
        private set
    @Volatile var engineMode: String = prefs.getString(KEY_ENGINE, "auto") ?: "auto"
        private set
    @Volatile private var pronRaw: String = prefs.getString(KEY_PRON, "") ?: ""
    private var equalizer: android.media.audiofx.Equalizer? = null
    @Volatile private var eqEnabled: Boolean = prefs.getBoolean(KEY_EQ_ON, false)
    @Volatile private var eqLow: Float = prefs.getFloat(KEY_EQ_LOW, 0f)
    @Volatile private var eqMid: Float = prefs.getFloat(KEY_EQ_MID, 0f)
    @Volatile private var eqHigh: Float = prefs.getFloat(KEY_EQ_HIGH, 0f)

    init {
        try {
            builtin = TextToSpeech(appContext) { status ->
                main.post {
                    builtinReady = status == TextToSpeech.SUCCESS
                    if (builtinReady) configureBuiltin()
                    onReady(builtinReady)
                }
            }
        } catch (_: Throwable) {
            builtinReady = false
            main.post { onReady(false) }
        }
        scope.launch { pruneCache() }
    }

    private fun configureBuiltin() {
        val t = builtin ?: return
        try {
            t.setOnUtteranceProgressListener(object : UtteranceProgressListener() {
                override fun onStart(utteranceId: String?) {
                    main.post {
                        if (!stopped && utteranceId != null && utteranceId == currentId) {
                            // Konuşma başladı: zamanlayıcıyı konuşma süresine göre yenile.
                            armWatchdog(utteranceId, 8_000L + speechWaitMs(currentText.length))
                        }
                    }
                }

                override fun onDone(utteranceId: String?) {
                    main.post {
                        cancelWatchdog()
                        if (!stopped && utteranceId != null && utteranceId == currentId) onDone(utteranceId)
                    }
                }

                @Deprecated("Deprecated in Java")
                override fun onError(utteranceId: String?) {
                    main.post { failBuiltin(utteranceId) }
                }

                override fun onError(utteranceId: String?, errorCode: Int) {
                    main.post { failBuiltin(utteranceId) }
                }
            })
        } catch (_: Throwable) { }
    }

    private fun failBuiltin(utteranceId: String?) {
        cancelWatchdog()
        if (!stopped && utteranceId != null && utteranceId == currentId) onError(utteranceId)
    }

    fun isReady(): Boolean = builtinReady || edgeAllowed()

    fun isEdgeAllowed(): Boolean = edgeAllowed()

    private fun edgeAllowed(): Boolean = engineMode != "builtin" && hasNetwork()

    private fun hasNetwork(): Boolean = try {
        val cm = appContext.getSystemService(Context.CONNECTIVITY_SERVICE) as android.net.ConnectivityManager
        val caps = cm.getNetworkCapabilities(cm.activeNetwork)
        caps != null && caps.hasCapability(android.net.NetworkCapabilities.NET_CAPABILITY_INTERNET)
    } catch (_: Throwable) {
        true
    }

    fun setRate(value: Float) {
        val next = value.coerceIn(0.5f, 2.5f)
        if (next != rate) cancelPrefetch()
        rate = next
        prefs.edit().putFloat(KEY_RATE, rate).apply()
        runCatching { builtin?.setSpeechRate(rate) }
    }

    fun setPitch(value: Float) {
        val next = value.coerceIn(0.5f, 2.0f)
        if (next != pitch) cancelPrefetch()
        pitch = next
        prefs.edit().putFloat(KEY_PITCH, pitch).apply()
        runCatching { builtin?.setPitch(pitch) }
    }

    /** 3 bantlı gerçek ses ekolayzırı (bas/orta/tiz -100..+100), çalan sese anında uygulanır. */
    fun setEqualizer(on: Boolean, low: Float, mid: Float, high: Float) {
        eqEnabled = on
        eqLow = low.coerceIn(-100f, 100f)
        eqMid = mid.coerceIn(-100f, 100f)
        eqHigh = high.coerceIn(-100f, 100f)
        prefs.edit()
            .putBoolean(KEY_EQ_ON, eqEnabled)
            .putFloat(KEY_EQ_LOW, eqLow)
            .putFloat(KEY_EQ_MID, eqMid)
            .putFloat(KEY_EQ_HIGH, eqHigh)
            .apply()
        player?.let { attachEqualizer(it) }
    }

    private fun attachEqualizer(mp: MediaPlayer) {
        releaseEqualizer()
        if (!eqEnabled) return
        try {
            val eq = android.media.audiofx.Equalizer(0, mp.audioSessionId)
            val minLevel = eq.bandLevelRange[0].toInt()
            val maxLevel = eq.bandLevelRange[1].toInt()
            fun setFreq(freqHz: Int, gain: Float) {
                val target = freqHz.toLong() * 1000L
                var bestBand = 0.toShort()
                var bestDelta = Long.MAX_VALUE
                for (b in 0 until eq.numberOfBands.toInt()) {
                    val cf = eq.getCenterFreq(b.toShort()).toLong()
                    val delta = Math.abs(cf - target)
                    if (delta < bestDelta) {
                        bestDelta = delta
                        bestBand = b.toShort()
                    }
                }
                val level = (gain / 100f * maxLevel).toInt().coerceIn(minLevel, maxLevel).toShort()
                eq.setBandLevel(bestBand, level)
            }
            setFreq(100, eqLow)
            setFreq(1000, eqMid)
            setFreq(8000, eqHigh)
            eq.enabled = true
            equalizer = eq
        } catch (_: Throwable) {
            releaseEqualizer()
        }
    }

    private fun releaseEqualizer() {
        try {
            equalizer?.enabled = false
            equalizer?.release()
        } catch (_: Throwable) { }
        equalizer = null
    }

    fun setVoiceMode(mode: String) {
        if (mode != voiceMode) cancelPrefetch()
        voiceMode = mode
        prefs.edit().putString(KEY_VOICE, mode).apply()
    }

    fun setEngineMode(mode: String) {
        if (mode != engineMode) cancelPrefetch()
        engineMode = mode
        prefs.edit().putString(KEY_ENGINE, mode).apply()
    }

    // ── Okuma ────────────────────────────────────────────────

    /** Metni okur; bitince onDone(id), hata olursa onError(id) çağrılır. */
    fun speak(text: String, utteranceId: String) {
        stopInternalPlayer()
        stopped = false
        currentId = utteranceId
        val clean = applyPron(text.trim())
        currentText = clean
        if (clean.isEmpty()) {
            main.post { if (currentId == utteranceId) onDone(utteranceId) }
            return
        }
        val lang = ReadingPrefs.bookLanguage(appContext)
        if (edgeAllowed()) {
            val voice = EdgeTts.voiceFor(voiceMode, clean, lang)
            val ratePct = ratePercent(rate)
            val pitchNow = pitch
            val cached = cacheFile(clean, voice, ratePct, pitchNow)
            if (cached.exists() && cached.length() > 0L) {
                // Hazır ses: beklemeden çal.
                synchronized(prefetchLock) { prefetchQueue.remove(clean) }
                touch(cached)
                playMp3(cached, utteranceId)
                return
            }
            edgeJob?.cancel()
            synchronized(prefetchLock) { prefetchQueue.remove(clean) }
            edgeJob = scope.launch {
                try {
                    val temp = File(cacheDir(), ".tmp_${System.nanoTime()}.mp3")
                    val ok = withTimeoutOrNull(SYNTH_TIMEOUT_MS) {
                        EdgeTts.synthesize(
                            text = clean,
                            voice = voice,
                            ratePct = ratePct,
                            pitchRatio = pitchNow,
                            outFile = temp
                        )
                        true
                    } ?: false
                    if (!ok) {
                        temp.delete()
                        throw IllegalStateException("Ses üretilemedi")
                    }
                    val playable = storeInCache(temp, cached)
                    main.post {
                        if (stopped || currentId != utteranceId) {
                            if (playable != cached) playable.delete()
                            return@post
                        }
                        playMp3(playable, utteranceId)
                    }
                } catch (_: Throwable) {
                    main.post {
                        if (!stopped && currentId == utteranceId) speakBuiltin(clean, utteranceId)
                    }
                }
            }
        } else {
            speakBuiltin(clean, utteranceId)
        }
    }

    private fun speakBuiltin(text: String, utteranceId: String) {
        val t = builtin
        if (!builtinReady || t == null) {
            main.post { if (!stopped && currentId == utteranceId) onError(utteranceId) }
            return
        }
        try {
            val arabic = EdgeTts.arabicRatio(text) >= 0.15
            val prefLang = ReadingPrefs.bookLanguage(appContext)
            val langCode = if (arabic) "ar" else EdgeTts.detectLanguage(text, prefLang)
            val locale = EdgeTts.localeFor(langCode)
            if (t.isLanguageAvailable(locale) >= TextToSpeech.LANG_AVAILABLE) {
                t.language = locale
                pickSystemVoice(t, locale, arabic)?.let { runCatching { t.voice = it } }
            } else {
                val tr = Locale("tr", "TR")
                if (t.isLanguageAvailable(tr) >= TextToSpeech.LANG_AVAILABLE) t.language = tr
            }
            t.setSpeechRate(rate)
            t.setPitch(pitch)
            armWatchdog(utteranceId, 20_000L + speechWaitMs(text.length))
            val params = Bundle().apply {
                putInt(TextToSpeech.Engine.KEY_PARAM_STREAM, AudioManager.STREAM_MUSIC)
                putFloat(TextToSpeech.Engine.KEY_PARAM_VOLUME, 1.0f)
            }
            t.speak(text, TextToSpeech.QUEUE_FLUSH, params, utteranceId)
        } catch (_: Throwable) {
            main.post { if (!stopped && currentId == utteranceId) onError(utteranceId) }
        }
    }

    private fun pickSystemVoice(t: TextToSpeech, locale: Locale, arabic: Boolean): Voice? {
        return try {
            val pool = t.voices.orEmpty().filter {
                it.locale.language.equals(locale.language, true) && !it.isNetworkConnectionRequired
            }
            if (pool.isEmpty()) return null
            val wantMale = voiceMode == "male" || voiceMode == "ar_male"
            val byGender = pool.firstOrNull { v ->
                val n = v.name.lowercase(Locale.ROOT)
                if (wantMale) n.contains("male") && !n.contains("female")
                else n.contains("female") || n.contains("#f")
            }
            byGender ?: pool.firstOrNull()
        } catch (_: Throwable) {
            null
        }
    }

    private fun speechAttrs(): AudioAttributes = AudioAttributes.Builder()
        .setUsage(AudioAttributes.USAGE_MEDIA)
        .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH)
        .build()

    private fun playMp3(file: File, utteranceId: String) {
        try {
            stopInternalPlayer()
            val mp = MediaPlayer()
            player = mp
            mp.setAudioAttributes(speechAttrs())
            mp.setDataSource(file.absolutePath)
            mp.setOnCompletionListener { completed ->
                if (player !== completed) {
                    runCatching { completed.release() }
                    return@setOnCompletionListener
                }
                cancelWatchdog()
                runCatching { completed.release() }
                if (player === completed) player = null
                touch(file)
                if (!stopped && currentId == utteranceId) onDone(utteranceId)
            }
            mp.setOnErrorListener { failed, _, _ ->
                if (player === failed) {
                    cancelWatchdog()
                    runCatching { failed.release() }
                    player = null
                    releaseEqualizer()
                    // Bozuk/eksik önbellek dosyası bir daha kullanılmasın.
                    runCatching { file.delete() }
                    if (!stopped && currentId == utteranceId) {
                        val t = builtin
                        if (builtinReady && t != null) {
                            speakBuiltin(currentText, utteranceId)
                        } else {
                            onError(utteranceId)
                        }
                    }
                } else {
                    runCatching { failed.release() }
                }
                true
            }
            armWatchdog(utteranceId, 20_000L)
            mp.prepareAsync()
            mp.setOnPreparedListener { ready ->
                if (player !== ready) {
                    runCatching { ready.release() }
                    return@setOnPreparedListener
                }
                if (stopped || currentId != utteranceId) {
                    runCatching { ready.release() }
                    if (player === ready) player = null
                    return@setOnPreparedListener
                }
                try {
                    attachEqualizer(ready)
                    ready.start()
                    // Zamanlayıcı sesin gerçek süresine göre: uzun cümleler yarıda kesilmez.
                    val duration = ready.duration
                    val wait = if (duration > 0) duration.toLong() + 15_000L else 120_000L
                    armWatchdog(utteranceId, wait)
                } catch (_: Throwable) {
                    runCatching { ready.release() }
                    if (player === ready) player = null
                    if (!stopped && currentId == utteranceId) onError(utteranceId)
                }
            }
        } catch (_: Throwable) {
            if (!stopped && currentId == utteranceId) {
                val t = builtin
                if (builtinReady && t != null) speakBuiltin(currentText, utteranceId) else onError(utteranceId)
            }
        }
    }

    private fun armWatchdog(utteranceId: String, waitMs: Long) {
        cancelWatchdog()
        val wait = waitMs.coerceAtLeast(5_000L)
        val r = Runnable {
            if (!stopped && currentId == utteranceId) {
                stopInternalPlayer()
                runCatching { builtin?.stop() }
                onError(utteranceId)
            }
        }
        watchdog = r
        main.postDelayed(r, wait)
    }

    private fun cancelWatchdog() {
        watchdog?.let { main.removeCallbacks(it) }
        watchdog = null
    }

    /** Yerleşik ses için uzun cümlelerde konuşma süresi tahmini (ms). */
    private fun speechWaitMs(textLength: Int): Long =
        (textLength * 160L / rate.coerceAtLeast(0.5f)).toLong()

    private fun stopInternalPlayer() {
        edgeJob?.cancel()
        edgeJob = null
        releaseEqualizer()
        val p = player
        player = null
        if (p != null) {
            runCatching { p.stop() }
            runCatching { p.release() }
        }
    }

    /** Çalan sesi durdurur. */
    fun stop() {
        stopped = true
        currentId = null
        cancelWatchdog()
        stopInternalPlayer()
        runCatching { builtin?.stop() }
    }

    fun shutdown() {
        stop()
        cancelPrefetch()
        runCatching { builtin?.shutdown() }
        builtin = null
        builtinReady = false
        runCatching { scope.cancel() }
    }

    // ── Ön hazırlık (doğal ses) ──────────────────────────────

    /**
     * Sıradaki cümleleri arka planda sese çevirir. Liste her çağrıda en güncel
     * pencereyle değiştirilir; zaten hazır olanlar atlanır.
     */
    fun prefetch(texts: List<String>) {
        if (!edgeAllowed()) {
            cancelPrefetch()
            return
        }
        val wanted = texts.map { applyPron(it.trim()) }.filter { it.isNotEmpty() }.distinct().take(MAX_PREFETCH_ITEMS)
        if (wanted.isEmpty()) return
        val voiceNow = voiceMode
        val langNow = ReadingPrefs.bookLanguage(appContext)
        val rateNow = rate
        val pitchNow = pitch
        val ratePct = ratePercent(rateNow)
        synchronized(prefetchLock) {
            val fresh = ArrayList<String>()
            for (t in wanted) {
                val f = cacheFile(t, EdgeTts.voiceFor(voiceNow, t, langNow), ratePct, pitchNow)
                if (f.exists() && f.length() > 0L) continue
                if (t == prefetchActive) continue
                fresh.add(t)
            }
            prefetchQueue.clear()
            prefetchQueue.addAll(fresh)
            if (prefetchQueue.isNotEmpty() && prefetchJob?.isActive != true) {
                prefetchJob = scope.launch { runPrefetchLoop(voiceNow, langNow, ratePct, pitchNow) }
            }
        }
    }

    private fun applyPron(text: String): String = applyPairs(pronRaw, text)

    /** Kuyrukta bekleyen ya da hazırlanmakta olan ses var mı? */
    fun hasPrefetchWork(): Boolean = synchronized(prefetchLock) {
        prefetchActive != null || prefetchQueue.isNotEmpty() || prefetchJob?.isActive == true
    }

    fun cancelPrefetch() {
        synchronized(prefetchLock) {
            prefetchQueue.clear()
            prefetchJob?.cancel()
            prefetchJob = null
            prefetchActive = null
        }
    }

    private suspend fun runPrefetchLoop(voice: String, lang: String, ratePct: Int, pitchNow: Float) {
        while (true) {
            val text = synchronized(prefetchLock) {
                if (prefetchQueue.isEmpty() || !edgeAllowed()) {
                    prefetchQueue.clear()
                    prefetchActive = null
                    return@synchronized ""
                }
                val next = prefetchQueue.removeFirst()
                prefetchActive = next
                next
            }
            if (text.isEmpty()) break
            try {
                val target = cacheFile(text, EdgeTts.voiceFor(voice, text, lang), ratePct, pitchNow)
                if (!(target.exists() && target.length() > 0L)) {
                    val temp = File(cacheDir(), ".tmp_${System.nanoTime()}.mp3")
                    val done = withTimeoutOrNull(SYNTH_TIMEOUT_MS) {
                        EdgeTts.synthesize(
                            text = text,
                            voice = EdgeTts.voiceFor(voice, text, lang),
                            ratePct = ratePct,
                            pitchRatio = pitchNow,
                            outFile = temp
                        )
                        true
                    } ?: false
                    if (done && temp.exists() && temp.length() > 0L) {
                        val stored = storeInCache(temp, target)
                        touch(stored)
                    } else {
                        runCatching { temp.delete() }
                    }
                }
            } catch (_: Throwable) {
                // Ön hazırlık başarısız olursa okuma anında yeniden denenir.
            } finally {
                synchronized(prefetchLock) { prefetchActive = null }
            }
        }
        pruneCache()
    }

    // ── Önbellek ─────────────────────────────────────────────

    private fun ratePercent(value: Float): Int =
        ((value - 1f) * 100f).roundToInt().coerceIn(-50, 100)

    private fun cacheDir(): File {
        val dir = File(appContext.cacheDir, "tts")
        dir.mkdirs()
        return dir
    }

    private fun cacheFile(text: String, voice: String, ratePct: Int, pitchNow: Float): File {
        val raw = "v2|$voice|$ratePct|${String.format(Locale.US, "%.2f", pitchNow)}|$text"
        val digest = MessageDigest.getInstance("SHA-1").digest(raw.toByteArray(Charsets.UTF_8))
        val hex = digest.joinToString("") { String.format(Locale.US, "%02x", it) }.take(32)
        return File(cacheDir(), "$hex.mp3")
    }

    /** Geçici dosyayı önbelleğe taşır; taşınamazsa geçici dosyayı döndürür. */
    private fun storeInCache(temp: File, target: File): File {
        return try {
            if (target.exists()) target.delete()
            if (temp.renameTo(target)) {
                target
            } else {
                temp.copyTo(target, overwrite = true)
                runCatching { temp.delete() }
                target
            }
        } catch (_: Throwable) {
            temp
        }
    }

    private fun touch(file: File) {
        runCatching { file.setLastModified(System.currentTimeMillis()) }
    }

    private fun pruneCache() {
        try {
            val dir = cacheDir()
            val now = System.currentTimeMillis()
            val files = dir.listFiles()?.filter { it.isFile } ?: return
            for (f in files) {
                if (f.name.startsWith(".tmp_") && now - f.lastModified() > 60 * 60 * 1000L) {
                    runCatching { f.delete() }
                }
            }
            val cached = files.filter { it.name.endsWith(".mp3") && !it.name.startsWith(".") }
            var total = cached.sumOf { it.length() }
            if (total <= MAX_CACHE_BYTES) return
            for (f in cached.sortedBy { it.lastModified() }) {
                if (total <= MAX_CACHE_BYTES * 3 / 4) break
                val len = f.length()
                if (runCatching { f.delete() }.getOrDefault(false)) total -= len
            }
        } catch (_: Throwable) { }
    }

    companion object {
        private const val PREFS = "listenbook_tts"
        private const val KEY_RATE = "rate"
        private const val KEY_PITCH = "pitch"
        private const val KEY_VOICE = "voice"
        private const val KEY_ENGINE = "engine"
        private const val KEY_PRON = "pron"
        private const val KEY_EQ_ON = "eq_on"
        private const val KEY_EQ_LOW = "eq_low"
        private const val KEY_EQ_MID = "eq_mid"
        private const val KEY_EQ_HIGH = "eq_high"
        private const val SYNTH_TIMEOUT_MS = 45_000L
        private const val MAX_PREFETCH_ITEMS = 8
        private const val MAX_CACHE_BYTES = 80L * 1024L * 1024L

        fun rate(context: Context): Float =
            context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getFloat(KEY_RATE, 1.0f)

        fun saveRate(context: Context, value: Float) {
            context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit()
                .putFloat(KEY_RATE, value.coerceIn(0.5f, 2.5f)).apply()
        }

        fun saveVoice(context: Context, mode: String) {
            context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit()
                .putString(KEY_VOICE, mode).apply()
        }

        fun saveEngine(context: Context, mode: String) {
            context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit()
                .putString(KEY_ENGINE, mode).apply()
        }

        fun voice(context: Context): String =
            context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getString(KEY_VOICE, "female") ?: "female"

        fun engine(context: Context): String =
            context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getString(KEY_ENGINE, "auto") ?: "auto"

        /** "yanlış=doğru" satırlarından oluşan telaffuz sözlüğü (ham metin). */
        fun pronunciation(context: Context): String =
            context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getString(KEY_PRON, "") ?: ""

        fun savePronunciation(context: Context, raw: String) {
            context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit()
                .putString(KEY_PRON, raw).apply()
        }

        fun applyPronunciation(context: Context, text: String): String =
            applyPairs(pronunciation(context), text)

        fun saveEqualizer(context: Context, on: Boolean, low: Float, mid: Float, high: Float) {
            context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit()
                .putBoolean(KEY_EQ_ON, on)
                .putFloat(KEY_EQ_LOW, low.coerceIn(-100f, 100f))
                .putFloat(KEY_EQ_MID, mid.coerceIn(-100f, 100f))
                .putFloat(KEY_EQ_HIGH, high.coerceIn(-100f, 100f))
                .apply()
        }

        fun eqEnabled(context: Context): Boolean =
            context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getBoolean(KEY_EQ_ON, false)

        fun eqLow(context: Context): Float =
            context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getFloat(KEY_EQ_LOW, 0f)

        fun eqMid(context: Context): Float =
            context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getFloat(KEY_EQ_MID, 0f)

        fun eqHigh(context: Context): Float =
            context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getFloat(KEY_EQ_HIGH, 0f)

        internal fun applyPairs(raw: String, text: String): String {
            if (raw.isBlank() || text.isEmpty()) return text
            var out = text
            for (line in raw.split('\n')) {
                val i = line.indexOf('=')
                if (i <= 0) continue
                val from = line.substring(0, i).trim()
                val to = line.substring(i + 1).trim()
                if (from.isEmpty()) continue
                out = out.replace(from, to, ignoreCase = true)
            }
            return out
        }
    }
}
