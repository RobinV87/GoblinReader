package online.goblin.reader

import com.github.junrar.Archive
import java.io.File
import java.io.OutputStream
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream
import java.util.Locale

object RarComic {
    fun version(file: File): Int {
        val bytes = file.inputStream().use { it.readNBytesCompat(8) }
        val prefix = byteArrayOf(0x52, 0x61, 0x72, 0x21, 0x1a, 0x07)
        if (bytes.size < 7 || !bytes.copyOfRange(0, 6).contentEquals(prefix)) return 0
        return when (bytes[6].toInt()) { 0 -> 4; 1 -> 5; else -> 0 }
    }
    private fun java.io.InputStream.readNBytesCompat(n: Int): ByteArray {
        val result = java.io.ByteArrayOutputStream()
        repeat(n) { val b = read(); if (b < 0) return result.toByteArray(); result.write(b) }
        return result.toByteArray()
    }
    fun convert(source: File, target: File) {
        require(version(source) == 4) { "RAR5 comics are not supported yet; convert to CBZ first" }
        var total = 0L
        Archive(source).use { archive ->
            val headers = archive.fileHeaders
            require(headers.size <= 10000) { "Too many archive entries" }
            val pages = headers.filter { !it.isDirectory }.map {
                it to it.fileName.replace('\\', '/')
            }.filter { (_, name) ->
                name.substringAfterLast('.').lowercase(Locale.ROOT) in setOf("jpg","jpeg","png","webp","bmp","gif") &&
                    name.split('/').none { it.startsWith(".") || it == "__MACOSX" }
            }.sortedWith(compareBy({ ComicArchive.orderKey(it.second) }, { it.second }))
            require(pages.isNotEmpty()) { "No comic pages found" }
            ZipOutputStream(target.outputStream()).use { zip ->
                pages.forEachIndexed { index, (header, name) ->
                    val entry = ZipEntry(index.toString().padStart(6, '0') + "." + name.substringAfterLast('.').lowercase(Locale.ROOT))
                    entry.time = 315532800000L
                    zip.putNextEntry(entry)
                    var pageBytes = 0L
                    val bounded = object : OutputStream() {
                        private fun reserve(n: Int) {
                            pageBytes += n
                            total += n
                            require(pageBytes <= 24L * 1024 * 1024 && total <= 512L * 1024 * 1024) { "Comic exceeds extraction limit" }
                        }
                        override fun write(b: Int) { reserve(1); zip.write(b) }
                        override fun write(b: ByteArray, off: Int, len: Int) { reserve(len); zip.write(b, off, len) }
                    }
                    archive.extractFile(header, bounded)
                    zip.closeEntry()
                }
            }
        }
    }
}
