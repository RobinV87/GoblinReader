package online.goblin.reader

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import java.io.File
import java.io.BufferedInputStream
import java.io.FilterInputStream
import java.io.InputStream
import java.util.zip.ZipFile
import java.util.Locale

object ComicArchive {
    private val imageExtensions = setOf("jpg", "jpeg", "png", "webp", "bmp", "gif")
    private val digits = Regex("[0-9]+")
    fun orderKey(name: String): String = digits.replace(name.lowercase(Locale.ROOT)) {
        val n = it.value.trimStart('0').ifEmpty { "0" }
        n.length.toString().padStart(10, '0') + ":" + n
    }
    fun pages(file: File): List<String> = ZipFile(file).use { zip ->
        require(zip.size() <= 10000) { "Too many archive entries" }
        require(zip.getEntry("mimetype") == null && zip.getEntry("META-INF/container.xml") == null) { "Not a comic archive" }
        val entries = zip.entries().asSequence().filter {
            !it.isDirectory && it.name.substringAfterLast('.').lowercase(Locale.ROOT) in imageExtensions &&
                !it.name.startsWith("/") && '\\' !in it.name && it.name.split('/').none { part -> part.startsWith(".") || part == "__MACOSX" }
        }.toList()
        require(entries.isNotEmpty()) { "No comic pages found" }
        require(entries.map { it.name }.distinct().size == entries.size) { "Duplicate page names" }
        entries.map { it.name }.sortedWith(compareBy<String> { orderKey(it) }.thenBy { it })
    }
    private const val MAX_PAGE_BYTES = 24L * 1024 * 1024

    fun decode(file: File, page: String, maxSide: Int = 3072): Bitmap =
        ZipFile(file).use { decode(it, page, maxSide) }

    internal fun decode(zip: ZipFile, page: String, maxSide: Int): Bitmap {
        val entry = zip.getEntry(page) ?: error("Missing comic page")
        require(!entry.isDirectory && entry.size in 1..MAX_PAGE_BYTES) { "Invalid comic page size" }
        return decodeImage(maxSide) { zip.getInputStream(entry) }
    }

    internal fun decodePageFile(file: File, maxSide: Int): Bitmap {
        require(file.length() in 1..MAX_PAGE_BYTES) { "Invalid comic page size" }
        return decodeImage(maxSide) { file.inputStream() }
    }

    private fun decodeImage(maxSide: Int, open: () -> InputStream): Bitmap {
        fun stream(): InputStream = BufferedInputStream(ComicBoundedStream(open(), MAX_PAGE_BYTES))
        val opts = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        stream().use { BitmapFactory.decodeStream(it, null, opts) }
        require(opts.outWidth > 0 && opts.outHeight > 0) { "Invalid comic image" }
        opts.inSampleSize = ComicReadingRules.sample(opts.outWidth, opts.outHeight, maxSide)
        opts.inJustDecodeBounds = false
        opts.inPreferredConfig = Bitmap.Config.ARGB_8888
        return stream().use { BitmapFactory.decodeStream(it, null, opts) }
            ?: error("Cannot decode comic page")
    }
}

/** Enforce the uncompressed byte budget without buffering an entire archive entry. */
internal class ComicBoundedStream(input: InputStream, private val limit: Long) : FilterInputStream(input) {
    private var remaining = limit
    init { require(limit >= 0) }

    override fun read(): Int {
        val value = `in`.read()
        if (value >= 0) {
            require(remaining > 0) { "Comic page exceeds extraction limit" }
            remaining--
        }
        return value
    }

    override fun read(bytes: ByteArray, off: Int, len: Int): Int {
        if (len == 0) return 0
        if (remaining == 0L) return read()
        val count = `in`.read(bytes, off, minOf(len.toLong(), remaining).toInt())
        if (count > 0) remaining -= count
        return count
    }

    override fun skip(n: Long): Long {
        val count = `in`.skip(n.coerceIn(0L, remaining))
        remaining -= count
        return count
    }

    override fun available(): Int = minOf(`in`.available().toLong(), remaining).toInt()
    override fun markSupported(): Boolean = false
    override fun mark(readlimit: Int) = Unit
    override fun reset(): Unit = throw java.io.IOException("Mark/reset unsupported")
}
