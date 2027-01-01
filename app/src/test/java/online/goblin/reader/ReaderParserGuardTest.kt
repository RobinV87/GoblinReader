package online.goblin.reader

import org.junit.Assert.*
import org.junit.Test
import org.json.JSONObject

class ReaderParserGuardTest {
    @Test fun validDocumentsRetainTheirContents() {
        val raw = """{"preferences":{"book":"Café"},"version":2}"""
        assertEquals(raw, ReaderParserGuard.backup(raw.toByteArray()))
        assertEquals("Café", JSONObject(ReaderParserGuard.backup(raw.toByteArray()))
            .getJSONObject("preferences").getString("book"))
        assertEquals("[]", ReaderParserGuard.server("[]".toByteArray()))
        assertEquals("""[{"word":"book","definition":"text"}]""",
            ReaderParserGuard.dictionary("""[{"word":"book","definition":"text"}]"""))
    }

    @Test fun duplicateKeysAndTrailingRootsFailAtEachBoundary() {
        for (bad in listOf("""{"x":1,"x":2}""", """{"x":{"y":1,"y":2}}""", "{} []")) {
            assertThrows(IllegalArgumentException::class.java) { ReaderParserGuard.backup(bad.toByteArray()) }
            assertThrows(IllegalArgumentException::class.java) { ReaderParserGuard.server(bad.toByteArray()) }
            assertThrows(IllegalArgumentException::class.java) { ReaderParserGuard.dictionary(bad) }
        }
    }

    @Test fun malformedUtf8AndDeepJsonAreRejected() {
        val bad = byteArrayOf(0xc3.toByte(), 0x28)
        assertThrows(IllegalArgumentException::class.java) { ReaderParserGuard.backup(bad) }
        assertThrows(IllegalArgumentException::class.java) { ReaderParserGuard.server(bad) }
        val nested = "[".repeat(70) + "0" + "]".repeat(70)
        assertThrows(IllegalArgumentException::class.java) { ReaderParserGuard.dictionary(nested) }
    }
}
