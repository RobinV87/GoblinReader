package online.goblin.reader

import com.goblinengine.catalogue.*
import org.junit.Assert.*
import org.junit.Test

class ComicRunAtlasTest {
    private val scope = AtlasScope("12345678-1234-1234-1234-123456789abc", AtlasProvider.KAVITA)
    private fun entry(id: Int, series: String, issue: String = "1", year: Int? = null,
                      present: Boolean = true): AtlasEntry =
        AtlasEntry(AtlasItem(KavitaAtlasIndex.reference(scope, id), AtlasMedia.COMIC,
            AtlasMetadata("Issue $issue", series = series, issue = issue, year = year),
            AtlasCapabilities(stream = true)), present, 1)

    @Test fun matchingRejectsWrongYearRangesAndAbsentIssues() {
        val label = "Secret Wars #1 (2015)"
        assertTrue(ComicRunAtlas.match(label, entry(1, "Secret Wars (2015)")))
        assertTrue(ComicRunAtlas.match(label, entry(2, "Secret Wars")))
        assertFalse(ComicRunAtlas.match(label, entry(3, "Secret Wars (1984)")))
        assertFalse(ComicRunAtlas.match(label, entry(4, "Secret Wars", "1-5")))
        assertFalse(ComicRunAtlas.match(label, entry(5, "Secret Wars", present = false)))
        assertFalse(ComicRunAtlas.match(label, entry(6, "Secret Wars", "2")))
    }

    @Test fun duplicateEditionsRemainSeparateCandidates() {
        val a = entry(1, "Secret Wars")
        val b = entry(2, "Secret Wars")
        val snapshot = AtlasSnapshot(scope, 1, 1, listOf(a,b))
        assertEquals(2, ComicRunAtlas.candidates("Secret Wars #1 (2015)", snapshot, emptyMap()).size)
    }

    @Test fun explicitRemoteImportPreservesOrderAndRejectsConflictingSources() {
        val guide = ComicRunDiscovery.search("Doomwar").single()
        val remote = ComicRunRemote(1, "a".repeat(64))
        val state = ComicRunDiscovery.importGuide(ComicRunState(), guide,
            remoteAssignments = mapOf(guide.issues[0] to remote))
        assertEquals(remote, state.runs.single().slots.first().remote)
        assertTrue(state.runs.single().slots.drop(1).none { it.assigned })
        assertEquals(state, ComicRunRules.decode(ComicRunRules.encode(state)))
        assertTrue(runCatching { ComicRunDiscovery.importGuide(ComicRunState(), guide,
            mapOf(guide.issues[0] to "b".repeat(64)), mapOf(guide.issues[0] to remote)) }.isFailure)
    }
}
