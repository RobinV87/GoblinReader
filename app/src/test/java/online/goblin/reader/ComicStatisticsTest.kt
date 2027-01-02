package online.goblin.reader

import com.goblinengine.comic.ComicMetadata
import com.goblinengine.comic.ComicReadingSession
import org.junit.Assert.*
import org.junit.Test
import java.time.LocalDate
import java.time.ZoneOffset
import java.util.UUID

class ComicStatisticsTest {
    private val today = LocalDate.of(2027,1,2)
    private val zone = ZoneOffset.UTC
    private fun edition(key: Char, remote: Boolean, pages: Int, series: String = ""): ComicBackupEdition {
        val source = key.toString().repeat(64)
        return ComicBackupEdition(ComicEventIdentity.edition(source, remote, pages), source, remote,
            ComicMetadata(series = series, publisher = if (remote) "" else "Marvel", characters = if (remote) emptyList() else listOf("Doom")))
    }
    private fun event(e: ComicBackupEdition, day: LocalDate, pages: List<Int>, complete: Boolean): ComicBackupEvent {
        val end = day.atStartOfDay().toInstant(zone).toEpochMilli() + 1000
        return ComicBackupEvent(ComicReadingSession(UUID.randomUUID().toString(), e.edition, end-1000, end, 900, pages, complete), complete)
    }

    @Test fun linkedIssueCompletesOnceAcrossPeriodsButRereadsCountAsActivity() {
        val local = edition('a', false, 3, "Books of Doom")
        val remote = edition('b', true, 2, "Books of Doom")
        val rows = listOf(event(local, today.minusDays(20), listOf(0,1,2), true),
            event(remote, today, listOf(0,1), true),
            event(remote, today, listOf(0,1), true))
        val snapshot = ComicHistorySnapshot(listOf(local,remote), rows, listOf(ComicBackupLink(remote.source,local.source,1)))
        val week = ComicStatistics.report(snapshot, ComicStatsPeriod.WEEK, today, zone)
        assertEquals(4L, week.pages)
        assertEquals(2L, week.uniqueEditionPages)
        assertEquals(1, week.activeIssues)
        assertEquals(0, week.completedIssues)
        assertEquals(1, week.activeDays)
        assertEquals("Marvel", week.publishers.single().name)
        assertEquals("Doom", week.characters.single().name)
        val all = ComicStatistics.report(snapshot, ComicStatsPeriod.ALL, today, zone)
        assertEquals(7L, all.pages)
        assertEquals(5L, all.uniqueEditionPages)
        assertEquals(1, all.completedIssues)
        assertEquals(1, all.buckets.sumOf { it.completed })
        assertEquals(1, all.series.single().issues)
        assertEquals(2, all.buckets.size)
        val unlinked = ComicStatistics.report(snapshot.copy(links = emptyList()), ComicStatsPeriod.ALL, today, zone)
        assertEquals(2, unlinked.completedIssues)
        assertEquals(7L, unlinked.pages)
    }

    @Test fun emptyHistoryAndFutureEventsAreHandledWithoutInventedCompletion() {
        val e = edition('c', false, 4)
        val future = event(e, today.plusDays(1), listOf(0), false)
        val now = event(e, today, listOf(3), false)
        val snapshot = ComicHistorySnapshot(listOf(e), listOf(future,now), emptyList())
        val result = ComicStatistics.report(snapshot, ComicStatsPeriod.YEAR, today, zone)
        assertEquals(1L, result.pages)
        assertEquals(0, result.completedIssues)
        assertEquals(1, result.buckets.size)
        assertEquals("Unknown series", result.series.single().name)
        val empty = ComicStatistics.report(ComicHistorySnapshot(emptyList(),emptyList(),emptyList()), ComicStatsPeriod.MONTH,today,zone)
        assertEquals(0, empty.sessions)
        assertEquals(30, empty.buckets.size)
        assertEquals(0L, empty.pages)
    }
}
