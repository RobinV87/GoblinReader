package online.goblin.reader

/** A factual view of recorded activity only. No synopsis, character list,
 * future issues, archive text, or remote wiki lookup. */
internal data class ComicHistoryEdition(
    val edition: ComicBackupEdition, val sessions: Int, val pagesViewed: Long,
    val distinctPages: Int, val lastRead: Long, val firstCompleted: Long?
) {
    val remainingUnobserved get() = edition.edition.pageCount - distinctPages
}
internal data class ComicHistoryIssue(
    val id: String, val title: String, val series: String, val number: String,
    val publisher: String, val year: Int?, val editions: List<ComicHistoryEdition>
) {
    val firstCompleted get() = editions.mapNotNull { it.firstCompleted }.minOrNull()
    val lastRead get() = editions.maxOf { it.lastRead }
    val sessions get() = editions.sumOf { it.sessions }
    val pagesViewed get() = editions.sumOf { it.pagesViewed }
}
internal enum class ComicHistoryFilter(val label: String) {
    ALL("All"), COMPLETE("Completed"), OTHER("Not recorded complete")
}
internal object ComicHistoryRules {
    fun build(snapshot: ComicHistorySnapshot): List<ComicHistoryIssue> {
        val byEdition = snapshot.editions.associateBy { it.edition.id }
        val links = snapshot.links.mapNotNull { link ->
            link.local?.let { link.remote to ComicEventIdentity.issueId(it, false) }
        }.toMap()
        val records = snapshot.sessions.groupBy { it.session.edition.id }.map { (id, rows) ->
            val edition = byEdition.getValue(id)
            val coverage = hashSetOf<Int>()
            rows.forEach { coverage.addAll(it.session.viewedPages) }
            ComicHistoryEdition(edition, rows.size, rows.sumOf { it.session.viewedPages.size.toLong() },
                coverage.size, rows.maxOf { it.session.endedAtMillis },
                rows.filter { it.completed }.minOfOrNull { it.session.endedAtMillis })
        }
        return records.groupBy { row ->
            val e = row.edition
            if (e.remote) links[e.source] ?: e.edition.issueId else e.edition.issueId
        }.map { (id, copies) ->
            val ordered = copies.sortedWith(compareBy<ComicHistoryEdition> { it.edition.remote }
                .thenByDescending { it.lastRead }.thenBy { it.edition.edition.id })
            val metadata = ordered.map { it.edition.metadata }
            val series = metadata.firstOrNull { it.series.isNotBlank() }?.series.orEmpty()
            val number = metadata.firstOrNull { it.issueNumber.isNotBlank() }?.issueNumber.orEmpty()
            val title = metadata.firstOrNull { it.title.isNotBlank() }?.title
                ?: listOf(series, number.takeIf { it.isNotBlank() }?.let { "#$it" }.orEmpty())
                    .filter { it.isNotBlank() }.joinToString(" ").ifBlank { "Untitled recorded comic" }
            ComicHistoryIssue(id, title, series, number,
                metadata.firstOrNull { it.publisher.isNotBlank() }?.publisher.orEmpty(),
                metadata.firstNotNullOfOrNull { it.year }, ordered)
        }.sortedWith(compareByDescending<ComicHistoryIssue> { it.lastRead }.thenBy { it.id })
    }

    fun filter(rows: List<ComicHistoryIssue>, query: String, filter: ComicHistoryFilter): List<ComicHistoryIssue> {
        val terms = query.trim().take(200).split(Regex("\\s+")).filter { it.isNotBlank() }
        return rows.filter { row ->
            (when (filter) {
                ComicHistoryFilter.ALL -> true
                ComicHistoryFilter.COMPLETE -> row.firstCompleted != null
                ComicHistoryFilter.OTHER -> row.firstCompleted == null
            }) && terms.all { term ->
                (listOf(row.title, row.series, row.number, "#${row.number}", row.publisher, row.year?.toString().orEmpty()) +
                    row.editions.flatMap { listOf(it.edition.metadata.title, it.edition.metadata.series, it.edition.metadata.issueNumber) })
                    .any { it.contains(term, ignoreCase = true) }
            }
        }
    }

    /** Source keys are exact, not fuzzy title matches. Return all associated runs,
     * so a comic shared by multiple reading orders is never silently routed. */
    fun runMatches(state: ComicRunState, edition: ComicBackupEdition): List<ComicRun> {
        val key = (if (edition.remote) "remote:" else "local:") + edition.source
        return ComicRunRules.active(state).filter { run -> run.slots.any {
            it.sourceKey == key || (edition.remote && it.remote?.sourceId == edition.source)
        } }
    }
}
