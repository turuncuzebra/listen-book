package com.umay.pdfreader

import android.graphics.Typeface
import android.media.MediaPlayer
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.view.Gravity
import android.view.View
import android.widget.LinearLayout
import android.widget.TextView
import androidx.appcompat.app.AppCompatActivity
import androidx.core.view.ViewCompat
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import com.umay.pdfreader.ads.BannerAd
import com.umay.pdfreader.data.LibraryStore
import com.umay.pdfreader.databinding.ActivityRecordingsBinding
import com.umay.pdfreader.tts.PageRecorder
import com.umay.pdfreader.ui.ThemeManager
import com.umay.pdfreader.ui.Ui
import com.umay.pdfreader.ui.UiTheme
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

class RecordingsActivity : AppCompatActivity() {

    private lateinit var binding: ActivityRecordingsBinding
    private lateinit var store: LibraryStore
    private lateinit var banner: BannerAd
    private val mainHandler = Handler(Looper.getMainLooper())

    private var player: MediaPlayer? = null
    private var playingFile: File? = null
    private var playButtons: MutableMap<String, TextView> = mutableMapOf()

    private val adTicker = object : Runnable {
        override fun run() {
            if (!isFinishing && !isDestroyed) {
                banner.refresh()
                mainHandler.postDelayed(this, AD_CHECK_MS)
            }
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        WindowCompat.setDecorFitsSystemWindows(window, false)
        binding = ActivityRecordingsBinding.inflate(layoutInflater)
        setContentView(binding.root)
        applyInsets(binding.root)

        store = LibraryStore(this)
        banner = BannerAd(this, binding.adContainer)
        binding.btnBack.setOnClickListener { finish() }
        applyTheme(ThemeManager.theme(this))
        refreshList()
    }

    override fun onResume() {
        super.onResume()
        val theme = ThemeManager.theme(this)
        applyTheme(theme)
        refreshList()
        banner.refresh()
        mainHandler.removeCallbacks(adTicker)
        mainHandler.postDelayed(adTicker, AD_CHECK_MS)
    }

    override fun onPause() {
        mainHandler.removeCallbacks(adTicker)
        stopPlayback()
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

    private fun applyTheme(t: UiTheme) {
        Ui.appBackground(binding.recordingsRoot, t)
        Ui.applySystemBars(this, binding.recordingsRoot, t)
        binding.btnBack.setTextColor(t.text)
        binding.tvRecordingsTitle.setTextColor(t.text)
        binding.tvRecordingsEmpty.setTextColor(t.dim)
    }

    private fun refreshList() {
        val t = ThemeManager.theme(this)
        val density = resources.displayMetrics.density
        val files = PageRecorder.listRecordings(store.recordingsDir)
        binding.tvRecordingsEmpty.visibility = if (files.isEmpty()) View.VISIBLE else View.GONE
        binding.recordList.removeAllViews()
        playButtons.clear()

        val dateFormat = SimpleDateFormat("dd.MM.yyyy HH:mm", Locale("tr", "TR"))
        for (file in files) {
            val (bookId, _) = PageRecorder.parseRecordingName(file.name)
            val book = store.find(bookId)
            val title = book?.title ?: getString(R.string.record_no_book)
            val label = PageRecorder.recordingLabel(this, file.name, book?.pageCount ?: 0)
            val sizeMb = file.length() / (1024.0 * 1024.0)
            val sizeText = if (sizeMb >= 1.0) String.format(Locale.US, "%.1f MB", sizeMb)
            else String.format(Locale.US, "%d KB", (file.length() / 1024).coerceAtLeast(1))

            val row = LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                background = Ui.rounded(t.surface, 16f * density, t.line, (1 * density).toInt())
                setPadding(Ui.dp(this@RecordingsActivity, 14f), Ui.dp(this@RecordingsActivity, 12f),
                    Ui.dp(this@RecordingsActivity, 10f), Ui.dp(this@RecordingsActivity, 12f))
                layoutParams = LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.MATCH_PARENT,
                    LinearLayout.LayoutParams.WRAP_CONTENT
                ).apply { bottomMargin = Ui.dp(this@RecordingsActivity, 10f) }
            }

            val texts = LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL
                layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
            }
            val tvTitle = TextView(this).apply {
                text = "$title • ${getString(R.string.recording_meta_label, label, dateFormat.format(Date(file.lastModified())))}"
                setTextColor(t.text)
                textSize = 13f
                setTypeface(typeface, Typeface.BOLD)
                maxLines = 2
                ellipsize = android.text.TextUtils.TruncateAt.END
            }
            val tvMeta = TextView(this).apply {
                text = sizeText
                setTextColor(t.dim)
                textSize = 11f
                setPadding(0, Ui.dp(this@RecordingsActivity, 2f), 0, 0)
            }
            texts.addView(tvTitle)
            texts.addView(tvMeta)
            row.addView(texts)

            val btnPlay = TextView(this).apply {
                text = getString(R.string.record_play)
                setTextColor(t.onAccent)
                background = Ui.rounded(t.accent, 1000f)
                textSize = 11f
                setTypeface(typeface, Typeface.BOLD)
                gravity = Gravity.CENTER
                setPadding(Ui.dp(this@RecordingsActivity, 10f), Ui.dp(this@RecordingsActivity, 8f),
                    Ui.dp(this@RecordingsActivity, 10f), Ui.dp(this@RecordingsActivity, 8f))
                setOnClickListener { togglePlay(file, this) }
            }
            row.addView(btnPlay)
            playButtons[file.name] = btnPlay

            val btnDelete = TextView(this).apply {
                text = getString(R.string.record_delete)
                setTextColor(t.dim)
                textSize = 11f
                setTypeface(typeface, Typeface.BOLD)
                gravity = Gravity.CENTER
                setPadding(Ui.dp(this@RecordingsActivity, 8f), Ui.dp(this@RecordingsActivity, 8f),
                    Ui.dp(this@RecordingsActivity, 8f), Ui.dp(this@RecordingsActivity, 8f))
                setOnClickListener {
                    if (playingFile?.absolutePath == file.absolutePath) stopPlayback()
                    runCatching { file.delete() }
                    refreshList()
                }
            }
            row.addView(btnDelete)

            binding.recordList.addView(row)
        }
    }

    private fun togglePlay(file: File, button: TextView) {
        if (playingFile?.absolutePath == file.absolutePath && player?.isPlaying == true) {
            stopPlayback()
            return
        }
        stopPlayback()
        val t = ThemeManager.theme(this)
        try {
            val mp = MediaPlayer()
            player = mp
            playingFile = file
            mp.setDataSource(file.absolutePath)
            mp.setOnCompletionListener { completed ->
                if (player === completed) {
                    runCatching { completed.release() }
                    player = null
                    playingFile = null
                    updatePlayButtonLabels(t)
                }
            }
            mp.setOnErrorListener { failed, _, _ ->
                if (player === failed) {
                    runCatching { failed.release() }
                    player = null
                    playingFile = null
                    updatePlayButtonLabels(t)
                }
                true
            }
            mp.prepare()
            mp.start()
            button.text = getString(R.string.record_stop)
        } catch (_: Throwable) {
            stopPlayback()
        }
    }

    private fun updatePlayButtonLabels(t: UiTheme) {
        val playing = playingFile
        for ((name, button) in playButtons) {
            val isPlaying = playing != null && name == playing.name
            button.text = getString(if (isPlaying) R.string.record_stop else R.string.record_play)
            button.setBackgroundDrawable(Ui.rounded(if (isPlaying) t.surfaceSoft else t.accent, 1000f,
                if (isPlaying) t.line else null, if (isPlaying) Ui.dp(this, 1f) else 0))
            button.setTextColor(if (isPlaying) t.text else t.onAccent)
        }
    }

    private fun stopPlayback() {
        val t = ThemeManager.theme(this)
        val p = player
        player = null
        if (p != null) {
            runCatching { p.stop() }
            runCatching { p.release() }
        }
        playingFile = null
        updatePlayButtonLabels(t)
    }

    override fun onDestroy() {
        mainHandler.removeCallbacks(adTicker)
        stopPlayback()
        banner.destroy()
        super.onDestroy()
    }

    private companion object {
        const val AD_CHECK_MS = 15_000L
    }
}
