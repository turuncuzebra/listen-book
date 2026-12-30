package com.umay.pdfreader.data

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject
import java.io.File

/**
 * Sade kütüphane: kitaplar küçük bir JSON listesinde tutulur.
 * PDF ve kapak dosyaları yalnız uygulamanın kendi klasöründedir.
 */
class LibraryStore(context: Context) {

    private val appContext = context.applicationContext
    private val prefs = appContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    val booksDir: File = File(appContext.filesDir, "books")
    val coversDir: File = File(appContext.filesDir, "covers")
    val recordingsDir: File = File(appContext.filesDir, "recordings")

    init {
        booksDir.mkdirs()
        coversDir.mkdirs()
        recordingsDir.mkdirs()
    }

    /** Raf sırasına göre kitaplar (en soldan sağa). */
    @Synchronized
    fun all(): List<Book> = load().sortedWith(
        compareBy<Book> { it.sortOrder }.thenBy { it.addedAt }
    )

    @Synchronized
    fun find(id: String): Book? = load().firstOrNull { it.id == id }

    @Synchronized
    fun add(book: Book) {
        val list = load()
        val nextOrder = (list.maxOfOrNull { it.sortOrder } ?: 0) + 1
        list.add(book.copy(sortOrder = nextOrder))
        save(list)
    }

    @Synchronized
    fun updateProgress(id: String, page: Int, pageCount: Int) {
        val list = load()
        val index = list.indexOfFirst { it.id == id }
        if (index < 0) return
        val old = list[index]
        list[index] = old.copy(
            currentPage = page.coerceIn(0, (pageCount - 1).coerceAtLeast(0)),
            pageCount = pageCount.coerceAtLeast(1),
            lastOpenedAt = System.currentTimeMillis()
        )
        save(list)
    }

    @Synchronized
    fun touch(id: String) {
        val list = load()
        val index = list.indexOfFirst { it.id == id }
        if (index < 0) return
        list[index] = list[index].copy(lastOpenedAt = System.currentTimeMillis())
        save(list)
    }

    @Synchronized
    fun setFavorite(id: String, favorite: Boolean) {
        val list = load()
        val index = list.indexOfFirst { it.id == id }
        if (index < 0) return
        list[index] = list[index].copy(favorite = favorite)
        save(list)
    }

    @Synchronized
    fun markPageRead(id: String, page: Int) {
        val list = load()
        val index = list.indexOfFirst { it.id == id }
        if (index < 0) return
        val old = list[index]
        val set = old.readPageSet.toMutableSet()
        if (set.add(page)) {
            val str = set.sorted().joinToString(",")
            list[index] = old.copy(readPages = str)
            save(list)
        }
    }

    @Synchronized
    fun setAuthor(id: String, author: String) {
        val list = load()
        val index = list.indexOfFirst { it.id == id }
        if (index < 0) return
        list[index] = list[index].copy(author = author.trim())
        save(list)
    }

    @Synchronized
    fun restart(id: String) {
        val list = load()
        val index = list.indexOfFirst { it.id == id }
        if (index < 0) return
        list[index] = list[index].copy(currentPage = 0, readPages = "")
        save(list)
    }

    /** Kitabı raf üzerinde bir adım sola (-1) ya da sağa (+1) taşır. */
    @Synchronized
    fun move(id: String, delta: Int): Boolean {
        val ordered = all().toMutableList()
        val from = ordered.indexOfFirst { it.id == id }
        val to = from + delta
        if (from < 0 || to < 0 || to >= ordered.size) return false
        val moved = ordered.removeAt(from)
        ordered.add(to, moved)
        val updated = ordered.mapIndexed { index, b -> b.copy(sortOrder = index + 1) }
        save(updated)
        return true
    }

    @Synchronized
    fun lastRead(): Book? = load()
        .filter { it.lastOpenedAt > 0L }
        .maxByOrNull { it.lastOpenedAt }

    @Synchronized
    fun remove(book: Book) {
        val list = load()
        if (!list.removeAll { it.id == book.id }) return
        save(list)
        Annotations.removeBook(appContext, book.id)
        runCatching { File(booksDir, book.fileName).delete() }
        if (book.coverName.isNotBlank()) {
            runCatching { File(coversDir, book.coverName).delete() }
        }
        runCatching {
            recordingsDir.listFiles()?.filter { it.name.startsWith("${book.id}__") }
                ?.forEach { it.delete() }
        }
    }

    private fun load(): MutableList<Book> {
        val raw = prefs.getString(KEY_BOOKS, "[]") ?: "[]"
        val result = mutableListOf<Book>()
        try {
            val array = JSONArray(raw)
            for (i in 0 until array.length()) {
                val o = array.optJSONObject(i) ?: continue
                val id = o.optString("id")
                val fileName = o.optString("fileName")
                if (id.isBlank() || fileName.isBlank()) continue
                result.add(
                    Book(
                        id = id,
                        title = o.optString("title", "Belgesiz PDF"),
                        fileName = fileName,
                        coverName = o.optString("coverName", ""),
                        pageCount = o.optInt("pageCount", 1).coerceAtLeast(1),
                        currentPage = o.optInt("currentPage", 0).coerceAtLeast(0),
                        favorite = o.optBoolean("favorite", false),
                        addedAt = o.optLong("addedAt", 0L),
                        lastOpenedAt = o.optLong("lastOpenedAt", 0L),
                        sortOrder = o.optInt("sortOrder", i + 1),
                        format = o.optString("format", if (fileName.endsWith(".txt")) "txt" else "pdf"),
                        author = o.optString("author", ""),
                        readPages = o.optString("readPages", "")
                    )
                )
            }
        } catch (_: Throwable) {
            // Bozuk kayıt uygulamayı çökertmez; kütüphane boş görünür.
        }
        return result
    }

    private fun save(list: List<Book>) {
        val array = JSONArray()
        for (b in list) {
            array.put(
                JSONObject()
                    .put("id", b.id)
                    .put("title", b.title)
                    .put("fileName", b.fileName)
                    .put("coverName", b.coverName)
                    .put("pageCount", b.pageCount)
                    .put("currentPage", b.currentPage)
                    .put("favorite", b.favorite)
                    .put("addedAt", b.addedAt)
                    .put("lastOpenedAt", b.lastOpenedAt)
                    .put("sortOrder", b.sortOrder)
                    .put("format", b.format)
                    .put("author", b.author)
                    .put("readPages", b.readPages)
            )
        }
        prefs.edit().putString(KEY_BOOKS, array.toString()).apply()
    }

    private companion object {
        const val PREFS = "umay_sade_library"
        const val KEY_BOOKS = "books"
    }
}
