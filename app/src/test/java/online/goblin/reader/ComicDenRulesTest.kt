package online.goblin.reader

import org.junit.Assert.*
import org.junit.Test
import java.util.UUID

class ComicDenRulesTest {
    private val a = ComicRunSlot("a", "One", "a".repeat(64))
    private val b = ComicRunSlot("b", "Missing")
    private val c = ComicRunSlot("c", "Online", remote = ComicRunRemote(3, "c".repeat(64)))
    private val run = ComicRun(UUID.randomUUID().toString(), "Event", listOf(a,b,c), 1)
    private val other = ComicRun(UUID.randomUUID().toString(), "Other", listOf(c.copy(id = "other-slot")), 2)

    @Test fun pinsAndMissingSlotsStayInOrder() {
        val rows = ComicDenRules.rows(ComicRunState(listOf(other,run)), setOf(run.id),
            setOf(a.sourceKey!!), setOf(a.localId!!)) { true }
        assertEquals(run.id, rows.first().run.id)
        assertEquals(1, rows.first().completed)
        assertEquals(b, rows.first().next)
        assertEquals(ComicDenAvailability.MISSING, rows.first().availability)
        assertEquals(listOf(c), rows.first().upcoming)
        assertEquals(1, rows.first().unavailable)
        assertEquals(ComicDenAvailability.ONLINE, rows.last().availability)
    }

    @Test fun unknownHistoryAndDisconnectedSourcesAreNotCompleted() {
        val rows = ComicDenRules.rows(ComicRunState(listOf(other)), emptySet(), null, emptySet()) { false }
        assertNull(rows.single().completed)
        assertNull(rows.single().next)
        assertEquals(1, rows.single().unavailable)
        assertEquals(ComicDenAvailability.RECONNECT, ComicDenRules.availability(c, emptySet()) { false })
    }

    @Test fun pinTogglesPruneDeletedIds() {
        val active = setOf(run.id, other.id)
        val pins = ComicDenRules.togglePin(setOf("old"), run.id, active)
        assertEquals(setOf(run.id), pins)
        assertEquals(emptySet<String>(), ComicDenRules.togglePin(pins, run.id, active))
        assertTrue(runCatching { ComicDenRules.togglePin(pins, "old", active) }.isFailure)
    }
}
