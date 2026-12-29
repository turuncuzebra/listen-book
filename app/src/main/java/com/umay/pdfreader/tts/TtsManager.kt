package com.umay.pdfreader.tts

import android.content.Context
import android.media.MediaPlayer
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
import java.io.File
import java.util.Locale
import kotlin.math.roundToInt

/**
 * Listen Book ses motoru.
 *  - "edge": ücretsiz çevrimiçi doğal ses (internet gerekir).
 *  - "builtin": cihazın Android TTS motoru (çevrimdışı çalışır).
 *  - "auto": internet varsa doğal ses, yoksa ya da hata olursa yerleşik ses.
 * Yerleşik motor her zaman hazırlanır; böylece internet olmadan da okuma sürer.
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
    @Volatile var rate: Float = prefs.getFloat(KEY_RATE, 1.0f)
        private set
    @Volatile var pitch: Float = prefs.getFloat(KEY_PITCH, 1.0f)
        private set
    @Volatile var voiceMode: String = prefs.getString(KEY_VOICE, "female") ?: "female"
        private set
    @Volatile var engineMode: String = prefs.getString(KEY_ENGINE, "auto") ?: "auto"
        private set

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
    }

    private fun configureBuiltin() {
        val t = builtin ?: return
        try {
            t.setOnUtteranceProgressListener(object : UtteranceProgressListener() {
                override fun onStart(utteranceId: String?) {
                    main.post { cancelWatchdog() }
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
        rate = value.coerceIn(0.5f, 2.5f)
        prefs.edit().putFloat(KEY_RATE, rate).apply()
        runCatching { builtin?.setSpeechRate(rate) }
    }

    fun setPitch(value: Float) {
        pitch = value.coerceIn(0.5f, 2.0f)
        prefs.edit().putFloat(KEY_PITCH, pitch).apply()
        runCatching { builtin?.setPitch(pitch) }
    }

    fun setVoiceMode(mode: String) {
        voiceMode = mode
        prefs.edit().putString(KEY_VOICE, mode).apply()
    }

    fun setEngineMode(mode: String) {
        engineMode = mode
        prefs.edit().putString(KEY_ENGINE, mode).apply()
    }

    /** Metni okur; bitince onDone(id), hata olursa onError(id) çağrılır. */
    fun speak(text: String, utteranceId: String) {
        stopInternalPlayer()
        stopped = false
        currentId = utteranceId
        val clean = text.trim()
        currentText = clean
        if (clean.isEmpty()) {
            main.post { if (currentId == utteranceId) onDone(utteranceId) }
            return
        }
        if (edgeAllowed()) {
            edgeJob?.cancel()
            edgeJob = scope.launch {
                try {
                    val file = File(cacheDir(), "tts_${utteranceId.hashCode()}_${System.nanoTime()}.mp3")
                    val ratePct = ((rate - 1f) * 100f).roundToInt().coerceIn(-50, 100)
                    EdgeTts.synthesize(
                        text = clean,
                        voice = EdgeTts.voiceFor(voiceMode, clean),
                        ratePct = ratePct,
                        pitchRatio = pitch,
                        outFile = file
                    )
                    main.post {
                        if (stopped || currentId != utteranceId) {
                            file.delete()
                            return@post
                        }
                        playMp3(file, utteranceId)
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
            val locale = if (arabic) Locale("ar") else Locale("tr", "TR")
            if (t.isLanguageAvailable(locale) >= TextToSpeech.LANG_AVAILABLE) {
                t.language = locale
                pickSystemVoice(t, locale, arabic)?.let { runCatching { t.voice = it } }
            }
            t.setSpeechRate(rate)
            t.setPitch(pitch)
            armWatchdog(utteranceId, text.length)
            t.speak(text, TextToSpeech.QUEUE_FLUSH, null, utteranceId)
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

    private fun playMp3(file: File, utteranceId: String) {
        try {
            stopInternalPlayer()
            val mp = MediaPlayer()
            player = mp
            mp.setDataSource(file.absolutePath)
            mp.setOnCompletionListener { completed ->
                cancelWatchdog()
                runCatching { completed.release() }
                if (player === completed) player = null
                file.delete()
                if (!stopped && currentId == utteranceId) onDone(utteranceId)
            }
            mp.setOnErrorListener { failed, _, _ ->
                cancelWatchdog()
                runCatching { failed.release() }
                if (player === failed) player = null
                file.delete()
                if (!stopped && currentId == utteranceId) {
                    val t = builtin
                    if (builtinReady && t != null) {
                        speakBuiltin(currentText, utteranceId)
                    } else {
                        onError(utteranceId)
                    }
                }
                true
            }
            armWatchdog(utteranceId, 0)
            mp.prepareAsync()
            mp.setOnPreparedListener { ready ->
                if (stopped || currentId != utteranceId) {
                    runCatching { ready.release() }
                    if (player === ready) player = null
                } else {
                    ready.start()
                }
            }
        } catch (_: Throwable) {
            file.delete()
            if (!stopped && currentId == utteranceId) onError(utteranceId)
        }
    }

    private fun armWatchdog(utteranceId: String, textLength: Int) {
        cancelWatchdog()
        val wait = (20_000L + (textLength * 140L) / rate.coerceAtLeast(0.5f)).toLong()
        val r = Runnable {
            if (!stopped && currentId == utteranceId) {
                stopInternalPlayer()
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

    private fun stopInternalPlayer() {
        edgeJob?.cancel()
        edgeJob = null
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
        runCatching { builtin?.shutdown() }
        builtin = null
        builtinReady = false
        runCatching { scope.cancel() }
    }

    private fun cacheDir(): File {
        val dir = File(appContext.cacheDir, "tts")
        dir.mkdirs()
        return dir
    }

    companion object {
        private const val PREFS = "listenbook_tts"
        private const val KEY_RATE = "rate"
        private const val KEY_PITCH = "pitch"
        private const val KEY_VOICE = "voice"
        private const val KEY_ENGINE = "engine"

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
    }
}
