package online.goblin.reader

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import java.io.File
import java.io.ByteArrayOutputStream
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
    fun decode(file: File, page: String, maxSide: Int = 3072): Bitmap = ZipFile(file).use { zip ->
        val entry = zip.getEntry(page) ?: error("Missing comic page")
        val bytes = ByteArrayOutputStream()
        zip.getInputStream(entry).use { Books.copyBounded(it, bytes, 24L * 1024 * 1024) }
        val data = bytes.toByteArray()
        val opts = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeByteArray(data, 0, data.size, opts)
        require(opts.outWidth > 0 && opts.outHeight > 0) { "Invalid comic image" }
        val sample = ComicReadingRules.sample(opts.outWidth, opts.outHeight, maxSide)
        opts.inJustDecodeBounds = false
        opts.inSampleSize = sample
        opts.inPreferredConfig = Bitmap.Config.ARGB_8888
        BitmapFactory.decodeByteArray(data, 0, data.size, opts) ?: error("Cannot decode comic page")
    }
}
