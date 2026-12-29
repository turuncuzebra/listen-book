package com.umay.pdfreader.data

import android.graphics.Bitmap
import android.graphics.Color
import android.graphics.pdf.PdfRenderer
import android.os.ParcelFileDescriptor
import java.io.File
import kotlin.math.roundToInt

object PdfTools {

    data class Info(val pageCount: Int)

    /** PDF'i açar, sayfa sayısını döner ve ilk sayfayı raf kapağı olarak kaydeder. */
    @Throws(Exception::class)
    fun inspect(file: File, coverFile: File?): Info {
        val pfd = ParcelFileDescriptor.open(file, ParcelFileDescriptor.MODE_READ_ONLY)
        val renderer = try {
            PdfRenderer(pfd)
        } catch (t: Throwable) {
            runCatching { pfd.close() }
            throw t
        }
        try {
            val count = renderer.pageCount
            if (count <= 0) throw IllegalStateException("PDF sayfası yok")
            if (coverFile != null) {
                renderer.openPage(0).use { page ->
                    val width = 360
                    val height = (page.height.toFloat() * width / page.width.toFloat())
                        .roundToInt()
                        .coerceAtLeast(1)
                    val bitmap = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
                    try {
                        bitmap.eraseColor(Color.WHITE)
                        page.render(bitmap, null, null, PdfRenderer.Page.RENDER_MODE_FOR_DISPLAY)
                        coverFile.parentFile?.mkdirs()
                        coverFile.outputStream().use { out ->
                            bitmap.compress(Bitmap.CompressFormat.JPEG, 86, out)
                        }
                    } finally {
                        bitmap.recycle()
                    }
                }
            }
            return Info(count)
        } finally {
            runCatching { renderer.close() }
        }
    }
}
