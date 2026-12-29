package online.goblin.reader

import org.junit.Assert.*
import org.junit.Test

class ComicNavigationTest {
    @Test fun fitScreenTurnsPageImmediately() {
        assertNull(ComicNavigation.step(0f, 0f, 0f, 0f, 100f, 100f, 1, false))
        assertNull(ComicNavigation.step(0f, 0f, 0f, 0f, 100f, 100f, -1, false))
    }

    @Test fun tallArtworkMovesDownBeforeChangingPage() {
        val first = ComicNavigation.step(0f, 100f, 0f, 100f, 100f, 100f, 1, false)!!
        assertEquals(15f, first.y, .001f)
        val second = ComicNavigation.step(first.x, first.y, 0f, 100f, 100f, 100f, 1, false)!!
        assertEquals(-70f, second.y, .001f)
        val end = ComicNavigation.step(second.x, second.y, 0f, 100f, 100f, 100f, 1, false)!!
        assertEquals(-100f, end.y, .001f)
        assertNull(ComicNavigation.step(end.x, end.y, 0f, 100f, 100f, 100f, 1, false))
        assertEquals(-15f, ComicNavigation.step(0f, -100f, 0f, 100f, 100f, 100f, -1, false)!!.y, .001f)
    }

    @Test fun zoomedArtworkTraversesRowsWithOverlap() {
        val next = ComicNavigation.step(50f, 50f, 50f, 50f, 100f, 100f, 1, false)!!
        assertEquals(-35f, next.x, .001f)
        val rowEnd = ComicNavigation.step(next.x, next.y, 50f, 50f, 100f, 100f, 1, false)!!
        assertEquals(-50f, rowEnd.x, .001f)
        val nextRow = ComicNavigation.step(rowEnd.x, rowEnd.y, 50f, 50f, 100f, 100f, 1, false)!!
        assertEquals(50f, nextRow.x, .001f)
        assertEquals(-35f, nextRow.y, .001f)
        assertNull(ComicNavigation.step(-50f, -50f, 50f, 50f, 100f, 100f, 1, false))
        assertNull(ComicNavigation.step(50f, 50f, 50f, 50f, 100f, 100f, -1, false))
    }

    @Test fun rtlMirrorsHorizontalStepsAndBoundary() {
        val next = ComicNavigation.step(-50f, 50f, 50f, 50f, 100f, 100f, 1, true)!!
        assertEquals(35f, next.x, .001f)
        assertTrue(ComicNavigation.atHorizontalEdge(50f, 50f, 1, true))
        assertFalse(ComicNavigation.atHorizontalEdge(-50f, 50f, 1, true))
        assertTrue(ComicNavigation.atHorizontalEdge(-50f, 50f, 1, false))
        assertFalse(ComicNavigation.atHorizontalEdge(0f, 50f, 1, false))
        assertTrue(ComicNavigation.atHorizontalEdge(-50f, 50f, -1, true))
        assertTrue(ComicNavigation.atHorizontalEdge(0f, 0f, 1, false))
    }
}
