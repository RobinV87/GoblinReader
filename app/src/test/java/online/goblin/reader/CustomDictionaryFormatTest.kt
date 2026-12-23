package online.goblin.reader

import org.junit.Assert.*
import org.junit.Test
import java.io.*
import java.nio.file.Files
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream
import java.util.zip.GZIPOutputStream

class CustomDictionaryFormatTest {
    @Test fun tsvAndJsonPreserveAccentsAndPlainText() {
        val tsv = mutableListOf<CustomWord>()
        assertEquals(2, CustomDictionaryFormat.tsv("\uFEFFword\tdefinition\ncafé\tCoffee shop\tnoun\nWaaagh!\tOrk battle cry", tsv::add))
        assertEquals(CustomWord("café", "Coffee shop", "noun"), tsv[0])
        val json = mutableListOf<CustomWord>()
        assertEquals(1, CustomDictionaryFormat.json("""{"entries":[{"word":"über","definition":"over","pos":"preposition"}]}""", json::add))
        assertEquals("über", json.single().word)
        assertThrows(IllegalArgumentException::class.java) { CustomDictionaryFormat.tsv("missing separator") {} }
        assertThrows(IllegalArgumentException::class.java) { CustomDictionaryFormat.tsv("\tmeaning") {} }
        assertThrows(IllegalArgumentException::class.java) { CustomDictionaryFormat.tsv("") {} }
        assertThrows(IllegalArgumentException::class.java) { CustomDictionaryFormat.copy(ByteArrayInputStream(ByteArray(20)), ByteArrayOutputStream(), 10) }
    }

    private fun gzip(bytes: ByteArray): ByteArray = ByteArrayOutputStream().also { out ->
        GZIPOutputStream(out).use { it.write(bytes) }
    }.toByteArray()

    private fun zip(files: Map<String, ByteArray>): ByteArray = ByteArrayOutputStream().also { out ->
        ZipOutputStream(out).use { archive ->
            files.forEach { (name, bytes) ->
                archive.putNextEntry(ZipEntry(name)); archive.write(bytes); archive.closeEntry()
            }
        }
    }.toByteArray()

    private fun star(offset: Int = 0, type: String = "m"): Map<String, ByteArray> {
        val definition = "Native definition".toByteArray()
        val index = ByteArrayOutputStream().also { output ->
            DataOutputStream(output).use { data ->
                data.write("café".toByteArray(Charsets.UTF_8)); data.writeByte(0)
                data.writeInt(offset); data.writeInt(definition.size)
            }
        }.toByteArray()
        val info = "StarDict's dict ifo file\nversion=2.4.2\nbookname=Test\nwordcount=1\nidxfilesize=${index.size}\nsametypesequence=$type\n"
        return linkedMapOf("nested/test.ifo" to info.toByteArray(), "nested/test.idx.gz" to gzip(index),
            "nested/test.dict.dz" to gzip(definition))
    }

    @Test fun starDictZipWithCompressedIndexAndData() {
        val dir = Files.createTempDirectory("custom-test").toFile()
        try {
            val rows = mutableListOf<CustomWord>()
            assertEquals(1, CustomDictionaryFormat.zip(ByteArrayInputStream(zip(star())), dir, rows::add))
            assertEquals(CustomWord("café", "Native definition"), rows.single())
        } finally { dir.deleteRecursively() }
    }

    @Test fun rejectsTraversalInvalidOffsetAndUnsupportedMarkup() {
        val dir = Files.createTempDirectory("custom-test").toFile()
        try {
            assertThrows(IllegalArgumentException::class.java) {
                CustomDictionaryFormat.zip(ByteArrayInputStream(zip(mapOf("../evil.ifo" to byteArrayOf(1)))), dir) {}
            }
            assertThrows(IllegalArgumentException::class.java) {
                CustomDictionaryFormat.zip(ByteArrayInputStream(zip(star(offset = 9999))), dir) {}
            }
            assertThrows(IllegalArgumentException::class.java) {
                CustomDictionaryFormat.zip(ByteArrayInputStream(zip(star(type = "h"))), dir) {}
            }
        } finally { dir.deleteRecursively() }
    }
}
