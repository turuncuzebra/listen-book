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
import com.umay.pdfreader.data.LibraryStore
import com.umay.pdfreader.data.PdfTextExtractor
import com.umay.pdfreader.data.TextChunker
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

        const val EXTRA_BOOK_ID = "book_id"
        const val EXTRA_PAGE = "page"
        const val EXTRA_CHUNK = "chunk"
        const val EXTRA_RATE = "rate"
        const val EXTRA_VOICE = "voice"
        const val EXTRA_ENGINE = "engine"

        private const val CHANNEL_ID = "listenbook_playback"
        private const val NOTIF_ID = 4101
        private const val PREFS = "listenbook_reader"
        private const val KEY_LAST_BOOK = "last_book"
        private const val KEY_LAST_PAGE = "last_page"
        private const val KEY_LAST_CHUNK = "last_chunk"
        private const val KEY_SAVED_AT = "saved_at"

        fun command(context: Context, action: String, bookId: String? = null, page: Int = -1, chunk: Int = 0) {
            val intent = Intent(context, ReadService::class.java).setAction(action)
            if (bookId != null) intent.putExtra(EXTRA_BOOK_ID, bookId)
            if (page >= 0) intent.putExtra(EXTRA_PAGE, page)
            intent.putExtra(EXTRA_CHUNK, chunk)
            runCatching { ContextCompat.startForegroundService(context.applicationContext, intent) }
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
    private var generation = 0
    private var errorRetries = 0
    private var consecutiveSkips = 0
    private var engineRetries = 0
    private var foregroundStarted = false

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
        }
    }

    private fun setupMediaSession() {
        val session = MediaSessionCompat(this, "ListenBook")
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
        val action = intent?.action ?: return START_NOT_STICKY
        when (action) {
            ACTION_OPEN_AND_PLAY -> {
                val id = intent.getStringExtra(EXTRA_BOOK_ID) ?: return START_NOT_STICKY
                val page = intent.getIntExtra(EXTRA_PAGE, 0)
                val chunk = intent.getIntExtra(EXTRA_CHUNK, 0)
                openAndPlay(id, page, chunk)
            }
            ACTION_PLAY -> play()
            ACTION_PAUSE -> pause()
            ACTION_TOGGLE -> if (playing) pause() else play()
            ACTION_STOP -> stopAndExit()
            ACTION_NEXT -> nextPage()
            ACTION_PREV -> prevPage()
            ACTION_SEEK -> {
                val id = intent.getStringExtra(EXTRA_BOOK_ID) ?: return START_NOT_STICKY
                val page = intent.getIntExtra(EXTRA_PAGE, 0)
                seekPage(id, page)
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
            ACTION_SET_ENGINE -> {
                tts?.setEngineMode(intent.getStringExtra(EXTRA_ENGINE) ?: "auto")
                stopSelfIfIdle()
            }
        }
        return START_NOT_STICKY
    }

    /** Yalnız hız ayarı için çağrıldıysa ve okuma yoksa servisi kapat. */
    private fun stopSelfIfIdle() {
        if (!playing && !foregroundStarted) stopSelf()
    }

    // ── Dış komutlar ──────────────────────────────────────────

    fun openAndPlay(id: String, page: Int, startChunk: Int = 0) {
        val book = store.find(id)
        if (book == null) {
            main.post { emitMessage(getString(R.string.reader_missing)) }
            return
        }
        generation++
        tts?.stop()
        bookId = id
        bookTitle = book.title
        pageCount = book.pageCount.coerceAtLeast(1)
        currentPage = page.coerceIn(0, pageCount - 1)
        chunkIndex = startChunk.coerceAtLeast(0)
        chunks = emptyList()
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
        startEngineWait()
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
        startEngineWait()
    }

    fun pause() {
        if (!playing) return
        pauseInternal()
    }

    private fun pauseInternal() {
        playing = false
        wantPlay = false
        generation++
        main.removeCallbacksAndMessages(null)
        tts?.stop()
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
        generation++
        main.removeCallbacksAndMessages(null)
        tts?.stop()
        savePosition()
        releaseWakeLock()
        abandonAudioFocus()
        runCatching { ServiceCompat.stopForeground(this, ServiceCompat.STOP_FOREGROUND_REMOVE) }
        foregroundStarted = false
        ReadState.update { ReadState.Snap(bookId = it.bookId, page = it.page, pageCount = it.pageCount, playing = false) }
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
        chunks = emptyList()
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
        val file = File(store.booksDir, store.find(id)?.fileName ?: "")
        if (!file.exists()) {
            pauseWithMessage(getString(R.string.reader_missing))
            return
        }
        if (page != currentPage) return
        io.execute {
            val text = try {
                PdfTextExtractor.pageText(file, page)
            } catch (_: Throwable) {
                ""
            }
            val list = try {
                TextChunker.chunks(text)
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
                val start = chunkIndex.coerceIn(0, list.size - 1)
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
        publish(null)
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
        speakChunk(index + 1)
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
        if (currentPage + 1 >= pageCount) {
            finishBook()
            return
        }
        currentPage++
        chunkIndex = 0
        chunks = emptyList()
        store.updateProgress(id, currentPage, pageCount)
        publish(null)
        loadCurrentPage()
    }

    private fun finishBook() {
        val id = bookId
        if (id != null) {
            store.updateProgress(id, pageCount - 1, pageCount)
        }
        pauseInternal()
        emitMessage(getString(R.string.reader_book_finished))
        ReadState.update { it.copy(message = getString(R.string.reader_book_finished)) }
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
                message = message
            )
        }
        updateMediaSession(id, title)
        updateNotification()
        ListenWidgetProvider.refreshAll(this)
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
                .putString(android.support.v4.media.MediaMetadataCompat.METADATA_KEY_TITLE, title.ifBlank { "Listen Book" })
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
            wakeLock = pm.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "listenbook:read").apply {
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
