package online.goblin.reader

import org.junit.Test
import org.junit.Assert.*

class BridgeMatchingTest {
    @Test fun isbnConversion() {
        assertEquals("9780306406157", BridgeMatching.isbn("0-306-40615-2"))
        assertEquals("9780306406157", BridgeMatching.isbn("urn:isbn:9780306406157"))
        assertNull(BridgeMatching.isbn("9780306406158"))
    }
    @Test fun exactMetadataAndIsbnPriority() {
        val book = Publication("a".repeat(64), "Café: Book", emptyList(), "Jane Doe", identifiers = listOf("9780306406157"))
        assertEquals(2, BridgeMatching.rank(book, "Other", "Other", "0306406152"))
        assertEquals(1, BridgeMatching.rank(book, "CAFE BOOK", "Jane Doe", ""))
        assertEquals(0, BridgeMatching.rank(book, "Cafe Book", "Other", ""))
        assertEquals(0, BridgeMatching.rank(book, "", "", ""))
    }
}
