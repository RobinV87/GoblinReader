package online.goblin.reader

import org.junit.Assert.*
import org.junit.Test

class PageTurnRulesTest {
    @Test fun slideRespectsReadingDirectionAndTabletCap() {
        assertEquals(56f, PageTurnRules.comicOffset(1, false, 1200f, 56f), .001f)
        assertEquals(-56f, PageTurnRules.comicOffset(-1, false, 1200f, 56f), .001f)
        assertEquals(-56f, PageTurnRules.comicOffset(1, true, 1200f, 56f), .001f)
        assertEquals(56f, PageTurnRules.comicOffset(-1, true, 1200f, 56f), .001f)
        assertEquals(12f, PageTurnRules.comicOffset(1, false, 100f, 56f), .001f)
        assertEquals(0f, PageTurnRules.comicOffset(0, false, 100f, 56f), .001f)
        assertEquals(0f, PageTurnRules.comicOffset(1, false, Float.NaN, 56f), .001f)
    }

    @Test fun tactileFeedbackRequiresRecentUserTouch() {
        assertFalse(PageTurnRules.recentTouch(0, 100))
        assertFalse(PageTurnRules.recentTouch(100, 99))
        assertTrue(PageTurnRules.recentTouch(100, 1600))
        assertFalse(PageTurnRules.recentTouch(100, 1601))
    }
}
