package online.goblin.reader

import com.goblinengine.comic.ComicMetadata
import com.goblinengine.comic.ComicReadingSession
import org.junit.Assert.*
import org.junit.Test
import java.util.UUID

class ComicHistoryRulesTest {
    private fun edition(key: Char, online: Boolean, pages: Int, title: String): ComicBackupEdition {
        val source = key.toString().repeat(64)
        return ComicBackupEdition(ComicEventIdentity.edition(source, online, pages), source, online,
            ComicMetadata(title = title, series = "Example", issueNumber = "1", publisher = "Publisher"))
    }
    private fun event(e: ComicBackupEdition, end: Long, pages: List<Int>, complete: Boolean) =
        ComicBackupEvent(ComicReadingSession(UUID.randomUUID().toString(), e.edition, end-10, end, 5, pages, complete), complete)

    @Test fun explicitLinksGroupIssuesButNeverMixEditionCoverage() {
        val local = edition('a', false, 4, "Example #1")
        val remote = edition('b', true, 2, "Alternate title")
        val unseen = edition('c', false, 4, "Future issue")
        val snapshot = ComicHistorySnapshot(listOf(local,remote,unseen),
            listOf(event(local,20,listOf(0,1),false),event(local,30,listOf(1),false),
                event(remote,40,listOf(0,1),true)),
            listOf(ComicBackupLink(remote.source,local.source,1)))
        val rows = ComicHistoryRules.build(snapshot)
        val issue = rows.single()
        assertEquals(40L, issue.firstCompleted)
        assertEquals(5L, issue.pagesViewed)
        assertEquals(2, issue.editions.size)
        assertEquals(2, issue.editions.first().distinctPages)
        assertEquals(2, issue.editions.first().remainingUnobserved)
        assertNull(issue.editions.first().firstCompleted)
        assertEquals(0, issue.editions.last().remainingUnobserved)
        assertEquals(rows, ComicHistoryRules.filter(rows,"alternate title",ComicHistoryFilter.COMPLETE))
        assertTrue(ComicHistoryRules.filter(rows,"future issue",ComicHistoryFilter.ALL).isEmpty())
        assertTrue(ComicHistoryRules.filter(rows,"",ComicHistoryFilter.OTHER).isEmpty())
        assertEquals(2, ComicHistoryRules.build(snapshot.copy(links = emptyList())).size)
    }

    @Test fun exactSourceRunLookupDoesNotGuessByTitle() {
        val local = edition('a',false,2,"Same title")
        val remote = edition('b',true,2,"Same title")
        val run = ComicRun("run","Example",listOf(ComicRunSlot("slot","Same title",local.source)))
        assertEquals(listOf(run), ComicHistoryRules.runMatches(ComicRunState(listOf(run)),local))
        assertTrue(ComicHistoryRules.runMatches(ComicRunState(listOf(run)),remote).isEmpty())
        assertTrue(ComicHistoryRules.runMatches(ComicRunState(listOf(run.copy(deleted=true,slots=emptyList()))),local).isEmpty())
    }
}
