package online.goblin.reader

import com.goblinengine.comic.ComicReadingSession
import org.junit.Assert.*
import org.junit.Test

class ComicEventTrackerTest {
    @Test fun sourceIdentitiesAreStableAndSeparateUntilLinked() {
        val id = "a".repeat(64)
        val local = ComicEventIdentity.edition(id, false, 24)
        assertEquals(local, ComicEventIdentity.edition(id, false, 24))
        assertNotEquals(local.id, ComicEventIdentity.edition(id, true, 24).id)
        assertNotEquals(local.id, ComicEventIdentity.edition(id, false, 25).id)
        assertEquals(local.issueId, ComicEventIdentity.edition(id, false, 25).issueId)
    }

    @Test fun jumpsAndRepeatedViewsDoNotInventPages() {
        val edition = ComicEventIdentity.edition("b".repeat(64), false, 24)
        val rows = mutableListOf<ComicReadingSession>()
        var time = 10_000L
        val tracker = ComicEventTracker(edition, { rows.add(it) }, { time }, { time })
        tracker.viewed(listOf(0))
        time += 2000
        tracker.viewed(listOf(23, 23, -1, 24))
        time += 1000
        tracker.finish()
        tracker.finish()
        assertEquals(1, rows.size)
        assertEquals(listOf(0, 23), rows.single().viewedPages)
        assertFalse(rows.single().completed)
        assertTrue(rows.single().activeMillis > 0)
        tracker.viewed(listOf(23))
        time += 1000
        tracker.finish()
        assertNotEquals(rows[0].id, rows[1].id)
    }

    @Test fun scrollVisibilityExcludesOffscreenAndBrieflyExposedArtwork() {
        assertTrue(ComicVisibilityRules.visible(0, 100, 0, 100))
        assertFalse(ComicVisibilityRules.visible(80, 100, 0, 100))
        assertFalse(ComicVisibilityRules.visible(100, 100, 0, 100))
        assertTrue(ComicVisibilityRules.visible(-100, 300, 0, 100))
        assertFalse(ComicVisibilityRules.visible(0, 0, 0, 100))
    }
}
