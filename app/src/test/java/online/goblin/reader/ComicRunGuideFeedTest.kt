package online.goblin.reader

import org.junit.Assert.*
import org.junit.Test

class ComicRunGuideFeedTest {
    private val raw = """{"version":1,"guides":[{"title":"Civil War","characters":["Iron Man"],"publisher":"Marvel","kind":"Event","note":"Main event","issues":["Civil War #1 (2006)","Civil War #2 (2006)"]}]}"""
    @Test fun onlineGuidesAreSearchableAndImportable() {
        val guides = ComicRunGuideFeed.decode(raw.toByteArray())
        val guide = ComicRunDiscovery.search("Civil War", guides).single()
        assertEquals(guide.issues, ComicRunDiscovery.importGuide(ComicRunState(),guide).runs.single().slots.map { it.label })
    }
    @Test fun rejectsUnknownSchemaAndInvalidIssues() {
        assertTrue(runCatching { ComicRunGuideFeed.decode(raw.replace("\"version\":1","\"version\":2").toByteArray()) }.isFailure)
        assertTrue(runCatching { ComicRunGuideFeed.decode(raw.replace("Civil War #1 (2006)","not an issue").toByteArray()) }.isFailure)
        assertTrue(runCatching { ComicRunGuideFeed.decode(ByteArray(300000)) }.isFailure)
    }
}
