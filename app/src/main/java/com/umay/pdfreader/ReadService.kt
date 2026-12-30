package com.umay.pdfreader

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.ServiceInfo
import android.graphics.BitmapFactory
import android.media.AudioAttributes
import android.media.AudioFocusRequest
import android.media.AudioManager
import android.os.Build
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.os.PowerManager
import androidx.core.app.NotificationCompat
import androidx.core.app.ServiceCompat
import androidx.core.content.ContextCompat
import androidx.media.app.NotificationCompat.MediaStyle
import android.support.v4.media.session.MediaSessionCompat
import android.support.v4.media.session.PlaybackStateCompat
import com.umay.pdfreader.data.Book
import com.umay.pdfreader.data.BookText
import com.umay.pdfreader.data.LibraryStore
import com.umay.pdfreader.data.ReadingPrefs
import com.umay.pdfreader.data.ReadingStats
import com.umay.pdfreader.data.TextChunker
import com.umay.pdfreader.tts.EdgeTts
import com.umay.pdfreader.tts.ReadState
import com.umay.pdfreader.tts.TtsManager
import com.umay.pdfreader.widget.ListenWidgetProvider
import java.io.File
import java.util.concurrent.Executors

/**
 * Sesli okuma servisi. Ekran kapalıyken ve uygulama arka plandayken okumaya devam eder.
 * Kilit ekranı / bildirim denetimleri MediaSession üzerinden çalışır.
 */
class ReadService : Service() {

    companion object {
        const val ACTION_OPEN_AND_PLAY = "com.umay.listenbook.action.OPEN_AND_PLAY"
        const val ACTION_PLAY = "com.umay.listenbook.action.PLAY"
        const val ACTION_PAUSE = "com.umay.listenbook.action.PAUSE"
        const val ACTION_TOGGLE = "com.umay.listenbook.action.TOGGLE"
        const val ACTION_STOP = "com.umay.listenbook.action.STOP"
        const val ACTION_NEXT = "com.umay.listenbook.action.NEXT"
        const val ACTION_PREV = "com.umay.listenbook.action.PREV"
        const val ACTION_SEEK = "com.umay.listenbook.action.SEEK"
        const val ACTION_SET_RATE = "com.umay.listenbook.action.SET_RATE"
        const val ACTION_SET_VOICE = "com.umay.listenbook.action.SET_VOICE"
        const val ACTION_SET_ENGINE = "com.umay.listenbook.action.SET_ENGINE"
        const val ACTION_PREPARE = "com.umay.listenbook.action.PREPARE"
        const val ACTION_SET_SLEEP = "com.umay.listenbook.action.SET_SLEEP"
        const val ACTION_FIND_AND_PLAY = "com.umay.listenbook.action.FIND_AND_PLAY"
        const val ACTION_SET_EQ = "com.umay.listenbook.action.SET_EQ"

        const val EXTRA_BOOK_ID = "book_id"
        const val EXTRA_PAGE = "page"
        const val EXTRA_CHUNK = "chunk"
        const val EXTRA_RATE = "rate"
        const val EXTRA_VOICE = "voice"
        const val EXTRA_ENGINE = "engine"
        const val EXTRA_MINUTES = "minutes"
        const val EXTRA_QUERY = "query"
        private const val EXTRA_EQ_ON = "eq_on"
        private const val EXTRA_EQ_LOW = "eq_low"
        private const val EXTRA_EQ_MID = "eq_mid"
        private const val EXTRA_EQ_HIGH = "eq_high"
        private const val EXTRA_ENSURE_FG = "ensure_fg"

        private const val PREFETCH_CHUNKS = 4
        private const val PREFETCH_NEXT_CHUNKS = 3

        private const val CHANNEL_ID = "listenbook_playback"
        private const val NOTIF_ID = 4101
        private const val PREFS = "listenbook_reader"
        private const val KEY_LAST_BOOK = "last_book"
        private const val KEY_LAST_PAGE = "last_page"
        private const val KEY_LAST_CHUNK = "last_chunk"
        private const val KEY_SAVED_AT = "saved_at"
        private const val KEY_FINISHED_BOOK = "finished_book"

        fun command(context: Context, action: String, bookId: String? = null, page: Int = -1, chunk: Int = -1) {
            val intent = Intent(context, ReadService::class.java).setAction(action)
            if (bookId != null) intent.putExtra(EXTRA_BOOK_ID, bookId)
            if (page >= 0) intent.putExtra(EXTRA_PAGE, page)
            intent.putExtra(EXTRA_CHUNK, chunk)
            val app = context.applicationContext
            if (action == ACTION_OPEN_AND_PLAY || action == ACTION_PLAY || action == ACTION_TOGGLE) {
                // Yalnız sesli okumayı başlatan komutlar ön plan servisi ister.
                intent.putExtra(EXTRA_ENSURE_FG, true)
                runCatching { ContextCompat.startForegroundService(app, intent) }
            } else {
                // Diğerleri ön plan başlatmaz; aksi halde 5 saniyelik süre ihlali çökmesi olur.
                runCatching { app.startService(intent) }
            }
        }

        /** Okuyucu sayfayı açınca sıradaki cümleleri arka planda hazırlatır (ses çalmaz). */
        fun prepare(context: Context, bookId: String, page: Int) {
            val intent = Intent(context, ReadService::class.java).setAction(ACTION_PREPARE)
            intent.putExtra(EXTRA_BOOK_ID, bookId)
            intent.putExtra(EXTRA_PAGE, page)
            runCatching { context.applicationContext.startService(intent) }
        }

        fun setRate(context: Context, rate: Float) {
            com.umay.pdfreader.tts.TtsManager.saveRate(context, rate)
            val intent = Intent(context, ReadService::class.java).setAction(ACTION_SET_RATE)
            intent.putExtra(EXTRA_RATE, rate)
            runCatching { context.applicationContext.startService(intent) }
        }

        fun setVoice(context: Context, voice: String) {
            com.umay.pdfreader.tts.TtsManager.saveVoice(context, voice)
            val intent = Intent(context, ReadService::class.java).setAction(ACTION_SET_VOICE)
            intent.putExtra(EXTRA_VOICE, voice)
            runCatching { context.applicationContext.startService(intent) }
        }

        fun setEngine(context: Context, engine: String) {
            com.umay.pdfreader.tts.TtsManager.saveEngine(context, engine)
            val intent = Intent(context, ReadService::class.java).setAction(ACTION_SET_ENGINE)
            intent.putExtra(EXTRA_ENGINE, engine)
            runCatching { context.applicationContext.startService(intent) }
        }

        /** Uyku zamanlayicisi: [minutes] dakika sonra okumayi durdurur (0 = kapat). */
        fun setEqualizer(context: Context, on: Boolean, low: Float, mid: Float, high: Float) {
            val intent = Intent(context, ReadService::class.java).setAction(ACTION_SET_EQ)
            intent.putExtra(EXTRA_EQ_ON, on)
            intent.putExtra(EXTRA_EQ_LOW, low)
            intent.putExtra(EXTRA_EQ_MID, mid)
            intent.putExtra(EXTRA_EQ_HIGH, high)
            runCatching { context.applicationContext.startService(intent) }
        }

        fun setSleep(context: Context, minutes: Int) {
            val intent = Intent(context, ReadService::class.java).setAction(ACTION_SET_SLEEP)
            intent.putExtra(EXTRA_MINUTES, minutes)
            runCatching { context.applicationContext.startService(intent) }
        }

        /** Metin ici arama sonucundan dinleme: sayfayi acar ve [query] gecen cumleden okur. */
        fun findAndPlay(context: Context, bookId: String, page: Int, query: String) {
            val intent = Intent(context, ReadService::class.java).setAction(ACTION_FIND_AND_PLAY)
            intent.putExtra(EXTRA_BOOK_ID, bookId)
            intent.putExtra(EXTRA_PAGE, page)
            intent.putExtra(EXTRA_QUERY, query)
            intent.putExtra(EXTRA_ENSURE_FG, true)
            runCatching { ContextCompat.startForegroundService(context.applicationContext, intent) }
        }
    }

    private lateinit var store: LibraryStore
    private val main = Handler(Looper.getMainLooper())
    private val io = Executors.newSingleThreadExecutor()

    private var tts: TtsManager? = null
    private var mediaSession: MediaSessionCompat? = null

    private var bookId: String? = null
    private var bookTitle: String = ""
    private var pageCount: Int = 0
    private var currentPage: Int = 0
    private var playing = false
    private var wantPlay = false
    private var chunks: List<String> = emptyList()
    private var chunkIndex: Int = 0
    private var currentChunkText: String = ""
    private var upcomingPageChunks: List<String> = emptyList()
    private var upcomingPageIndex: Int = -1
    private var upcomingLoading = false
    private var resumeAtEnd = false
    private var preparePending = 0
    private var prepareWait = 0
    private var generation = 0
    private var errorRetries = 0
    private var consecutiveSkips = 0
    private var engineRetries = 0
    private var foregroundStarted = false
    private var sleepAtMs = 0L
    private var findQuery: String? = null
    private var listenStartMs = 0L

    private var wakeLock: PowerManager.WakeLock? = null
    private var audioFocusRequest: AudioFocusRequest? = null
    private var focusGranted = false
    private var pausedByFocusLoss = false

    private val noisyReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context?, intent: Intent?) {
            if (intent?.action == AudioManager.ACTION_AUDIO_BECOMING_NOISY && playing) {
                pause()
                emitMessage(getString(R.string.reader_headset_removed))
            }
        }
    }

    override fun onCreate() {
        super.onCreate()
        store = LibraryStore(this)
        createChannel()

        tts = TtsManager(
            context = this,
            onReady = { ok ->
                main.post {
                    if (wantPlay && playing) {
                        if (ok || tts?.isReady() == true) {
                            wantPlay = false
                            engineRetries = 0
                            loadCurrentPage()
                        } else {
                            engineRetries++
                            if (engineRetries <= 6) {
                                main.postDelayed({ if (wantPlay && playing) startEngineWait() }, 500L)
                            } else {
                                pauseWithMessage(getString(R.string.reader_engine_failed))
                            }
                        }
                    }
                }
            },
            onDone = { id -> main.post { onUtteranceDone(id) } },
            onError = { id -> main.post { onUtteranceError(id) } }
        )

        runCatching {
            ContextCompat.registerReceiver(
                this,
                noisyReceiver,
                IntentFilter(AudioManager.ACTION_AUDIO_BECOMING_NOISY),
                ContextCompat.RECEIVER_NOT_EXPORTED
            )
        }

        setupMediaSession()
        val prefs = getSharedPreferences(PREFS, MODE_PRIVATE)
        val lastId = prefs.getString(KEY_LAST_BOOK, null)
        if (lastId != null) {
            bookId = lastId
            store.find(lastId)?.let {
                bookTitle = it.title
                pageCount = it.pageCount
            }
            currentPage = prefs.getInt(KEY_LAST_PAGE, 0).coerceAtLeast(0)
            chunkIndex = prefs.getInt(KEY_LAST_CHUNK, 0).coerceAtLeast(0)
        }
    }

    private val prepareStopCheck = object : Runnable {
        override fun run() {
            if (playing || foregroundStarted) return
            val busy = preparePending > 0 || tts?.hasPrefetchWork() == true
            if (busy && prepareWait < 120) {
                prepareWait++
                main.postDelayed(this, 500L)
            } else {
                stopSelfIfIdle()
            }
        }
    }

    private fun setupMediaSession() {
        val session = MediaSessionCompat(this, "KitapDinle")
        session.setCallback(object : MediaSessionCompat.Callback() {
            override fun onPlay() = play()
            override fun onPause() = pause()
            override fun onSkipToNext() = nextPage()
            override fun onSkipToPrevious() = prevPage()
            override fun onStop() = stopAndExit()
        })
        session.isActive = true
        mediaSession = session
    }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        val action = intent?.action
        if (action == null) {
            stopSelfIfIdle()
            return START_NOT_STICKY
        }
        // startForegroundService ile gelen her istekte hemen bildirim göster (5 sn kuralı).
        if (intent.getBooleanExtra(EXTRA_ENSURE_FG, false) || action == ACTION_OPEN_AND_PLAY) {
            startForegroundNow()
        }
        when (action) {
            ACTION_OPEN_AND_PLAY -> {
                val id = intent.getStringExtra(EXTRA_BOOK_ID)
                if (id == null) {
                    stopIfNotPlaying()
                } else {
                    val page = intent.getIntExtra(EXTRA_PAGE, 0)
                    val chunk = intent.getIntExtra(EXTRA_CHUNK, -1)
                    openAndPlay(id, page, chunk)
                }
            }
            ACTION_PLAY -> {
                play()
                stopIfNotPlaying()
            }
            ACTION_PAUSE -> {
                pause()
                stopSelfIfIdle()
            }
            ACTION_TOGGLE -> {
                if (playing) {
                    pause()
                } else {
                    play()
                    stopIfNotPlaying()
                }
            }
            ACTION_STOP -> stopAndExit()
            ACTION_NEXT -> {
                nextPage()
                stopSelfIfIdle()
            }
            ACTION_PREV -> {
                prevPage()
                stopSelfIfIdle()
            }
            ACTION_SEEK -> {
                val id = intent.getStringExtra(EXTRA_BOOK_ID)
                if (id != null) {
                    val page = intent.getIntExtra(EXTRA_PAGE, 0)
                    seekPage(id, page)
                }
                stopSelfIfIdle()
            }
            ACTION_PREPARE -> {
                val id = intent.getStringExtra(EXTRA_BOOK_ID)
                val page = intent.getIntExtra(EXTRA_PAGE, -1)
                if (id != null && page >= 0) {
                    preparePage(id, page)
                    schedulePrepareStopCheck()
                } else {
                    stopSelfIfIdle()
                }
            }
            ACTION_SET_RATE -> {
                val rate = intent.getFloatExtra(EXTRA_RATE, 1.0f)
                tts?.setRate(rate)
                stopSelfIfIdle()
            }
            ACTION_SET_VOICE -> {
                tts?.setVoiceMode(intent.getStringExtra(EXTRA_VOICE) ?: "female")
                stopSelfIfIdle()
            }
            ACTION_SET_SLEEP -> {
                val minutes = intent.getIntExtra(EXTRA_MINUTES, 0)
                sleepAtMs = if (minutes > 0) System.currentTimeMillis() + minutes * 60_000L else 0L
                scheduleSleepWatch()
                publish(null)
                stopSelfIfIdle()
            }
            ACTION_FIND_AND_PLAY -> {
                val id = intent.getStringExtra(EXTRA_BOOK_ID)
                val page = intent.getIntExtra(EXTRA_PAGE, 0)
                val query = intent.getStringExtra(EXTRA_QUERY)
                if (id != null) {
                    findQuery = query
                    openAndPlay(id, page, -1)
                } else {
                    stopIfNotPlaying()
                }
            }
            ACTION_SET_EQ -> {
                tts?.setEqualizer(
                    intent.getBooleanExtra(EXTRA_EQ_ON, false),
                    intent.getFloatExtra(EXTRA_EQ_LOW, 0f),
                    intent.getFloatExtra(EXTRA_EQ_MID, 0f),
                    intent.getFloatExtra(EXTRA_EQ_HIGH, 0f)
                )
                stopSelfIfIdle()
            }
            ACTION_SET_ENGINE -> {
                tts?.setEngineMode(intent.getStringExtra(EXTRA_ENGINE) ?: "auto")
                stopSelfIfIdle()
            }
        }
        return START_NOT_STICKY
    }

    /** Yalnız ayar için çağrıldıysa ve okuma yoksa servisi kapat. */
    private fun stopSelfIfIdle() {
        if (!playing && !foregroundStarted) stopSelf()
    }

    /** Ön plana geçmiş ama okuma başlayamadıysa bildirimi kaldırıp servisi kapat. */
    private fun stopIfNotPlaying() {
        if (playing) return
        runCatching { ServiceCompat.stopForeground(this, ServiceCompat.STOP_FOREGROUND_REMOVE) }
        foregroundStarted = false
        stopSelf()
    }

    // ── Dış komutlar ──────────────────────────────────────────

    fun openAndPlay(id: String, page: Int, startChunk: Int = -1) {
        val book = store.find(id)
        if (book == null) {
            main.post { emitMessage(getString(R.string.reader_missing)) }
            stopIfNotPlaying()
            return
        }
        generation++
        tts?.stop()
        bookId = id
        bookTitle = book.title
        pageCount = book.pageCount.coerceAtLeast(1)
        currentPage = page.coerceIn(0, pageCount - 1)
        // -1: aynı kitap/sayfada kaldığı cümleden devam et. 0: sayfanın başından başla.
        // Kitap bitmişse -1 yerine baştan başlat.
        var start = startChunk
        var atEnd = false
        val posPrefs = getSharedPreferences(PREFS, MODE_PRIVATE)
        if (posPrefs.getString(KEY_FINISHED_BOOK, null) == id && findQuery == null) {
            currentPage = 0
            start = 0
        } else if (start < 0) {
            if (posPrefs.getString(KEY_LAST_BOOK, null) == id && posPrefs.getInt(KEY_LAST_PAGE, -1) == currentPage) {
                start = posPrefs.getInt(KEY_LAST_CHUNK, 0)
                // Son sayfanın son cümlesinden devam isteniyorsa kitap bitmiş olabilir;
                // sayfa yüklenince kontrol edilir ve gerekirse baştan başlatılır.
                atEnd = currentPage == pageCount - 1
            } else {
                start = 0
            }
        }
        resumeAtEnd = atEnd
        if (posPrefs.getString(KEY_FINISHED_BOOK, null) == id) {
            posPrefs.edit().remove(KEY_FINISHED_BOOK).apply()
        }
        chunkIndex = start.coerceAtLeast(0)
        chunks = emptyList()
        currentChunkText = ""
        upcomingPageChunks = emptyList()
        upcomingPageIndex = -1
        upcomingLoading = false
        errorRetries = 0
        consecutiveSkips = 0
        engineRetries = 0
        store.touch(id)
        playing = true
        wantPlay = true
        main.removeCallbacksAndMessages(null)
        acquireWakeLock()
        requestAudioFocus()
        startForegroundNow()
        publish(null)
        scheduleSleepWatch()
        startEngineWait()
        listenStartMs = System.currentTimeMillis()
        main.removeCallbacks(playTick)
        main.postDelayed(playTick, 1000L)
    }

    private fun startEngineWait() {
        if (!playing || bookId == null) return
        val engine = tts
        if (engine != null && engine.isReady()) {
            wantPlay = false
            loadCurrentPage()
        } else {
            engineRetries++
            if (engineRetries > 8) {
                pauseWithMessage(getString(R.string.reader_engine_failed))
            } else {
                emitMessage(getString(R.string.reader_engine_preparing))
                main.postDelayed({ if (playing && wantPlay) startEngineWait() }, 500L)
            }
        }
    }

    fun play() {
        val id = bookId
        if (id == null) {
            val last = store.lastRead()
            if (last != null) {
                openAndPlay(last.id, last.currentPage, 0)
            } else {
                emitMessage(getString(R.string.reader_pick_book))
            }
            return
        }
        if (playing) return
        val book = store.find(id) ?: return
        resumeAtEnd = false
        getSharedPreferences(PREFS, MODE_PRIVATE).edit().remove(KEY_FINISHED_BOOK).apply()
        pageCount = book.pageCount.coerceAtLeast(1)
        if (currentPage !in 0 until pageCount) currentPage = 0
        playing = true
        wantPlay = true
        pausedByFocusLoss = false
        errorRetries = 0
        consecutiveSkips = 0
        engineRetries = 0
        acquireWakeLock()
        requestAudioFocus()
        startForegroundNow()
        publish(null)
        scheduleSleepWatch()
        startEngineWait()
        listenStartMs = System.currentTimeMillis()
        main.removeCallbacks(playTick)
        main.postDelayed(playTick, 1000L)
    }

    fun pause() {
        if (!playing) return
        pauseInternal()
    }

    private fun pauseInternal() {
        playing = false
        wantPlay = false
        trackListening()
        listenStartMs = 0L
        generation++
        main.removeCallbacksAndMessages(null)
        tts?.stop()
        preparePending = 0
        savePosition()
        releaseWakeLock()
        abandonAudioFocus()
        publish(null)
        updateNotification()
        ListenWidgetProvider.refreshAll(this)
    }

    private fun pauseWithMessage(message: String) {
        pauseInternal()
        emitMessage(message)
        ReadState.update { it.copy(message = message) }
    }

    private fun stopAndExit() {
        playing = false
        wantPlay = false
        sleepAtMs = 0L
        findQuery = null
        generation++
        main.removeCallbacksAndMessages(null)
        preparePending = 0
        currentChunkText = ""
        chunks = emptyList()
        tts?.stop()
        tts?.cancelPrefetch()
        savePosition()
        releaseWakeLock()
        abandonAudioFocus()
        runCatching { ServiceCompat.stopForeground(this, ServiceCompat.STOP_FOREGROUND_REMOVE) }
        foregroundStarted = false
        ReadState.update { ReadState.Snap(bookId = it.bookId, page = it.page, pageCount = it.pageCount, playing = false, stopped = true) }
        ListenWidgetProvider.refreshAll(this)
        stopSelf()
    }

    private fun seekPage(id: String, page: Int) {
        val book = store.find(id) ?: return
        val target = page.coerceIn(0, (book.pageCount - 1).coerceAtLeast(0))
        if (bookId != id) {
            if (playing) {
                openAndPlay(id, target, 0)
            } else {
                store.updateProgress(id, target, book.pageCount)
            }
            return
        }
        pageCount = book.pageCount.coerceAtLeast(1)
        generation++
        tts?.stop()
        currentPage = target
        chunkIndex = 0
        resumeAtEnd = false
        getSharedPreferences(PREFS, MODE_PRIVATE).edit().remove(KEY_FINISHED_BOOK).apply()
        chunks = emptyList()
        currentChunkText = ""
        upcomingPageChunks = emptyList()
        upcomingPageIndex = -1
        upcomingLoading = false
        errorRetries = 0
        consecutiveSkips = 0
        store.updateProgress(id, currentPage, pageCount)
        publish(null)
        if (playing) {
            startForegroundNow()
            startEngineWait()
        } else {
            updateNotification()
            ListenWidgetProvider.refreshAll(this)
        }
    }

    private fun nextPage() {
        if (bookId == null) return
        if (currentPage + 1 >= pageCount) {
            if (playing) finishBook()
            return
        }
        seekPage(bookId!!, currentPage + 1)
    }

    private fun prevPage() {
        if (bookId == null) return
        if (currentPage <= 0) return
        seekPage(bookId!!, currentPage - 1)
    }

    // ── Okuma akışı ──────────────────────────────────────────

    private fun loadCurrentPage() {
        if (!playing) return
        val id = bookId ?: return
        val page = currentPage
        val myGen = ++generation
        val book = store.find(id) ?: return
        val file = File(store.booksDir, book.fileName)
        if (!file.exists()) {
            pauseWithMessage(getString(R.string.reader_missing))
            return
        }
        if (page != currentPage) return
        io.execute {
            val list = try {
                chunksFor(book, page)
            } catch (_: Throwable) {
                emptyList()
            }
            main.post {
                if (myGen != generation || !playing || currentPage != page) return@post
                if (list.isEmpty()) {
                    onEmptyPage()
                    return@post
                }
                chunks = list
                errorRetries = 0
                consecutiveSkips = 0
                upcomingPageChunks = emptyList()
                upcomingPageIndex = -1
                upcomingLoading = false
                var start = chunkIndex.coerceIn(0, list.size - 1)
                val fq = findQuery
                if (fq != null && fq.isNotBlank()) {
                    val needle = fq.lowercase(java.util.Locale.forLanguageTag("tr-TR"))
                    val found = list.indexOfFirst { it.lowercase(java.util.Locale.forLanguageTag("tr-TR")).contains(needle) }
                    if (found >= 0) start = found
                    if (found < 0 && list.size > 0) {
                        // Kelime cümle sınırında bölünmüş olabilir: ilk kelimeyi ara.
                        val firstWord = needle.split(Regex("\\s+")).firstOrNull { it.length >= 3 }
                        if (firstWord != null) {
                            val f2 = list.indexOfFirst { it.lowercase(java.util.Locale.forLanguageTag("tr-TR")).contains(firstWord) }
                            if (f2 >= 0) start = f2
                        }
                    }
                }
                if (resumeAtEnd) {
                    resumeAtEnd = false
                    if (page == pageCount - 1 && start >= list.size - 1) {
                        currentPage = 0
                        chunkIndex = 0
                        chunks = emptyList()
                        store.updateProgress(bookId!!, 0, pageCount)
                        publish(null)
                        loadCurrentPage()
                        return@post
                    }
                }
                emitMessage("")
                speakChunk(start)
            }
        }
    }

    private fun onEmptyPage() {
        consecutiveSkips++
        if (consecutiveSkips > 8 || currentPage + 1 >= pageCount) {
            pauseWithMessage(getString(R.string.reader_no_text))
            return
        }
        currentPage++
        chunkIndex = 0
        chunks = emptyList()
        currentChunkText = ""
        store.updateProgress(bookId!!, currentPage, pageCount)
        publish(getString(R.string.reader_empty_page_skip))
        loadCurrentPage()
    }

    private fun speakChunk(index: Int) {
        if (!playing) return
        if (index >= chunks.size) {
            onPageFinished()
            return
        }
        chunkIndex = index
        savePosition()
        val text = chunks[index]
        if (text.isBlank()) {
            main.post { speakChunk(index + 1) }
            return
        }
        currentChunkText = text
        if (listenStartMs == 0L) listenStartMs = System.currentTimeMillis()
        findQuery = null
        publish(null)
        enginePrefetchAhead(index + 1)
        tts?.speak(text, "$generation:$index")
    }

    private fun onUtteranceDone(id: String) {
        if (!playing) return
        val parts = id.split(":")
        if (parts.size != 2) return
        val gen = parts[0].toIntOrNull() ?: return
        val index = parts[1].toIntOrNull() ?: return
        if (gen != generation) return
        errorRetries = 0
        trackListening()
        if (sleepAtMs > 0L && System.currentTimeMillis() >= sleepAtMs) {
            sleepAtMs = 0L
            pauseInternal()
            val msg = getString(R.string.sleep_done)
            emitMessage(msg)
            ReadState.update { it.copy(message = msg) }
            return
        }
        speakChunk(index + 1)
    }

    /** Dinlenen sureyi istatistiklere ekler. */
    private fun trackListening() {
        val start = listenStartMs
        val now = System.currentTimeMillis()
        if (start > 0L && now > start) {
            val sec = ((now - start) / 1000L).coerceAtMost(600L)
            if (sec > 0L) {
                ReadingStats.addListening(this, sec)
                bookId?.let { ReadingStats.addBookListening(this, it, sec) }
            }
        }
        listenStartMs = now
    }

    private fun scheduleSleepWatch() {
        main.removeCallbacks(sleepCheck)
        if (sleepAtMs > 0L) main.postDelayed(sleepCheck, 15_000L)
    }

    private val playTick = object : Runnable {
        override fun run() {
            if (!playing) return
            trackListening()
            main.postDelayed(this, 1000L)
        }
    }

    private val sleepCheck = object : Runnable {
        override fun run() {
            if (sleepAtMs <= 0L) return
            if (!playing) return
            if (System.currentTimeMillis() >= sleepAtMs) {
                sleepAtMs = 0L
                pauseInternal()
                val msg = getString(R.string.sleep_done)
                emitMessage(msg)
                ReadState.update { it.copy(message = msg) }
            } else {
                main.postDelayed(this, 15_000L)
            }
        }
    }

    /** Sayfa metnini cumlelere boler; Arapca atlama aciksa Arapca satirlari cikarir. */
    private fun chunksFor(book: Book, page: Int): List<String> {
        val raw = BookText.pageText(store, book, page)
        val filtered = if (ReadingPrefs.skipArabic(this)) EdgeTts.filterArabicLines(raw) else raw
        return TextChunker.chunks(filtered).filter { EdgeTts.arabicRatio(it) < 0.5 }
    }

    private fun onUtteranceError(id: String?) {
        if (!playing) return
        val parts = id?.split(":") ?: return
        if (parts.size != 2) return
        val gen = parts[0].toIntOrNull() ?: return
        val index = parts[1].toIntOrNull() ?: return
        if (gen != generation) return
        errorRetries++
        if (errorRetries <= 2) {
            main.postDelayed({ if (playing && generation == gen) speakChunk(index) }, 400L)
            return
        }
        errorRetries = 0
        consecutiveSkips++
        if (consecutiveSkips <= 5) {
            main.postDelayed({ if (playing && generation == gen) speakChunk(index + 1) }, 150L)
        } else {
            pauseWithMessage(getString(R.string.reader_engine_failed))
        }
    }

    private fun onPageFinished() {
        val id = bookId ?: return
        ReadingStats.addPage(this)
        store.markPageRead(id, currentPage)
        if (currentPage + 1 >= pageCount) {
            finishBook()
            return
        }
        currentPage++
        chunkIndex = 0
        chunks = emptyList()
        currentChunkText = ""
        upcomingPageChunks = emptyList()
        upcomingPageIndex = -1
        upcomingLoading = false
        store.updateProgress(id, currentPage, pageCount)
        publish(null)
        loadCurrentPage()
    }

    private fun finishBook() {
        val id = bookId
        if (id != null) {
            store.updateProgress(id, pageCount - 1, pageCount)
        }
        currentChunkText = ""
        trackListening()
        listenStartMs = 0L
        pauseInternal()
        if (id != null) {
            getSharedPreferences(PREFS, MODE_PRIVATE).edit()
                .putString(KEY_FINISHED_BOOK, id)
                .putInt(KEY_LAST_CHUNK, 0)
                .apply()
        }
        emitMessage(getString(R.string.reader_book_finished))
        ReadState.update { it.copy(message = getString(R.string.reader_book_finished)) }
        // Siradaki kitaba otomatik gecis.
        if (id != null && ReadingPrefs.autoNext(this)) {
            val all = store.all()
            val idx = all.indexOfFirst { it.id == id }
            val next = if (idx >= 0 && idx + 1 < all.size) all[idx + 1] else null
            if (next != null) {
                ReadState.update {
                    it.copy(message = getString(R.string.autonext_message, next.title))
                }
                main.postDelayed({
                    if (!playing && next.id.isNotBlank()) {
                        openAndPlay(next.id, 0, 0)
                        emitMessage(getString(R.string.autonext_message, next.title))
                    }
                }, 1800L)
            }
        }
    }

    // ── Kayıt / durum ────────────────────────────────────────

    private fun savePosition() {
        val id = bookId ?: return
        getSharedPreferences(PREFS, MODE_PRIVATE).edit()
            .putString(KEY_LAST_BOOK, id)
            .putInt(KEY_LAST_PAGE, currentPage)
            .putInt(KEY_LAST_CHUNK, chunkIndex)
            .putLong(KEY_SAVED_AT, System.currentTimeMillis())
            .apply()
    }

    private fun publish(message: String?) {
        val id = bookId
        val title = bookTitle
        ReadState.update {
            ReadState.Snap(
                bookId = id,
                page = currentPage,
                pageCount = pageCount,
                playing = playing,
                message = message,
                chunkText = currentChunkText,
                chunkIndex = if (playing) chunkIndex else -1,
                chunkCount = chunks.size,
                sleepUntil = sleepAtMs
            )
        }
        updateMediaSession(id, title)
        updateNotification()
        ListenWidgetProvider.refreshAll(this)
    }

    // ── Ön hazırlık ──────────────────────────────────────────

    /** Okuyucu bir sayfa açtığında (okuma yokken) sayfayı ve sonraki sayfayı sese hazırla. */
    private fun preparePage(id: String, page: Int) {
        if (playing && bookId == id) return
        val book = store.find(id) ?: return
        val file = File(store.booksDir, book.fileName)
        if (!file.exists()) return
        val engine = tts ?: return
        if (!engine.isEdgeAllowed()) return
        val safePage = page.coerceIn(0, (book.pageCount - 1).coerceAtLeast(0))
        preparePending++
        io.execute {
            val list = runCatching { chunksFor(book, safePage) }.getOrDefault(emptyList())
            val next = if (safePage + 1 < book.pageCount) {
                runCatching { chunksFor(book, safePage + 1) }.getOrDefault(emptyList())
            } else {
                emptyList()
            }
            main.post {
                preparePending = (preparePending - 1).coerceAtLeast(0)
                if (!playing && engine.isEdgeAllowed()) {
                    val texts = list.take(PREFETCH_CHUNKS) + next.take(PREFETCH_NEXT_CHUNKS)
                    engine.prefetch(texts)
                }
            }
        }
    }

    private fun schedulePrepareStopCheck() {
        main.removeCallbacks(prepareStopCheck)
        prepareWait = 0
        main.postDelayed(prepareStopCheck, 500L)
    }

    /** Okuma sırasında sıradaki cümleleri (ve sayfa sonundaysa sonraki sayfayı) hazırlar. */
    private fun enginePrefetchAhead(fromIndex: Int) {
        if (!playing) return
        val id = bookId ?: return
        val engine = tts ?: return
        if (!engine.isEdgeAllowed()) return
        val ahead = ArrayList<String>()
        var i = fromIndex.coerceAtLeast(0)
        while (i < chunks.size && ahead.size < PREFETCH_CHUNKS) {
            ahead.add(chunks[i])
            i++
        }
        if (ahead.size < PREFETCH_CHUNKS && currentPage + 1 < pageCount) {
            val nextPage = currentPage + 1
            if (upcomingPageIndex == nextPage) {
                for (t in upcomingPageChunks) {
                    if (ahead.size >= PREFETCH_CHUNKS + PREFETCH_NEXT_CHUNKS) break
                    ahead.add(t)
                }
            } else if (!upcomingLoading) {
                upcomingLoading = true
                val bookNow = store.find(id)
                val myGen = generation
                io.execute {
                    val list = if (bookNow == null) emptyList()
                    else runCatching { chunksFor(bookNow, nextPage) }.getOrDefault(emptyList())
                    main.post {
                        upcomingLoading = false
                        if (myGen == generation && nextPage == currentPage + 1 && playing) {
                            upcomingPageChunks = list
                            upcomingPageIndex = nextPage
                            enginePrefetchAhead(fromIndex)
                        }
                    }
                }
            }
        }
        if (ahead.isNotEmpty()) engine.prefetch(ahead)
    }

    private fun emitMessage(message: String) {
        if (message.isBlank()) return
        runCatching {
            android.widget.Toast.makeText(applicationContext, message, android.widget.Toast.LENGTH_SHORT).show()
        }
    }

    private fun updateMediaSession(id: String?, title: String) {
        val session = mediaSession ?: return
        try {
            val meta = android.support.v4.media.MediaMetadataCompat.Builder()
                .putString(android.support.v4.media.MediaMetadataCompat.METADATA_KEY_TITLE, title.ifBlank { getString(R.string.app_name) })
                .putString(
                    android.support.v4.media.MediaMetadataCompat.METADATA_KEY_ARTIST,
                    getString(R.string.reader_session_meta, (currentPage + 1).coerceAtMost(pageCount.coerceAtLeast(1)), pageCount)
                )
            val book = id?.let { store.find(it) }
            if (book != null && book.coverName.isNotBlank()) {
                val coverFile = File(store.coversDir, book.coverName)
                if (coverFile.exists()) {
                    BitmapFactory.decodeFile(coverFile.absolutePath)?.let { bmp ->
                        meta.putBitmap(android.support.v4.media.MediaMetadataCompat.METADATA_KEY_ALBUM_ART, bmp)
                    }
                }
            }
            session.setMetadata(meta.build())
            val state = if (playing) PlaybackStateCompat.STATE_PLAYING else PlaybackStateCompat.STATE_PAUSED
            session.setPlaybackState(
                PlaybackStateCompat.Builder()
                    .setActions(
                        PlaybackStateCompat.ACTION_PLAY or PlaybackStateCompat.ACTION_PAUSE or
                            PlaybackStateCompat.ACTION_PLAY_PAUSE or PlaybackStateCompat.ACTION_STOP or
                            PlaybackStateCompat.ACTION_SKIP_TO_NEXT or PlaybackStateCompat.ACTION_SKIP_TO_PREVIOUS
                    )
                    .setState(state, PlaybackStateCompat.PLAYBACK_POSITION_UNKNOWN, 1f)
                    .build()
            )
        } catch (_: Throwable) { }
    }

    // ── Ses odağı ────────────────────────────────────────────

    private fun requestAudioFocus() {
        try {
            val am = getSystemService(Context.AUDIO_SERVICE) as AudioManager
            val attrs = AudioAttributes.Builder()
                .setUsage(AudioAttributes.USAGE_MEDIA)
                .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH)
                .build()
            val req = AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN)
                .setAudioAttributes(attrs)
                .setWillPauseWhenDucked(false)
                .setOnAudioFocusChangeListener { change ->
                    main.post {
                        when (change) {
                            AudioManager.AUDIOFOCUS_LOSS -> {
                                if (playing) {
                                    pausedByFocusLoss = false
                                    pause()
                                }
                            }
                            AudioManager.AUDIOFOCUS_LOSS_TRANSIENT,
                            AudioManager.AUDIOFOCUS_LOSS_TRANSIENT_CAN_DUCK -> {
                                if (playing) {
                                    pausedByFocusLoss = true
                                    pauseInternal()
                                }
                            }
                            AudioManager.AUDIOFOCUS_GAIN -> {
                                if (pausedByFocusLoss && !playing && bookId != null) {
                                    pausedByFocusLoss = false
                                    play()
                                }
                            }
                        }
                    }
                }
                .build()
            audioFocusRequest = req
            focusGranted = am.requestAudioFocus(req) == AudioManager.AUDIOFOCUS_REQUEST_GRANTED
        } catch (_: Throwable) {
            focusGranted = false
        }
    }

    private fun abandonAudioFocus() {
        if (!focusGranted) return
        try {
            val am = getSystemService(Context.AUDIO_SERVICE) as AudioManager
            audioFocusRequest?.let { am.abandonAudioFocusRequest(it) }
        } catch (_: Throwable) { }
        focusGranted = false
    }

    private fun acquireWakeLock() {
        try {
            if (wakeLock?.isHeld == true) return
            val pm = getSystemService(Context.POWER_SERVICE) as PowerManager
            wakeLock = pm.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "kitapdinle:read").apply {
                setReferenceCounted(false)
                acquire(6 * 60 * 60 * 1000L)
            }
        } catch (_: Throwable) { }
    }

    private fun releaseWakeLock() {
        try {
            if (wakeLock?.isHeld == true) wakeLock?.release()
        } catch (_: Throwable) { }
    }

    // ── Bildirim ─────────────────────────────────────────────

    private fun createChannel() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val ch = NotificationChannel(
                CHANNEL_ID,
                getString(R.string.reader_channel_name),
                NotificationManager.IMPORTANCE_LOW
            ).apply { description = getString(R.string.reader_channel_desc) }
            val nm = getSystemService(NotificationManager::class.java)
            nm.createNotificationChannel(ch)
        }
    }

    private fun startForegroundNow() {
        val notif = buildNotification()
        try {
            ServiceCompat.startForeground(
                this,
                NOTIF_ID,
                notif,
                ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PLAYBACK
            )
            foregroundStarted = true
        } catch (_: Throwable) { }
    }

    private fun updateNotification() {
        if (!foregroundStarted) return
        try {
            val nm = getSystemService(NotificationManager::class.java)
            nm.notify(NOTIF_ID, buildNotification())
        } catch (_: Throwable) { }
    }

    private fun servicePending(action: String, requestCode: Int): PendingIntent {
        val intent = Intent(this, ReadService::class.java).setAction(action)
        // Bildirimden gelen her komut önce bildirimi tazeler; böylece hem arka plandan
        // başlatma kısıtına takılmaz hem de 5 saniyelik ön plan kuralı hemen karşılanır.
        intent.putExtra(EXTRA_ENSURE_FG, true)
        return PendingIntent.getForegroundService(
            this, requestCode, intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
    }

    private fun buildNotification(): Notification {
        val open = Intent(this, ReaderActivity::class.java).apply {
            bookId?.let { putExtra(ReaderActivity.EXTRA_BOOK_ID, it) }
            putExtra(ReaderActivity.EXTRA_START_PAGE, currentPage)
            addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP)
        }
        val contentPi = PendingIntent.getActivity(
            this, 0, open, PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        val togglePi = servicePending(ACTION_TOGGLE, 2)
        val prevPi = servicePending(ACTION_PREV, 1)
        val nextPi = servicePending(ACTION_NEXT, 3)
        val stopPi = servicePending(ACTION_STOP, 4)
        val libraryIntent = Intent(this, MainActivity::class.java).apply {
            addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP)
        }
        val libraryPi = PendingIntent.getActivity(
            this, 5, libraryIntent, PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val safePage = (currentPage + 1).coerceAtMost(pageCount.coerceAtLeast(1))
        val percent = if (pageCount > 0) ((currentPage + 1) * 100 / pageCount).coerceIn(0, 100) else 0
        val text = getString(R.string.reader_notif_text, safePage, pageCount, percent)

        val playIcon = if (playing) android.R.drawable.ic_media_pause else android.R.drawable.ic_media_play
        val playLabel = if (playing) getString(R.string.reader_pause) else getString(R.string.reader_play)

        val builder = NotificationCompat.Builder(this, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_stat_book)
            .setContentTitle(bookTitle.ifBlank { getString(R.string.app_name) })
            .setContentText(text)
            .setContentIntent(contentPi)
            .setDeleteIntent(stopPi)
            .setVisibility(NotificationCompat.VISIBILITY_PUBLIC)
            .setOnlyAlertOnce(true)
            .setShowWhen(false)
            .setOngoing(playing)
            .setPriority(NotificationCompat.PRIORITY_LOW)
            .addAction(android.R.drawable.ic_media_previous, getString(R.string.reader_prev_page), prevPi)
            .addAction(playIcon, playLabel, togglePi)
            .addAction(android.R.drawable.ic_media_next, getString(R.string.reader_next_page), nextPi)
            .addAction(R.drawable.ic_book_open, getString(R.string.reader_library), libraryPi)
            .addAction(android.R.drawable.ic_menu_close_clear_cancel, getString(R.string.reader_stop), stopPi)
            .setStyle(
                MediaStyle()
                    .setMediaSession(mediaSession?.sessionToken)
                    .setShowActionsInCompactView(0, 1, 2)
            )
        return builder.build()
    }

    override fun onTaskRemoved(rootIntent: Intent?) {
        if (!playing) stopAndExit()
        super.onTaskRemoved(rootIntent)
    }

    override fun onDestroy() {
        playing = false
        wantPlay = false
        generation++
        preparePending = 0
        main.removeCallbacksAndMessages(null)
        try { unregisterReceiver(noisyReceiver) } catch (_: Throwable) { }
        tts?.shutdown()
        releaseWakeLock()
        abandonAudioFocus()
        runCatching { mediaSession?.isActive = false }
        runCatching { mediaSession?.release() }
        mediaSession = null
        io.shutdownNow()
        ListenWidgetProvider.refreshAll(this)
        super.onDestroy()
    }

}
