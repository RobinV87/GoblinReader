package online.goblin.reader

import android.content.Context
import android.content.SharedPreferences
import android.graphics.Bitmap
import org.json.JSONObject
import java.io.Closeable
import java.io.File
import java.security.MessageDigest

internal interface ComicPageSource : Closeable {
    fun decode(index: Int, side: Int): Bitmap
}

internal data class KavitaChapter(val id: Int, val title: String, val series: String, val pages: Int,
                                  val volumeId: Int, val seriesId: Int, val libraryId: Int) {
    companion object {
        fun parse(id: Int, data: JSONObject): KavitaChapter {
            require(id > 0)
            require(data.optInt("seriesFormat", -1) in 0..1) { "Only image and archive comics can stream; use Download & read for other formats" }
            val pages = data.getInt("pages")
            require(pages in 1..10000) { "Unsupported comic page count" }
            val volume = data.getInt("volumeId")
            val series = data.getInt("seriesId")
            val library = data.getInt("libraryId")
            require(volume > 0 && series > 0 && library > 0) { "Invalid Kavita chapter metadata" }
            return KavitaChapter(id, data.optString("chapterTitle").ifBlank { data.optString("title") }.take(500),
                data.optString("seriesName").take(200), pages, volume, series, library)
        }
    }
}

internal object KavitaStreamRules {
    const val MAX_PAGE_BYTES = 24L * 1024 * 1024
    const val CACHE_BYTES = 64L * 1024 * 1024

    // Stable opaque key scoped to this server, auth key and selected chapter.
    fun identity(base: String, authKey: String, chapter: Int): String =
        MessageDigest.getInstance("SHA-256").digest(("kavita-stream\u0000" + base + "\u0000" + authKey + "\u0000" + chapter)
            .toByteArray(Charsets.UTF_8)).joinToString("") { "%02x".format(it) }

    fun initialPage(local: Int, pending: Boolean, server: Int?, count: Int): Int =
        (if (pending || server == null) local else server).coerceIn(0, count - 1)

    fun evictions(oldestFirst: List<Pair<Int, Long>>, incoming: Long, budget: Long = CACHE_BYTES): List<Int> {
        require(incoming in 1..budget && oldestFirst.all { it.second in 0..budget })
        var total = oldestFirst.sumOf { it.second } + incoming
        val remove = mutableListOf<Int>()
        for ((index, bytes) in oldestFirst) {
            if (total <= budget) break
            remove += index
            total -= bytes
        }
        return remove
    }
}

/** Encoded page files are session-scoped, bounded and stored only in Android's private cache.
 * The engine serializes decoding; the lock coordinates close vs an in-flight download.
 */
internal class KavitaPageSource(private val cacheDir: File, private val api: KavitaClient,
                                private val chapter: KavitaChapter) : ComicPageSource {
    private val lock = Any()
    private var closed = false
    private val pages = LinkedHashMap<Int, File>(16, .75f, true)
    private var directory: File? = null

    private fun folder(): File = synchronized(lock) {
        check(!closed) { "Stream closed" }
        directory ?: java.nio.file.Files.createTempDirectory(cacheDir.toPath(), "kavita-pages-").toFile()
            .also { directory = it }
    }

    override fun decode(index: Int, side: Int): Bitmap {
        require(index in 0 until chapter.pages)
        val cached = synchronized(lock) {
            check(!closed) { "Stream closed" }
            pages[index]?.takeIf { it.isFile } ?: run { pages.remove(index); null }
        }
        if (cached != null) {
            try { return ComicArchive.decodePageFile(cached, side) }
            catch (e: Exception) {
                synchronized(lock) { pages.remove(index); cached.delete() }
                throw e
            }
        }
        val tmp = File.createTempFile("page-", ".img", folder())
        var retained = false
        try {
            api.image(chapter.id, index, tmp)
            val bitmap = ComicArchive.decodePageFile(tmp, side)
            synchronized(lock) {
                check(!closed) { "Stream closed" }
                val remove = KavitaStreamRules.evictions(pages.map { it.key to it.value.length() }, tmp.length())
                remove.forEach { pages.remove(it)?.delete() }
                pages[index] = tmp
                retained = true
            }
            return bitmap
        } finally {
            if (!retained) tmp.delete()
        }
    }

    override fun close() {
        val folder = synchronized(lock) {
            if (closed) return
            closed = true
            pages.clear()
            directory.also { directory = null }
        }
        folder?.deleteRecursively()
    }
}

internal class KavitaStream private constructor(val book: Publication, val initialPage: Int,
                                                val source: ComicPageSource,
                                                private val api: KavitaClient, private val chapter: KavitaChapter,
                                                private val prefs: SharedPreferences) {
    private val pageKey = "page:" + book.id
    private val pendingKey = "pending:" + book.id

    fun saveLocal(page: Int) {
        val safe = page.coerceIn(0, chapter.pages - 1)
        if (safe != prefs.getInt(pageKey, initialPage)) {
            prefs.edit().putInt(pageKey, safe).putBoolean(pendingKey, true).apply()
        }
    }

    fun sync(page: Int) {
        val safe = page.coerceIn(0, chapter.pages - 1)
        api.syncPosition(chapter, safe)
        if (prefs.getInt(pageKey, initialPage) == safe) prefs.edit().putBoolean(pendingKey, false).apply()
    }

    companion object {
        fun open(context: Context, api: KavitaClient, id: Int, fallbackTitle: String): KavitaStream {
            val chapter = api.streamInfo(id)
            val identity = api.streamIdentity(id)
            val prefs = context.getSharedPreferences("kavita_stream_progress", Context.MODE_PRIVATE)
            val pending = prefs.getBoolean("pending:$identity", false)
            val local = prefs.getInt("page:$identity", 0)
            val server = runCatching { api.readPosition(chapter) }.getOrNull()
            val initial = KavitaStreamRules.initialPage(local, pending, server, chapter.pages)
            prefs.edit().putInt("page:$identity", initial).apply()
            val book = Publication(identity, chapter.title.ifBlank { fallbackTitle.take(500) },
                List(chapter.pages) { it.toString() }, comic = true, series = chapter.series)
            return KavitaStream(book, initial, KavitaPageSource(context.cacheDir, api, chapter), api, chapter, prefs)
        }
    }
}
