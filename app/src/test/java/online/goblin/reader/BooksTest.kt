package online.goblin.reader
import org.junit.Test
import org.junit.Assert.*
import java.io.*
class BooksTest {
 @Test fun resolvesRelativePath() { assertEquals("OPS/images/a.png", Books.resolve("OPS/text/chapter.xhtml","../images/a.png")) }
 @Test(expected=IllegalArgumentException::class) fun rejectsTraversal() { Books.resolve("chapter.xhtml","../secret") }
 @Test(expected=IllegalArgumentException::class) fun rejectsExternal() { Books.resolve("chapter.xhtml","https://example.org/a") }
 @Test(expected=IllegalArgumentException::class) fun rejectsOversize() { Books.copyBounded(ByteArrayInputStream(ByteArray(20)),ByteArrayOutputStream(),10) }
 @Test fun copiesBytes() { val out=ByteArrayOutputStream(); Books.copyBounded("book".byteInputStream(),out); assertEquals("book",out.toString()) }
}