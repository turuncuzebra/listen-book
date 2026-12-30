package com.umay.pdfreader.tts

import android.content.Context
import android.os.Handler
import android.os.Looper
import android.speech.tts.TextToSpeech
import android.speech.tts.UtteranceProgressListener
import com.umay.pdfreader.R
import com.umay.pdfreader.data.PdfTextExtractor
import com.umay.pdfreader.data.TextChunker
import java.io.File
import java.io.RandomAccessFile
import java.util.Locale

/**
 * "Kaydet" düğmesi: sayfanın metnini cihazın ses motoruyla WAV dosyasına kaydeder.
 * Kayıtlar uygulama klasöründe tutulur; "Kayıtlarım" ekranından dinlenebilir.
 */
object PageRecorder {

    fun recordingFile(recordingsDir: File, bookId: String, page: Int): File =
        File(recordingsDir, "${bookId}__p$page.wav")

    fun rangeFile(recordingsDir: File, bookId: String, pages: List<Int>, totalPages: Int): File {
        val first = pages.firstOrNull() ?: 0
        val last = pages.lastOrNull() ?: 0
        val suffix = when {
            pages.size == 1 -> "p$first"
            first == 0 && last == totalPages - 1 -> "pall"
            else -> "p${first}-${last}"
        }
        return File(recordingsDir, "${bookId}__$suffix.wav")
    }

    /**
     * Seçilen sayfaları (veya tüm kitabı) tek WAV dosyasına kaydeder.
     * [textProvider] sayfa metnini verir; [skipArabic] açıkken Arapça ağırlıklı satırlar atlanır.
     */
    fun recordPages(
        context: Context,
        pages: List<Int>,
        outFile: File,
        textProvider: (Int) -> String,
        skipArabic: Boolean,
        onProgress: (Int, Int) -> Unit,
        onDone: (File) -> Unit,
        onError: (String) -> Unit
    ) {
        val main = Handler(Looper.getMainLooper())
        val appContext = context.applicationContext
        val fail = { msg: String -> main.post { onError(msg) } }

        val parts = ArrayList<String>()
        for (page in pages) {
            val raw = runCatching { textProvider(page) }.getOrDefault("")
            val filtered = if (skipArabic) EdgeTts.filterArabicLines(raw) else raw
            for (chunk in TextChunker.chunks(filtered, 2800)) {
                if (chunk.isNotBlank() && EdgeTts.arabicRatio(chunk) < 0.5) {
                    parts.add(TtsManager.applyPronunciation(appContext, chunk))
                }
            }
        }
        if (parts.isEmpty()) {
            fail("Bu sayfalarda kaydedilecek metin yok. Taranmış sayfa olabilir.")
            return
        }

        var tts: TextToSpeech? = null
        var index = 0
        val tempFiles = ArrayList<File>()
        val tempDir = File(appContext.cacheDir, "rec_tmp").apply { mkdirs() }
        var finished = false

        fun cleanup() {
            tempFiles.forEach { runCatching { it.delete() } }
            runCatching { tts?.shutdown() }
        }

        fun synthNext() {
            if (finished) return
            if (index >= parts.size) {
                finished = true
                val merged = runCatching { mergeWav(tempFiles, outFile) }.isSuccess
                cleanup()
                if (merged) main.post { onDone(outFile) }
                else main.post { onError("Kayıt dosyası oluşturulamadı.") }
                return
            }
            val partText = parts[index]
            main.post { onProgress(index + 1, parts.size) }
            val partFile = File(tempDir, "part_${System.nanoTime()}.wav")
            tempFiles.add(partFile)
            runCatching {
                tts?.synthesizeToFile(partText, null, partFile, "rec_$index")
            }.onFailure {
                finished = true
                cleanup()
                main.post { onError("Ses kaydı başlatılamadı.") }
            }
        }

        tts = TextToSpeech(appContext) { status ->
            main.post {
                if (status != TextToSpeech.SUCCESS || finished) {
                    finished = true
                    cleanup()
                    onError("Cihazın ses motoru başlatılamadı. Google Konuşma Sentezi'ni kontrol et.")
                    return@post
                }
                val t = tts ?: return@post
                val locale = if (EdgeTts.arabicRatio(parts.first()) >= 0.15) Locale("ar") else Locale("tr", "TR")
                runCatching {
                    if (t.isLanguageAvailable(locale) >= TextToSpeech.LANG_AVAILABLE) t.language = locale
                    t.setSpeechRate(1.0f)
                    t.setPitch(1.0f)
                    t.setOnUtteranceProgressListener(object : UtteranceProgressListener() {
                        override fun onStart(utteranceId: String?) = Unit

                        override fun onDone(utteranceId: String?) {
                            index++
                            main.post { synthNext() }
                        }

                        @Deprecated("Deprecated in Java")
                        override fun onError(utteranceId: String?) {
                            main.post { onRecordError() }
                        }

                        override fun onError(utteranceId: String?, errorCode: Int) {
                            main.post { onRecordError() }
                        }

                        fun onRecordError() {
                            if (finished) return
                            finished = true
                            cleanup()
                            onError("Ses kaydı sırasında hata oluştu.")
                        }
                    })
                }
                synthNext()
            }
        }
    }

    /** Aynı biçimde üretilmiş WAV parçalarını tek WAV dosyasında birleştirir. */
    private fun mergeWav(parts: List<File>, out: File): File {
        require(parts.isNotEmpty())
        val first = parts.first()
        val fmt = readChunk(first, "fmt ")
        val data = ArrayList<ByteArray>()
        for (file in parts) {
            data.add(readChunk(file, "data"))
        }
        // "fmt " parçasının ilk 16 baytı PCM biçimini tanımlar.
        val fmtBytes = if (fmt.size > 16) fmt.copyOf(16) else fmt
        val totalData = data.sumOf { it.size }
        out.parentFile?.mkdirs()
        out.outputStream().use { os ->
            os.write("RIFF".toByteArray(Charsets.US_ASCII))
            os.write(le32(36 + totalData + (if (fmtBytes.size > 16) fmtBytes.size - 16 else 0)))
            os.write("WAVE".toByteArray(Charsets.US_ASCII))
            os.write("fmt ".toByteArray(Charsets.US_ASCII))
            os.write(le32(fmtBytes.size))
            os.write(fmtBytes)
            if (fmtBytes.size < 16) os.write(ByteArray(16 - fmtBytes.size))
            os.write("data".toByteArray(Charsets.US_ASCII))
            os.write(le32(totalData))
            for (chunk in data) os.write(chunk)
        }
        return out
    }

    private fun readChunk(file: File, id: String): ByteArray {
        RandomAccessFile(file, "r").use { raf ->
            val length = raf.length().toInt()
            val bytes = ByteArray(length)
            raf.readFully(bytes)
            if (length < 12) return ByteArray(0)
            var pos = 12
            while (pos + 8 <= length) {
                val chunkId = String(bytes, pos, 4, Charsets.US_ASCII)
                val size = (bytes[pos + 4].toInt() and 0xFF) or
                    ((bytes[pos + 5].toInt() and 0xFF) shl 8) or
                    ((bytes[pos + 6].toInt() and 0xFF) shl 16) or
                    ((bytes[pos + 7].toInt() and 0xFF) shl 24)
                val start = pos + 8
                val safeSize = size.coerceAtMost(length - start).coerceAtLeast(0)
                if (chunkId == id) return bytes.copyOfRange(start, start + safeSize)
                pos = start + safeSize + (safeSize and 1)
            }
        }
        return ByteArray(0)
    }

    private fun le32(value: Int): ByteArray = byteArrayOf(
        (value and 0xFF).toByte(),
        ((value ushr 8) and 0xFF).toByte(),
        ((value ushr 16) and 0xFF).toByte(),
        ((value ushr 24) and 0xFF).toByte()
    )

    fun listRecordings(recordingsDir: File): List<File> {
        val files = recordingsDir.listFiles()?.filter { it.name.endsWith(".wav") } ?: emptyList()
        return files.sortedWith(compareByDescending<File> { it.lastModified() }.thenBy { it.name })
    }

    fun parseRecordingName(name: String): Pair<String, Int> {
        val base = name.removeSuffix(".wav")
        val idx = base.lastIndexOf("__p")
        if (idx <= 0) return Pair("", 0)
        val bookId = base.substring(0, idx)
        val tail = base.substring(idx + 3)
        val page = tail.substringBefore('-').toIntOrNull() ?: 0
        return Pair(bookId, page)
    }

    /** Kayıt adındaki sayfa etiketi: "p7", "p12-16" veya "pall". */
    fun parseRecordingTag(name: String): String {
        val base = name.removeSuffix(".wav")
        val idx = base.lastIndexOf("__p")
        if (idx <= 0) return ""
        return base.substring(idx + 3)
    }

    fun recordingLabel(context: Context, name: String, totalPages: Int): String {
        val tag = parseRecordingTag(name)
        return when {
            tag == "all" -> context.getString(R.string.recording_label_all, totalPages)
            tag.contains('-') -> {
                val a = tag.substringBefore('-').toIntOrNull() ?: 0
                val b = tag.substringAfter('-').toIntOrNull() ?: a
                context.getString(R.string.recording_label_range, a + 1, b + 1)
            }
            else -> {
                val p = tag.toIntOrNull() ?: 0
                context.getString(R.string.recording_label_page, p + 1)
            }
        }
    }
}
