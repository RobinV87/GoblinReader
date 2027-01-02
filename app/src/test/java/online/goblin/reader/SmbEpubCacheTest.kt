package online.goblin.reader

import java.io.ByteArrayOutputStream
import java.io.File
import java.nio.file.Files
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream
import org.junit.Assert.*
import org.junit.Test

class SmbEpubCacheTest {
    private fun epub(hostile: Boolean = false): ByteArray {
        val out = ByteArrayOutputStream()
        ZipOutputStream(out).use { zip ->
            val entries = linkedMapOf(
                "mimetype" to "application/epub+zip",
                "META-INF/container.xml" to """<container><rootfiles><rootfile full-path="book.opf"/></rootfiles></container>""",
                "book.opf" to """<package><metadata><title>Network book</title></metadata><manifest><item id="c" href="page.xhtml"/></manifest><spine><itemref idref="c"/></spine></package>""",
                "page.xhtml" to "<html/>"
            )
            if (hostile) entries["../escape"] = "bad"
            entries.forEach { (name, data) ->
                zip.putNextEntry(ZipEntry(name)); zip.write(data.toByteArray()); zip.closeEntry()
            }
        }
        return out.toByteArray()
    }

    @Test fun cachedAndOfflineCopiesShareIdentityWithoutPermanentImport() {
        val root = Files.createTempDirectory("smb-epub-test").toFile()
        val cache = File(root, "cache")
        val library = File(root, "books")
        var ticket: String? = null
        try {
            val bytes = epub()
            val online = SmbEpubCache.stage(cache) { Books.import(bytes.inputStream(), it) }
            ticket = online.ticket
            assertFalse(library.exists())
            val temporary = SmbEpubCache.claim(cache, online.ticket, online.book.id)!!
            assertArrayEquals(bytes, temporary.readBytes())
            val offline = Books.import(bytes.inputStream(), library)
            assertEquals(online.book.id, offline.id)
            assertNotNull(SmbEpubCache.offlineFile(library, offline.id))
            SmbEpubCache.release(cache, online.ticket)
            assertFalse(temporary.exists())
            assertNotNull(SmbEpubCache.offlineFile(library, offline.id))
        } finally {
            ticket?.let { SmbEpubCache.release(cache, it) }
            root.deleteRecursively()
        }
    }

    @Test fun hostileEpubCannotBecomeCachedSession() {
        val cache = Files.createTempDirectory("smb-epub-invalid").toFile()
        try {
            assertTrue(runCatching {
                SmbEpubCache.stage(cache) { Books.import(epub(true).inputStream(), it) }
            }.isFailure)
            assertTrue(File(cache, "smb-epub-sessions").listFiles().orEmpty().isEmpty())
            assertNull(SmbEpubCache.claim(cache, "../other", "a".repeat(64)))
            assertNull(SmbEpubCache.offlineFile(cache, "../other"))
        } finally { cache.deleteRecursively() }
    }

    @Test fun abandonedCacheIsRemovedButActiveSessionSurvives() {
        val cache = Files.createTempDirectory("smb-epub-live").toFile()
        var first: CachedSmbEpub? = null
        var second: CachedSmbEpub? = null
        try {
            val abandoned = File(cache, "smb-epub-sessions/" + "f".repeat(32))
            abandoned.mkdirs()
            File(abandoned, "old.epub").writeText("old")
            first = SmbEpubCache.stage(cache) { Books.import(epub().inputStream(), it) }
            assertFalse(abandoned.exists())
            second = SmbEpubCache.stage(cache) { Books.import(epub().inputStream(), it) }
            assertNotNull(SmbEpubCache.claim(cache, first.ticket, first.book.id))
            assertTrue(runCatching {
                SmbEpubCache.stage(cache) { Books.import(epub().inputStream(), it) }
            }.isFailure)
        } finally {
            first?.let { SmbEpubCache.release(cache, it.ticket) }
            second?.let { SmbEpubCache.release(cache, it.ticket) }
            cache.deleteRecursively()
        }
    }
}
