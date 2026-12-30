package online.goblin.reader

import android.app.Activity
import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.os.Bundle
import android.view.View
import android.widget.RemoteViews
import org.json.JSONObject
import java.io.ByteArrayOutputStream
import java.io.File
import java.util.concurrent.Executors
import java.util.zip.ZipFile
import kotlin.math.roundToInt

internal object WidgetRules {
    fun validId(id: String?) = id != null && id.matches(Regex("[a-f0-9]{64}"))
    fun epubPercent(raw: String?): Int? = runCatching {
        val value = JSONObject(raw ?: return null).getJSONObject("locations").getDouble("totalProgression")
        if (value.isFinite() && value in 0.0..1.0) (value * 100).roundToInt() else null
    }.getOrNull()
    fun comicPercent(page: Int, pages: Int): Int? =
        if (pages <= 0 || page !in 0 until pages) null else ((page.toDouble() + 1) / pages * 100).roundToInt()
    fun compact(width: Int) = width in 1..179
}

private data class WidgetBook(val book: Publication, val percent: Int?, val cover: Bitmap?)

class ReadingWidget : AppWidgetProvider() {
    companion object {
        internal const val PRIVATE_KEY = "widgetPrivate"
        internal const val COMIC_EXTRA = "widget_local_comic"
        private val executor = Executors.newSingleThreadExecutor()

        internal fun refresh(context: Context) {
            val manager = AppWidgetManager.getInstance(context)
            val component = ComponentName(context, ReadingWidget::class.java)
            val ids = manager.getAppWidgetIds(component)
            if (ids.isEmpty()) return
            context.sendBroadcast(Intent(AppWidgetManager.ACTION_APPWIDGET_UPDATE)
                .setComponent(component).putExtra(AppWidgetManager.EXTRA_APPWIDGET_IDS, ids))
        }
        internal fun canPin(context: Context): Boolean =
            AppWidgetManager.getInstance(context).isRequestPinAppWidgetSupported

        internal fun pin(context: Context) {
            val manager = AppWidgetManager.getInstance(context)
            if (manager.isRequestPinAppWidgetSupported)
                manager.requestPinAppWidget(ComponentName(context, ReadingWidget::class.java), null, null)
        }

        internal fun localFile(context: Context, id: String?): File? {
            if (!WidgetRules.validId(id)) return null
            return listOf("epub", "cbz").map { File(context.filesDir, "books/$id.$it") }.firstOrNull { it.isFile }
        }

        private fun readBook(context: Context): WidgetBook? {
            val prefs = context.getSharedPreferences("reader", Context.MODE_PRIVATE)
            val id = prefs.getString("last", null) ?: return null
            val file = localFile(context, id) ?: return null
            val book = Books.inspect(file, id).let {
                if (it.comic) it.copy(title = prefs.getString("comicTitle:$id", it.title) ?: it.title) else it
            }
            val item = LibraryOrganisationStore(prefs).load().books.firstOrNull { it.id == id }
            val display = LibraryItem(book, item, null, 0L, 0L)
            val percent = if (book.comic) {
                if (prefs.contains("comicPage:$id")) WidgetRules.comicPercent(prefs.getInt("comicPage:$id", 0), book.spine.size) else null
            } else WidgetRules.epubPercent(prefs.getString("locator:$id", null))
            return WidgetBook(book.copy(title = display.title, author = display.author), percent, cover(context, file, book))
        }

        private fun cover(context: Context, file: File, book: Publication): Bitmap? = runCatching {
            val cached = File(context.cacheDir, "epub-covers-v1/${book.id}.png")
            if (cached.isFile) {
                val options = BitmapFactory.Options().apply { inSampleSize = 2 }
                BitmapFactory.decodeFile(cached.absolutePath, options)?.let { return@runCatching it }
            }
            val path = book.coverPath ?: return@runCatching null
            ZipFile(file).use { zip ->
                val entry = zip.getEntry(path) ?: return@use null
                val out = ByteArrayOutputStream()
                zip.getInputStream(entry).use { Books.copyBounded(it, out, 8L * 1024 * 1024) }
                val bytes = out.toByteArray()
                val options = BitmapFactory.Options().apply { inJustDecodeBounds = true }
                BitmapFactory.decodeByteArray(bytes, 0, bytes.size, options)
                if (options.outWidth <= 0 || options.outHeight <= 0) return@use null
                var sample = 1
                while (maxOf(options.outWidth, options.outHeight) / sample > 256) sample *= 2
                options.inJustDecodeBounds = false
                options.inSampleSize = sample
                BitmapFactory.decodeByteArray(bytes, 0, bytes.size, options)
            }
        }.getOrNull()

        private fun render(context: Context, id: Int, book: WidgetBook?, hidden: Boolean): RemoteViews {
            val manager = AppWidgetManager.getInstance(context)
            val compact = WidgetRules.compact(manager.getAppWidgetOptions(id).getInt(AppWidgetManager.OPTION_APPWIDGET_MIN_WIDTH))
            val views = RemoteViews(context.packageName, if (compact) R.layout.reading_widget_small else R.layout.reading_widget_wide)
            val show = !hidden && book != null
            views.setTextViewText(R.id.widget_title, if (show) book!!.book.title.take(160) else context.getString(R.string.reading_widget_short_name))
            views.setTextViewText(R.id.widget_author, if (show) book!!.book.author.take(160) else "")
            views.setViewVisibility(R.id.widget_author, if (!compact && show && book!!.book.author.isNotBlank()) View.VISIBLE else View.GONE)
            val percent = if (show) book!!.percent else null
            views.setViewVisibility(R.id.widget_progress, if (percent != null) View.VISIBLE else View.GONE)
            views.setProgressBar(R.id.widget_progress, 100, percent ?: 0, false)
            views.setTextViewText(R.id.widget_caption, if (percent != null) if (compact) "$percent% · Resume" else "$percent% · Continue reading"
                else if (book != null || hidden) if (compact) "Resume reading" else "Continue reading" else "Open library")
            val bitmap = if (show) book!!.cover else null
            if (bitmap != null) views.setImageViewBitmap(R.id.widget_cover, bitmap)
            else views.setImageViewResource(R.id.widget_cover, R.drawable.reading_widget_book)
            val tap = Intent(context, WidgetResumeActivity::class.java)
            views.setOnClickPendingIntent(R.id.widget_root, PendingIntent.getActivity(context, id, tap,
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE))
            return views
        }
    }

    override fun onUpdate(context: Context, manager: AppWidgetManager, ids: IntArray) = update(context, ids)

    override fun onAppWidgetOptionsChanged(context: Context, manager: AppWidgetManager, id: Int, options: Bundle) =
        update(context, intArrayOf(id))

    private fun update(context: Context, ids: IntArray) {
        val app = context.applicationContext
        val pending = goAsync()
        executor.execute {
            try {
                val hidden = app.getSharedPreferences("reader", Context.MODE_PRIVATE).getBoolean(PRIVATE_KEY, false)
                val book = if (hidden) null else runCatching { readBook(app) }.getOrNull()
                val manager = AppWidgetManager.getInstance(app)
                for (id in ids) runCatching { manager.updateAppWidget(id, render(app, id, book, hidden)) }
            } finally { pending?.finish() }
        }
    }
}

/** Internal entry point. Resolve current local state at tap time; no book data in the PendingIntent. */
class WidgetResumeActivity : Activity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val prefs = getSharedPreferences("reader", MODE_PRIVATE)
        val id = prefs.getString("last", null)
        val file = ReadingWidget.localFile(this, id)
        val target = when (file?.extension) {
            "epub" -> Intent(this, ReaderActivity::class.java).putExtra("book_id", id)
            "cbz" -> Intent(this, MainActivity::class.java).putExtra(ReadingWidget.COMIC_EXTRA, id)
            else -> Intent(this, MainActivity::class.java)
        }
        target.addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP)
        startActivity(target)
        finish()
    }
}
