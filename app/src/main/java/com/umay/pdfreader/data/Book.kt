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
    val format: String = "pdf"
) {
    val progressPercent: Int
        get() = when {
            pageCount <= 0 || currentPage <= 0 -> 0
            else -> (((currentPage + 1).toDouble() * 100.0) / pageCount.toDouble())
                .roundToInt()
                .coerceIn(1, 100)
        }
}
