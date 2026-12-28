package online.goblin.reader

import org.junit.Assert.*
import org.junit.Test

class GoblinMemoryTest {
    private val book = "a".repeat(64)
    private val other = "b".repeat(64)
    private val day = 86400000L
    private val now = 100L * day
    private val descriptors = listOf(ResourceDescriptor(0, "OPS/one.xhtml"), ResourceDescriptor(1, "OPS/two.xhtml"),
        ResourceDescriptor(2, "OPS/three.xhtml"))
    private fun element(ordinal: Int, resource: Int, text: String, selector: String? = null,
                        href: String = descriptors[resource].href) =
        IndexedTextElement(ordinal, resource, href, "Chapter", text, cssSelector = selector)
    private val rows = listOf(
        element(0, 0, "Mara entered the old library and searched the shelves for the missing map.", "#a"),
        element(1, 1, "Mara returned to the library with Elias and placed the map upon the table.", "#b"),
        element(2, 1, "UNREAD_ANCHOR_SECRET is revealed in the paragraph where reading will resume.", "#c"),
        element(3, 1, "UNREAD_FUTURE_SECRET is revealed further along in this same resource.", "#d"),
        element(4, 2, "UNREAD_FINAL_SECRET is revealed much later in another resource.", "#e")
    )

    @Test fun exactResumeSelectorExcludesAnchorAndAllFutureText() {
        val scope = MemoryRules.scope(rows, descriptors, "OPS/two.xhtml", "#c")!!
        assertTrue(scope.sameResource)
        assertEquals(listOf(0, 1), scope.elements.map { it.ordinal })
        val result = MemoryRules.recap(scope, MemoryDepth.DEEP, book, other)
        assertEquals(listOf(0, 1), result.passages.map { it.ordinal })
        assertTrue(result.entities.all { it.passage.ordinal in 0..1 })
        assertFalse(result.toString().contains("UNREAD"))
    }

    @Test fun missingOrAmbiguousSelectorUsesOnlyEarlierResources() {
        val without = MemoryRules.scope(rows, descriptors, "OPS/two.xhtml", null)!!
        assertFalse(without.sameResource)
        assertEquals(listOf(0), without.elements.map { it.ordinal })
        val duplicate = rows.map { if (it.ordinal == 3) it.copy(cssSelector = "#c") else it }
        assertEquals(listOf(0), MemoryRules.scope(duplicate, descriptors, "OPS/two.xhtml", "#c")!!.elements.map { it.ordinal })
        assertTrue(MemoryRules.scope(rows, descriptors, "OPS/one.xhtml", null)!!.elements.isEmpty())
    }

    @Test fun ambiguousResourceOrCorruptIndexFailsClosed() {
        assertNull(MemoryRules.scope(rows, descriptors, "two.xhtml", "#c"))
        assertNull(MemoryRules.scope(rows, descriptors + ResourceDescriptor(3, "OPS/two.xhtml"), "OPS/two.xhtml", "#c"))
        val wrongResource = rows.map { if (it.ordinal == 0) it.copy(href = "OPS/three.xhtml") else it }
        assertNull(MemoryRules.scope(wrongResource, descriptors, "OPS/two.xhtml", "#c"))
        val reordered = rows.map { if (it.ordinal == 1) it.copy(resourceIndex = 2) else it }
        assertNull(MemoryRules.scope(reordered, descriptors, "OPS/two.xhtml", "#c"))
    }

    @Test fun checkpointsRequireMatchingBookAnchorAndValidTime() {
        val checkpoint = MemoryCheckpoint(book, now - 9 * day, MemoryRules.hash("saved"))
        assertEquals(9L, MemoryRules.absence(checkpoint, book, "saved", now))
        assertNull(MemoryRules.absence(checkpoint, book, "other position", now))
        assertNull(MemoryRules.absence(checkpoint, other, "saved", now))
        assertNull(MemoryRules.absence(checkpoint.copy(at = now + 1), book, "saved", now))
        assertNull(MemoryRules.absence(null, book, "saved", now))
    }

    @Test fun absenceSelectsBoundedRefresherDepth() {
        assertEquals(MemoryDepth.QUICK, MemoryRules.depth(2))
        assertEquals(MemoryDepth.STANDARD, MemoryRules.depth(7))
        assertEquals(MemoryDepth.DEEP, MemoryRules.depth(21))
        assertEquals(MemoryDepth.DEEP, MemoryRules.depth(100))
    }

    @Test fun checkpointHistoryKeepsOnlyLatestValidRecordPerBook() {
        val checkpoint = MemoryCheckpoint(book, now - day, MemoryRules.hash("saved"))
        val latest = checkpoint.copy(at = now, anchorHash = MemoryRules.hash("new position"))
        assertEquals(listOf(latest), MemoryRules.valid(listOf(latest, checkpoint, checkpoint.copy(at = now + 1),
            checkpoint.copy(book = "invalid"), checkpoint.copy(anchorHash = "invalid")), now))
        assertTrue(MemoryRules.valid(listOf(checkpoint.copy(at = 0)), now).isEmpty())
    }

    @Test fun recapWindowAndPassageCountAreBounded() {
        val scope = MemoryScope(List(20) { index -> element(index, 0,
            "The traveller opened the ancient door and walked quietly into the room number " + index + ".") }, true)
        val result = MemoryRules.recap(scope, MemoryDepth.QUICK, book, other)
        assertEquals(listOf(17, 18, 19), result.passages.map { it.ordinal })
        assertTrue(result.entities.size <= MemoryDepth.QUICK.entities)
        assertTrue(MemoryRules.recap(MemoryScope(emptyList(), false), MemoryDepth.DEEP, book, other).passages.isEmpty())
    }
}
