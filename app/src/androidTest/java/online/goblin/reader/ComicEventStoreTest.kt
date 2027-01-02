package online.goblin.reader

import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.goblinengine.comic.ComicReadingSession
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import java.util.UUID

@RunWith(AndroidJUnit4::class)
class ComicEventStoreTest {
    @Test fun replayDoesNotDuplicateAndCompletionRequiresCoverage() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val name = "comic-test-" + UUID.randomUUID().toString() + ".db"
        val book = Publication("a".repeat(64), "Test issue", listOf("0", "1", "2"), comic = true)
        val edition = ComicEventIdentity.edition(book.id, true, 3)
        fun session(pages: List<Int>) = ComicReadingSession(
            UUID.randomUUID().toString(), edition, 100, 200, 80, pages)
        try {
            val store = ComicEventStore(context, name)
            try {
                val jump = session(listOf(0, 2))
                store.record(book, null, true, jump)
                store.record(book, null, true, jump)
                fun values(): Pair<Int, Int> = store.readableDatabase.rawQuery(
                    "SELECT count(*), coalesce(sum(completed), 0) FROM sessions", null
                ).use { cursor ->
                    assertTrue(cursor.moveToFirst())
                    cursor.getInt(0) to cursor.getInt(1)
                }
                assertEquals(1 to 0, values())
                store.record(book, null, true, session(listOf(1, 2)))
                assertEquals(2 to 1, values())
                assertTrue(runCatching {
                    store.record(book, null, true, jump.copy(viewedPages = listOf(1)))
                }.isFailure)
                assertEquals(2 to 1, values())
            } finally { store.close() }
        } finally { context.deleteDatabase(name) }
    }
}
