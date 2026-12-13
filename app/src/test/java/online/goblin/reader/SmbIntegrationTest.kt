package online.goblin.reader

import org.junit.Test
import org.junit.Assert.*
import org.junit.Assume.assumeTrue
import java.util.zip.ZipInputStream

class SmbIntegrationTest {
    @Test fun sambaRoundTrip() {
        val host = System.getenv("SMB_TEST_HOST")
        assumeTrue(host != null)
        val root = SmbBackend.root(host!!, "Books")
        val entries = SmbBackend.list(root, "WORKGROUP", "readerci", "reader-ci-only")
        val book = entries.single { it.name == "sample.epub" }
        assertFalse(book.folder)
        SmbBackend.download(book.url, "WORKGROUP", "readerci", "reader-ci-only") { input ->
            ZipInputStream(input).use { zip ->
                assertEquals("mimetype", zip.nextEntry.name)
                assertEquals("application/epub+zip", zip.readBytes().toString(Charsets.UTF_8))
            }
        }
        try {
            SmbBackend.list(root, "WORKGROUP", "readerci", "wrong-password")
            fail("Invalid password accepted")
        } catch (e: com.hierynomus.mssmb2.SMBApiException) {
            assertNotEquals(0L, e.statusCode)
        }
    }
}
