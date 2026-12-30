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
import com.umay.pdfreader.databinding.ActivitySettingsBinding
import com.umay.pdfreader.tts.TtsManager
import com.umay.pdfreader.ui.ThemeManager
import com.umay.pdfreader.ui.Ui
import com.umay.pdfreader.ui.UiTheme
import android.media.AudioDeviceInfo
import java.util.Locale
import kotlin.math.abs

class SettingsActivity : AppCompatActivity() {

    private lateinit var binding: ActivitySettingsBinding
    private lateinit var banner: BannerAd
    private val mainHandler = Handler(Looper.getMainLooper())
    private var testTts: TextToSpeech? = null
    private var testReady = false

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

        val cards = listOf(binding.cardAppearance, binding.cardReading, binding.cardRecordings, binding.cardAds)
        for (card in cards) {
            card.background = Ui.rounded(t.surface, 20f * density, t.line, (1 * density).toInt())
        }
        val labels = listOf(
            binding.labelAppearance, binding.labelReading, binding.labelRecordings, binding.labelAds
        )
        for (label in labels) label.setTextColor(t.accent)
        val texts = listOf(
            binding.labelTheme, binding.labelAccent, binding.labelVoice, binding.labelSpeed,
            binding.labelEngine, binding.tvSpeedValue
        )
        for (v in texts) v.setTextColor(t.text)
        val hints = listOf(binding.tvThemeHint, binding.tvEngineHint, binding.tvRecordHint, binding.tvAdFree, binding.tvAbout)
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
        val tts = testTts
        if (!testReady || tts == null) {
            Toast.makeText(this, R.string.settings_test_failed, Toast.LENGTH_SHORT).show()
            return
        }
        try {
            val voice = TtsManager.voice(this)
            val arabic = voice.startsWith("ar")
            val locale = if (arabic) Locale("ar") else Locale("tr", "TR")
            if (tts.isLanguageAvailable(locale) >= TextToSpeech.LANG_AVAILABLE) {
                tts.language = locale
            }
            tts.setSpeechRate(TtsManager.rate(this))
            tts.speak(
                getString(R.string.settings_test_phrase),
                TextToSpeech.QUEUE_FLUSH,
                null,
                "settings_test"
            )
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
        runCatching { testTts?.shutdown() }
        testTts = null
        super.onDestroy()
    }

    private companion object {
        const val AD_CHECK_MS = 15_000L
    }
}
