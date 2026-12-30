package com.umay.pdfreader

import android.content.Context
import android.content.Intent
import android.graphics.Color
import android.media.AudioManager
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.speech.tts.TextToSpeech
import android.view.View
import android.widget.TextView
import android.widget.Toast
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.ContextCompat
import androidx.core.view.ViewCompat
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import com.umay.pdfreader.ads.AdController
import com.umay.pdfreader.ads.BannerAd
import android.widget.EditText
import android.widget.FrameLayout
import androidx.appcompat.app.AlertDialog
import com.umay.pdfreader.data.ReadingPrefs
import com.umay.pdfreader.data.ReadingStats
import com.umay.pdfreader.databinding.ActivitySettingsBinding
import com.umay.pdfreader.tts.TtsManager
import com.umay.pdfreader.ui.ThemeManager
import com.umay.pdfreader.ui.Ui
import com.umay.pdfreader.ui.UiTheme
import android.media.AudioDeviceInfo
import android.media.MediaPlayer
import android.widget.LinearLayout
import android.widget.SeekBar
import com.umay.pdfreader.tts.EdgeTts
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import java.io.File
import java.util.Locale
import kotlin.math.abs

class SettingsActivity : AppCompatActivity() {

    private lateinit var binding: ActivitySettingsBinding
    private lateinit var banner: BannerAd
    private val mainHandler = Handler(Looper.getMainLooper())
    private var testTts: TextToSpeech? = null
    private var testReady = false
    private var testPlayer: MediaPlayer? = null
    private val testScope = CoroutineScope(Dispatchers.IO)
    private val LANGUAGES = listOf(
        "auto" to "Otomatik", "tr" to "Türkçe", "en" to "English", "ar" to "العربية",
        "ru" to "Русский", "zh" to "中文", "ja" to "日本語", "es" to "Español",
        "fr" to "Français", "de" to "Deutsch", "pt" to "Português"
    )

    private val adTicker = object : Runnable {
        override fun run() {
            if (!isFinishing && !isDestroyed) {
                banner.refresh()
                updateAdUi()
                mainHandler.postDelayed(this, AD_CHECK_MS)
            }
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        WindowCompat.setDecorFitsSystemWindows(window, false)
        binding = ActivitySettingsBinding.inflate(layoutInflater)
        setContentView(binding.root)
        applyInsets(binding.root)

        banner = BannerAd(this, binding.adContainer)

        binding.btnBack.setOnClickListener { finish() }

        binding.btnThemeDark.setOnClickListener { setMode(ThemeManager.MODE_DARK) }
        binding.btnThemeLight.setOnClickListener { setMode(ThemeManager.MODE_LIGHT) }
        binding.btnAccentOrange.setOnClickListener { setAccent(ThemeManager.ACCENT_ORANGE) }
        binding.btnAccentGreen.setOnClickListener { setAccent(ThemeManager.ACCENT_GREEN) }
        binding.btnAccentBlue.setOnClickListener { setAccent(ThemeManager.ACCENT_BLUE) }
        binding.btnAccentGold.setOnClickListener { setAccent(ThemeManager.ACCENT_GOLD) }

        binding.btnVoiceFemale.setOnClickListener { setVoice("female") }
        binding.btnVoiceMale.setOnClickListener { setVoice("male") }
        binding.btnVoiceMulti.setOnClickListener { setVoice("multi") }
        binding.btnVoiceArabic.setOnClickListener { setVoice("ar_female") }

        binding.btnSpeedMinus.setOnClickListener { changeSpeed(-1) }
        binding.btnSpeedPlus.setOnClickListener { changeSpeed(1) }

        binding.btnEngineAuto.setOnClickListener { setEngine("auto") }
        binding.btnEngineEdge.setOnClickListener { setEngine("edge") }
        binding.btnEngineBuiltin.setOnClickListener { setEngine("builtin") }

        binding.btnRecordings.setOnClickListener {
            startActivity(Intent(this, RecordingsActivity::class.java))
        }
        binding.btnRewardSettings.setOnClickListener { onRewardTap() }
        binding.btnTestVoice.setOnClickListener { testVoice() }
        binding.btnEqToggle.setOnClickListener {
            val on = !TtsManager.eqEnabled(this)
            pushEq(on, TtsManager.eqLow(this), TtsManager.eqMid(this), TtsManager.eqHigh(this))
            refreshSelections()
        }
        val eqListener = object : SeekBar.OnSeekBarChangeListener {
            override fun onProgressChanged(seekBar: SeekBar?, progress: Int, fromUser: Boolean) {
                if (!fromUser) return
                val on = TtsManager.eqEnabled(this@SettingsActivity)
                pushEq(
                    on,
                    (binding.sbEqLow.progress - 100).toFloat(),
                    (binding.sbEqMid.progress - 100).toFloat(),
                    (binding.sbEqHigh.progress - 100).toFloat()
                )
            }
            override fun onStartTrackingTouch(seekBar: SeekBar?) = Unit
            override fun onStopTrackingTouch(seekBar: SeekBar?) = Unit
        }
        binding.sbEqLow.setOnSeekBarChangeListener(eqListener)
        binding.sbEqMid.setOnSeekBarChangeListener(eqListener)
        binding.sbEqHigh.setOnSeekBarChangeListener(eqListener)
        binding.sbEqLow.progress = (TtsManager.eqLow(this) + 100).toInt()
        binding.sbEqMid.progress = (TtsManager.eqMid(this) + 100).toInt()
        binding.sbEqHigh.progress = (TtsManager.eqHigh(this) + 100).toInt()
        binding.etGemini.setText(ReadingPrefs.geminiKey(this))
        binding.btnSaveGemini.setOnClickListener {
            ReadingPrefs.saveGeminiKey(this, binding.etGemini.text.toString())
            Toast.makeText(this, R.string.ai_saved, Toast.LENGTH_SHORT).show()
        }
        binding.btnSkipArabic.setOnClickListener {
            ReadingPrefs.setSkipArabic(this, !ReadingPrefs.skipArabic(this))
            refreshSelections()
        }
        binding.btnAutoNext.setOnClickListener {
            ReadingPrefs.setAutoNext(this, !ReadingPrefs.autoNext(this))
            refreshSelections()
        }
        binding.btnPron.setOnClickListener { showPronDialog() }
        binding.btnStats.setOnClickListener { showStatsDialog() }

        initTestTts()
        applyTheme(ThemeManager.theme(this))
        refreshSelections()
        refreshAudioOutput()
        updateAdUi()
    }

    override fun onResume() {
        super.onResume()
        applyTheme(ThemeManager.theme(this))
        refreshSelections()
        refreshAudioOutput()
        updateAdUi()
        banner.refresh()
        mainHandler.removeCallbacks(adTicker)
        mainHandler.postDelayed(adTicker, AD_CHECK_MS)
    }

    override fun onPause() {
        mainHandler.removeCallbacks(adTicker)
        super.onPause()
    }

    private fun applyInsets(root: View) {
        val left = root.paddingLeft
        val top = root.paddingTop
        val right = root.paddingRight
        val bottom = root.paddingBottom
        ViewCompat.setOnApplyWindowInsetsListener(root) { view, insets ->
            val bars = insets.getInsets(
                WindowInsetsCompat.Type.systemBars() or WindowInsetsCompat.Type.displayCutout()
            )
            view.setPadding(left + bars.left, top + bars.top, right + bars.right, bottom + bars.bottom)
            insets
        }
    }

    // ── Tema ─────────────────────────────────────────────────

    private fun setMode(mode: String) {
        if (ThemeManager.mode(this) == mode && ThemeManager.accentId(this).isNotEmpty()) {
            // Yine de uygula
        }
        ThemeManager.setMode(this, mode)
        recreate()
    }

    private fun setAccent(accent: String) {
        ThemeManager.setAccent(this, accent)
        recreate()
    }

    private fun applyTheme(t: UiTheme) {
        val density = resources.displayMetrics.density
        Ui.appBackground(binding.settingsRoot, t)
        Ui.applySystemBars(this, binding.settingsRoot, t)
        binding.btnBack.setTextColor(t.text)
        binding.tvSettingsTitle.setTextColor(t.text)

        // Her ayar kartının iç fonu farklı tonda, hepsinde ince çerçeve çizgisi var.
        fun blend(base: Int, over: Int, f: Float): Int {
            val r = (Color.red(base) * (1 - f) + Color.red(over) * f).toInt()
            val g = (Color.green(base) * (1 - f) + Color.green(over) * f).toInt()
            val b = (Color.blue(base) * (1 - f) + Color.blue(over) * f).toInt()
            return Color.rgb(r.coerceIn(0, 255), g.coerceIn(0, 255), b.coerceIn(0, 255))
        }
        val tones = listOf(
            binding.cardAppearance to t.surface,
            binding.cardReading to blend(t.surface, t.accent, 0.10f),
            binding.cardLanguage to blend(t.surface, Color.parseColor("#3B82F6"), 0.13f),
            binding.cardEq to blend(t.surface, Color.parseColor("#8B5CF6"), 0.15f),
            binding.cardAi to blend(t.surface, Color.parseColor("#10B981"), 0.13f),
            binding.cardExtras to blend(t.surface, Color.parseColor("#14B8A6"), 0.09f),
            binding.cardRecordings to blend(t.surface, Color.parseColor("#F59E0B"), 0.11f),
            binding.cardAds to blend(t.surface, Color.parseColor("#EF4444"), 0.08f)
        )
        for ((card, tone) in tones) {
            card.background = Ui.rounded(tone, 20f * density, blend(t.line, t.accent, 0.35f), (1.2f * density).toInt())
        }
        buildLanguageChips(t)
        binding.tvAbout.text = getString(R.string.settings_about, BuildConfig.VERSION_NAME.substringBefore("-"))
        binding.labelLanguage.setTextColor(t.accent)
        binding.labelEq.setTextColor(t.accent)
        binding.labelAi.setTextColor(t.accent)
        for (v in listOf(binding.tvAbout, binding.tvAiHint, binding.tvEqLowLabel, binding.tvEqMidLabel, binding.tvEqHighLabel)) {
            v.setTextColor(t.dim)
        }
        binding.etGemini.setTextColor(t.text)
        binding.etGemini.background = Ui.rounded(t.surfaceSoft, 12f * density, t.line, (1 * density).toInt())
        binding.btnSaveGemini.background = Ui.rounded(t.accent, 1000f)
        binding.btnSaveGemini.setTextColor(t.onAccent)
        binding.btnEqToggle.background = Ui.rounded(t.surfaceSoft, 1000f, t.accent, (1 * density).toInt())
        for (sb in listOf(binding.sbEqLow, binding.sbEqMid, binding.sbEqHigh)) {
            runCatching { sb.progressTintList = android.content.res.ColorStateList.valueOf(t.accent) }
            runCatching { sb.thumbTintList = android.content.res.ColorStateList.valueOf(t.accent) }
        }
        val labels = listOf(
            binding.labelAppearance, binding.labelReading, binding.labelExtras, binding.labelRecordings, binding.labelAds
        )
        for (label in labels) label.setTextColor(t.accent)
        val texts = listOf(
            binding.labelTheme, binding.labelAccent, binding.labelVoice, binding.labelSpeed,
            binding.labelEngine, binding.tvSpeedValue
        )
        for (v in texts) v.setTextColor(t.text)
        val hints = listOf(binding.tvThemeHint, binding.tvEngineHint, binding.tvExtrasHint, binding.tvRecordHint, binding.tvAdFree, binding.tvAbout)
        for (v in hints) v.setTextColor(t.dim)

        // Renk örnekleri: her vurgu düğmesinin yazısı kendi renginde.
        val bs = listOf(binding.btnAccentOrange, binding.btnAccentGreen, binding.btnAccentBlue, binding.btnAccentGold)
        val ids = listOf("orange", "green", "blue", "gold")
        for (i in bs.indices) {
            bs[i].setTextColor(ThemeManager.accentColor(this, ids[i]))
        }

        binding.btnSpeedMinus.background = Ui.rounded(t.surfaceSoft, 1000f, t.line, (1 * density).toInt())
        binding.btnSpeedMinus.setTextColor(t.text)
        binding.btnSpeedPlus.background = Ui.rounded(t.surfaceSoft, 1000f, t.line, (1 * density).toInt())
        binding.btnSpeedPlus.setTextColor(t.text)
        binding.btnTestVoice.background = Ui.rounded(t.accent, 1000f)
        binding.btnTestVoice.setTextColor(t.onAccent)
        binding.btnRecordings.background = Ui.rounded(t.surfaceSoft, 1000f, t.line, (1 * density).toInt())
        binding.btnRecordings.setTextColor(t.text)
        binding.btnRewardSettings.background = Ui.rounded(t.surfaceSoft, 1000f, t.accent, (1 * density).toInt())
        binding.btnRewardSettings.setTextColor(t.accent)
        binding.tvOutput.setTextColor(t.accent)
        binding.btnPron.background = Ui.rounded(t.surfaceSoft, 1000f, t.line, (1 * density).toInt())
        binding.btnPron.setTextColor(t.text)
        binding.btnStats.background = Ui.rounded(t.surfaceSoft, 1000f, t.line, (1 * density).toInt())
        binding.btnStats.setTextColor(t.text)
        binding.btnSkipArabic.background = Ui.rounded(t.surfaceSoft, 1000f, t.line, (1 * density).toInt())
        binding.btnAutoNext.background = Ui.rounded(t.surfaceSoft, 1000f, t.line, (1 * density).toInt())
    }

    /** Şu an sesin hangi çıkışa gideceğini gösterir (hoparlör / kulaklık). */
    private fun refreshAudioOutput() {
        val am = getSystemService(Context.AUDIO_SERVICE) as? AudioManager ?: return
        val types = runCatching {
            am.getDevices(AudioManager.GET_DEVICES_OUTPUTS).map { it.type }.toSet()
        }.getOrDefault(emptySet())
        val bleHeadset = Build.VERSION.SDK_INT >= Build.VERSION_CODES.S &&
            (AudioDeviceInfo.TYPE_BLE_HEADSET in types || AudioDeviceInfo.TYPE_BLE_SPEAKER in types)
        val label = when {
            AudioDeviceInfo.TYPE_USB_HEADSET in types -> getString(R.string.settings_output_usb)
            AudioDeviceInfo.TYPE_WIRED_HEADSET in types ||
                AudioDeviceInfo.TYPE_WIRED_HEADPHONES in types -> getString(R.string.settings_output_wired)
            AudioDeviceInfo.TYPE_BLUETOOTH_A2DP in types ||
                AudioDeviceInfo.TYPE_BLUETOOTH_SCO in types || bleHeadset -> getString(R.string.settings_output_bt)
            else -> getString(R.string.settings_output_none)
        }
        binding.tvOutput.text = getString(R.string.settings_output_value, label)
    }

    private fun styleChip(view: TextView, selected: Boolean, t: UiTheme) {
        val density = resources.displayMetrics.density
        if (selected) {
            view.background = Ui.rounded(t.accent, 1000f)
            view.setTextColor(t.onAccent)
        } else {
            view.background = Ui.rounded(t.surfaceSoft, 1000f, t.line, (1 * density).toInt())
            view.setTextColor(t.dim)
        }
    }

    private fun refreshSelections() {
        val t = ThemeManager.theme(this)
        val on = getString(R.string.settings_on)
        val off = getString(R.string.settings_off)
        val skipOn = ReadingPrefs.skipArabic(this)
        val autoOn = ReadingPrefs.autoNext(this)
        binding.btnSkipArabic.text = getString(R.string.settings_skip_arabic, if (skipOn) on else off)
        binding.btnAutoNext.text = getString(R.string.settings_autonext, if (autoOn) on else off)
        binding.btnSkipArabic.setTextColor(if (skipOn) t.accent else t.dim)
        binding.btnAutoNext.setTextColor(if (autoOn) t.accent else t.dim)
        styleChip(binding.btnThemeDark, ThemeManager.mode(this) == ThemeManager.MODE_DARK, t)
        styleChip(binding.btnThemeLight, ThemeManager.mode(this) == ThemeManager.MODE_LIGHT, t)
        val accent = ThemeManager.accentId(this)
        styleChip(binding.btnAccentOrange, accent == ThemeManager.ACCENT_ORANGE, t)
        styleChip(binding.btnAccentGreen, accent == ThemeManager.ACCENT_GREEN, t)
        styleChip(binding.btnAccentBlue, accent == ThemeManager.ACCENT_BLUE, t)
        styleChip(binding.btnAccentGold, accent == ThemeManager.ACCENT_GOLD, t)
        // Seçili vurgu düğmesinin yazısı koyu/açık kontrast renkte kalır.
        val accentButtons = mapOf(
            binding.btnAccentOrange to ThemeManager.ACCENT_ORANGE,
            binding.btnAccentGreen to ThemeManager.ACCENT_GREEN,
            binding.btnAccentBlue to ThemeManager.ACCENT_BLUE,
            binding.btnAccentGold to ThemeManager.ACCENT_GOLD
        )
        for ((view, id) in accentButtons) {
            if (accent == id) view.setTextColor(t.onAccent)
        }

        val voice = voiceKey(TtsManager.voice(this))
        styleChip(binding.btnVoiceFemale, voice == "female", t)
        styleChip(binding.btnVoiceMale, voice == "male", t)
        styleChip(binding.btnVoiceMulti, voice == "multi", t)
        styleChip(binding.btnVoiceArabic, voice == "arabic", t)

        val engine = TtsManager.engine(this)
        styleChip(binding.btnEngineAuto, engine == "auto", t)
        styleChip(binding.btnEngineEdge, engine == "edge", t)
        styleChip(binding.btnEngineBuiltin, engine == "builtin", t)

        binding.tvSpeedValue.setTextColor(t.text)
        binding.tvSpeedValue.text = formatSpeed(TtsManager.rate(this))
        val eqOn = TtsManager.eqEnabled(this)
        binding.btnEqToggle.text = getString(if (eqOn) R.string.eq_on else R.string.eq_off)
        binding.btnEqToggle.setTextColor(if (eqOn) t.accent else t.dim)
        buildLanguageChips(t)
    }

    private fun buildLanguageChips(t: UiTheme) {
        val box = binding.langChips
        box.removeAllViews()
        val density = resources.displayMetrics.density
        val current = ReadingPrefs.bookLanguage(this)
        for ((code, label) in LANGUAGES) {
            val chip = TextView(this).apply {
                text = label
                textSize = 12f
                setTypeface(typeface, android.graphics.Typeface.BOLD)
                setPadding((12 * density).toInt(), (8 * density).toInt(), (12 * density).toInt(), (8 * density).toInt())
                setOnClickListener {
                    ReadingPrefs.setBookLanguage(this@SettingsActivity, code)
                    refreshSelections()
                }
            }
            styleChip(chip, current == code, t)
            val lp = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT
            )
            lp.marginEnd = (6 * density).toInt()
            box.addView(chip, lp)
        }
    }

    private fun pushEq(on: Boolean, low: Float, mid: Float, high: Float) {
        TtsManager.saveEqualizer(this, on, low, mid, high)
        ReadService.setEqualizer(this, on, low, mid, high)
    }

    private fun voiceKey(stored: String): String = when (stored) {
        "male" -> "male"
        "multi" -> "multi"
        "ar_female", "ar_male" -> "arabic"
        else -> "female"
    }

    private fun setVoice(mode: String) {
        ReadService.setVoice(this, mode)
        refreshSelections()
    }

    private fun setEngine(mode: String) {
        ReadService.setEngine(this, mode)
        refreshSelections()
    }

    private fun changeSpeed(direction: Int) {
        val steps = floatArrayOf(0.75f, 1.0f, 1.25f, 1.5f, 1.75f, 2.0f)
        val current = TtsManager.rate(this)
        var next = current
        if (direction > 0) {
            next = steps.firstOrNull { it > current + 0.01f } ?: 2.0f
        } else {
            next = steps.lastOrNull { it < current - 0.01f } ?: 0.75f
        }
        ReadService.setRate(this, next)
        refreshSelections()
    }

    private fun formatSpeed(rate: Float): String {
        val s = String.format(Locale.US, "%.2f", rate)
        return s.trimEnd('0').trimEnd('.') + "x"
    }

    private fun showPronDialog() {
        val density = resources.displayMetrics.density
        val input = EditText(this).apply {
            hint = getString(R.string.pron_dialog_hint)
            setText(TtsManager.pronunciation(this@SettingsActivity))
            minLines = 5
            maxLines = 10
            gravity = android.view.Gravity.TOP or android.view.Gravity.START
            setPadding((12 * density).toInt(), (10 * density).toInt(), (12 * density).toInt(), (10 * density).toInt())
        }
        val pad = (16 * density).toInt()
        val wrap = FrameLayout(this).apply {
            setPadding(pad, pad / 2, pad, 0)
            addView(input)
        }
        AlertDialog.Builder(this)
            .setTitle(R.string.pron_dialog_title)
            .setView(wrap)
            .setPositiveButton(R.string.note_save) { _, _ ->
                TtsManager.savePronunciation(this, input.text.toString())
                Toast.makeText(this, R.string.pron_saved, Toast.LENGTH_SHORT).show()
            }
            .setNegativeButton(R.string.cancel, null)
            .show()
    }

    private fun showStatsDialog() {
        val today = ReadingStats.todaySeconds(this)
        val total = ReadingStats.totalSeconds(this)
        val msg = listOf(
            getString(R.string.stats_today, formatDuration(today)),
            getString(R.string.stats_total, formatDuration(total)),
            getString(R.string.stats_pages, ReadingStats.totalPages(this)),
            getString(R.string.stats_streak, ReadingStats.streakDays(this)),
            "",
            getString(R.string.stats_hint)
        ).joinToString("\n")
        AlertDialog.Builder(this)
            .setTitle(R.string.stats_title)
            .setMessage(msg)
            .setPositiveButton(R.string.ok, null)
            .show()
    }

    private fun formatDuration(seconds: Long): String {
        val s = seconds.coerceAtLeast(0)
        val h = s / 3600
        val m = (s % 3600) / 60
        return when {
            h > 0 -> getString(R.string.duration_hm, h, m)
            m > 0 -> getString(R.string.duration_m, m)
            else -> getString(R.string.duration_s, s)
        }
    }

    // ── Ses testi ────────────────────────────────────────────

    private fun initTestTts() {
        try {
            testTts = TextToSpeech(this) { status ->
                testReady = status == TextToSpeech.SUCCESS
            }
        } catch (_: Throwable) {
            testReady = false
        }
    }

    private fun testVoice() {
        val phrase = getString(R.string.settings_test_phrase)
        val engine = TtsManager.engine(this)
        val useEdge = engine == "edge" || engine == "auto"
        runCatching { testPlayer?.release() }
        testPlayer = null
        if (useEdge) {
            // Seçili ses modu + kitap diliyle Edge sesi üretir ve gerçekten o sesi çalar.
            Toast.makeText(this, R.string.settings_test_started, Toast.LENGTH_SHORT).show()
            val app = applicationContext
            testScope.launch {
                try {
                    val mode = TtsManager.voice(app)
                    val lang = ReadingPrefs.bookLanguage(app)
                    val voice = EdgeTts.voiceFor(mode, phrase, lang)
                    val rate = TtsManager.rate(app)
                    val ratePct = ((rate - 1f) * 100f).toInt().coerceIn(-50, 100)
                    val out = File(app.cacheDir, "test_voice.mp3")
                    out.delete()
                    EdgeTts.synthesize(phrase, voice, ratePct, 1f, out)
                    mainHandler.post {
                        if (isFinishing || isDestroyed) return@post
                        try {
                            val mp = MediaPlayer()
                            testPlayer = mp
                            mp.setDataSource(out.absolutePath)
                            mp.setOnCompletionListener { runCatching { it.release() }; if (testPlayer === it) testPlayer = null }
                            mp.prepare()
                            mp.start()
                        } catch (_: Throwable) {
                            Toast.makeText(this@SettingsActivity, R.string.settings_test_failed, Toast.LENGTH_SHORT).show()
                        }
                    }
                } catch (_: Throwable) {
                    mainHandler.post {
                        if (isFinishing || isDestroyed) return@post
                        if (TtsManager.engine(app) == "auto") testVoiceBuiltin(phrase)
                        else Toast.makeText(this@SettingsActivity, R.string.settings_test_failed, Toast.LENGTH_SHORT).show()
                    }
                }
            }
            return
        }
        testVoiceBuiltin(phrase)
    }

    private fun testVoiceBuiltin(phrase: String) {
        val tts = testTts
        if (!testReady || tts == null) {
            Toast.makeText(this, R.string.settings_test_failed, Toast.LENGTH_SHORT).show()
            return
        }
        try {
            val voice = TtsManager.voice(this)
            val lang = if (voice.startsWith("ar")) "ar"
            else EdgeTts.detectLanguage(phrase, ReadingPrefs.bookLanguage(this))
            val locale = EdgeTts.localeFor(lang)
            if (tts.isLanguageAvailable(locale) >= TextToSpeech.LANG_AVAILABLE) {
                tts.language = locale
            }
            tts.setSpeechRate(TtsManager.rate(this))
            tts.speak(phrase, TextToSpeech.QUEUE_FLUSH, null, "settings_test")
            Toast.makeText(this, R.string.settings_test_started, Toast.LENGTH_SHORT).show()
        } catch (_: Throwable) {
            Toast.makeText(this, R.string.settings_test_failed, Toast.LENGTH_SHORT).show()
        }
    }

    // ── Reklam ───────────────────────────────────────────────

    private fun updateAdUi() {
        binding.btnRewardSettings.text = if (AdController.isAdFree(this)) {
            getString(R.string.reward_active, AdController.remainingAdFreeMinutes(this))
        } else {
            getString(R.string.reward_cta)
        }
    }

    private fun onRewardTap() {
        if (AdController.isAdFree(this)) {
            Toast.makeText(this, R.string.reward_already_active, Toast.LENGTH_SHORT).show()
            updateAdUi()
            return
        }
        AdController.showRewarded(
            activity = this,
            onReward = {
                AdController.grantAdFree(this)
                updateAdUi()
                banner.refresh()
                Toast.makeText(this, R.string.reward_granted, Toast.LENGTH_LONG).show()
            },
            onUnavailable = {
                Toast.makeText(this, R.string.reward_unavailable, Toast.LENGTH_SHORT).show()
            }
        )
    }

    override fun onDestroy() {
        mainHandler.removeCallbacks(adTicker)
        banner.destroy()
        runCatching { testPlayer?.release() }
        testPlayer = null
        runCatching { testTts?.shutdown() }
        testTts = null
        super.onDestroy()
    }

    private companion object {
        const val AD_CHECK_MS = 15_000L
    }
}
