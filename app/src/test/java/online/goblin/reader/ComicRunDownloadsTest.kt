package online.goblin.reader

import org.junit.Assert.*
import org.junit.Test
import org.json.JSONObject

class ComicRunDownloadsTest {
    @Test fun attachedCopyRetainsRemoteReferenceAndOrder() {
        var state = ComicRunRules.create(ComicRunState(), "Event")
        val runId = state.runs.single().id
        val remote = ComicRunRemote(12, "b".repeat(64))
        state = ComicRunRules.appendRemote(state, runId, remote, "Issue")
        state = ComicRunRules.placeholder(state, runId, "Missing")
        val original = state.runs.single()
        val slot = original.slots.first()
        val local = "a".repeat(64)
        val next = ComicRunRules.attachOffline(state,runId,slot.id,remote,local)
        val run = next.runs.single()
        assertEquals(original.slots.map { it.id },run.slots.map { it.id })
        assertEquals(remote,run.slots.first().remote)
        assertEquals(local,run.slots.first().localId)
        assertEquals(next,ComicRunRules.decode(ComicRunRules.encode(next)))
        assertTrue(ComicRunDownloads.pending(run) { it == local }.isEmpty())
        assertEquals(listOf(slot.id),ComicRunDownloads.pending(run) { false }.map { it.id })
        assertTrue(runCatching { ComicRunRules.appendLocal(next,runId,listOf(local to "Duplicate")) }.isFailure)
        assertTrue(runCatching { ComicRunRules.appendRemote(next,runId,remote,"Duplicate") }.isFailure)
        assertTrue(runCatching { ComicRunRules.attachOffline(state,runId,slot.id,remote.copy(chapterId=13),local) }.isFailure)
        val v2 = JSONObject(ComicRunRules.encode(state)).put("version",2)
        assertEquals(state,ComicRunRules.decode(v2.toString()))
        assertTrue(runCatching { ComicRunRules.decode(JSONObject(ComicRunRules.encode(next)).put("version",2).toString()) }.isFailure)
    }
}
