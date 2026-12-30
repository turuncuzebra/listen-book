package com.umay.pdfreader

import android.content.Intent
import android.graphics.Bitmap
import android.graphics.Color
import android.graphics.pdf.PdfRenderer
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.os.ParcelFileDescriptor
import android.text.SpannableString
import android.text.Spanned
import android.text.style.BackgroundColorSpan
import android.text.style.ForegroundColorSpan
import android.text.style.StyleSpan
import android.graphics.Typeface
import android.view.View
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.SeekBar
import android.widget.Toast
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.app.AppCompatActivity
import androidx.core.view.ViewCompat
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.isVisible
import com.umay.pdfreader.ads.BannerAd
import com.umay.pdfreader.data.Annotations
import com.umay.pdfreader.data.Book
import com.umay.pdfreader.data.BookText
import com.umay.pdfreader.data.GeminiClient
import com.umay.pdfreader.data.ReadingStats
import com.umay.pdfreader.data.LibraryStore
import com.umay.pdfreader.data.ReadingPrefs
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
import kotlin.math.ceil
import kotlin.math.roundToInt
import kotlin.math.sqrt

class ReaderActivity : AppCompatActivity() {

    companion object {
        const val EXTRA_BOOK_ID = "book_id"
        const val EXTRA_START_PAGE = "start_page"
        private const val AD_CHECK_MS = 15_000L
        private const val RECORD_CONFIRM_LIMIT = 40
        private val SPEED_STEPS = floatArrayOf(0.75f, 1.0f, 1.25f, 1.5f, 1.75f, 2.0f)
        private val SLEEP_STEPS = intArrayOf(0, 15, 30, 45, 60)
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
    private var isTextBook = false

    private val pdfExecutor = Executors.newSingleThreadExecutor()
    private val mainHandler = Handler(Looper.getMainLooper())

    // Okuma sayacı + kelime vurgulama
    private var liveMs = 0L
    private var lastTickAt = 0L
    private var karaokeKey = ""
    private var chunkStartAt = 0L

    private val playTicker = object : Runnable {
        override fun run() {
            if (isFinishing || isDestroyed) return
            val snap = ReadState.snap
            val playing = snap.bookId == bookId && snap.playing
            val now = System.currentTimeMillis()
            if (playing) {
                if (lastTickAt > 0L) liveMs += (now - lastTickAt).coerceAtMost(1000L)
                lastTickAt = now
            } else {
                lastTickAt = 0L
            }
            updateKaraokeAndTimer(snap, playing)
            mainHandler.postDelayed(this, 200L)
        }
    }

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
        isTextBook = BookText.isTextFormat(found.format)

        binding.tvTitle.text = found.title
        binding.textScroll.isVisible = isTextBook
        binding.pageView.isVisible = !isTextBook
        setupControls()
        applyTheme(ThemeManager.theme(this))
        updateSpeedLabel()
        mainHandler.postDelayed(playTicker, 200L)

        val file = File(store.booksDir, found.fileName)
        if (!file.exists()) {
            showError(R.string.reader_missing, showDetail = false)
            return
        }

        val wanted = intent.getIntExtra(EXTRA_START_PAGE, found.currentPage)
            .coerceIn(0, (found.pageCount - 1).coerceAtLeast(0))
        if (isTextBook) {
            pageCount = found.pageCount.coerceAtLeast(1)
            binding.pageSlider.max = (pageCount - 1).coerceAtLeast(0)
            renderPage(wanted, notifyService = false)
        } else {
            openPdf(file, wanted)
        }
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
        updateStar()
        banner.refresh()
        mainHandler.removeCallbacks(adTicker)
        mainHandler.postDelayed(adTicker, AD_CHECK_MS)
        mainHandler.removeCallbacks(playTicker)
        mainHandler.postDelayed(playTicker, 200L)
    }

    override fun onPause() {
        mainHandler.removeCallbacks(adTicker)
        mainHandler.removeCallbacks(playTicker)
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
        binding.btnSearch.setTextColor(t.text)
        binding.btnMore.setTextColor(t.text)
        binding.tvTitle.setTextColor(t.text)
        binding.tvReadStatus.setTextColor(t.accent)
        binding.tvCounter.background = Ui.rounded(t.accentSoft, 1000f, t.accent, (1 * density).toInt())
        binding.tvCounter.setTextColor(t.accent)
        val frameColor = if (t.dark) Color.parseColor("#081226") else Color.parseColor("#DCE6F5")
        binding.pageFrame.setBackgroundColor(if (isTextBook) (if (t.dark) t.surface else Color.WHITE) else frameColor)
        binding.tvTextPage.setTextColor(t.text)
        Ui.progressTint(binding.loading, t.accent)

        binding.bottomBar.background = Ui.rounded(t.surface, 0f, t.line, (1 * density).toInt()).apply {
            setCornerRadius(0f)
        }
        // Okunan cümle çubuğu: koyu turuncu zemin, beyaz büyük yazı.
        binding.tvReadChunk.background = Ui.rounded(
            Color.parseColor("#B23A00"), 18f * density, t.accent, (1.5f * density).toInt()
        )
        binding.tvReadChunk.setTextColor(Color.WHITE)
        binding.eqView.setAccent(t.accent)
        binding.tvTimer.setTextColor(t.accent)
        binding.btnPlay.background = Ui.rounded(t.accent, 1000f, null, 0)
        binding.btnPlay.setTextColor(t.onAccent)
        binding.btnStop.background = Ui.rounded(t.surfaceSoft, 1000f, t.line, (1 * density).toInt())
        binding.btnStop.setTextColor(t.text)
        binding.btnRec.background = Ui.rounded(t.surfaceSoft, 1000f, t.line, (1 * density).toInt())
        binding.btnRec.setTextColor(t.text)
        binding.tvSpeed.setTextColor(t.accent)
        binding.tvSleep.setTextColor(t.accent)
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
        updateStar()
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
        binding.tvSleep.setOnClickListener { cycleSleep() }
        binding.btnSearch.setOnClickListener { showSearchDialog() }
        binding.btnStar.setOnClickListener { toggleBookmark() }
        binding.btnMore.setOnClickListener { showMoreMenu() }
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

        if (isTextBook) {
            runOnPdf {
                if (myGeneration != generation) return@runOnPdf
                val b = book ?: return@runOnPdf
                val text = runCatching { BookText.pageText(store, b, target) }.getOrDefault("")
                mainHandler.post {
                    if (myGeneration != generation || isFinishing || isDestroyed) return@post
                    showTextPage(text)
                }
            }
            return
        }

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

    private fun showTextPage(text: String) {
        binding.tvTextPage.text = text.ifBlank { getString(R.string.reader_empty_text_page) }
        binding.tvTextPage.textSize = 17f * ReadingPrefs.fontScale(this)
        binding.textScroll.scrollTo(0, 0)
        binding.loading.isVisible = false
        binding.errorBox.isVisible = false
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
        updateStar()
    }

    private fun updateStar() {
        val marked = Annotations.bookmarkAt(this, bookId, currentPage) != null
        binding.btnStar.text = if (marked) "★" else "☆"
        binding.btnStar.setTextColor(
            if (marked) ThemeManager.theme(this).accent else ThemeManager.theme(this).text
        )
    }

    // ── Yer imi, not, paylaşım ───────────────────────────────

    private fun toggleBookmark() {
        val pageText = runCatching { book?.let { BookText.pageText(store, it, currentPage) } }.getOrNull() ?: ""
        val added = Annotations.toggleBookmark(this, bookId, currentPage, excerpt(pageText))
        updateStar()
        Toast.makeText(
            this,
            if (added) R.string.bookmark_added else R.string.bookmark_removed,
            Toast.LENGTH_SHORT
        ).show()
    }

    private fun excerpt(text: String): String =
        text.replace(Regex("\\s+"), " ").trim().take(400)

    private fun addNoteDialog() {
        val density = resources.displayMetrics.density
        val input = EditText(this).apply {
            hint = getString(R.string.note_hint)
            minLines = 3
            maxLines = 8
            gravity = android.view.Gravity.TOP or android.view.Gravity.START
            setPadding((12 * density).toInt(), (10 * density).toInt(), (12 * density).toInt(), (10 * density).toInt())
        }
        val pad = (16 * density).toInt()
        val wrap = FrameLayout(this).apply {
            setPadding(pad, pad / 2, pad, 0)
            addView(input)
        }
        val page = currentPage
        AlertDialog.Builder(this)
            .setTitle(getString(R.string.note_dialog_title) + " • " + getString(R.string.reader_page_of, page + 1, pageCount))
            .setView(wrap)
            .setPositiveButton(R.string.note_save) { _, _ ->
                val note = input.text.toString().trim()
                if (note.isEmpty()) return@setPositiveButton
                val b = book ?: return@setPositiveButton
                runOnPdf {
                    val text = runCatching { BookText.pageText(store, b, page) }.getOrDefault("")
                    Annotations.addNote(this, bookId, page, note, excerpt(text))
                    mainHandler.post {
                        if (!isFinishing && !isDestroyed) {
                            Toast.makeText(this, R.string.note_saved, Toast.LENGTH_SHORT).show()
                        }
                    }
                }
            }
            .setNegativeButton(R.string.cancel, null)
            .show()
    }

    private fun showBookmarksDialog() {
        val entries = Annotations.all(this, bookId)
        if (entries.isEmpty()) {
            Toast.makeText(this, R.string.bookmarks_empty, Toast.LENGTH_SHORT).show()
            return
        }
        val labels = entries.map { e ->
            val tag = if (e.kind == "note") "📝" else "☆"
            val extra = if (e.kind == "note") " — " + e.note.replace(Regex("\\s+"), " ").take(40) else ""
            "$tag " + getString(R.string.reader_page_of, e.page + 1, pageCount) + extra
        }.toTypedArray()
        AlertDialog.Builder(this)
            .setTitle(getString(R.string.menu_bookmarks_notes, entries.size))
            .setItems(labels) { _, which ->
                val entry = entries[which]
                val options = arrayOf(
                    getString(R.string.entry_goto),
                    getString(R.string.entry_share),
                    getString(R.string.entry_delete)
                )
                AlertDialog.Builder(this)
                    .setTitle(labels[which])
                    .setItems(options) { _, opt ->
                        when (opt) {
                            0 -> goTo(entry.page)
                            1 -> shareEntry(entry)
                            2 -> {
                                Annotations.remove(this, entry.id)
                                updateStar()
                                Toast.makeText(this, R.string.entry_deleted, Toast.LENGTH_SHORT).show()
                            }
                        }
                    }
                    .show()
            }
            .setNegativeButton(R.string.cancel, null)
            .show()
    }

    private fun shareEntry(entry: Annotations.Entry) {
        val sb = StringBuilder()
        if (entry.kind == "note") {
            sb.append(getString(R.string.share_note_header, entry.page + 1)).append("\n")
            sb.append(entry.note).append("\n\n")
        }
        sb.append(getString(R.string.share_page_header, book?.title ?: "", entry.page + 1)).append("\n\n")
        if (entry.text.isNotBlank()) sb.append(entry.text).append("\n\n")
        sb.append(getString(R.string.share_signature))
        shareText(sb.toString())
    }

    private fun sharePage() {
        val b = book ?: return
        val page = currentPage
        runOnPdf {
            val text = runCatching { BookText.pageText(store, b, page) }.getOrDefault("")
            mainHandler.post {
                if (isFinishing || isDestroyed) return@post
                val body = getString(R.string.share_page_header, b.title, page + 1) + "\n\n" +
                    excerptPage(text) + "\n\n" + getString(R.string.share_signature)
                shareText(body)
            }
        }
    }

    private fun excerptPage(text: String): String {
        val clean = text.replace(Regex("[ \\t]+"), " ").trim()
        return if (clean.length > 4000) clean.take(4000) + "…" else clean
    }

    private fun shareText(text: String) {
        runCatching {
            val send = Intent(Intent.ACTION_SEND).apply {
                type = "text/plain"
                putExtra(Intent.EXTRA_TEXT, text)
            }
            startActivity(Intent.createChooser(send, getString(R.string.share_chooser)))
        }.onFailure {
            Toast.makeText(this, R.string.reader_error, Toast.LENGTH_SHORT).show()
        }
    }

    // ── Metin içi arama ──────────────────────────────────────

    private fun showSearchDialog() {
        val density = resources.displayMetrics.density
        val input = EditText(this).apply {
            hint = getString(R.string.search_hint)
            setSingleLine(true)
        }
        val pad = (16 * density).toInt()
        val wrap = FrameLayout(this).apply {
            setPadding(pad, pad / 2, pad, 0)
            addView(input)
        }
        AlertDialog.Builder(this)
            .setTitle(R.string.search_title)
            .setView(wrap)
            .setPositiveButton(R.string.search_action) { _, _ ->
                val q = input.text.toString().trim()
                if (q.isNotEmpty()) runSearch(q)
            }
            .setNegativeButton(R.string.cancel, null)
            .show()
    }

    private fun runSearch(query: String) {
        val b = book ?: return
        Toast.makeText(this, R.string.search_running, Toast.LENGTH_SHORT).show()
        runOnPdf {
            val results = runCatching { BookText.search(store, b, query, 80) }.getOrDefault(emptyList())
            mainHandler.post {
                if (isFinishing || isDestroyed) return@post
                if (results.isEmpty()) {
                    Toast.makeText(this, R.string.search_empty, Toast.LENGTH_SHORT).show()
                    return@post
                }
                val labels = results.map {
                    getString(R.string.search_result_item, it.first + 1, it.second.take(90))
                }.toTypedArray()
                AlertDialog.Builder(this)
                    .setTitle(getString(R.string.search_results_title, results.size))
                    .setItems(labels) { _, which ->
                        val page = results[which].first
                        goTo(page)
                        ReadService.findAndPlay(this, bookId, page, query)
                    }
                    .setNegativeButton(R.string.cancel, null)
                    .show()
            }
        }
    }

    // ── Toplu seslendirme ────────────────────────────────────

    private fun showRecordDialog() {
        val options = ArrayList<Pair<String, List<Int>>>()
        options.add(
            getString(R.string.record_opt_page, currentPage + 1) to listOf(currentPage)
        )
        val nextEnd = (currentPage + 5).coerceAtMost(pageCount - 1)
        if (nextEnd > currentPage) {
            options.add(
                getString(R.string.record_opt_next5, currentPage + 1, nextEnd + 1) to (currentPage..nextEnd).toList()
            )
        }
        val restCount = pageCount - currentPage
        if (restCount > 1) {
            options.add(
                getString(R.string.record_opt_rest, restCount) to (currentPage until pageCount).toList()
            )
        }
        if (pageCount > 1) {
            options.add(
                getString(R.string.record_opt_all, pageCount) to (0 until pageCount).toList()
            )
        }
        AlertDialog.Builder(this)
            .setTitle(R.string.record_dialog_title)
            .setItems(options.map { it.first }.toTypedArray()) { _, which ->
                val pages = options[which].second
                if (pages.size > RECORD_CONFIRM_LIMIT) {
                    AlertDialog.Builder(this)
                        .setTitle(R.string.record_confirm_title)
                        .setMessage(getString(R.string.record_confirm_text, pages.size))
                        .setPositiveButton(R.string.record_confirm_yes) { _, _ -> startRecord(pages) }
                        .setNegativeButton(R.string.cancel, null)
                        .show()
                } else {
                    startRecord(pages)
                }
            }
            .setNegativeButton(R.string.cancel, null)
            .show()
    }

    private fun onRecTap() {
        startRecord(listOf(currentPage))
    }

    private fun startRecord(pages: List<Int>) {
        if (recording) return
        val b = book ?: return
        val source = File(store.booksDir, b.fileName)
        if (!source.exists()) {
            Toast.makeText(this, R.string.reader_missing, Toast.LENGTH_SHORT).show()
            return
        }
        recording = true
        binding.btnRec.isEnabled = false
        binding.btnRec.alpha = 0.55f
        binding.btnRec.text = getString(R.string.reader_recording)
        val outFile = PageRecorder.rangeFile(store.recordingsDir, bookId, pages, pageCount)
        Toast.makeText(this, R.string.reader_recording, Toast.LENGTH_SHORT).show()
        PageRecorder.recordPages(
            context = this,
            pages = pages,
            outFile = outFile,
            textProvider = { p -> BookText.pageText(store, b, p) },
            skipArabic = ReadingPrefs.skipArabic(this),
            onProgress = { i, total ->
                if (!recording || isFinishing || isDestroyed) return@recordPages
                binding.btnRec.text = getString(R.string.reader_rec_progress, i, total)
            },
            onDone = {
                if (isFinishing || isDestroyed) return@recordPages
                recording = false
                binding.btnRec.isEnabled = true
                binding.btnRec.alpha = 1f
                binding.btnRec.text = getString(R.string.reader_rec_btn)
                val title = book?.title ?: getString(R.string.record_no_book)
                val message = if (pages.size == 1) {
                    getString(R.string.record_ready_text, title, pages.first() + 1)
                } else {
                    getString(R.string.record_ready_multi, title, pages.size)
                }
                AlertDialog.Builder(this)
                    .setTitle(R.string.record_ready_title)
                    .setMessage(message)
                    .setPositiveButton(R.string.record_open) { _, _ ->
                        startActivity(Intent(this, RecordingsActivity::class.java))
                    }
                    .setNegativeButton(R.string.ok, null)
                    .show()
            },
            onError = { message ->
                if (isFinishing || isDestroyed) return@recordPages
                recording = false
                binding.btnRec.isEnabled = true
                binding.btnRec.alpha = 1f
                binding.btnRec.text = getString(R.string.reader_rec_btn)
                Toast.makeText(this, message.ifBlank { getString(R.string.reader_rec_failed) }, Toast.LENGTH_LONG).show()
            }
        )
    }

    // ── Menü ─────────────────────────────────────────────────

    private fun showMoreMenu() {
        val items = ArrayList<Pair<String, () -> Unit>>()
        items.add(getString(R.string.menu_add_note) to { addNoteDialog() })
        items.add(getString(R.string.menu_bookmarks_notes, Annotations.all(this, bookId).size) to { showBookmarksDialog() })
        items.add(getString(R.string.menu_share_page) to { sharePage() })
        items.add(getString(R.string.menu_record_pages) to { showRecordDialog() })
        items.add(getString(R.string.menu_ai_page) to { runAiSummary(false) })
        items.add(getString(R.string.menu_ai_book) to { runAiSummary(true) })
        if (isTextBook) {
            items.add(getString(R.string.menu_font_bigger) to { changeFont(0.12f) })
            items.add(getString(R.string.menu_font_smaller) to { changeFont(-0.12f) })
        }
        AlertDialog.Builder(this)
            .setTitle(R.string.menu_more_title)
            .setItems(items.map { it.first }.toTypedArray()) { _, which -> items[which].second() }
            .setNegativeButton(R.string.cancel, null)
            .show()
    }

    // ── Yapay zekâ özeti (Gemini) ────────────────────────────
    private fun runAiSummary(wholeBook: Boolean) {
        val b = book ?: return
        Toast.makeText(this, R.string.ai_working, Toast.LENGTH_SHORT).show()
        val pageNo = currentPage
        Thread {
            try {
                val key = ReadingPrefs.geminiKey(applicationContext)
                val source: String
                val prompt: String
                if (wholeBook) {
                    val sb = StringBuilder()
                    val limit = minOf(pageCount.coerceAtLeast(1), 12)
                    for (i in 0 until limit) {
                        val t = runCatching { BookText.pageText(store, b, i) }.getOrDefault("")
                        if (t.isNotBlank()) sb.append("\n[Sayfa ${i + 1}]\n").append(t)
                    }
                    source = sb.toString()
                    if (source.isBlank()) throw IllegalStateException("Kitapta okunabilir metin bulunamadı")
                    prompt = GeminiClient.bookSummaryPrompt(b.title, source)
                } else {
                    source = runCatching { BookText.pageText(store, b, pageNo) }.getOrDefault("")
                    if (source.isBlank()) throw IllegalStateException("Bu sayfada okunabilir metin yok (taranmış sayfa olabilir)")
                    prompt = GeminiClient.pageSummaryPrompt(b.title, pageNo, source)
                }
                val out = GeminiClient.ask(key, prompt)
                runOnUiThread {
                    if (isFinishing || isDestroyed) return@runOnUiThread
                    AlertDialog.Builder(this)
                        .setTitle(
                            if (wholeBook) getString(R.string.ai_title_book)
                            else getString(R.string.ai_title_page, pageNo + 1)
                        )
                        .setMessage(out)
                        .setPositiveButton(R.string.ok, null)
                        .show()
                }
            } catch (t: Throwable) {
                runOnUiThread {
                    if (isFinishing || isDestroyed) return@runOnUiThread
                    Toast.makeText(
                        this,
                        getString(R.string.ai_error, t.message ?: "bilinmeyen hata"),
                        Toast.LENGTH_LONG
                    ).show()
                }
            }
        }.start()
    }

    private fun changeFont(delta: Float) {
        ReadingPrefs.setFontScale(this, ReadingPrefs.fontScale(this) + delta)
        if (isTextBook) {
            renderPage(currentPage, notifyService = false)
        }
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
        if (sameBook && chunk.isNotEmpty()) karaokeKey = "" // yeni cümlede vurgu baştan başlasın

        val remainingMs = snap.sleepUntil - System.currentTimeMillis()
        if (snap.sleepUntil > 0L && remainingMs > 0L) {
            val mins = ceil(remainingMs / 60_000.0).toInt().coerceAtLeast(1)
            binding.tvSleep.text = getString(R.string.sleep_label, mins)
        } else {
            binding.tvSleep.text = getString(R.string.sleep_btn)
        }
    }

    private fun updateKaraokeAndTimer(snap: ReadState.Snap, playing: Boolean) {
        val sameBook = snap.bookId == bookId
        val chunk = if (sameBook) snap.chunkText.trim() else ""
        val now = System.currentTimeMillis()

        binding.eqRow.isVisible = sameBook && (snap.pageCount > 0 || liveMs > 0L)
        binding.eqView.setSpeaking(playing)
        binding.eqView.setSpeechProgress(if (playing) ((now - chunkStartAt) % 4000L) / 4000f else 0f)

        binding.tvReadChunk.isVisible = chunk.isNotEmpty()
        if (chunk.isNotEmpty()) {
            val key = "${snap.chunkIndex}|$chunk"
            if (key != karaokeKey) {
                karaokeKey = key
                chunkStartAt = now
            }
            val rate = TtsManager.rate(this).coerceAtLeast(0.5f)
            val estMs = (chunk.length * 62.0 / rate).coerceIn(700.0, 45000.0).toLong()
            val frac = if (playing) ((now - chunkStartAt).toDouble() / estMs).coerceIn(0.0, 1.0) else 0.0
            val sp = SpannableString(chunk)
            var wordIndex = 0
            var i = 0
            val n = chunk.length
            while (i < n) {
                while (i < n && chunk[i].isWhitespace()) i++
                val start = i
                while (i < n && !chunk[i].isWhitespace()) i++
                val end = i
                if (end > start) {
                    val totalWords = chunk.split(Regex("\\s+")).size
                    val active = (frac * totalWords).toInt().coerceIn(0, totalWords - 1)
                    if (wordIndex == active && playing) {
                        sp.setSpan(ForegroundColorSpan(Color.YELLOW), start, end, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
                        sp.setSpan(StyleSpan(Typeface.BOLD), start, end, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
                        sp.setSpan(BackgroundColorSpan(0x55FFFFFF), start, end, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
                    } else if (wordIndex < active) {
                        sp.setSpan(ForegroundColorSpan(Color.parseColor("#FFE0B2")), start, end, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
                    }
                    wordIndex++
                }
            }
            binding.tvReadChunk.text = sp
        }

        // Sayaç: toplam dinlenen / bu oturumda canlı
        val totalSec = ReadingStats.bookSeconds(this, bookId)
        val liveSec = liveMs / 1000L
        binding.tvTimer.text = getString(
            R.string.timer_format,
            formatTotal(totalSec),
            formatLive(liveSec)
        )
    }

    private fun formatTotal(sec: Long): String = "${sec / 60}dk"

    private fun formatLive(sec: Long): String {
        val m = sec / 60
        val s = sec % 60
        return if (m > 0) "${m}dk ${s}sn" else "${s}sn"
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

    private fun cycleSleep() {
        val until = ReadState.snap.sleepUntil
        val remainingMin = if (until > System.currentTimeMillis()) {
            ceil((until - System.currentTimeMillis()) / 60_000.0).toInt()
        } else 0
        var next = 0
        for (step in SLEEP_STEPS) {
            if (step > remainingMin) {
                next = step
                break
            }
        }
        ReadService.setSleep(this, next)
        if (next > 0) {
            Toast.makeText(this, getString(R.string.sleep_set, next), Toast.LENGTH_SHORT).show()
            binding.tvSleep.text = getString(R.string.sleep_label, next)
        } else {
            Toast.makeText(this, R.string.sleep_off, Toast.LENGTH_SHORT).show()
            binding.tvSleep.text = getString(R.string.sleep_btn)
        }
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
        mainHandler.removeCallbacks(playTicker)
        banner.destroy()
        runOnPdf {
            runCatching { renderer?.close() }
            renderer = null
        }
        pdfExecutor.shutdown()
        super.onDestroy()
    }

}
