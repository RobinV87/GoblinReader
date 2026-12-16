package online.goblin.reader
import org.junit.Test
import org.junit.Assert.assertEquals
import java.io.File

class RarComicTest {
    @Test fun signatures() {
        val file = File.createTempFile("rar-test", ".tmp")
        try {
            file.writeBytes(byteArrayOf(0x52,0x61,0x72,0x21,0x1a,0x07,0))
            assertEquals(4, RarComic.version(file))
            file.writeBytes(byteArrayOf(0x52,0x61,0x72,0x21,0x1a,0x07,1,0))
            assertEquals(5, RarComic.version(file))
            file.writeBytes(byteArrayOf(0x50,0x4b))
            assertEquals(0, RarComic.version(file))
        } finally { file.delete() }
    }
}
