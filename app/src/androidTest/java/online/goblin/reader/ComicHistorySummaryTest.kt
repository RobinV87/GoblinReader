package online.goblin.reader

import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.goblinengine.comic.ComicReadingSession
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import java.util.UUID

@RunWith(AndroidJUnit4::class)
class ComicHistorySummaryTest {
    @Test fun aggregateCountsUniqueIssuesAndDoesNotDuplicateSessionReplay() {
        val ctx = InstrumentationRegistry.getInstrumentation().targetContext
        val name = "summary-" + UUID.randomUUID().toString() + ".db"
        val store = ComicEventStore(ctx, name)
        try {
            assertEquals(ComicHistorySummary(0,0,0,0), store.summary())
            val book = Publication("b".repeat(64), "Example", listOf("0","1"), comic = true)
            val edition = ComicEventIdentity.edition(book.id, true, 2)
            val row = ComicReadingSession(UUID.randomUUID().toString(), edition, 10, 20, 5, listOf(0,1))
            store.record(book, null, true, row)
            store.record(book, null, true, row)
            store.record(book, null, true, row.copy(id = UUID.randomUUID().toString()))
            assertEquals(ComicHistorySummary(2,4,1,1), store.summary())
        } finally { store.close(); ctx.deleteDatabase(name) }
    }
}
