package online.goblin.reader

import org.junit.Assert.*
import org.junit.Test

class ComicRunNavigationTest {
    private val a = ComicRunSlot("a", "One", "a".repeat(64))
    private val missing = ComicRunSlot("b", "Tie-in")
    private val online = ComicRunSlot("c", "Three", remote = ComicRunRemote(3, "c".repeat(64)))
    private val last = ComicRunSlot("d", "Four", "d".repeat(64))
    private val run = ComicRun("run", "Event", listOf(a, missing, online, last))

    @Test fun neverSkipsMissingOrDisconnectedSlot() {
        val first = ComicRunNavigation.next(ComicRunCursor(run, a.id), { true }, { true })
        assertEquals(RunNextKind.BLOCKED, first.kind)
        assertEquals(missing, first.slot)
        val offline = ComicRunNavigation.next(ComicRunCursor(run, missing.id), { true }, { false })
        assertEquals(RunNextKind.BLOCKED, offline.kind)
        assertEquals(online, offline.slot)
        val connected = ComicRunNavigation.next(ComicRunCursor(run, missing.id), { true }, { true })
        assertEquals(RunNextKind.ONLINE, connected.kind)
        val local = ComicRunNavigation.next(ComicRunCursor(run, online.id), { true }, { false })
        assertEquals(RunNextKind.LOCAL, local.kind)
        assertEquals(last, local.slot)
        assertEquals(RunNextKind.END, ComicRunNavigation.next(ComicRunCursor(run, last.id), { true }, { true }).kind)
    }

    @Test fun resumeStopsAtFirstIncompleteAndRequiresExplicitRunContext() {
        assertEquals(a, ComicRunNavigation.resume(run, emptySet()))
        assertEquals(missing, ComicRunNavigation.resume(run, setOf(a.sourceKey!!, online.sourceKey!!, last.sourceKey!!)))
        val complete = run.copy(slots = listOf(a, online, last))
        assertNull(ComicRunNavigation.resume(complete, complete.slots.mapNotNull { it.sourceKey }.toSet()))
        assertTrue(runCatching { ComicRunCursor(run, "unknown") }.isFailure)
        assertEquals("Event · 3/4", ComicRunCursor(run, online.id).label)
        val another = run.copy(id = "other", slots = listOf(a, last))
        assertEquals(last, ComicRunNavigation.next(ComicRunCursor(another, a.id), { true }, { true }).slot)
    }
}
