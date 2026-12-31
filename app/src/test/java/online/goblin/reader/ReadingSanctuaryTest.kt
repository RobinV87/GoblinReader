package online.goblin.reader

import org.junit.Assert.*
import org.junit.Test

class ReadingSanctuaryTest {
    private fun item(id: String, progress: Float?, added: Long, recent: Long) =
        LibraryItem(Publication(id.repeat(64), "Book $id", listOf("page"), "Author"), null, progress, added, recent)

    @Test fun currentBookWinsOverMoreRecentAlternatives() {
        val a = item("a", .2f, 10, 10)
        val b = item("b", .3f, 20, 20)
        assertEquals(a, SanctuaryRules.select(listOf(a, b), a.book.id))
        assertTrue(SanctuaryRules.started(a))
    }

    @Test fun finishedBookIsNotSelected() {
        val finished = item("a", 1f, 10, 100)
        val reading = item("b", .3f, 20, 20)
        val unread = item("c", null, 30, 0)
        assertEquals(reading, SanctuaryRules.select(listOf(finished, reading, unread), finished.book.id))
        assertNull(SanctuaryRules.select(listOf(finished), finished.book.id))
    }

    @Test fun unreadFallbackDoesNotInventProgress() {
        val older = item("a", null, 10, 0)
        val newer = item("b", null, 20, 0)
        val selected = SanctuaryRules.select(listOf(older, newer), null)
        assertEquals(newer, selected)
        assertFalse(SanctuaryRules.started(requireNotNull(selected)))
        assertNull(selected.progress)
        assertNull(SanctuaryRules.select(emptyList(), null))
    }

    @Test fun lastOpenedBookWithoutLocatorCanStillBeResumed() {
        val opened = item("a", null, 10, 20)
        assertTrue(SanctuaryRules.started(opened))
    }
}
