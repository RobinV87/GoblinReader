package online.goblin.reader

import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.goblinengine.comic.ComicReadingSession
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import java.util.UUID

@RunWith(AndroidJUnit4::class)
class ComicHistoryBackupTest {
    @Test fun roundTripReplayAndUnlinkPreserveEvents() {
        val ctx = InstrumentationRegistry.getInstrumentation().targetContext
        val a = "history-a-" + UUID.randomUUID().toString() + ".db"
        val b = "history-b-" + UUID.randomUUID().toString() + ".db"
        val source = ComicEventStore(ctx, a)
        val target = ComicEventStore(ctx, b)
        try {
            val local = Publication("a".repeat(64), "Example", listOf("0","1"), comic = true)
            val remote = Publication("b".repeat(64), "Example", listOf("0","1"), comic = true)
            fun row(book: Publication, online: Boolean) = ComicReadingSession(UUID.randomUUID().toString(),
                ComicEventIdentity.edition(book.id, online, 2), 10, 20, 5, listOf(0,1))
            source.record(local, null, false, row(local, false))
            source.record(remote, null, true, row(remote, true))
            source.setIssueLink(remote.id, local.id)
            val backup = ComicHistoryBackup.decode(source.exportHistory())
            // Ordinary downstream restore errors must roll back staged comic rows.
            assertTrue(runCatching {
                target.restoreHistory(backup) { error("Simulated downstream failure") }
            }.isFailure)
            assertEquals(ComicHistorySummary(0,0,0,0), target.summary())
            assertNull(target.linkedLocal(remote.id))
            target.restoreHistory(backup)
            target.restoreHistory(backup)
            assertEquals(ComicHistorySummary(2,4,1,1), target.summary())
            source.setIssueLink(remote.id, null)
            target.restoreHistory(ComicHistoryBackup.decode(source.exportHistory()))
            target.restoreHistory(backup)
            assertNull(target.linkedLocal(remote.id))
            assertEquals(ComicHistorySummary(2,4,2,2), target.summary())

            val original = target.exportHistory()
            val event = backup.sessions.first()
            val conflict = backup.copy(sessions = listOf(event.copy(session = event.session.copy(activeMillis = 4))))
            assertTrue(runCatching { target.restoreHistory(conflict) }.isFailure)
            assertEquals(original, target.exportHistory())
        } finally {
            source.close(); target.close()
            ctx.deleteDatabase(a); ctx.deleteDatabase(b)
        }
    }

    @Test fun malformedAndDuplicateInputIsRejected() {
        val empty = ComicHistorySnapshot(emptyList(), emptyList(), emptyList())
        val raw = ComicHistoryBackup.encode(empty)
        assertEquals(empty, ComicHistoryBackup.decode(raw))
        assertTrue(runCatching { ComicHistoryBackup.decode(raw.replace("\"version\":1", "\"version\":2")) }.isFailure)
        assertTrue(runCatching { ComicHistoryBackup.decode(raw.replace("\"version\":1", "\"version\":1,\"version\":1")) }.isFailure)
        val link = ComicBackupLink("a".repeat(64), null, 2)
        assertTrue(runCatching { ComicHistoryBackup.decode(ComicHistoryBackup.encode(empty.copy(links = listOf(link, link)))) }.isFailure)
        assertTrue(runCatching { ComicHistoryBackup.decode(ComicHistoryBackup.encode(empty.copy(links = listOf(link.copy(remote = "../file"))))) }.isFailure)
    }
}
