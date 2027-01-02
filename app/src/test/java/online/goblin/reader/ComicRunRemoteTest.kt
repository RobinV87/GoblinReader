package online.goblin.reader

import org.junit.Assert.*
import org.junit.Test
import org.json.JSONObject

class ComicRunRemoteTest {
    @Test fun remoteSlotsRoundTripAndReplaceAssignmentsWithoutChangingSlotIdentity() {
        var state = ComicRunRules.create(ComicRunState(), "Event")
        val run = state.runs.single().id
        state = ComicRunRules.placeholder(state, run, "Missing issue")
        val id = state.runs.single().slots.single().id
        val remote = ComicRunRemote(12, "b".repeat(64))
        state = ComicRunRules.assignRemote(state, run, id, remote)
        assertEquals(remote, state.runs.single().slots.single().remote)
        assertEquals(id, state.runs.single().slots.single().id)
        assertEquals(state, ComicRunRules.decode(ComicRunRules.encode(state)))
        assertTrue(runCatching { ComicRunRules.appendRemote(state, run, remote, "Duplicate") }.isFailure)
        state = ComicRunRules.assign(state, run, id, "a".repeat(64))
        assertNull(state.runs.single().slots.single().remote)
        assertEquals("a".repeat(64), state.runs.single().slots.single().localId)
        assertTrue(runCatching { ComicRunRemote(0, "b".repeat(64)) }.isFailure)
        assertTrue(runCatching { ComicRunRemote(1, "../bad") }.isFailure)
    }

    @Test fun legacyLocalRunsRemainReadable() {
        var state = ComicRunRules.create(ComicRunState(), "Legacy")
        val run = state.runs.single().id
        state = ComicRunRules.appendLocal(state, run, listOf("a".repeat(64) to "One"))
        val raw = JSONObject(ComicRunRules.encode(state)).put("version", 1)
        raw.getJSONArray("runs").getJSONObject(0).getJSONArray("slots").getJSONObject(0).remove("remote")
        assertEquals(state, ComicRunRules.decode(raw.toString()))
    }

    @Test fun differentAuthKeysCannotMatchSameChapterIdentity() {
        val a = KavitaStreamRules.identity("https://example.test", "key-a", 1)
        val b = KavitaStreamRules.identity("https://example.test", "key-b", 1)
        assertNotEquals(a, b)
        assertFalse(ComicRunKavita.matches(null, ComicRunRemote(1, a)))
    }
}
