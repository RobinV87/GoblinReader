package online.goblin.reader

import org.junit.Assert.*
import org.junit.Test
import java.util.UUID

class ComicRunRecoveryTest {
    private val id = UUID.randomUUID().toString()
    private val slotId = UUID.randomUUID().toString()
    private val remote = ComicRunRemote(7, "b".repeat(64))
    private val original = ComicRun(id, "Event", listOf(
        ComicRunSlot(slotId, "Issue", "a".repeat(64), remote),
        ComicRunSlot(UUID.randomUUID().toString(), "Missing")
    ), 10)

    @Test fun newerRevisionAndIndependentRunsRestoreWithoutInventingOrder() {
        val edited = original.copy(title = "Revised", slots = original.slots.reversed(), modified = 20)
        val other = ComicRun(UUID.randomUUID().toString(), "Independent", modified = 15)
        val local = ComicRunState(listOf(original))
        val incoming = ComicRunState(listOf(edited, other))
        val plan = ComicRunRecovery.plan(local, incoming)
        assertEquals(1, plan.added)
        assertEquals(1, plan.replaced)
        assertEquals(edited, plan.state.runs.first())
        assertEquals(remote, plan.state.runs.first().slots.last().remote)
        assertEquals(plan.state, ComicRunRules.decode(ComicRunRules.encode(plan.state)))
        val repeated = ComicRunRecovery.plan(plan.state,incoming)
        assertEquals(plan.state, repeated.state)
        assertEquals(2, repeated.unchanged)
    }

    @Test fun tombstonesPreventOlderRecoveryFromResurrectingRuns() {
        val tombstone = original.copy(slots = emptyList(), deleted = true, modified = 30)
        val plan = ComicRunRecovery.plan(ComicRunState(listOf(original)),ComicRunState(listOf(tombstone)))
        assertEquals(1, plan.deleted)
        assertTrue(ComicRunRules.active(plan.state).isEmpty())
        val stale = ComicRunRecovery.plan(plan.state,ComicRunState(listOf(original)))
        assertEquals(1, stale.retained)
        assertEquals(plan.state, stale.state)
    }

    @Test fun optionalManifestFieldDistinguishesAbsenceFromAnEmptyBackup() {
        val legacy = org.json.JSONObject()
        assertNull(ComicRunRecovery.decode(legacy))
        val empty = ComicRunState()
        legacy.put(ComicRunRecovery.KEY, org.json.JSONObject(ComicRunRules.encode(empty)))
        assertEquals(empty, ComicRunRecovery.decode(legacy))
        assertEquals(ComicRunState(listOf(original)), ComicRunRecovery.plan(
            ComicRunState(listOf(original)), empty).state)
        legacy.put(ComicRunRecovery.KEY, org.json.JSONObject.NULL)
        assertTrue(runCatching { ComicRunRecovery.decode(legacy) }.isFailure)
    }

    @Test fun conflictsAndInvalidCombinedSlotIdentitiesFailClosed() {
        val local = ComicRunState(listOf(original))
        assertTrue(runCatching {
            ComicRunRecovery.plan(local, ComicRunState(listOf(original.copy(title = "Concurrent edit"))))
        }.isFailure)
        val other = original.copy(id = UUID.randomUUID().toString(), modified = 20)
        assertTrue(runCatching { ComicRunRecovery.plan(local,ComicRunState(listOf(other))) }.isFailure)
        assertEquals("Event", local.runs.single().title)
    }
}
