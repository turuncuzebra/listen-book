package com.umay.pdfreader.ui

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Color
import android.graphics.drawable.GradientDrawable
import android.util.LruCache
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import androidx.recyclerview.widget.RecyclerView
import com.umay.pdfreader.R
import com.umay.pdfreader.data.Book
import com.umay.pdfreader.data.LibraryStore
import com.umay.pdfreader.databinding.ItemShelfBookBinding
import java.io.File
import java.util.Locale

class BookAdapter(
    private val store: LibraryStore,
    private var theme: UiTheme,
    private val onClick: (Book) -> Unit,
    private val onLongClick: (Book) -> Unit
) : RecyclerView.Adapter<BookAdapter.VH>() {

    private var items: List<Book> = emptyList()

    @Suppress("NotifyDataSetChanged")
    fun submit(list: List<Book>, uiTheme: UiTheme) {
        items = list
        theme = uiTheme
        notifyDataSetChanged()
    }

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): VH {
        val binding = ItemShelfBookBinding.inflate(LayoutInflater.from(parent.context), parent, false)
        return VH(binding)
    }

    override fun getItemCount(): Int = items.size

    override fun onBindViewHolder(holder: VH, position: Int) {
        holder.bind(items[position])
    }

    inner class VH(private val b: ItemShelfBookBinding) : RecyclerView.ViewHolder(b.root) {
        fun bind(book: Book) {
            val context = b.root.context
            val density = context.resources.displayMetrics.density
            val pages = book.pageCount.coerceAtLeast(1)

            // Kitap kapağı + adı + yazarı tek kart bloğu gibi görünsün.
            b.root.background = Ui.rounded(theme.surfaceSoft, 14f * density, theme.line, (1f * density).toInt())
            b.bookTitle.text = book.title
            b.bookTitle.setTextColor(theme.text)
            b.bookMeta.setTextColor(theme.dim)
            b.tvAuthor.setTextColor(theme.accent)
            if (book.author.isNotBlank()) {
                b.tvAuthor.text = book.author
                b.tvAuthor.visibility = View.VISIBLE
            } else {
                b.tvAuthor.visibility = View.GONE
            }
            b.bookMeta.text = if (book.currentPage > 0) {
                val shownPage = (book.currentPage + 1).coerceAtMost(pages)
                context.getString(R.string.page_progress, shownPage, pages)
            } else {
                context.getString(R.string.pages_count, pages)
            }

            b.favBadge.visibility = if (book.favorite) View.VISIBLE else View.GONE
            b.favBadge.background = Ui.rounded(theme.surface, 1000f, theme.accent, (1.2f * density).toInt())
            b.favBadge.setColorFilter(theme.accent)

            b.progRing.setPercent(book.progressPercent)
            b.progRing.setColors(theme.accent, 0x55FFFFFF, Color.WHITE)

            val tile = GradientDrawable(
                GradientDrawable.Orientation.TL_BR,
                gradientFor(book.title)
            ).apply {
                shape = GradientDrawable.RECTANGLE
                cornerRadius = 13f * density
                setStroke((1.2f * density).toInt(), theme.line)
            }
            b.coverWrap.background = tile
            b.coverWrap.clipToOutline = true

            val cover = if (book.coverName.isBlank()) null else {
                CoverCache.get(File(store.coversDir, book.coverName))
            }
            if (cover != null) {
                b.cover.setImageBitmap(cover)
                b.cover.visibility = View.VISIBLE
                b.coverLetter.visibility = View.GONE
            } else {
                b.cover.setImageDrawable(null)
                b.cover.visibility = View.GONE
                b.coverLetter.visibility = View.VISIBLE
                b.coverLetter.text = book.title.trim()
                    .take(2)
                    .uppercase(Locale.forLanguageTag("tr-TR"))
            }

            b.root.setOnClickListener { onClick(book) }
            b.root.setOnLongClickListener {
                onLongClick(book)
                true
            }
        }

        private fun gradientFor(title: String): IntArray {
            val index = (title.hashCode() and 0x7fffffff) % COVER_GRADIENTS.size
            return COVER_GRADIENTS[index]
        }
    }

    object CoverCache {
        private val cache = object : LruCache<String, Bitmap>(24 * 1024 * 1024) {
            override fun sizeOf(key: String, value: Bitmap): Int = value.byteCount
        }

        fun get(file: File): Bitmap? {
            if (!file.exists()) return null
            val key = file.absolutePath
            cache.get(key)?.let { return it }
            val bitmap = runCatching { BitmapFactory.decodeFile(file.absolutePath) }.getOrNull() ?: return null
            cache.put(key, bitmap)
            return bitmap
        }
    }

    private companion object {
        val COVER_GRADIENTS = arrayOf(
            intArrayOf(Color.parseColor("#4B5565"), Color.parseColor("#161B24")),
            intArrayOf(Color.parseColor("#6A5735"), Color.parseColor("#241C10")),
            intArrayOf(Color.parseColor("#30545C"), Color.parseColor("#0F2025")),
            intArrayOf(Color.parseColor("#643B46"), Color.parseColor("#241117")),
            intArrayOf(Color.parseColor("#3A4A66"), Color.parseColor("#111827")),
            intArrayOf(Color.parseColor("#6C6247"), Color.parseColor("#211E16")),
            intArrayOf(Color.parseColor("#4A415E"), Color.parseColor("#18131F")),
            intArrayOf(Color.parseColor("#5B4638"), Color.parseColor("#1D1510"))
        )
    }
}
