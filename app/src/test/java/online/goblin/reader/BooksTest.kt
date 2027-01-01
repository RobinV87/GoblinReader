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

 private fun fixture(ext: String, entries: Map<String, String>): File {
     val file = File.createTempFile("metadata-", ".$ext")
     java.util.zip.ZipOutputStream(file.outputStream()).use { zip ->
         entries.forEach { (name, value) ->
             zip.putNextEntry(java.util.zip.ZipEntry(name))
             zip.write(value.toByteArray(Charsets.UTF_8)); zip.closeEntry()
         }
     }
     return file
 }

 @Test fun readsEpubSeriesAndSubjectsWithoutChangingIdentity() {
     val file = fixture("epub", linkedMapOf(
         "mimetype" to "application/epub+zip",
         "META-INF/container.xml" to """<container><rootfiles><rootfile full-path="book.opf"/></rootfiles></container>""",
         "book.opf" to """<package xmlns="http://www.idpf.org/2007/opf" xmlns:dc="http://purl.org/dc/elements/1.1/">
            <metadata><dc:title>Book two</dc:title><dc:creator>Author</dc:creator><dc:subject>Fantasy</dc:subject>
            <meta property="belongs-to-collection" id="s">Saga</meta><meta refines="#s" property="collection-type">series</meta>
            <meta refines="#s" property="group-position">2.5</meta></metadata>
            <manifest><item id="c" href="page.xhtml"/></manifest><spine><itemref idref="c"/></spine></package>""",
         "page.xhtml" to "<html/>"
     ))
     try {
         val result = Books.inspect(file, "test")
         assertEquals("test", result.id)
         assertEquals("Saga", result.series)
         assertEquals(2.5, result.seriesNumber!!, 0.0)
         assertEquals(listOf("Fantasy"), result.genres)
     } finally { file.delete() }
 }
 @Test fun readsComicInfoSeries() {
     val file = fixture("cbz", mapOf("001.png" to "fixture", "ComicInfo.xml" to
         "<ComicInfo><Title>Issue 2</Title><Series>Comics</Series><Number>2</Number><Writer>Writer</Writer><Genre>Fantasy, Adventure</Genre></ComicInfo>"))
     try {
         val result = Books.inspect(file, "test")
         assertEquals("Comics", result.series)
         assertEquals(2.0, result.seriesNumber!!, 0.0)
         assertEquals(listOf("Fantasy", "Adventure"), result.genres)
         assertEquals("Writer", result.author)
         assertTrue(result.comic)
     } finally { file.delete() }
 }

 @Test fun hostileComicImportNeverCommitsPublication() {
     val source = fixture("cbz", linkedMapOf("001.png" to "fixture", "../escape.txt" to "bad"))
     val directory = java.nio.file.Files.createTempDirectory("guard-import").toFile()
     try {
         val result = runCatching { Books.import(source.inputStream(), directory, allowComic = true) }
         assertTrue(result.isFailure)
         assertTrue(directory.listFiles().orEmpty().isEmpty())
     } finally { source.delete(); directory.deleteRecursively() }
 }

 @Test fun validComicImportPreservesContentIdentity() {
     val source = fixture("cbz", linkedMapOf("001.png" to "fixture", "002.png" to "fixture"))
     val directory = java.nio.file.Files.createTempDirectory("guard-valid").toFile()
     try {
         val result = Books.import(source.inputStream(), directory, allowComic = true)
         assertTrue(result.comic)
         assertEquals(listOf("001.png", "002.png"), result.spine)
         val expected = java.security.MessageDigest.getInstance("SHA-256").digest(source.readBytes())
             .joinToString("") { "%02x".format(it.toInt() and 255) }
         assertEquals(expected, result.id)
         assertTrue(File(directory, "$expected.cbz").readBytes().contentEquals(source.readBytes()))
     } finally { source.delete(); directory.deleteRecursively() }
 }

 @Test fun stagedRestoreRejectsUnsafeUnusedEntry() {
     val source = fixture("cbz", linkedMapOf("001.png" to "fixture", "../escape.txt" to "bad"))
     try {
         assertTrue(runCatching { Books.inspectStaged(source, "test") }.isFailure)
     } finally { source.delete() }
 }
}
