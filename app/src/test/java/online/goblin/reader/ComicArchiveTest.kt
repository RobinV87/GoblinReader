package online.goblin.reader

import org.junit.Test
import org.junit.Assert.*
import java.io.File
import java.util.zip.ZipOutputStream
import java.util.zip.ZipEntry

class ComicArchiveTest {
    @Test fun naturalOrderAndFiltering() {
        val file = File.createTempFile("comic", ".cbz")
        try {
            ZipOutputStream(file.outputStream()).use { zip ->
                listOf("10.jpg", "2.jpg", "1.png", "__MACOSX/3.jpg", "ComicInfo.xml").forEach {
                    zip.putNextEntry(ZipEntry(it))
                    zip.write(byteArrayOf(1))
                    zip.closeEntry()
                }
            }
            assertEquals(listOf("1.png", "2.jpg", "10.jpg"), ComicArchive.pages(file))
        } finally { file.delete() }
    }

    @Test fun readsDeclaredDoublePagesAndMangaDirection() {
        val file = File.createTempFile("comic", ".cbz")
        try {
            ZipOutputStream(file.outputStream()).use { zip ->
                listOf("1.jpg", "2.jpg", "3.jpg", "../unsafe.jpg", "/absolute.png", "ComicInfo.xml").forEach { name ->
                    zip.putNextEntry(ZipEntry(name))
                    zip.write(if (name == "ComicInfo.xml") """<ComicInfo><Manga>YesAndRightToLeft</Manga><Pages><Page Image="1" DoublePage="True"/><Page Image="99" DoublePage="True"/></Pages></ComicInfo>""".toByteArray() else byteArrayOf(1))
                    zip.closeEntry()
                }
            }
            val book = Books.inspect(file, "test")
            assertEquals(listOf("1.jpg", "2.jpg", "3.jpg"), book.spine)
            assertTrue(book.comicRtl)
            assertEquals(setOf(1), book.comicSinglePages)
        } finally { file.delete() }
    }
}
