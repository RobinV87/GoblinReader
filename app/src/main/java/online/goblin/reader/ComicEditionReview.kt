package online.goblin.reader

import java.math.BigDecimal
import java.util.Locale

/** Review suggestions only. Matching descriptive metadata is not evidence
 * of identical content, edition page order or logical identity. */
internal data class ComicEditionDescriptor(
    val source: String, val remote: Boolean, val issueId: String,
    val title: String, val series: String, val number: String,
    val year: Int?, val volume: Int?, val publisher: String, val pages: Int,
    val recorded: Boolean
) {
    val key get() = (if (remote) "remote:" else "local:") + source
}

internal data class ComicEditionSuggestion(val candidate: ComicEditionDescriptor, val reason: String)

internal object ComicEditionReview {
    private val yearPattern = Regex("""\((19\d{2}|20\d{2})\)""")
    private fun norm(value: String) = value.trim().replace(Regex("\\s+"), " ").lowercase(Locale.ROOT)
    private fun title(value: String) = norm(value.replace(Regex("""\.(cbz|cbr)$""", RegexOption.IGNORE_CASE), ""))
    private fun number(value: String): String {
        val raw = norm(value).removePrefix("#").trim()
        if (!raw.matches(Regex("""\d{1,8}(?:\.\d{1,8})?"""))) return raw
        return runCatching { BigDecimal(raw).stripTrailingZeros().toPlainString() }.getOrDefault(raw)
    }
    private fun conflicting(a: String, b: String) = a.isNotBlank() && b.isNotBlank() && a != b
    private fun <T> conflicting(a: T?, b: T?) = a != null && b != null && a != b

    fun recorded(issue: ComicHistoryIssue): List<ComicEditionDescriptor> = issue.editions.map { row ->
        val e = row.edition
        val m = e.metadata
        val guess = ComicShelfRules.infer(m.title)
        ComicEditionDescriptor(e.source, e.remote, issue.id, m.title.ifBlank { issue.title },
            m.series.ifBlank { guess?.series.orEmpty() },
            m.issueNumber.ifBlank { guess?.number?.toString().orEmpty() },
            m.year ?: yearPattern.find(m.title)?.groupValues?.get(1)?.toIntOrNull(),
            m.volume, m.publisher, e.edition.pageCount, true)
    }

    fun local(item: LibraryItem): ComicEditionDescriptor {
        val guess = ComicShelfRules.infer(item.title)
        return ComicEditionDescriptor(item.book.id, false, ComicEventIdentity.issueId(item.book.id, false),
            item.title, item.series, item.number?.toString().orEmpty(),
            yearPattern.find(item.title)?.groupValues?.get(1)?.toIntOrNull() ?: guess?.year?.toIntOrNull(),
            item.book.comicVolume, "", item.book.spine.size, false)
    }

    fun reason(a: ComicEditionDescriptor, b: ComicEditionDescriptor): String? {
        if (a.key == b.key || a.issueId == b.issueId) return null
        val sa = norm(a.series); val sb = norm(b.series)
        val na = number(a.number); val nb = number(b.number)
        if (conflicting(sa,sb) || conflicting(na,nb) || conflicting(a.year,b.year) ||
            conflicting(a.volume,b.volume) || conflicting(norm(a.publisher),norm(b.publisher))) return null
        if (title(a.title).isNotBlank() && title(a.title) == title(b.title)) return "Exact title"
        if (sa.isNotBlank() && na.isNotBlank() && sa == sb && na == nb) return "Series and issue number"
        return null
    }

    fun suggest(issue: ComicHistoryIssue, history: List<ComicHistoryIssue>,
                library: List<LibraryItem>): List<ComicEditionSuggestion> {
        val anchors = recorded(issue)
        val recorded = history.flatMap(::recorded)
        val knownKeys = recorded.map { it.key }.toSet()
        // Prefer richer recorded metadata over filename-derived metadata.
        val candidates = recorded + library.asSequence().filter { it.book.comic }
            .filter { "local:" + it.book.id !in knownKeys }.map(::local).toList()
        return candidates.asSequence().filter { it.issueId != issue.id }
            .mapNotNull { candidate ->
                val reasons = anchors.mapNotNull { reason(it, candidate) }
                if (reasons.isEmpty()) null else ComicEditionSuggestion(candidate,
                    if ("Exact title" in reasons) "Exact title" else reasons.first())
            }.sortedWith(compareBy<ComicEditionSuggestion> { it.reason != "Exact title" }
                .thenBy { norm(it.candidate.title) }.thenBy { it.candidate.key })
            .distinctBy { it.candidate.key }.take(50).toList()
    }
}
