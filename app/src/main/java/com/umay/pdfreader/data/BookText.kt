package com.umay.pdfreader.data

import android.text.Html
import java.io.ByteArrayOutputStream
import java.io.File
import java.util.Locale
import java.util.concurrent.ConcurrentHashMap
import java.util.zip.ZipFile

/**
 * Tüm kitap biçimleri için ortak metin erişimi.
 * PDF: PDFBox metin katmanı. TXT/EPUB: içe aktarımda sayfalara bölünmüş metin dosyası.
 */
object BookText {

    fun isTextFormat(format: String): Boolean = format == "txt" || format == "epub"

    fun pageText(store: LibraryStore, book: Book, page: Int): String {
        val file = File(store.booksDir, book.fileName)
        if (!file.exists()) return ""
        return if (isTextFormat(book.format)) TextPages.pageText(file, page)
        else PdfTextExtractor.pageText(file, page)
    }

    /** Kitap içinde arama; (sayfa, kısa parça) listesi döndürür. */
    fun search(store: LibraryStore, book: Book, query: String, limit: Int = 60): List<Pair<Int, String>> {
        val q = query.trim()
        if (q.isEmpty()) return emptyList()
        val needle = q.lowercase(Locale.forLanguageTag("tr-TR"))
        val out = ArrayList<Pair<Int, String>>()
        val count = book.pageCount.coerceAtLeast(1)
        for (page in 0 until count) {
            if (out.size >= limit) break
            val text = pageText(store, book, page)
            if (text.isBlank()) continue
            val lower = text.lowercase(Locale.forLanguageTag("tr-TR"))
            var from = 0
            while (out.size < limit) {
                val at = lower.indexOf(needle, from)
                if (at < 0) break
                val start = (at - 40).coerceAtLeast(0)
                val end = (at + q.length + 80).coerceAtMost(text.length)
                val snippet = text.substring(start, end).replace(Regex("\\s+"), " ").trim()
                out.add(Pair(page, snippet))
                from = at + q.length
            }
        }
        return out
    }
}

/** TXT/EPUB kitapları için sayfalara bölünmüş düz metin dosyası ("\u000C" sayfa ayırıcı). */
object TextPages {
    private const val SEP = '\u000C'
    private val cache = ConcurrentHashMap<String, List<String>>()

    fun write(file: File, pages: List<String>) {
        file.parentFile?.mkdirs()
        file.writeText(pages.joinToString(SEP.toString()), Charsets.UTF_8)
        cache.remove(file.absolutePath)
    }

    fun pages(file: File): List<String> {
        val key = file.absolutePath
        cache[key]?.let { return it }
        if (!file.exists()) return emptyList()
        val raw = runCatching { file.readText(Charsets.UTF_8) }.getOrDefault("")
        val list = raw.split(SEP).ifEmpty { listOf("") }
        cache[key] = list
        return list
    }

    fun pageText(file: File, page: Int): String =
        pages(file).getOrElse(page) { "" }

    fun clearCache() = cache.clear()
}

/** TXT ve EPUB içe aktarma: metni çıkarır, sayfalara böler, sayfa dosyasına yazar. */
object TextImport {
    private const val MAX_PAGE_CHARS = 1700

    fun paginate(text: String): List<String> {
        val cleaned = text.replace("\r\n", "\n").replace('\r', '\n')
            .replace(Regex("[\\u0000-\\u0008\\u000B\\u000C\\u000E-\\u001F]"), " ")
        val paragraphs = cleaned.split(Regex("\\n\\s*\\n")).map { it.trim() }.filter { it.isNotEmpty() }
        val pages = ArrayList<String>()
        val buf = StringBuilder()
        fun flush() {
            val s = buf.toString().trim()
            if (s.isNotEmpty()) pages.add(s)
            buf.setLength(0)
        }
        for (p in paragraphs) {
            val block = p.replace(Regex("[ \\t]+"), " ").replace(Regex("\\n{2,}"), "\n")
            if (block.length > MAX_PAGE_CHARS) {
                flush()
                var start = 0
                while (start < block.length) {
                    var end = (start + MAX_PAGE_CHARS).coerceAtMost(block.length)
                    if (end < block.length) {
                        val cut = block.lastIndexOfAny(charArrayOf(' ', '\n', '.', ',', ';'), end)
                        if (cut > start + MAX_PAGE_CHARS / 2) end = cut + 1
                    }
                    val piece = block.substring(start, end).trim()
                    if (piece.isNotEmpty()) pages.add(piece)
                    start = end
                }
                continue
            }
            if (buf.isNotEmpty() && buf.length + 2 + block.length > MAX_PAGE_CHARS) flush()
            if (buf.isNotEmpty()) buf.append("\n\n")
            buf.append(block)
        }
        flush()
        return pages.ifEmpty { listOf("") }
    }

    /** TXT dosyasını okur; UTF-8 değilse Windows-1254 (Türkçe) dener. */
    fun readText(file: File): String {
        val bytes = file.readBytes()
        return try {
            val decoder = Charsets.UTF_8.newDecoder()
                .onMalformedInput(java.nio.charset.CodingErrorAction.REPORT)
                .onUnmappableCharacter(java.nio.charset.CodingErrorAction.REPORT)
            decoder.decode(java.nio.ByteBuffer.wrap(bytes)).toString()
        } catch (_: Throwable) {
            String(bytes, java.nio.charset.Charset.forName("windows-1254"))
        }
    }

    /** EPUB'dan başlık ve düz metin çıkarır. */
    fun readEpub(file: File): Pair<String?, String> {
        ZipFile(file).use { zip ->
            val container = readEntry(zip, "META-INF/container.xml") ?: ""
            val rootPath = Regex("full-path=\"([^\"]+)\"").find(container)?.groupValues?.getOrNull(1)
                ?: return Pair(null, "")
            val opf = readEntry(zip, rootPath) ?: return Pair(null, "")
            val baseDir = rootPath.substringBeforeLast('/', "")
            val title = Regex("<dc:title[^>]*>([\\s\\S]*?)</dc:title>").find(opf)?.groupValues?.getOrNull(1)
                ?.let { stripTags(it).trim() }?.takeIf { it.isNotEmpty() }
            val manifest = HashMap<String, String>()
            Regex("<item\\b[^>]*>").findAll(opf).forEach { m ->
                val tag = m.value
                val id = Regex("\\bid=\"([^\"]+)\"").find(tag)?.groupValues?.getOrNull(1)
                val href = Regex("\\bhref=\"([^\"]+)\"").find(tag)?.groupValues?.getOrNull(1)
                if (id != null && href != null) manifest[id] = href
            }
            val sb = StringBuilder()
            Regex("<itemref\\b[^>]*>").findAll(opf).forEach { m ->
                val idref = Regex("\\bidref=\"([^\"]+)\"").find(m.value)?.groupValues?.getOrNull(1) ?: return@forEach
                val href = manifest[idref] ?: return@forEach
                val path = joinPath(baseDir, href)
                val html = readEntry(zip, path) ?: return@forEach
                val text = htmlToText(html)
                if (text.isNotBlank()) {
                    if (sb.isNotEmpty()) sb.append("\n\n")
                    sb.append(text)
                }
            }
            return Pair(title, sb.toString())
        }
    }

    private fun readEntry(zip: ZipFile, path: String): String? {
        val entry = zip.getEntry(path) ?: zip.getEntry(path.replace("%20", " ")) ?: return null
        val input = zip.getInputStream(entry)
        val out = ByteArrayOutputStream()
        input.use { it.copyTo(out) }
        return String(out.toByteArray(), Charsets.UTF_8)
    }

    private fun joinPath(base: String, href: String): String {
        val clean = href.substringBefore('#')
        if (base.isBlank()) return clean
        return if (clean.startsWith("/")) clean.trimStart('/') else "$base/$clean"
    }

    private fun htmlToText(html: String): String {
        val noHead = html.replace(Regex("(?is)<(script|style|head)[^>]*>.*?</\\1>"), " ")
        val withBreaks = noHead
            .replace(Regex("(?i)<br\\s*/?>"), "\n")
            .replace(Regex("(?i)</(p|div|h[1-6]|li|tr|section|article|blockquote)>"), "\n\n")
        val plain = runCatching { Html.fromHtml(withBreaks, Html.FROM_HTML_MODE_LEGACY).toString() }
            .getOrElse { stripTags(withBreaks) }
        return decodeEntities(stripRemaining(plain))
    }

    private fun stripTags(html: String): String =
        decodeEntities(html.replace(Regex("(?is)<[^>]+>"), " "))

    private fun stripRemaining(text: String): String =
        text.replace('\u00A0', ' ')

    private fun decodeEntities(text: String): String {
        var s = text
        s = s.replace("&nbsp;", " ").replace("&amp;", "&").replace("&lt;", "<")
            .replace("&gt;", ">").replace("&quot;", "\"").replace("&apos;", "'")
            .replace("&#39;", "'")
        s = Regex("&#x([0-9a-fA-F]+);").replace(s) { m ->
            val code = m.groupValues[1].toIntOrNull(16)
            if (code != null && code in 1..0x10FFFF) String(Character.toChars(code)) else " "
        }
        s = Regex("&#(\\d+);").replace(s) { m ->
            val code = m.groupValues[1].toIntOrNull()
            if (code != null && code in 1..0x10FFFF) String(Character.toChars(code)) else " "
        }
        return s
    }
}
