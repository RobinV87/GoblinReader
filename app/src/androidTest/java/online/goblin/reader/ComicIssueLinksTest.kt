package online.goblin.reader

import android.database.sqlite.SQLiteDatabase
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.goblinengine.comic.ComicReadingSession
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import java.util.UUID

@RunWith(AndroidJUnit4::class)
class ComicIssueLinksTest {
    private fun book(id: String, count: Int) = Publication(id, "Same issue", List(count) { it.toString() }, comic = true)
    private fun event(book: Publication, remote: Boolean) = ComicReadingSession(
        UUID.randomUUID().toString(), ComicEventIdentity.edition(book.id, remote, book.spine.size),
        10, 20, 5, book.spine.indices.toList())

    @Test fun linkingAndUnlinkingPreserveEventsAndEditionCoverage() {
        val ctx = InstrumentationRegistry.getInstrumentation().targetContext
        val name = "links-" + UUID.randomUUID().toString() + ".db"
        val local = book("a".repeat(64), 3)
        val remote = book("b".repeat(64), 2)
        try {
            val store = ComicEventStore(ctx, name)
            try {
                store.record(local, null, false, event(local, false))
                store.record(remote, null, true, event(remote, true))
                assertEquals(ComicHistorySummary(2, 5, 2, 2), store.summary())
                store.setIssueLink(remote.id, local.id)
                store.setIssueLink(remote.id, local.id)
                assertEquals(local.id, store.linkedLocal(remote.id))
                assertEquals(ComicHistorySummary(2, 5, 1, 1), store.summary())
                assertTrue(runCatching { store.setIssueLink(remote.id, "../file") }.isFailure)
            } finally { store.close() }
            val reopened = ComicEventStore(ctx, name)
            try {
                assertEquals(local.id, reopened.linkedLocal(remote.id))
                assertEquals(ComicHistorySummary(2, 5, 1, 1), reopened.summary())
                reopened.setIssueLink(remote.id, null)
                assertNull(reopened.linkedLocal(remote.id))
                assertEquals(ComicHistorySummary(2, 5, 2, 2), reopened.summary())
            } finally { reopened.close() }
        } finally { ctx.deleteDatabase(name) }
    }

    @Test fun versionOneDatabaseMigratesWithoutLosingReadingHistory() {
        val ctx = InstrumentationRegistry.getInstrumentation().targetContext
        val name = "links-migration-" + UUID.randomUUID().toString() + ".db"
        val local = book("c".repeat(64), 2)
        val row = event(local, false)
        val e = row.edition
        try {
            val db = SQLiteDatabase.openOrCreateDatabase(ctx.getDatabasePath(name), null)
            try {
                db.execSQL("CREATE TABLE editions (id TEXT PRIMARY KEY NOT NULL, issue_id TEXT NOT NULL, source_id TEXT NOT NULL, remote INTEGER NOT NULL, pages INTEGER NOT NULL, metadata TEXT NOT NULL)")
                db.execSQL("CREATE TABLE sessions (id TEXT PRIMARY KEY NOT NULL, edition_id TEXT NOT NULL REFERENCES editions(id), started INTEGER NOT NULL, ended INTEGER NOT NULL, active INTEGER NOT NULL, viewed TEXT NOT NULL, completed INTEGER NOT NULL)")
                db.execSQL("CREATE INDEX comic_sessions_edition ON sessions(edition_id)")
                db.execSQL("INSERT INTO editions VALUES (?,?,?,?,?,?)", arrayOf<Any>(e.id,e.issueId,local.id,0,2,"{}"))
                db.execSQL("INSERT INTO sessions VALUES (?,?,?,?,?,?,?)", arrayOf<Any>(row.id,e.id,10,20,5,"[0,1]",1))
                db.version = 1
            } finally { db.close() }
            val store = ComicEventStore(ctx, name)
            try {
                assertEquals(ComicHistorySummary(1,2,1,1), store.summary())
                assertEquals(2, store.readableDatabase.version)
                store.setIssueLink("d".repeat(64), local.id)
                assertEquals(local.id, store.linkedLocal("d".repeat(64)))
                assertEquals(ComicHistorySummary(1,2,1,1), store.summary())
            } finally { store.close() }
        } finally { ctx.deleteDatabase(name) }
    }
}
