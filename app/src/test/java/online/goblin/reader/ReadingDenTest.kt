package online.goblin.reader

import org.junit.Assert.*
import org.junit.Test

class ReadingDenTest {
    private fun item(id: String, progress: Float?, added: Long, recent: Long) =
        LibraryItem(Publication(id.repeat(64), "Book $id", listOf("page"), "Author"), null, progress, added, recent)

    @Test fun emptyLibraryHasNoFeaturedBook() {
        val shelves = denShelves(emptyList(), null)
        assertNull(shelves.featured)
        assertTrue(shelves.reading.isEmpty())
        assertTrue(shelves.added.isEmpty())
    }

    @Test fun lastOpenBookWinsAndShelvesDoNotDuplicate() {
        val a = item("a", .2f, 10, 10)
        val b = item("b", .3f, 20, 20)
        val c = item("c", null, 30, 0)
        val shelves = denShelves(listOf(a,b,c), a.book.id)
        assertEquals(a, shelves.featured)
        assertEquals(listOf(b), shelves.reading)
        assertEquals(listOf(c), shelves.added)
    }

    @Test fun unfinishedBookTakesPrecedenceOverFinishedLastBook() {
        val a = item("a", 1f, 20, 40)
        val b = item("b", .5f, 10, 30)
        val shelves = denShelves(listOf(a,b), a.book.id)
        assertEquals(b, shelves.featured)
        assertEquals(listOf(a), shelves.added)
    }

    @Test fun newReaderGetsMostRecentlyAddedBookWithoutInventedProgress() {
        val a = item("a", null, 10, 0)
        val b = item("b", null, 20, 0)
        val shelves = denShelves(listOf(a,b), null)
        assertEquals(b, shelves.featured)
        assertNull(shelves.featured?.progress)
        assertEquals(listOf(a), shelves.added)
    }
}
