package com.umay.pdfreader.tts

import java.util.concurrent.CopyOnWriteArrayList

/** Okuma servisinin anlık durumu; kitaplık, okuyucu ve widget aynı bilgiyi paylaşır. */
object ReadState {

    data class Snap(
        val bookId: String? = null,
        val page: Int = 0,
        val pageCount: Int = 0,
        val playing: Boolean = false,
        val stopped: Boolean = false,
        val message: String? = null,
        val chunkText: String = "",
        val chunkIndex: Int = -1,
        val chunkCount: Int = 0,
        val sleepUntil: Long = 0L
    )

    @Volatile
    var snap: Snap = Snap()
        private set

    private val listeners = CopyOnWriteArrayList<(Snap) -> Unit>()

    fun addListener(listener: (Snap) -> Unit) {
        listeners.addIfAbsent(listener)
    }

    fun removeListener(listener: (Snap) -> Unit) {
        listeners.remove(listener)
    }

    fun update(transform: (Snap) -> Snap) {
        val next = transform(snap)
        if (next == snap) return
        snap = next
        for (l in listeners.toList()) {
            runCatching { l(next) }
        }
    }
}
