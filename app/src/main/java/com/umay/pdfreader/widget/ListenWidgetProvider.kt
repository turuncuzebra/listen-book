package com.umay.pdfreader.widget

import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.widget.RemoteViews
import com.umay.pdfreader.MainActivity
import com.umay.pdfreader.R
import com.umay.pdfreader.ReadService
import com.umay.pdfreader.ReaderActivity
import com.umay.pdfreader.data.LibraryStore
import com.umay.pdfreader.tts.ReadState

/** Ana ekran 4x1 widget: son okunan kitap, sayfa/yüzde ve oynat-duraklat düğmesi. */
class ListenWidgetProvider : AppWidgetProvider() {

    companion object {
        fun refreshAll(context: Context) {
            runCatching {
                val app = context.applicationContext
                val manager = AppWidgetManager.getInstance(app)
                val ids = manager.getAppWidgetIds(ComponentName(app, ListenWidgetProvider::class.java))
                if (ids == null || ids.isEmpty()) return
                for (id in ids) {
                    manager.updateAppWidget(id, buildViews(app))
                }
            }
        }

        private fun buildViews(context: Context): RemoteViews {
            val views = RemoteViews(context.packageName, R.layout.widget_listen)
            val store = LibraryStore(context)
            val snap = ReadState.snap
            val book = snap.bookId?.let { store.find(it) } ?: store.lastRead()

            val openIntent: Intent
            if (book == null) {
                views.setTextViewText(R.id.widgetTitle, context.getString(R.string.app_name))
                views.setTextViewText(R.id.widgetMeta, context.getString(R.string.widget_empty))
                openIntent = Intent(context, MainActivity::class.java)
            } else {
                val page = if (snap.bookId == book.id) snap.page else book.currentPage
                val pages = book.pageCount.coerceAtLeast(1)
                val percent = if (pages > 0) (((page + 1) * 100) / pages).coerceIn(0, 100) else 0
                views.setTextViewText(R.id.widgetTitle, book.title)
                views.setTextViewText(
                    R.id.widgetMeta,
                    context.getString(R.string.widget_meta, (page + 1).coerceAtMost(pages), pages, percent)
                )
                openIntent = Intent(context, ReaderActivity::class.java)
                    .putExtra(ReaderActivity.EXTRA_BOOK_ID, book.id)
                    .putExtra(ReaderActivity.EXTRA_START_PAGE, page)
                    .addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP)
            }
            val openPi = PendingIntent.getActivity(
                context, 100, openIntent,
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
            )
            views.setOnClickPendingIntent(R.id.widgetBody, openPi)
            views.setOnClickPendingIntent(R.id.widgetTitle, openPi)
            views.setOnClickPendingIntent(R.id.widgetMeta, openPi)

            val playing = snap.playing && snap.bookId == book?.id
            views.setImageViewResource(
                R.id.widgetToggle,
                if (playing) android.R.drawable.ic_media_pause else android.R.drawable.ic_media_play
            )
            val toggleIntent = Intent(context, ReadService::class.java).apply {
                action = if (book == null) ReadService.ACTION_PLAY else ReadService.ACTION_TOGGLE
                if (book != null) putExtra(ReadService.EXTRA_BOOK_ID, book.id)
            }
            val togglePi = PendingIntent.getForegroundService(
                context, 101, toggleIntent,
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
            )
            views.setOnClickPendingIntent(R.id.widgetToggle, togglePi)
            return views
        }
    }

    override fun onUpdate(context: Context, appWidgetManager: AppWidgetManager, appWidgetIds: IntArray) {
        for (id in appWidgetIds) {
            appWidgetManager.updateAppWidget(id, buildViews(context.applicationContext))
        }
    }
}
