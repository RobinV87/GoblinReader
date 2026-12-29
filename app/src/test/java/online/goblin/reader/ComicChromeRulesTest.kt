package online.goblin.reader

import org.junit.Assert.*
import org.junit.Test

class ComicChromeRulesTest {
    @Test fun pageInputIsOneBasedAndBounded() {
        assertEquals(0, ComicChromeRules.pageIndex("1", 25))
        assertEquals(24, ComicChromeRules.pageIndex(" 25 ", 25))
        listOf("", "0", "-1", "26", "abc", "999999999999").forEach {
            assertNull(ComicChromeRules.pageIndex(it, 25))
        }
    }

    @Test fun spreadLabelsAndProgressUseVisibleEnd() {
        assertEquals("1", ComicChromeRules.rangeLabel(listOf(0)))
        assertEquals("2–3", ComicChromeRules.rangeLabel(listOf(1,2)))
        assertEquals(12, ComicChromeRules.percent(2, 25))
        assertEquals(100, ComicChromeRules.percent(24, 25))
        assertEquals(0, ComicChromeRules.percent(0, 0))
    }
}
