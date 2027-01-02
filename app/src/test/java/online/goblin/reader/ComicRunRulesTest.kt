package online.goblin.reader

import org.junit.Assert.*
import org.junit.Test

class ComicRunRulesTest {
    private val a = "a".repeat(64)
    private val b = "b".repeat(64)
    @Test fun placeholdersAssignmentsAndOrderSurviveRoundTrip() {
        var state = ComicRunRules.create(ComicRunState(), "Crossover event")
        val run = state.runs.single().id
        state = ComicRunRules.placeholder(state, run, "Tie-in #4")
        val slot = state.runs.single().slots.single().id
        state = ComicRunRules.appendLocal(state, run, listOf(a to "Main event #1", b to "Main event #2"))
        val first = state.runs.single().slots[1].id
        state = ComicRunRules.move(state, run, first, -1)
        assertEquals(listOf(first, slot, state.runs.single().slots.last().id), state.runs.single().slots.map { it.id })
        assertNull(state.runs.single().slots[1].localId)
        state = ComicRunRules.assign(state, run, first, null)
        state = ComicRunRules.assign(state, run, slot, a)
        assertEquals("Tie-in #4", state.runs.single().slots[1].label)
        assertEquals(a, state.runs.single().slots[1].localId)
        assertEquals(state, ComicRunRules.decode(ComicRunRules.encode(state)))
        val removed = ComicRunRules.remove(state, run, first)
        assertEquals(2, removed.runs.single().slots.size)
        val deleted = ComicRunRules.delete(removed, run)
        assertTrue(ComicRunRules.active(deleted).isEmpty())
        assertTrue(deleted.runs.single().deleted)
        assertTrue(deleted.runs.single().slots.isEmpty())
    }

    @Test fun duplicateSourcesInvalidIdsAndUnknownVersionsFailClosed() {
        val initial = ComicRunRules.create(ComicRunState(), "Run")
        val id = initial.runs.single().id
        val state = ComicRunRules.appendLocal(initial, id, listOf(a to "One"))
        assertTrue(runCatching { ComicRunRules.appendLocal(state, id, listOf(a to "Duplicate")) }.isFailure)
        assertTrue(runCatching { ComicRunRules.appendLocal(state, id, listOf("../bad" to "Invalid")) }.isFailure)
        assertTrue(runCatching { ComicRunRules.rename(state, id, " ") }.isFailure)
        assertTrue(runCatching { ComicRunRules.decode(ComicRunRules.encode(state).replace("\"version\":3", "\"version\":99")) }.isFailure)
        assertTrue(runCatching { ComicRunRules.decode("""{"version":1,"version":1,"runs":[]}""") }.isFailure)
        assertEquals(a, state.runs.single().slots.single().localId)
    }

    @Test fun sameComicCanAppearInDifferentRuns() {
        var state = ComicRunRules.create(ComicRunState(), "First")
        state = ComicRunRules.create(state, "Second")
        for (id in state.runs.map { it.id }) state = ComicRunRules.appendLocal(state, id, listOf(b to "Shared issue"))
        assertEquals(2, state.runs.count { it.slots.single().localId == b })
        assertNotEquals(state.runs[0].slots.single().id, state.runs[1].slots.single().id)
    }
}
