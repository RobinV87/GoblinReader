package online.goblin.reader

import org.junit.Assert.*
import org.junit.Test

class ComicReadingRulesTest {
    @Test fun coverAndOddPageCountAreStable() {
        val groups = ComicReadingRules.groups(6, true, true)
        assertEquals(listOf(listOf(0), listOf(1, 2), listOf(3, 4), listOf(5)), groups)
        assertEquals(1, ComicReadingRules.target(groups, 0, 1))
        assertEquals(3, ComicReadingRules.target(groups, 2, 1))
        assertEquals(1, ComicReadingRules.target(groups, 3, -1))
        assertEquals(0, ComicReadingRules.target(groups, 1, -1))
        assertEquals(5, ComicReadingRules.target(groups, 5, 1))
        assertEquals(1, ComicReadingRules.groupIndex(groups, 2))
        assertEquals(listOf(listOf(0, 1), listOf(2, 3), listOf(4)), ComicReadingRules.groups(5, true, false))
    }

    @Test fun declaredDoublePagesAreNeverPairedOrSkipped() {
        val groups = ComicReadingRules.groups(8, true, true, setOf(2, 5))
        assertEquals(listOf(listOf(0), listOf(1), listOf(2), listOf(3, 4), listOf(5), listOf(6, 7)), groups)
        assertEquals((0..7).toList(), groups.flatten())
        assertEquals(5, ComicReadingRules.target(groups, 7, -1))
        assertEquals(listOf(listOf(0), listOf(1)), ComicReadingRules.groups(2, false, false))
    }

    @Test fun mangaReversesOnlyVisualOrderAndGestureDirection() {
        assertEquals(listOf(4, 3), ComicReadingRules.visualPages(listOf(3, 4), true))
        assertEquals(listOf(3, 4), ComicReadingRules.visualPages(listOf(3, 4), false))
        assertEquals(1, ComicReadingRules.tapDirection(.85f, false))
        assertEquals(1, ComicReadingRules.tapDirection(.15f, true))
        assertEquals(-1, ComicReadingRules.tapDirection(.85f, true))
        assertEquals(0, ComicReadingRules.tapDirection(.5f, true))
    }

    @Test fun decodingCapsBothImageDimensionsAndPixelCount() {
        assertEquals(1, ComicReadingRules.sample(1200, 1800, 3072))
        assertEquals(2, ComicReadingRules.sample(3072, 3072, 3072))
        assertEquals(2, ComicReadingRules.sample(4096, 4096, 2048))
        assertEquals(8, ComicReadingRules.sample(1000, 16000, 2048))
        assertThrows(IllegalArgumentException::class.java) { ComicReadingRules.sample(0, 100, 3072) }
        assertThrows(IllegalArgumentException::class.java) { ComicReadingRules.sample(Int.MAX_VALUE, 200, 3072) }
    }

    @Test fun fitWidthPanUsesRealImageBounds() {
        val fitted = ComicReadingRules.fittedSize(1000f, 600f, .5f, false)
        assertEquals(300f, fitted.first, .001f)
        assertEquals(600f, fitted.second, .001f)
        val width = ComicReadingRules.fittedSize(1000f, 600f, .5f, true)
        assertEquals(2000f, width.second, .001f)
        assertEquals(700f, ComicReadingRules.panLimit(width.second, 600f, 1f), .001f)
        assertEquals(0f, ComicReadingRules.panLimit(300f, 1000f, 2f), .001f)
    }
}
