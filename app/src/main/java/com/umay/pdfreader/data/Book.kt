package com.umay.pdfreader.data

import kotlin.math.roundToInt

data class Book(
    val id: String,
    val title: String,
    val fileName: String,
    val coverName: String,
    val pageCount: Int,
    val currentPage: Int = 0,
    val favorite: Boolean = false,
    val addedAt: Long,
    val lastOpenedAt: Long = 0L,
    val sortOrder: Int = 0,
    val format: String = "pdf",
    val author: String = "",
    val readPages: String = ""
) {
    /** Gerçekten sonuna kadar dinlenen sayfalar (virgülle ayrılmış 0 tabanlı indeksler). */
    val readPageSet: Set<Int>
        get() = readPages.split(',').mapNotNull { it.trim().toIntOrNull() }.toSet()

    /** Yüzde, son açılan sayfaya göre değil dinlenen sayfa sayısına göre hesaplanır. */
    val progressPercent: Int
        get() {
            val read = readPageSet.size
            if (pageCount <= 0 || read <= 0) return 0
            return ((read.toDouble() * 100.0) / pageCount.toDouble())
                .roundToInt()
                .coerceIn(1, 100)
        }

    val isFinished: Boolean
        get() = pageCount > 0 && readPageSet.size >= pageCount
}
