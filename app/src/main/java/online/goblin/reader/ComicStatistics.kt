package online.goblin.reader

import java.time.Instant
import java.time.LocalDate
import java.time.YearMonth
import java.time.ZoneId
import java.util.Locale

internal enum class ComicStatsPeriod(val label: String) {
    WEEK("7 days"), MONTH("30 days"), YEAR("This year"), ALL("All time")
}

internal data class ComicActivityBucket(val label: String, val pages: Long, val completed: Int)
internal data class ComicStatsGroup(val name: String, val issues: Int, val completed: Int, val pages: Long)
internal data class ComicStatsReport(
    val pages: Long, val sessions: Int, val activeIssues: Int, val completedIssues: Int,
    val activeDays: Int, val uniqueEditionPages: Long, val buckets: List<ComicActivityBucket>,
    val series: List<ComicStatsGroup>, val publishers: List<ComicStatsGroup>, val characters: List<ComicStatsGroup>,
    val limitedYears: Boolean
)

internal object ComicStatistics {
    /** Date attribution uses the session end in the current device time zone.
     * A completed logical issue is counted once, at its earliest recorded
     * completion across its currently linked editions. Pages count once per
     * session, with rereads included; coverage never mixes edition indexes. */
    fun report(snapshot: ComicHistorySnapshot, period: ComicStatsPeriod,
               today: LocalDate, zone: ZoneId): ComicStatsReport {
        val editions = snapshot.editions.associateBy { it.edition.id }
        val links = snapshot.links.mapNotNull { row ->
            row.local?.let { row.remote to ComicEventIdentity.issueId(it, false) }
        }.toMap()
        fun issue(row: ComicBackupEdition): String =
            if (row.remote) links[row.source] ?: row.edition.issueId else row.edition.issueId
        val groups = snapshot.editions.groupBy(::issue)
        data class Activity(val row: ComicBackupEvent, val issue: String, val day: LocalDate)
        val all = snapshot.sessions.map { row ->
            val edition = editions.getValue(row.session.edition.id)
            Activity(row, issue(edition), Instant.ofEpochMilli(row.session.endedAtMillis).atZone(zone).toLocalDate())
        }.filter { !it.day.isAfter(today) }
        val firstCompletion = all.filter { it.row.completed }.groupBy { it.issue }
            .mapValues { (_, rows) -> rows.minOf { it.day } }
        val start = when (period) {
            ComicStatsPeriod.WEEK -> today.minusDays(6)
            ComicStatsPeriod.MONTH -> today.minusDays(29)
            ComicStatsPeriod.YEAR -> today.withDayOfYear(1)
            ComicStatsPeriod.ALL -> LocalDate.MIN
        }
        val selected = all.filter { !it.day.isBefore(start) }
        val completed = firstCompletion.filterValues { !it.isBefore(start) }.keys
        val byIssue = selected.groupBy { it.issue }
        val totalPages = selected.sumOf { it.row.session.viewedPages.size.toLong() }
        val coverage = selected.groupBy { it.row.session.edition.id }.values.sumOf { rows ->
            rows.flatMap { it.row.session.viewedPages }.toSet().size.toLong()
        }
        fun groupByLabel(labels: (String) -> List<String>): List<ComicStatsGroup> {
            data class Acc(val name: String, var issues: Int = 0, var completed: Int = 0, var pages: Long = 0)
            val result = linkedMapOf<String, Acc>()
            for ((id, activity) in byIssue) {
                val pages = activity.sumOf { it.row.session.viewedPages.size.toLong() }
                val names = labels(id).filter { it.isNotBlank() }.distinctBy { it.lowercase(Locale.ROOT) }
                for (name in names) {
                    val key = name.lowercase(Locale.ROOT)
                    val acc = result.getOrPut(key) { Acc(name) }
                    acc.issues++
                    if (id in completed) acc.completed++
                    acc.pages += pages
                }
            }
            return result.values.sortedWith(compareByDescending<Acc> { it.completed }
                .thenByDescending { it.pages }.thenBy { it.name.lowercase(Locale.ROOT) })
                .map { ComicStatsGroup(it.name, it.issues, it.completed, it.pages) }
        }
        // Prefer a local edition's known metadata, then a stable edition ID;
        // never infer publisher/characters from titles or invent missing data.
        fun metadata(id: String) = groups[id].orEmpty()
            .sortedWith(compareBy<ComicBackupEdition> { it.remote }.thenBy { it.edition.id })
            .map { it.metadata }
        val series = groupByLabel { id -> listOf(metadata(id).firstOrNull { it.series.isNotBlank() }?.series ?: "Unknown series") }
        val publishers = groupByLabel { id -> listOf(metadata(id).firstOrNull { it.publisher.isNotBlank() }?.publisher ?: "Unknown publisher") }
        val characters = groupByLabel { id ->
            metadata(id).firstOrNull { it.characters.isNotEmpty() }?.characters ?: emptyList()
        }
        val pagesByDay = selected.groupBy { it.day }.mapValues { (_, rows) ->
            rows.sumOf { it.row.session.viewedPages.size.toLong() }
        }
        val completedByDay = firstCompletion.filterKeys { it in completed }.values.groupingBy { it }.eachCount()
        val buckets: List<ComicActivityBucket>
        var limitedYears = false
        when (period) {
            ComicStatsPeriod.WEEK, ComicStatsPeriod.MONTH -> {
                val count = if (period == ComicStatsPeriod.WEEK) 7 else 30
                buckets = (0 until count).map { offset ->
                    val day = start.plusDays(offset.toLong())
                    ComicActivityBucket(day.toString(), pagesByDay[day] ?: 0L, completedByDay[day] ?: 0)
                }
            }
            ComicStatsPeriod.YEAR -> {
                val monthPages = pagesByDay.entries.groupBy { YearMonth.from(it.key) }
                    .mapValues { (_, rows) -> rows.sumOf { it.value } }
                val monthCompleted = completedByDay.entries.groupBy { YearMonth.from(it.key) }
                    .mapValues { (_, rows) -> rows.sumOf { it.value } }
                buckets = (1..today.monthValue).map { month ->
                    val key = YearMonth.of(today.year, month)
                    ComicActivityBucket(key.toString(), monthPages[key] ?: 0L, monthCompleted[key] ?: 0)
                }
            }
            ComicStatsPeriod.ALL -> {
                val yearPages = pagesByDay.entries.groupBy { it.key.year }.mapValues { (_, rows) -> rows.sumOf { it.value } }
                val yearCompleted = completedByDay.entries.groupBy { it.key.year }.mapValues { (_, rows) -> rows.sumOf { it.value } }
                val years = (yearPages.keys + yearCompleted.keys).sorted()
                limitedYears = years.size > 12
                buckets = years.takeLast(12).map { year ->
                    ComicActivityBucket(year.toString(), yearPages[year] ?: 0L, yearCompleted[year] ?: 0)
                }
            }
        }
        return ComicStatsReport(totalPages, selected.size, byIssue.size, completed.size, pagesByDay.size,
            coverage, buckets, series, publishers, characters, limitedYears)
    }
}
