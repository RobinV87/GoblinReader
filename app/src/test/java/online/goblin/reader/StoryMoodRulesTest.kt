package online.goblin.reader

import org.junit.Assert.*
import org.junit.Test

class StoryMoodRulesTest {
    private fun item(id: String, genres: List<String> = emptyList(), author: String = "",
        series: String = "", progress: Float? = null, comic: Boolean = false, added: Long = 0L) =
        LibraryItem(Publication(id.repeat(64), "Book $id", listOf("page"), author,
            comic = comic, genres = genres, series = series), null, progress, added, 0L)

    @Test fun genreMatchesAreExplicitAndExcludeFinishedAndComics() {
        val fantasy = item("a", listOf("Fiction / Fantasy / Epic"))
        val sciFi = item("b", listOf("SCI-FI"))
        val finished = item("c", listOf("Fantasy"), progress = 1f)
        val comic = item("d", listOf("Fantasy"), comic = true)
        val unrelated = item("e", listOf("Nonfantasy"))
        val missing = item("f")
        val result = StoryMoodRules.suggest(listOf(fantasy, sciFi, finished, comic, unrelated, missing), StoryMood.ESCAPE, null)
        assertEquals(listOf(fantasy, sciFi), result.map { it.item })
        assertEquals("Library genre: Fiction / Fantasy / Epic", result.first().reason)
    }

    @Test fun shortMoodDoesNotGuessFromNumberOfChapters() {
        val tagged = item("a", listOf("Short Stories"))
        val untagged = item("b")
        assertEquals(listOf(tagged), StoryMoodRules.suggest(listOf(untagged, tagged), StoryMood.SHORT, null).map { it.item })
    }

    @Test fun familiarUsesOtherReadBooksNotSelfOrBlankAuthors() {
        val read = item("a", author = "A. Writer", series = "World", progress = 1f)
        val sameSeries = item("b", author = "Another", series = "world")
        val sameAuthor = item("c", author = "A. Writer")
        val unrelated = item("d", progress = .3f)
        val blank = item("e")
        val result = StoryMoodRules.suggest(listOf(read, sameSeries, sameAuthor, unrelated, blank), StoryMood.FAMILIAR, null)
        assertEquals(listOf(sameSeries, sameAuthor), result.map { it.item })
        assertTrue(result.first().reason.contains("series"))
    }

    @Test fun suggestionsAreBoundedStableAndPreferAlternatives() {
        val items = listOf("a", "b", "c", "d", "e").map { item(it, listOf("Horror")) }
        val featured = items.first().book.id
        val result = StoryMoodRules.suggest(items, StoryMood.DARK, featured)
        assertEquals(items.subList(1, 4), result.map { it.item })
        assertEquals(result, StoryMoodRules.suggest(items.reversed(), StoryMood.DARK, featured))
        assertTrue(StoryMoodRules.suggest(items, StoryMood.SHORT, featured).isEmpty())
    }
}
