package com.umay.pdfreader

import android.Manifest
import android.animation.ObjectAnimator
import android.animation.PropertyValuesHolder
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Color
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.LayerDrawable
import android.net.Uri
import android.text.Editable
import android.text.TextWatcher
import android.widget.EditText
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.provider.OpenableColumns
import android.view.View
import android.view.animation.AccelerateDecelerateInterpolator
import android.widget.Toast
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.ContextCompat
import androidx.core.view.ViewCompat
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.isVisible
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import com.umay.pdfreader.ads.AdController
import com.umay.pdfreader.ads.BannerAd
import com.umay.pdfreader.data.Book
import com.umay.pdfreader.data.LibraryStore
import com.umay.pdfreader.data.PdfTools
import com.umay.pdfreader.data.TextImport
import com.umay.pdfreader.data.TextPages
import com.umay.pdfreader.databinding.ActivityMainBinding
import com.umay.pdfreader.tts.ReadState
import com.umay.pdfreader.ui.BookAdapter
import com.umay.pdfreader.ui.GlowBorderDrawable
import com.umay.pdfreader.ui.ThemeManager
import com.umay.pdfreader.ui.Ui
import com.umay.pdfreader.ui.UiTheme
import com.umay.pdfreader.widget.ListenWidgetProvider
import java.io.File
import java.util.UUID
import java.util.concurrent.Executors

class MainActivity : AppCompatActivity() {

    private lateinit var binding: ActivityMainBinding
    private lateinit var store: LibraryStore
    private lateinit var banner: BannerAd
    private var adapter: BookAdapter? = null

    private val ioExecutor = Executors.newSingleThreadExecutor()
    private val mainHandler = Handler(Looper.getMainLooper())
    private var importing = false
    private var filterFavorites = false
    private var sortMode = 0 // 0: eklenme/elle sıra, 1: A→Z, 2: yazara göre
    private var searchQuery = ""
    private var lastThemeSig = ""
    private var lastStateKey = ""
    private var logoPulse: ObjectAnimator? = null

    private val adTicker = object : Runnable {
        override fun run() {
            if (!isFinishing && !isDestroyed) {
                banner.refresh()
                updateRewardButton()
                mainHandler.postDelayed(this, AD_CHECK_MS)
            }
        }
    }

    private val stateListener: (ReadState.Snap) -> Unit = { snap ->
        mainHandler.post {
            if (isFinishing || isDestroyed) return@post
            val key = "${snap.bookId}|${snap.page}|${snap.playing}|${snap.bookId == store.lastRead()?.id}"
            if (key != lastStateKey) {
                lastStateKey = key
                refreshUi()
            } else {
                updateHeroPlay()
            }
            if (!snap.message.isNullOrBlank()) {
                binding.heroHint.text = snap.message
            }
        }
    }

    private val pickPdf = registerForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) importPdf(uri)
    }

    private val notificationPermission = registerForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        WindowCompat.setDecorFitsSystemWindows(window, false)
        binding = ActivityMainBinding.inflate(layoutInflater)
        setContentView(binding.root)
        applyInsets(binding.root)

        store = LibraryStore(this)
        banner = BannerAd(this, binding.adContainer)
        lastThemeSig = ThemeManager.theme(this).signature

        binding.btnAdd.setOnClickListener { choosePdf() }
        binding.emptyAdd.setOnClickListener { choosePdf() }
        binding.btnSettings.setOnClickListener {
            startActivity(Intent(this, SettingsActivity::class.java))
        }
        binding.btnReward.setOnClickListener { onRewardTap() }
        binding.btnHeroOpen.setOnClickListener {
            val last = store.lastRead() ?: return@setOnClickListener
            if (last.currentPage > 0) {
                showResumeDialog(last)
            } else {
                openBook(last, 0)
            }
        }
        binding.btnHeroPlay.setOnClickListener { toggleReading() }
        binding.chipAll.setOnClickListener {
            filterFavorites = false
            refreshUi()
        }
        binding.chipFav.setOnClickListener {
            filterFavorites = true
            refreshUi()
        }
        binding.continueCard.setOnClickListener {
            store.lastRead()?.let { showResumeDialog(it) }
        }
        binding.etSearch.addTextChangedListener(object : TextWatcher {
            override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) = Unit
            override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) = Unit
            override fun afterTextChanged(s: Editable?) {
                searchQuery = s?.toString()?.trim() ?: ""
                refreshUi()
            }
        })
        binding.chipSort.setOnClickListener {
            sortMode = (sortMode + 1) % 3
            refreshUi()
        }

        adapter = BookAdapter(
            store = store,
            theme = ThemeManager.theme(this),
            onClick = { onBookTap(it) },
            onLongClick = { showBookMenu(it) }
        )
        binding.shelfRecycler.layoutManager =
            LinearLayoutManager(this, RecyclerView.HORIZONTAL, false)
        binding.shelfRecycler.adapter = adapter
        binding.shelfRecycler.setHasFixedSize(true)

        applyTheme(ThemeManager.theme(this))
        refreshUi()
        startLogoPulse()
    }

    private fun startLogoPulse() {
        logoPulse?.cancel()
        logoPulse = ObjectAnimator.ofPropertyValuesHolder(
            binding.brandLogo,
            PropertyValuesHolder.ofFloat(View.SCALE_X, 1f, 1.12f),
            PropertyValuesHolder.ofFloat(View.SCALE_Y, 1f, 1.12f),
            PropertyValuesHolder.ofFloat(View.ROTATION, -4f, 4f)
        ).apply {
            duration = 1400
            repeatCount = ObjectAnimator.INFINITE
            repeatMode = ObjectAnimator.REVERSE
            interpolator = AccelerateDecelerateInterpolator()
            start()
        }
    }

    override fun onResume() {
        super.onResume()
        startLogoPulse()
        if (!::store.isInitialized) return
        val theme = ThemeManager.theme(this)
        if (theme.signature != lastThemeSig) {
            recreate()
            return
        }
        applyTheme(theme)
        refreshUi()
        ReadState.addListener(stateListener)
        banner.refresh()
        updateRewardButton()
        mainHandler.removeCallbacks(adTicker)
        mainHandler.postDelayed(adTicker, AD_CHECK_MS)
    }

    override fun onPause() {
        logoPulse?.cancel()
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

    // ── Tema ─────────────────────────────────────────────────

    private fun applyTheme(t: UiTheme) {
        val density = resources.displayMetrics.density
        Ui.appBackground(binding.root, t)
        Ui.applySystemBars(this, binding.root, t)

        binding.brandPill.background = Ui.rounded(t.accent, 1000f)
        binding.brandPill.setTextColor(t.onAccent)
        binding.brandSub.setTextColor(t.accent)

        binding.btnSettings.background = Ui.rounded(t.surfaceSoft, 1000f, t.line, (1 * density).toInt())
        binding.btnSettings.setTextColor(t.text)

        binding.btnAdd.background = Ui.rounded(t.accent, 1000f, null, 0)
        binding.btnAdd.setTextColor(t.onAccent)

        // "Okumaya devam et" kartı sıcak/eflatun tonlarda; raf kartı mavi tonlarda (fonlar farklı).
        val heroTones = if (t.dark) {
            intArrayOf(Color.parseColor("#2A2138"), Color.parseColor("#17121F"))
        } else {
            intArrayOf(Color.parseColor("#EFE7FB"), Color.parseColor("#FBF8FF"))
        }
        binding.continueCard.background = GradientDrawable(
            GradientDrawable.Orientation.TL_BR,
            heroTones
        ).apply {
            cornerRadius = 24f * density
            setStroke((1.2f * density).toInt(), t.accent)
        }
        val glowLine = Color.argb(150, Color.red(t.accent), Color.green(t.accent), Color.blue(t.accent))
        binding.continueCard.foreground = GlowBorderDrawable(t.accent, glowLine).apply { scale = density }
        binding.shelfFrame.foreground = GlowBorderDrawable(t.accent, glowLine).apply { scale = density }
        binding.etSearch.background = Ui.rounded(t.surfaceSoft, 1000f, t.line, (1 * density).toInt())
        binding.etSearch.setTextColor(t.text)
        binding.heroCoverWrap.background = GradientDrawable(
            GradientDrawable.Orientation.TL_BR,
            intArrayOf(t.surfaceSoft, t.line)
        ).apply {
            cornerRadius = 13f * density
            setStroke((1.2f * density).toInt(), t.line)
        }
        binding.heroCoverWrap.clipToOutline = true
        binding.heroLabel.setTextColor(t.accent)
        binding.continueTitle.setTextColor(t.text)
        binding.continueMeta.setTextColor(t.dim)
        Ui.progressTint(binding.continueProgress, t.accent)
        binding.btnHeroPlay.background = Ui.rounded(t.accent, 1000f)
        binding.btnHeroPlay.setTextColor(t.onAccent)
        binding.btnHeroOpen.background = Ui.rounded(t.surfaceSoft, 1000f, t.line, (1 * density).toInt())
        binding.btnHeroOpen.setTextColor(t.text)
        binding.heroHint.setTextColor(t.dim)
        binding.heroRing.setColors(t.accent, 0x55FFFFFF, Color.WHITE)

        binding.btnReward.background = Ui.rounded(t.accentSoft, 1000f, t.accent, (1 * density).toInt())
        binding.btnReward.setTextColor(t.accent)

        binding.emptyState.background = Ui.rounded(t.surface, 22f * density, t.line, (1 * density).toInt())
        binding.emptyTitle.setTextColor(t.text)
        binding.emptyAdd.background = Ui.rounded(t.accent, 1000f)
        binding.emptyAdd.setTextColor(t.onAccent)

        binding.shelfMark.background = Ui.rounded(t.accent, 2f * density)
        binding.shelfTitle.setTextColor(t.text)
        binding.shelfCount.setTextColor(t.dim)
        binding.privacyNote.setTextColor(t.dim)
        binding.emptyShelf.setTextColor(t.dim)

        // Raflı görünüm: kitapların üstünde neon çizgi, içeride derinlikli raf arka fonu,
        // altta neon raf tahtası.
        val shelfTones = if (t.dark) {
            intArrayOf(Color.parseColor("#1C3D70"), Color.parseColor("#122A52"), Color.parseColor("#0B1B38"))
        } else {
            intArrayOf(Color.parseColor("#BFD3EE"), Color.parseColor("#DCE8F8"), Color.parseColor("#E9F1FB"))
        }
        binding.shelfFrame.background = GradientDrawable(
            GradientDrawable.Orientation.TOP_BOTTOM, shelfTones
        ).apply {
            cornerRadius = 16f * density
            setStroke((1.2f * density).toInt(), t.line)
        }
        binding.shelfFrame.clipToOutline = true

        val glow = Ui.rounded(
            Color.argb(80, Color.red(t.accent), Color.green(t.accent), Color.blue(t.accent)), 1000f
        )
        val core = Ui.rounded(t.accent, 1000f)
        val topLine = LayerDrawable(arrayOf(glow, core))
        topLine.setLayerInset(1, 0, Ui.dp(this, 3f), 0, Ui.dp(this, 3f))
        binding.shelfTopLine.background = topLine

        val plankTop = if (t.dark) Color.parseColor("#2B4573") else Color.parseColor("#B9C9E2")
        val plankBody = if (t.dark) Color.parseColor("#0D1B36") else Color.parseColor("#DCE6F5")
        val edge = Ui.rounded(t.accent, 2f * density)
        val body = GradientDrawable(GradientDrawable.Orientation.TOP_BOTTOM, intArrayOf(plankTop, plankBody)).apply {
            cornerRadius = 3f * density
        }
        val plank = LayerDrawable(arrayOf(edge, body))
        plank.setLayerInset(1, 0, Ui.dp(this, 2f), 0, 0)
        binding.shelfPlank.background = plank

        updateChips(t)
    }

    private fun updateChips(t: UiTheme) {
        val density = resources.displayMetrics.density
        val selected = { on: Boolean ->
            if (on) {
                Pair(Ui.rounded(t.accent, 1000f), t.onAccent)
            } else {
                Pair(Ui.rounded(t.surfaceSoft, 1000f, t.line, (1 * density).toInt()), t.dim)
            }
        }
        val all = selected(!filterFavorites)
        binding.chipAll.background = all.first
        binding.chipAll.setTextColor(all.second)
        val fav = selected(filterFavorites)
        binding.chipFav.background = fav.first
        binding.chipFav.setTextColor(fav.second)
        val sortChip = selected(sortMode != 0)
        binding.chipSort.background = sortChip.first
        binding.chipSort.setTextColor(sortChip.second)
    }

    // ── Kitaplık ─────────────────────────────────────────────

    private fun refreshUi() {
        val t = ThemeManager.theme(this)
        val books = store.all()
        val lastRead = store.lastRead()

        binding.continueCard.isVisible = lastRead != null
        if (lastRead != null) {
            bindHero(lastRead, t)
        }
        updateHeroPlay()

        binding.emptyState.isVisible = books.isEmpty()
        binding.shelfSection.isVisible = books.isNotEmpty()

        val query = searchQuery.lowercase(java.util.Locale.forLanguageTag("tr-TR"))
        var visible = if (filterFavorites) books.filter { it.favorite } else books
        if (query.isNotEmpty()) {
            visible = visible.filter {
                it.title.lowercase(java.util.Locale.forLanguageTag("tr-TR")).contains(query) ||
                    it.author.lowercase(java.util.Locale.forLanguageTag("tr-TR")).contains(query)
            }
        }
        visible = when (sortMode) {
            1 -> visible.sortedBy { it.title.lowercase(java.util.Locale.forLanguageTag("tr-TR")) }
            2 -> visible.sortedWith(
                compareBy<Book> { it.author.ifBlank { "zzzz" }.lowercase(java.util.Locale.forLanguageTag("tr-TR")) }
                    .thenBy { it.title.lowercase(java.util.Locale.forLanguageTag("tr-TR")) }
            )
            else -> visible
        }
        binding.chipSort.text = getString(
            when (sortMode) {
                1 -> R.string.sort_title
                2 -> R.string.sort_author
                else -> R.string.sort_added
            }
        )
        updateChips(t)
        binding.shelfCount.text = getString(R.string.book_count, visible.size)
        binding.emptyShelf.isVisible = books.isNotEmpty() && visible.isEmpty()
        binding.shelfFrame.isVisible = visible.isNotEmpty()
        adapter?.submit(visible, t)
        lastStateKey = "${ReadState.snap.bookId}|${ReadState.snap.page}|${ReadState.snap.playing}|${lastRead?.id}"
    }

    private fun bindHero(book: Book, t: UiTheme) {
        binding.continueTitle.text = book.title
        val shownPage = (book.currentPage + 1).coerceAtLeast(1)
            .coerceAtMost(book.pageCount.coerceAtLeast(1))
        binding.continueMeta.text = getString(
            R.string.resume_meta, shownPage, book.pageCount, book.progressPercent
        )
        binding.continueProgress.progress = book.progressPercent
        binding.heroRing.setPercent(book.progressPercent)

        val cover = if (book.coverName.isBlank()) null else {
            BookAdapter.CoverCache.get(File(store.coversDir, book.coverName))
        }
        if (cover != null) {
            binding.heroCover.setImageBitmap(cover)
            binding.heroCover.isVisible = true
            binding.heroCoverLetter.isVisible = false
        } else {
            binding.heroCover.setImageDrawable(null)
            binding.heroCover.isVisible = false
            binding.heroCoverLetter.isVisible = true
            binding.heroCoverLetter.text = book.title.trim().take(2)
                .uppercase(java.util.Locale.forLanguageTag("tr-TR"))
        }
        if (ReadState.snap.bookId != book.id || ReadState.snap.message.isNullOrBlank()) {
            binding.heroHint.text = getString(R.string.hero_hint)
        }
    }

    private fun updateHeroPlay() {
        val last = store.lastRead() ?: return
        val snap = ReadState.snap
        val playing = snap.playing && snap.bookId == last.id
        binding.btnHeroPlay.text = getString(if (playing) R.string.hero_pause else R.string.hero_play)
    }

    private fun toggleReading() {
        val last = store.lastRead() ?: return
        if (ReadState.snap.playing && ReadState.snap.bookId == last.id) {
            ReadService.command(this, ReadService.ACTION_PAUSE)
            return
        }
        ensureNotificationPermission()
        val startPage = last.currentPage.coerceIn(0, (last.pageCount - 1).coerceAtLeast(0))
        ReadService.command(this, ReadService.ACTION_OPEN_AND_PLAY, last.id, startPage)
    }

    private fun ensureNotificationPermission() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            val granted = ContextCompat.checkSelfPermission(
                this, Manifest.permission.POST_NOTIFICATIONS
            ) == PackageManager.PERMISSION_GRANTED
            if (!granted) {
                runCatching { notificationPermission.launch(Manifest.permission.POST_NOTIFICATIONS) }
            }
        }
    }

    private fun setAddEnabled(enabled: Boolean) {
        binding.btnAdd.alpha = if (enabled) 1f else 0.55f
        binding.btnAdd.isEnabled = enabled
        binding.emptyAdd.alpha = if (enabled) 1f else 0.55f
        binding.emptyAdd.isEnabled = enabled
    }

    private fun choosePdf() {
        if (importing) return
        runCatching { pickPdf.launch(arrayOf("application/pdf", "text/plain", "application/epub+zip")) }
            .onFailure { Toast.makeText(this, R.string.pdf_pick_error, Toast.LENGTH_LONG).show() }
    }

    private fun queryDisplayName(uri: Uri): String? = runCatching {
        contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)
            ?.use { cursor ->
                if (cursor.moveToFirst()) {
                    cursor.getString(cursor.getColumnIndexOrThrow(OpenableColumns.DISPLAY_NAME))
                } else {
                    null
                }
            }
    }.getOrNull()

    private fun displayTitle(name: String): String =
        name.replace(Regex("(?i)\\.pdf$"), "").trim().ifBlank { "Belgesiz PDF" }

    private fun importPdf(uri: Uri) {
        if (importing) return
        importing = true
        setAddEnabled(false)
        Toast.makeText(this, R.string.pdf_importing, Toast.LENGTH_SHORT).show()

        val id = UUID.randomUUID().toString()
        val coverFile = File(store.coversDir, "$id.jpg")

        ioExecutor.execute {
            val destination = File(store.booksDir, "$id.pdf")
            val pagesFile = File(store.booksDir, "$id.txt")
            val rawFile = File(store.booksDir, "$id.src")
            try {
                val originalName = queryDisplayName(uri)
                val lower = (originalName ?: "").lowercase()
                val mime = runCatching { contentResolver.getType(uri) }.getOrNull()?.lowercase() ?: ""
                val format = when {
                    lower.endsWith(".txt") || mime.startsWith("text/plain") -> "txt"
                    lower.endsWith(".epub") || mime == "application/epub+zip" -> "epub"
                    else -> "pdf"
                }
                val title = displayTitle(originalName ?: "Belgesiz PDF")

                val book: Book
                if (format == "pdf") {
                    val input = contentResolver.openInputStream(uri)
                        ?: throw IllegalStateException("PDF akışı açılamadı")
                    input.use { source ->
                        destination.outputStream().use { target -> source.copyTo(target) }
                    }
                    val info = PdfTools.inspect(destination, coverFile)
                    book = Book(
                        id = id,
                        title = title,
                        fileName = destination.name,
                        coverName = if (coverFile.exists()) coverFile.name else "",
                        pageCount = info.pageCount,
                        addedAt = System.currentTimeMillis(),
                        format = "pdf"
                    )
                } else {
                    val input = contentResolver.openInputStream(uri)
                        ?: throw IllegalStateException("Dosya akışı açılamadı")
                    input.use { source ->
                        rawFile.outputStream().use { target -> source.copyTo(target) }
                    }
                    val text = if (format == "epub") TextImport.readEpub(rawFile).second
                    else TextImport.readText(rawFile)
                    val pages = TextImport.paginate(text)
                    if (pages.size == 1 && pages[0].isBlank()) throw IllegalStateException("Boş metin")
                    TextPages.write(pagesFile, pages)
                    runCatching { rawFile.delete() }
                    book = Book(
                        id = id,
                        title = title,
                        fileName = pagesFile.name,
                        coverName = "",
                        pageCount = pages.size,
                        addedAt = System.currentTimeMillis(),
                        format = format
                    )
                }

                mainHandler.post {
                    importing = false
                    setAddEnabled(true)
                    store.add(book)
                    runCatching { ReadService.prepare(this, book.id, 0) }
                    refreshUi()
                    ListenWidgetProvider.refreshAll(this)
                    Toast.makeText(this, R.string.pdf_added, Toast.LENGTH_SHORT).show()
                }
            } catch (_: Throwable) {
                runCatching { destination.delete() }
                runCatching { coverFile.delete() }
                runCatching { pagesFile.delete() }
                runCatching { rawFile.delete() }
                mainHandler.post {
                    importing = false
                    setAddEnabled(true)
                    Toast.makeText(this, R.string.pdf_pick_error, Toast.LENGTH_LONG).show()
                }
            }
        }
    }

    private fun onBookTap(book: Book) {
        val fresh = store.find(book.id) ?: return
        if (fresh.currentPage > 0) {
            showResumeDialog(fresh)
        } else {
            openBook(fresh, 0)
        }
    }

    private fun showResumeDialog(book: Book) {
        AlertDialog.Builder(this)
            .setTitle(R.string.resume_title)
            .setMessage(getString(R.string.resume_message, book.title, book.currentPage + 1))
            .setPositiveButton(R.string.resume_yes) { _, _ ->
                openBook(book, book.currentPage)
            }
            .setNeutralButton(R.string.hero_play) { _, _ ->
                ensureNotificationPermission()
                val startPage = book.currentPage.coerceIn(0, (book.pageCount - 1).coerceAtLeast(0))
                ReadService.command(this, ReadService.ACTION_OPEN_AND_PLAY, book.id, startPage)
            }
            .setNegativeButton(R.string.cancel, null)
            .show()
    }

    private fun showBookMenu(book: Book) {
        val fresh = store.find(book.id) ?: return
        val favoriteLabel = if (fresh.favorite) R.string.favorite_remove else R.string.favorite_add
        val actions = arrayOf(
            getString(R.string.open_book),
            getString(R.string.hero_play),
            getString(favoriteLabel),
            getString(R.string.move_left),
            getString(R.string.move_right),
            getString(R.string.start_over),
            getString(R.string.menu_edit_author),
            getString(R.string.remove_title)
        )
        AlertDialog.Builder(this)
            .setTitle(fresh.title)
            .setItems(actions) { _, which ->
                when (which) {
                    0 -> onBookTap(fresh)
                    1 -> {
                        ensureNotificationPermission()
                        val startPage = fresh.currentPage.coerceIn(0, (fresh.pageCount - 1).coerceAtLeast(0))
                        ReadService.command(this, ReadService.ACTION_OPEN_AND_PLAY, fresh.id, startPage)
                    }
                    2 -> {
                        store.setFavorite(fresh.id, !fresh.favorite)
                        refreshUi()
                    }
                    3 -> {
                        val moved = store.move(fresh.id, -1)
                        refreshUi()
                        if (!moved) Toast.makeText(this, R.string.move_failed, Toast.LENGTH_SHORT).show()
                    }
                    4 -> {
                        val moved = store.move(fresh.id, 1)
                        refreshUi()
                        if (!moved) Toast.makeText(this, R.string.move_failed, Toast.LENGTH_SHORT).show()
                    }
                    5 -> {
                        store.restart(fresh.id)
                        refreshUi()
                        openBook(fresh, 0)
                    }
                    6 -> editAuthorDialog(fresh)
                    7 -> confirmRemove(fresh)
                }
            }
            .show()
    }

    private fun editAuthorDialog(book: Book) {
        val density = resources.displayMetrics.density
        val input = EditText(this).apply {
            hint = getString(R.string.author_hint)
            setText(book.author)
            setSingleLine(true)
            setPadding((12 * density).toInt(), (12 * density).toInt(), (12 * density).toInt(), (12 * density).toInt())
        }
        val wrap = android.widget.FrameLayout(this).apply {
            val pad = (16 * density).toInt()
            setPadding(pad, pad / 2, pad, 0)
            addView(input)
        }
        AlertDialog.Builder(this)
            .setTitle(book.title)
            .setView(wrap)
            .setPositiveButton(R.string.note_save) { _, _ ->
                store.setAuthor(book.id, input.text.toString())
                refreshUi()
            }
            .setNegativeButton(R.string.cancel, null)
            .show()
    }

    private fun confirmRemove(book: Book) {
        AlertDialog.Builder(this)
            .setTitle(R.string.remove_title)
            .setMessage(getString(R.string.remove_confirm, book.title))
            .setPositiveButton(R.string.remove_yes) { _, _ ->
                if (ReadState.snap.bookId == book.id) {
                    ReadService.command(this, ReadService.ACTION_STOP)
                }
                store.remove(book)
                refreshUi()
                ListenWidgetProvider.refreshAll(this)
            }
            .setNegativeButton(R.string.cancel, null)
            .show()
    }

    private fun openBook(book: Book, page: Int) {
        if (!File(store.booksDir, book.fileName).exists()) {
            Toast.makeText(this, R.string.reader_missing, Toast.LENGTH_SHORT).show()
            return
        }
        val safePage = page.coerceIn(0, (book.pageCount - 1).coerceAtLeast(0))
        startActivity(
            Intent(this, ReaderActivity::class.java)
                .putExtra(ReaderActivity.EXTRA_BOOK_ID, book.id)
                .putExtra(ReaderActivity.EXTRA_START_PAGE, safePage)
        )
    }

    // ── Reklamlar ────────────────────────────────────────────

    private fun updateRewardButton() {
        if (AdController.isAdFree(this)) {
            binding.btnReward.text = getString(
                R.string.reward_active, AdController.remainingAdFreeMinutes(this)
            )
        } else {
            binding.btnReward.text = getString(R.string.reward_cta)
        }
    }

    private fun onRewardTap() {
        if (AdController.isAdFree(this)) {
            Toast.makeText(this, R.string.reward_already_active, Toast.LENGTH_SHORT).show()
            updateRewardButton()
            return
        }
        AdController.showRewarded(
            activity = this,
            onReward = {
                AdController.grantAdFree(this)
                updateRewardButton()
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
        ioExecutor.shutdownNow()
        super.onDestroy()
    }

    private companion object {
        const val AD_CHECK_MS = 15_000L
    }
}
