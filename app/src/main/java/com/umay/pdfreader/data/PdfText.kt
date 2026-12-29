package com.umay.pdfreader.data

import android.util.Log
import com.tom_roush.pdfbox.pdmodel.PDDocument
import com.tom_roush.pdfbox.text.PDFTextStripper
import java.io.File
import java.util.concurrent.ConcurrentHashMap

/**
 * PDF sayfasından metin çıkarır (PDFBox-Android, tamamen çevrimdışı).
 * Açık belge ve son sayfalar bellekte tutulur; kitaplık aynı belgeyi tekrar tekrar açmaz.
 */
object PdfTextExtractor {
    private const val TAG = "ListenBookText"
    private var document: PDDocument? = null
    private var documentPath: String? = null
    private val cache = ConcurrentHashMap<Int, String>()

    @Synchronized
    fun pageText(file: File, page: Int): String {
        val absolute = file.absolutePath
        if (!file.exists()) return ""
        try {
            if (document == null || documentPath != absolute) {
                closeLocked()
                document = PDDocument.load(file)
                documentPath = absolute
                cache.clear()
            }
            cache[page]?.let { return it }
            val doc = document ?: return ""
            if (page < 0 || page >= doc.numberOfPages) return ""
            val stripper = PDFTextStripper().apply {
                sortByPosition = true
                startPage = page + 1
                endPage = page + 1
            }
            val text = stripper.getText(doc) ?: ""
            cache[page] = text
            if (cache.size > 24) {
                val first = cache.keys.firstOrNull()
                if (first != null) cache.remove(first)
            }
            return text
        } catch (t: Throwable) {
            Log.w(TAG, "Sayfa metni çıkarılamadı: ${t.message}")
            return ""
        }
    }

    @Synchronized
    fun close() {
        closeLocked()
    }

    private fun closeLocked() {
        runCatching { document?.close() }
        document = null
        documentPath = null
        cache.clear()
    }
}

/** PDF metnini sesli okumaya uygun cümle parçalarına böler. */
object TextChunker {

    private fun normalize(raw: String): String {
        val sb = StringBuilder()
        var i = 0
        val s = raw.replace("\r\n", "\n").replace('\r', '\n')
        while (i < s.length) {
            val ch = s[i]
            // Satır sonundaki tireleme: "okuma-\nsı" → "okuması"
            if (ch == '-' && i + 1 < s.length && s[i + 1] == '\n') {
                var j = i + 2
                while (j < s.length && s[j] == '\n') j++
                if (j < s.length && s[j].isLetter()) {
                    i = j
                    continue
                }
            }
            val code = ch.code
            when {
                ch == '\n' || ch == '\t' || ch == '\u00A0' -> sb.append(' ')
                code < 32 || code == 0xFFFD || code == 0xFEFF -> sb.append(' ')
                code in 0xE000..0xF8FF -> sb.append(' ') // özel kullanım alanı (bozuk font)
                else -> sb.append(ch)
            }
            i++
        }
        return sb.toString().replace(Regex("\\s+"), " ").trim()
    }

    /** En fazla [maxLen] karakterlik cümle parçaları üretir. */
    fun chunks(raw: String, maxLen: Int = 240): List<String> {
        val text = normalize(raw)
        if (text.isBlank()) return emptyList()
        val sentences = mutableListOf<String>()
        val current = StringBuilder()
        for (ch in text) {
            current.append(ch)
            if (ch == '.' || ch == '!' || ch == '?' || ch == '…' || ch == ';' || ch == ':') {
                val s = current.toString().trim()
                if (s.isNotEmpty()) sentences.add(s)
                current.setLength(0)
            }
        }
        val rest = current.toString().trim()
        if (rest.isNotEmpty()) sentences.add(rest)

        val out = mutableListOf<String>()
        val buf = StringBuilder()
        fun flush() {
            val s = buf.toString().trim()
            if (s.isNotEmpty()) out.add(s)
            buf.setLength(0)
        }
        for (sentence in sentences) {
            for (piece in splitLong(sentence, maxLen)) {
                if (buf.isEmpty()) {
                    buf.append(piece)
                } else if (buf.length + 1 + piece.length <= maxLen) {
                    buf.append(' ').append(piece)
                } else {
                    flush()
                    buf.append(piece)
                }
            }
        }
        flush()
        // Neredeyse tamamı noktalama olan parçaları at.
        return out.filter { part -> part.any { it.isLetterOrDigit() } }
    }

    private fun splitLong(sentence: String, maxLen: Int): List<String> {
        val s = sentence.trim()
        if (s.length <= maxLen) return listOf(s)
        val result = mutableListOf<String>()
        var start = 0
        while (start < s.length) {
            var end = (start + maxLen).coerceAtMost(s.length)
            if (end < s.length) {
                val window = s.substring(start, end)
                val cut = window.lastIndexOfAny(charArrayOf(' ', ',', ';', '-', ')'))
                if (cut > maxLen / 2) end = start + cut + 1
            }
            val piece = s.substring(start, end).trim()
            if (piece.isNotEmpty()) result.add(piece)
            start = end
            while (start < s.length && s[start] == ' ') start++
        }
        return result
    }
}
