package com.umay.pdfreader.data

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject
import java.util.UUID

/** Yer imleri ve notlar (kitap başına, cihazda saklanır). */
object Annotations {

    data class Entry(
        val id: String,
        val bookId: String,
        val page: Int,
        val kind: String, // "bookmark" | "note"
        val note: String,
        val text: String,
        val createdAt: Long
    )

    private const val PREFS = "listenbook_notes"
    private const val KEY = "items"

    private fun prefs(context: Context) =
        context.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    @Synchronized
    fun all(context: Context, bookId: String): List<Entry> {
        val raw = prefs(context).getString(KEY, "[]") ?: "[]"
        val out = ArrayList<Entry>()
        try {
            val arr = JSONArray(raw)
            for (i in 0 until arr.length()) {
                val o = arr.optJSONObject(i) ?: continue
                if (o.optString("bookId") != bookId) continue
                out.add(
                    Entry(
                        id = o.optString("id"),
                        bookId = bookId,
                        page = o.optInt("page", 0),
                        kind = o.optString("kind", "bookmark"),
                        note = o.optString("note", ""),
                        text = o.optString("text", ""),
                        createdAt = o.optLong("createdAt", 0L)
                    )
                )
            }
        } catch (_: Throwable) { }
        return out.sortedWith(compareBy<Entry> { it.page }.thenByDescending { it.createdAt })
    }

    @Synchronized
    fun bookmarkAt(context: Context, bookId: String, page: Int): Entry? =
        all(context, bookId).firstOrNull { it.kind == "bookmark" && it.page == page }

    @Synchronized
    fun toggleBookmark(context: Context, bookId: String, page: Int, text: String): Boolean {
        val existing = bookmarkAt(context, bookId, page)
        val list = loadRaw(context).toMutableList()
        if (existing != null) {
            list.removeAll { it.id == existing.id }
            saveRaw(context, list)
            return false
        }
        list.add(
            Entry(
                id = UUID.randomUUID().toString(),
                bookId = bookId,
                page = page,
                kind = "bookmark",
                note = "",
                text = text,
                createdAt = System.currentTimeMillis()
            )
        )
        saveRaw(context, list)
        return true
    }

    @Synchronized
    fun addNote(context: Context, bookId: String, page: Int, note: String, text: String): Entry {
        val entry = Entry(
            id = UUID.randomUUID().toString(),
            bookId = bookId,
            page = page,
            kind = "note",
            note = note.trim(),
            text = text,
            createdAt = System.currentTimeMillis()
        )
        val list = loadRaw(context).toMutableList()
        list.add(entry)
        saveRaw(context, list)
        return entry
    }

    @Synchronized
    fun remove(context: Context, id: String) {
        val list = loadRaw(context).toMutableList()
        list.removeAll { it.id == id }
        saveRaw(context, list)
    }

    @Synchronized
    fun removeBook(context: Context, bookId: String) {
        val list = loadRaw(context).toMutableList()
        list.removeAll { it.bookId == bookId }
        saveRaw(context, list)
    }

    private fun loadRaw(context: Context): List<Entry> {
        val raw = prefs(context).getString(KEY, "[]") ?: "[]"
        val out = ArrayList<Entry>()
        try {
            val arr = JSONArray(raw)
            for (i in 0 until arr.length()) {
                val o = arr.optJSONObject(i) ?: continue
                out.add(
                    Entry(
                        id = o.optString("id"),
                        bookId = o.optString("bookId"),
                        page = o.optInt("page", 0),
                        kind = o.optString("kind", "bookmark"),
                        note = o.optString("note", ""),
                        text = o.optString("text", ""),
                        createdAt = o.optLong("createdAt", 0L)
                    )
                )
            }
        } catch (_: Throwable) { }
        return out
    }

    private fun saveRaw(context: Context, list: List<Entry>) {
        val arr = JSONArray()
        for (e in list) {
            arr.put(
                JSONObject()
                    .put("id", e.id)
                    .put("bookId", e.bookId)
                    .put("page", e.page)
                    .put("kind", e.kind)
                    .put("note", e.note)
                    .put("text", e.text)
                    .put("createdAt", e.createdAt)
            )
        }
        prefs(context).edit().putString(KEY, arr.toString()).apply()
    }
}
