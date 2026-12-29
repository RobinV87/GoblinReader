package online.goblin.reader

import java.io.ByteArrayInputStream
import org.junit.Assert.*
import org.junit.Test

class ComicEngineRulesTest {
    @Test fun thumbnailsShareRatherThanIncreaseBudget() {
        val total = 16 * 1024 * 1024
        val budget = ComicEngineRules.budget(total)
        assertEquals(total, budget.reading + budget.thumbnails)
        assertEquals(2 * 1024 * 1024, budget.thumbnails)
        assertTrue(budget.reading > budget.thumbnails)
    }

    @Test fun nextSpreadWarmsBothPagesAtDisplayResolution() {
        val groups = listOf(listOf(0), listOf(1, 2), listOf(3))
        assertEquals(listOf(ComicPageRequest(1, 2048), ComicPageRequest(2, 2048)), ComicEngineRules.nextRequests(groups, 0))
        assertEquals(listOf(ComicPageRequest(3, 3072)), ComicEngineRules.nextRequests(groups, 1))
        assertTrue(ComicEngineRules.nextRequests(groups, 2).isEmpty())
        assertTrue(ComicEngineRules.nextRequests(groups, -1).isEmpty())
    }

    @Test fun boundedStreamAllowsExactLimitAndRejectsOverflow() {
        val exact = ComicBoundedStream(ByteArrayInputStream(byteArrayOf(1, 2)), 2)
        val bytes = ByteArray(8)
        assertEquals(2, exact.read(bytes))
        assertEquals(-1, exact.read(bytes))
        val oversized = ComicBoundedStream(ByteArrayInputStream(byteArrayOf(1, 2, 3)), 2)
        assertEquals(2, oversized.read(bytes))
        assertThrows(IllegalArgumentException::class.java) { oversized.read(bytes) }
    }

    @Test fun skipCountsAgainstExtractionBudget() {
        val stream = ComicBoundedStream(ByteArrayInputStream(byteArrayOf(1, 2, 3)), 2)
        assertEquals(2L, stream.skip(20))
        assertThrows(IllegalArgumentException::class.java) { stream.read() }
    }
}
