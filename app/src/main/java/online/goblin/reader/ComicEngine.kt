package online.goblin.reader

import android.graphics.Bitmap
import android.util.LruCache
import java.io.Closeable
import java.io.File
import java.util.zip.ZipFile
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.coroutines.yield

/** One session per open comic. All decoding is off the UI thread, one page at a time. */
internal class ComicEngine(
    private val file: File?,
    private val pages: List<String>,
    maxBytes: Int,
    private val remote: ComicPageSource? = null
) : Closeable {
    private val lifecycle = Any()
    private var closed = false
    private var archive: ZipFile? = null
    private val decodeLock = Mutex()
    private val budget = ComicEngineRules.budget(maxBytes)
    private fun bitmapCache(bytes: Int) = object : LruCache<ComicPageRequest, Bitmap>(bytes) {
        override fun sizeOf(key: ComicPageRequest, value: Bitmap) = value.allocationByteCount
    }
    private val reading = bitmapCache(budget.reading)
    private val thumbnails = bitmapCache(budget.thumbnails)

    private fun zip(): ZipFile = synchronized(lifecycle) {
        check(!closed) { "Comic session closed" }
        archive ?: ZipFile(requireNotNull(file)).also { archive = it }
    }

    private fun decode(index: Int, side: Int): Bitmap =
        remote?.decode(index, side) ?: ComicArchive.decode(zip(), pages[index], side)

    suspend fun load(index: Int, side: Int): Bitmap = load(ComicPageRequest(index, side), false)
        ?: error("Cannot display comic page")

    private suspend fun load(request: ComicPageRequest, warming: Boolean): Bitmap? =
        withContext(Dispatchers.IO) {
            require(request.index in pages.indices)
            val cache = if (request.side <= ComicEngineRules.THUMBNAIL_SIDE) thumbnails else reading
            synchronized(lifecycle) {
                check(!closed) { "Comic session closed" }
                cache.get(request)
            }?.let { return@withContext it }
            decodeLock.withLock {
                currentCoroutineContext().ensureActive()
                val existing = synchronized(lifecycle) {
                    check(!closed) { "Comic session closed" }
                    cache.get(request)
                }
                if (existing != null) return@withLock existing
                // Warming must not evict already cached reading pages or cause repeated OOM retries.
                if (warming && cache.size() >= cache.maxSize()) return@withLock null
                val bitmap = try {
                    decode(request.index, request.side)
                } catch (oom: OutOfMemoryError) {
                    if (warming) return@withLock null
                    synchronized(lifecycle) { reading.evictAll(); thumbnails.evictAll() }
                    try {
                        decode(request.index, (request.side / 2).coerceAtLeast(64))
                    } catch (second: OutOfMemoryError) {
                        throw IllegalStateException("Not enough memory to display this page", second)
                    }
                }
                currentCoroutineContext().ensureActive()
                synchronized(lifecycle) {
                    check(!closed) { "Comic session closed" }
                    val bytes = bitmap.allocationByteCount
                    if (bytes <= cache.maxSize() && (!warming || bytes <= cache.maxSize() - cache.size())) {
                        cache.put(request, bitmap)
                    }
                }
                bitmap
            }
        }

    suspend fun prefetch(requests: List<ComicPageRequest>) {
        for (request in requests) {
            currentCoroutineContext().ensureActive()
            try { load(request, true) }
            catch (e: CancellationException) { throw e }
            catch (_: Exception) { /* A damaged next page must not interrupt the current page. */ }
            yield()
        }
    }

    override fun close() {
        val opened = synchronized(lifecycle) {
            if (closed) return
            closed = true
            reading.evictAll()
            thumbnails.evictAll()
            archive.also { archive = null }
        }
        // Never recycle bitmaps: Compose may still be drawing a previously returned page.
        opened?.let { runCatching { it.close() } }
        remote?.close()
    }
}
