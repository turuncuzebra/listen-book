package com.umay.pdfreader

import android.graphics.Bitmap
import android.graphics.Color
import android.graphics.pdf.PdfRenderer
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.os.ParcelFileDescriptor
import android.view.View
import android.widget.SeekBar
import android.widget.Toast
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.app.AppCompatActivity
import androidx.core.view.ViewCompat
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.isVisible
import com.umay.pdfreader.ads.BannerAd
import com.umay.pdfreader.data.Book
import com.umay.pdfreader.data.LibraryStore
import com.umay.pdfreader.databinding.ActivityReaderBinding
import com.umay.pdfreader.tts.PageRecorder
import com.umay.pdfreader.tts.ReadState
import com.umay.pdfreader.tts.TtsManager
import com.umay.pdfreader.ui.ThemeManager
import com.umay.pdfreader.ui.Ui
import com.umay.pdfreader.ui.UiTheme
import java.io.File
import java.util.Locale
import java.util.concurrent.Executors
import java.util.concurrent.RejectedExecutionException
import kotlin.math.roundToInt
import kotlin.math.sqrt

class ReaderActivity : AppCompatActivity() {

    companion object {
        const val EXTRA_BOOK_ID = "book_id"
        const val EXTRA_START_PAGE = "start_page"
        private const val AD_CHECK_MS = 15_000L
        private val SPEED_STEPS = floatArrayOf(0.75f, 1.0f, 1.25f, 1.5f, 1.75f, 2.0f)
    }

    private lateinit var binding: ActivityReaderBinding
    private lateinit var store: LibraryStore
    private lateinit var bookId: String
    private lateinit var banner: BannerAd
    private var book: Book? = null

    private var pageCount = 0
    private var currentPage = 0
    private var lastThemeSig = ""
    private var recording = false

    private val pdfExecutor = Executors.newSingleThreadExecutor()
    private val mainHandler = Handler(Looper.getMainLooper())

    @Volatile
    private var renderer: PdfRenderer? = null

    @Volatile
    private var generation = 0

    private val adTicker = object : Runnable {
        override fun run() {
            if (!isFinishing && !isDestroyed) {
                banner.refresh()
                mainHandler.postDelayed(this, AD_CHECK_MS)
            }
        }
    }

    private val stateListener: (ReadState.Snap) -> Unit = { snap ->
        mainHandler.post {
            if (isFinishing || isDestroyed) return@post
            if (snap.bookId != null && snap.bookId == bookId) {
                updatePlayUi(snap)
                if (snap.playing && snap.page != currentPage) {
                    renderPage(snap.page, notifyService = false)
                }
            } else {
                updatePlayUi(snap)
            }
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        WindowCompat.setDecorFitsSystemWindows(window, false)
        binding = ActivityReaderBinding.inflate(layoutInflater)
        setContentView(binding.root)
        applyInsets(binding.readerRoot)

        store = LibraryStore(this)
        banner = BannerAd(this, binding.adContainer)
        lastThemeSig = ThemeManager.theme(this).signature

        bookId = intent.getStringExtra(EXTRA_BOOK_ID) ?: ""
        val found = store.find(bookId)
        if (found == null) {
            finish()
            return
        }
        book = found

        binding.tvTitle.text = found.title
        setupControls()
        applyTheme(ThemeManager.theme(this))
        updateSpeedLabel()

        val file = File(store.booksDir, found.fileName)
        if (!file.exists()) {
            showError(R.string.reader_missing, showDetail = false)
            return
        }

        val wanted = intent.getIntExtra(EXTRA_START_PAGE, found.currentPage)
            .coerceIn(0, (found.pageCount - 1).coerceAtLeast(0))
        openPdf(file, wanted)
    }

    override fun onResume() {
        super.onResume()
        if (!::store.isInitialized) return
        val theme = ThemeManager.theme(this)
        if (theme.signature != lastThemeSig) {
            recreate()
            return
        }
        applyTheme(theme)
        ReadState.addListener(stateListener)
        updatePlayUi(ReadState.snap)
        updateSpeedLabel()
        banner.refresh()
        mainHandler.removeCallbacks(adTicker)
        mainHandler.postDelayed(adTicker, AD_CHECK_MS)
    }

    override fun onPause() {
        mainHandler.removeCallbacks(adTicker)
        ReadState.removeListener(stateListener)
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
        val density = resources.displayMetrics.density
        Ui.appBackground(binding.readerRoot, t)
        Ui.applySystemBars(this, binding.readerRoot, t)

        binding.btnBack.setTextColor(t.text)
        binding.tvTitle.setTextColor(t.text)
        binding.tvReadStatus.setTextColor(t.accent)
        binding.tvCounter.background = Ui.rounded(t.accentSoft, 1000f, t.accent, (1 * density).toInt())
        binding.tvCounter.setTextColor(t.accent)
        binding.pageFrame.setBackgroundColor(if (t.dark) Color.parseColor("#081226") else Color.parseColor("#DCE6F5"))
        Ui.progressTint(binding.loading, t.accent)

        binding.bottomBar.background = Ui.rounded(t.surface, 0f, t.line, (1 * density).toInt()).apply {
            setCornerRadius(0f)
        }
        // Okunan cümle çubuğu: koyu turuncu zemin, beyaz büyük yazı.
        binding.tvReadChunk.background = Ui.rounded(
            Color.parseColor("#B23A00"), 18f * density, t.accent, (1.5f * density).toInt()
        )
        binding.tvReadChunk.setTextColor(Color.WHITE)
        binding.btnPlay.background = Ui.rounded(t.accent, 1000f, null, 0)
        binding.btnPlay.setTextColor(t.onAccent)
        binding.btnStop.background = Ui.rounded(t.surfaceSoft, 1000f, t.line, (1 * density).toInt())
        binding.btnStop.setTextColor(t.text)
        binding.btnRec.background = Ui.rounded(t.surfaceSoft, 1000f, t.line, (1 * density).toInt())
        binding.btnRec.setTextColor(t.text)
        binding.tvSpeed.setTextColor(t.accent)
        runCatching { binding.pageSlider.progressTintList = android.content.res.ColorStateList.valueOf(t.accent) }
        runCatching { binding.pageSlider.thumbTintList = android.content.res.ColorStateList.valueOf(t.accent) }
        runCatching {
            binding.pageSlider.progressBackgroundTintList = android.content.res.ColorStateList.valueOf(t.line)
        }
        binding.btnPrev.background = Ui.rounded(t.surfaceSoft, 1000f, t.line, (1 * density).toInt())
        binding.btnPrev.setTextColor(t.text)
        binding.btnNext.background = Ui.rounded(t.accent, 1000f, null, 0)
        binding.btnNext.setTextColor(t.onAccent)
        binding.errorText.setTextColor(t.text)
        binding.errorDetail.setTextColor(t.dim)
        binding.btnErrorBack.background = Ui.rounded(t.accent, 1000f)
        binding.btnErrorBack.setTextColor(t.onAccent)
    }

    private fun setupControls() {
        binding.btnBack.setOnClickListener { finish() }
        binding.btnErrorBack.setOnClickListener { finish() }
        binding.btnPrev.setOnClickListener { goTo(currentPage - 1) }
        binding.btnNext.setOnClickListener { goTo(currentPage + 1) }

        binding.btnPlay.setOnClickListener { onPlayPauseTap() }
        binding.btnStop.setOnClickListener {
            ReadService.command(this, ReadService.ACTION_STOP)
            updatePlayUi(ReadState.snap)
        }
        binding.btnRec.setOnClickListener { onRecTap() }
        binding.tvSpeed.setOnClickListener { cycleSpeed() }
        binding.btnPlay.setOnLongClickListener {
            startReadingFromCurrentPage()
            true
        }

        binding.pageSlider.setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
            override fun onProgressChanged(seekBar: SeekBar?, progress: Int, fromUser: Boolean) {
                if (fromUser && pageCount > 0) {
                    binding.tvCounter.text = getString(
                        R.string.reader_page_of, progress + 1, pageCount
                    )
                }
            }

            override fun onStartTrackingTouch(seekBar: SeekBar?) = Unit

            override fun onStopTrackingTouch(seekBar: SeekBar?) {
                val target = seekBar?.progress ?: return
                if (target != currentPage) {
                    goTo(target)
                } else {
                    updateChrome(currentPage)
                }
            }
        })
    }

    private fun openPdf(file: File, startPage: Int) {
        runOnPdf {
            try {
                val pfd = ParcelFileDescriptor.open(file, ParcelFileDescriptor.MODE_READ_ONLY)
                val pdf = try {
                    PdfRenderer(pfd)
                } catch (t: Throwable) {
                    runCatching { pfd.close() }
                    throw t
                }
                val count = pdf.pageCount
                mainHandler.post {
                    if (isFinishing || isDestroyed || count <= 0) {
                        runCatching { pdf.close() }
                        if (count <= 0 && !isFinishing && !isDestroyed) showError()
                        return@post
                    }
                    renderer = pdf
                    pageCount = count
                    binding.pageSlider.max = (count - 1).coerceAtLeast(0)
                    renderPage(startPage.coerceIn(0, count - 1), notifyService = false)
                }
            } catch (_: Throwable) {
                mainHandler.post {
                    if (!isFinishing && !isDestroyed) showError()
                }
            }
        }
    }

    private fun renderPage(page: Int, notifyService: Boolean) {
        if (pageCount <= 0) return
        val target = page.coerceIn(0, pageCount - 1)
        currentPage = target
        val myGeneration = ++generation

        // Sayfa seçilir seçilmez kaydet: çizim sürerken geri basılsa bile ilerleme kaybolmaz.
        store.updateProgress(bookId, target, pageCount)
        if (notifyService && ReadState.snap.bookId == bookId) {
            ReadService.command(this, ReadService.ACTION_SEEK, bookId, target)
        } else if (!(ReadState.snap.bookId == bookId && ReadState.snap.playing)) {
            // Okuma yokken bile sayfanın sesi arka planda hazırlansın.
            ReadService.prepare(this, bookId, target)
        }
        updateChrome(target)
        binding.loading.isVisible = true
        binding.errorBox.isVisible = false

        runOnPdf {
            if (myGeneration != generation) return@runOnPdf
            val pdf = renderer ?: return@runOnPdf
            try {
                val bitmap = renderBitmap(pdf, target)
                mainHandler.post {
                    if (myGeneration != generation || isFinishing || isDestroyed) {
                        bitmap.recycle()
                        return@post
                    }
                    binding.pageView.setPageBitmap(bitmap)
                    binding.loading.isVisible = false
                }
            } catch (_: Throwable) {
                mainHandler.post {
                    if (myGeneration == generation && !isFinishing && !isDestroyed) showError()
                }
            }
        }
    }

    private fun renderBitmap(pdf: PdfRenderer, page: Int): Bitmap {
        val screenWidth = resources.displayMetrics.widthPixels
        val wantedWidth = (screenWidth * 1.75f).roundToInt().coerceIn(1200, 2000)

        pdf.openPage(page).use { p ->
            if (p.width <= 0 || p.height <= 0) throw IllegalStateException("Geçersiz sayfa")
            var width = wantedWidth
            var height = (p.height.toFloat() * width / p.width.toFloat())
                .roundToInt()
                .coerceAtLeast(1)
            val maxPixels = 24L * 1024L * 1024L
            if (width.toLong() * height.toLong() > maxPixels) {
                val factor = sqrt(maxPixels.toDouble() / (width.toLong() * height.toLong())).toFloat()
                width = (width * factor).toInt().coerceAtLeast(1)
                height = (height * factor).toInt().coerceAtLeast(1)
            }
            val bitmap = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
            try {
                bitmap.eraseColor(Color.WHITE)
                p.render(bitmap, null, null, PdfRenderer.Page.RENDER_MODE_FOR_DISPLAY)
                return bitmap
            } catch (t: Throwable) {
                bitmap.recycle()
                throw t
            }
        }
    }

    private fun goTo(page: Int) {
        if (pageCount <= 0) return
        val target = page.coerceIn(0, pageCount - 1)
        if (target == currentPage && binding.loading.isVisible.not()) return
        renderPage(target, notifyService = true)
    }

    private fun updateChrome(page: Int) {
        binding.tvCounter.text = getString(R.string.reader_page_of, page + 1, pageCount)
        if (binding.pageSlider.progress != page) binding.pageSlider.progress = page

        val hasPrev = page > 0
        binding.btnPrev.isEnabled = hasPrev
        binding.btnPrev.alpha = if (hasPrev) 1f else 0.38f

        val hasNext = page < pageCount - 1
        binding.btnNext.isEnabled = hasNext
        binding.btnNext.alpha = if (hasNext) 1f else 0.38f
    }

    // ── Sesli okuma ──────────────────────────────────────────

    private fun updatePlayUi(snap: ReadState.Snap) {
        val sameBook = snap.bookId == bookId
        val playing = sameBook && snap.playing
        binding.btnPlay.text = if (playing) "⏸" else "▶"
        binding.btnPlay.contentDescription = getString(if (playing) R.string.reader_pause else R.string.reader_play)

        val status = when {
            !snap.message.isNullOrBlank() && sameBook -> snap.message
            playing -> getString(R.string.reader_status_playing)
            sameBook && snap.stopped -> getString(R.string.reader_status_stopped)
            sameBook && snap.pageCount > 0 -> getString(R.string.reader_status_paused)
            else -> getString(R.string.reader_status_idle)
        }
        binding.tvReadStatus.text = status

        val chunk = if (sameBook) snap.chunkText.trim() else ""
        binding.tvReadChunk.isVisible = chunk.isNotEmpty()
        if (chunk.isNotEmpty()) binding.tvReadChunk.text = chunk
    }

    private fun onPlayPauseTap() {
        val snap = ReadState.snap
        if (snap.bookId == bookId && snap.playing) {
            ReadService.command(this, ReadService.ACTION_PAUSE)
            return
        }
        if (snap.bookId == bookId && snap.pageCount > 0) {
            ReadService.command(this, ReadService.ACTION_PLAY)
        } else {
            startReadingFromCurrentPage()
        }
    }

    private fun startReadingFromCurrentPage() {
        ReadService.command(this, ReadService.ACTION_OPEN_AND_PLAY, bookId, currentPage, 0)
        binding.tvReadStatus.text = getString(R.string.reader_engine_preparing)
    }

    private fun onRecTap() {
        if (recording) return
        val pdfFile = File(store.booksDir, book?.fileName ?: return)
        if (!pdfFile.exists()) {
            Toast.makeText(this, R.string.reader_missing, Toast.LENGTH_SHORT).show()
            return
        }
        recording = true
        binding.btnRec.isEnabled = false
        binding.btnRec.alpha = 0.55f
        binding.btnRec.text = getString(R.string.reader_recording)
        val page = currentPage
        val outFile = PageRecorder.recordingFile(store.recordingsDir, bookId, page)
        Toast.makeText(this, R.string.reader_recording, Toast.LENGTH_SHORT).show()
        PageRecorder.record(
            context = this,
            bookId = bookId,
            page = page,
            sourcePdf = pdfFile,
            outFile = outFile,
            onDone = {
                if (isFinishing || isDestroyed) return@record
                recording = false
                binding.btnRec.isEnabled = true
                binding.btnRec.alpha = 1f
                binding.btnRec.text = getString(R.string.reader_rec_btn)
                val title = book?.title ?: getString(R.string.record_no_book)
                AlertDialog.Builder(this)
                    .setTitle(R.string.record_ready_title)
                    .setMessage(getString(R.string.record_ready_text, title, page + 1))
                    .setPositiveButton(R.string.record_open) { _, _ ->
                        startActivity(android.content.Intent(this, RecordingsActivity::class.java))
                    }
                    .setNegativeButton(R.string.ok, null)
                    .show()
            },
            onError = { message ->
                if (isFinishing || isDestroyed) return@record
                recording = false
                binding.btnRec.isEnabled = true
                binding.btnRec.alpha = 1f
                binding.btnRec.text = getString(R.string.reader_rec_btn)
                Toast.makeText(this, message.ifBlank { getString(R.string.reader_rec_failed) }, Toast.LENGTH_LONG).show()
            }
        )
    }

    private fun cycleSpeed() {
        val current = TtsManager.rate(this)
        var next = SPEED_STEPS.last()
        for (step in SPEED_STEPS) {
            if (step > current + 0.01f) {
                next = step
                break
            }
        }
        ReadService.setRate(this, next)
        updateSpeedLabel()
    }

    private fun updateSpeedLabel() {
        val rate = TtsManager.rate(this)
        binding.tvSpeed.text = String.format(Locale.US, "%.2fx", rate).replace(".00x", ".0x")
    }

    private fun showError(messageRes: Int? = null, showDetail: Boolean = true) {
        generation++
        binding.loading.isVisible = false
        binding.pageView.setPageBitmap(null)
        binding.errorBox.isVisible = true
        binding.errorText.setText(messageRes ?: R.string.reader_error)
        binding.errorDetail.isVisible = showDetail
        binding.pageSlider.isEnabled = false
        binding.btnPrev.isEnabled = false
        binding.btnPrev.alpha = 0.38f
        binding.btnNext.isEnabled = false
        binding.btnNext.alpha = 0.38f
    }

    private fun runOnPdf(block: () -> Unit) {
        try {
            pdfExecutor.execute(block)
        } catch (_: RejectedExecutionException) {
            // Ekran kapanırken gelen geç iş isteği yok sayılır.
        }
    }

    override fun onDestroy() {
        generation++
        mainHandler.removeCallbacks(adTicker)
        banner.destroy()
        runOnPdf {
            runCatching { renderer?.close() }
            renderer = null
        }
        pdfExecutor.shutdown()
        super.onDestroy()
    }

}
