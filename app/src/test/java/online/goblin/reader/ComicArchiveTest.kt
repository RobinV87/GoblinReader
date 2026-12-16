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
}
