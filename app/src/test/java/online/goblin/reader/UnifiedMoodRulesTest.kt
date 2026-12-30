package online.goblin.reader

import org.junit.Assert.*
import org.junit.Test

class UnifiedMoodRulesTest {
    private val hash = "a".repeat(64)
    private fun entry(id: String, link: String = "", wanted: Boolean = false, status: String = "Want to read",
        isbn: String = "", formats: Set<String> = setOf("Paperback")) =
        CatalogueBook(id, "Story $id", "Author", "Fantasy", "World", isbn, link, status, formats, wanted, false)
    private fun local(identifiers: List<String> = emptyList()) =
        LibraryItem(Publication(hash, "Local book", listOf("chapter"), "Author", identifiers = identifiers), null, .2f, 0L, 0L)

    @Test fun exactLinkAddsMetadataWithoutDuplicatingOrInventingFiles() {
        val results = UnifiedMoodRules.suggest(listOf(local()), listOf(entry("physical"), entry("linked", hash)), StoryMood.ESCAPE, null)
        assertEquals(2, results.size)
        assertEquals(hash, results.single { it.local != null }.local!!.id)
        assertEquals("physical", results.single { it.local == null }.catalogue!!.id)
        assertTrue(results.single { it.local == null }.availability.contains("Paperback"))
    }
    @Test fun wishlistAndFinishedAreOptIn() {
        val books = listOf(entry("wishlist", wanted = true), entry("finished", status = "Read"), entry("owned"))
        assertEquals(listOf("owned"), UnifiedMoodRules.suggest(emptyList(), books, StoryMood.ESCAPE, null).map { it.catalogue!!.id })
        assertEquals(3, UnifiedMoodRules.suggest(emptyList(), books, StoryMood.ESCAPE, null, true, true).size)
    }
    @Test fun absentLinkedFileIsNotTreatedAsLocal() {
        val result = UnifiedMoodRules.suggest(emptyList(), listOf(entry("missing", hash)), StoryMood.ESCAPE, null).single()
        assertNull(result.local)
        assertNotNull(result.catalogue)
    }
    @Test fun exactUniqueIsbnCanEnrichAnUnlinkedEpub() {
        val code = "9781234567890"
        val result = UnifiedMoodRules.suggest(listOf(local(listOf(code))), listOf(entry("same", isbn = code)), StoryMood.ESCAPE, null)
        assertEquals(1, result.size)
        assertNotNull(result.single().local)
    }
    @Test fun surpriseUsesUnreadBooksWithoutGenreTagsAndRespectsWishlist() {
        val books = listOf(
            entry("unread").copy(genre = ""),
            entry("finished", status = "Read"),
            entry("reading", status = "Reading"),
            entry("wishlist", wanted = true).copy(genre = "")
        )
        val defaults = UnifiedMoodRules.suggest(emptyList(), books, null, null, includeFinished = true, surpriseSeed = 42)
        assertEquals(listOf("unread"), defaults.map { it.catalogue!!.id })
        val withWishlist = UnifiedMoodRules.suggest(emptyList(), books, null, null, includeWishlist = true, surpriseSeed = 42)
        assertEquals(setOf("unread", "wishlist"), withWishlist.map { it.catalogue!!.id }.toSet())
    }

    @Test fun surpriseIsStableForSeedAndBounded() {
        val books = (1..10).map { entry("book$it") }
        val first = UnifiedMoodRules.suggest(emptyList(), books, null, null, surpriseSeed = 7)
        val again = UnifiedMoodRules.suggest(emptyList(), books, null, null, surpriseSeed = 7)
        assertEquals(3, first.size)
        assertEquals(first.map { it.item.book.id }, again.map { it.item.book.id })
        assertEquals(3, first.map { it.item.book.id }.distinct().size)
    }
}
