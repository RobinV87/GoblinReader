package online.goblin.reader

import org.junit.Assert.*
import org.junit.Test

class ComicRunReorderMatchingTest {
    private fun comic(key: Char, title: String, series: String, number: Double) =
        LibraryItem(Publication(key.toString().repeat(64), title, listOf("0"),
            comic = true, series = series, seriesNumber = number), null, null, 0, 0)

    @Test fun reorderIsPermutationAndRetainsMissingSlot() {
        var state = ComicRunRules.create(ComicRunState(), "Event")
        val run = state.runs.single().id
        state = ComicRunRules.placeholder(state, run, "Avengers #2")
        state = ComicRunRules.appendLocal(state, run, listOf("a".repeat(64) to "Avengers #1", "b".repeat(64) to "Avengers #3"))
        val ids = state.runs.single().slots.map { it.id }
        val order = ComicRunRules.moveTo(ids, ids[0], 1)
        val result = ComicRunRules.reorder(state, run, order)
        assertEquals(listOf(ids[1], ids[0], ids[2]), result.runs.single().slots.map { it.id })
        assertNull(result.runs.single().slots[1].localId)
        assertEquals(result, ComicRunRules.decode(ComicRunRules.encode(result)))
        assertTrue(runCatching { ComicRunRules.reorder(state, run, listOf(ids[0], ids[0], ids[2])) }.isFailure)
        assertTrue(runCatching { ComicRunRules.reorder(state, run, ids.dropLast(1)) }.isFailure)
    }

    @Test fun suggestionsNeverConfuseIssueNumbersOrKnownConflictingYears() {
        val slot = ComicRunSlot("slot", "Avengers #2 (2013)")
        val correct = comic('a', "Avengers 002 (2013)", "Avengers", 2.0)
        val variant = comic('b', "Avengers #2 (2013)", "Avengers", 2.0)
        val differentYear = comic('c', "Avengers #2 (2018)", "Avengers", 2.0)
        val differentIssue = comic('d', "Avengers #20 (2013)", "Avengers", 20.0)
        val result = ComicRunMatching.suggest(slot, listOf(correct, variant, differentYear, differentIssue))
        assertEquals(listOf(variant.book.id, correct.book.id), result.map { it.item.book.id })
        assertEquals("Exact title", result.first().reason)
        assertNull(slot.localId)
        assertTrue(ComicRunMatching.suggest(ComicRunSlot("slot", "Unrecognised"), listOf(correct)).isEmpty())
    }
}
