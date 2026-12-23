package online.goblin.reader

import java.text.Normalizer
import java.util.Locale

/**
 * Pure, offline search/context logic for the EPUB reader.
 *
 * Readium supplies the extracted text elements and locators in ReaderActivity.
 * Keeping the matching and spoiler-cutoff rules here makes the important part
 * unit-testable without Android, a WebView, or a network connection.
 */
internal data class IndexedTextElement(
    val ordinal: Int,
    val resourceIndex: Int,
    val href: String,
    val chapter: String,
    val text: String,
    val progression: Double? = null,
    val totalProgression: Double? = null,
    val cssSelector: String? = null,
)

/** Text after [elementOrdinal], or after [charLimit] inside it, is future text. */
internal data class ReadingCutoff(
    val elementOrdinal: Int,
    val charLimit: Int,
)

internal data class SearchOccurrence(
    val element: IndexedTextElement,
    val start: Int,
    val end: Int,
    val snippetBefore: String,
    val snippetMatch: String,
    val snippetAfter: String,
) {
    val snippet: String get() = snippetBefore + snippetMatch + snippetAfter
}

internal data class SearchOutcome(
    val totalCount: Int,
    val occurrences: List<SearchOccurrence>,
)

internal data class ContextSummary(
    val query: String,
    val totalCount: Int,
    val first: SearchOccurrence?,
    val latest: SearchOccurrence?,
    val passages: List<SearchOccurrence>,
    val chapterCounts: List<Pair<String, Int>>,
    val coOccurringTerms: List<Pair<String, Int>>,
    val possibleShorterForms: List<Pair<String, Int>>,
)

internal object ReaderSearch {
    fun hrefKey(href: String): String {
        val withoutFragment = href.substringBefore('#').substringBefore('?')
        val path = withoutFragment.substringAfter("://", withoutFragment)
            .substringAfter('/', withoutFragment)
        return runCatching { java.net.URLDecoder.decode(path, Charsets.UTF_8.name()) }
            .getOrDefault(path)
            .trimStart('/')
            .lowercase(Locale.ROOT)
    }

    /**
     * Resolve the current page/selection to an element-level cutoff.
     *
     * A selection is the strongest anchor: if the selected phrase occurs in
     * the current resource at or after the first visible element, the cutoff
     * is the end of that occurrence. Without a selection, the first visible
     * element is included and later elements are excluded.
     */
    fun resolveCutoff(
        elements: List<IndexedTextElement>,
        href: String,
        progression: Double?,
        totalProgression: Double?,
        cssSelector: String?,
        selectedText: String? = null,
    ): ReadingCutoff? {
        if (elements.isEmpty()) return null
        val key = hrefKey(href)
        val sameResource = elements.filter { hrefKey(it.href) == key }
        val base = when {
            cssSelector != null -> sameResource.firstOrNull { it.cssSelector == cssSelector }
            else -> null
        } ?: if (sameResource.isNotEmpty()) {
            if (progression == null) {
                sameResource.first()
            } else {
                sameResource.lastOrNull { (it.progression ?: 0.0) <= progression + 0.000_001 }
                    ?: sameResource.first()
            }
        } else if (totalProgression != null) {
            elements.lastOrNull { (it.totalProgression ?: 0.0) <= totalProgression + 0.000_001 }
                ?: elements.first()
        } else {
            elements.first()
        }

        val selected = selectedText?.trim()?.takeIf { it.isNotEmpty() }
        if (selected != null) {
            val candidates = elements.filter {
                it.ordinal >= base.ordinal && hrefKey(it.href) == hrefKey(base.href)
            }
            for (element in candidates) {
                val match = findInElement(element, selected, wholeWord = false, charLimit = element.text.length)
                    .firstOrNull()
                if (match != null) return ReadingCutoff(element.ordinal, match.end)
            }
        }
        return ReadingCutoff(base.ordinal, base.text.length)
    }

    fun search(
        elements: List<IndexedTextElement>,
        query: String,
        cutoff: ReadingCutoff?,
        wholeBook: Boolean,
        wholeWord: Boolean = true,
        limit: Int = 200,
    ): SearchOutcome {
        val cleanQuery = query.trim().replace(Regex("\\s+"), " ")
        if (cleanQuery.isEmpty()) return SearchOutcome(0, emptyList())
        var total = 0
        val kept = mutableListOf<SearchOccurrence>()
        for (element in elements.sortedBy { it.ordinal }) {
            val charLimit = charLimitFor(element, cutoff, wholeBook) ?: continue
            val found = findInElement(element, cleanQuery, wholeWord, charLimit)
            total += found.size
            if (kept.size < limit) kept += found.take(limit - kept.size)
        }
        return SearchOutcome(total, kept)
    }

    fun context(
        elements: List<IndexedTextElement>,
        query: String,
        cutoff: ReadingCutoff?,
    ): ContextSummary {
        val cleanQuery = query.trim().replace(Regex("\\s+"), " ")
        // Context is always spoiler-shielded in this version. There is no
        // whole-book context path to accidentally leak future evidence.
        val outcome = search(
            elements = elements,
            query = cleanQuery,
            cutoff = cutoff,
            wholeBook = false,
            wholeWord = true,
            limit = 10_000,
        )
        val occurrences = outcome.occurrences
        val chapterCounts = linkedMapOf<String, Int>()
        occurrences.forEach { occurrence ->
            val chapter = occurrence.element.chapter.ifBlank { "Untitled section" }
            chapterCounts[chapter] = (chapterCounts[chapter] ?: 0) + 1
        }
        return ContextSummary(
            query = cleanQuery,
            totalCount = outcome.totalCount,
            first = occurrences.firstOrNull(),
            latest = occurrences.lastOrNull(),
            passages = representativePassages(occurrences),
            chapterCounts = chapterCounts.entries.map { it.key to it.value },
            coOccurringTerms = coOccurringTerms(elements, occurrences, cleanQuery, cutoff),
            possibleShorterForms = possibleShorterForms(elements, cleanQuery, cutoff),
        )
    }

    private fun charLimitFor(
        element: IndexedTextElement,
        cutoff: ReadingCutoff?,
        wholeBook: Boolean,
    ): Int? {
        if (wholeBook) return element.text.length
        val shield = cutoff ?: return null
        return when {
            element.ordinal < shield.elementOrdinal -> element.text.length
            element.ordinal == shield.elementOrdinal -> shield.charLimit.coerceIn(0, element.text.length)
            else -> null
        }
    }

    private fun representativePassages(occurrences: List<SearchOccurrence>): List<SearchOccurrence> {
        if (occurrences.size <= 5) return occurrences
        val indexes = linkedSetOf(
            0,
            occurrences.lastIndex / 4,
            occurrences.lastIndex / 2,
            occurrences.lastIndex * 3 / 4,
            occurrences.lastIndex,
        )
        return indexes.map { occurrences[it] }
    }

    private fun possibleShorterForms(
        elements: List<IndexedTextElement>,
        query: String,
        cutoff: ReadingCutoff?,
    ): List<Pair<String, Int>> {
        val tokens = query.split(Regex("\\s+"))
            .map { it.trim('\'', '’', '"', '“', '”', ',', '.', ';', ':', '(', ')', '[', ']') }
            .filter { it.length > 2 && it.firstOrNull()?.isUpperCase() == true }
            .distinctBy { normalize(it).text }
        if (tokens.size < 2) return emptyList()
        return tokens.mapNotNull { token ->
            val count = search(elements, token, cutoff, wholeBook = false, wholeWord = true, limit = 0).totalCount
            if (count > 0) token to count else null
        }
    }

    private fun coOccurringTerms(
        elements: List<IndexedTextElement>,
        occurrences: List<SearchOccurrence>,
        query: String,
        cutoff: ReadingCutoff?,
    ): List<Pair<String, Int>> {
        if (occurrences.isEmpty()) return emptyList()
        val queryNormalized = normalize(query).text
        val queryTokens = queryNormalized.split(' ').filter { it.isNotBlank() }.toSet()
        val elementByOrdinal = elements.associateBy { it.ordinal }
        val counts = linkedMapOf<String, Int>()
        val displayByNormalized = mutableMapOf<String, String>()
        val pattern = Regex(
            "\\b\\p{Lu}[\\p{L}'’-]*(?:\\s+(?:\\p{Lu}[\\p{L}'’-]*|of|the|de|van|von|der|den|ten|ter))*\\b",
        )
        val stopWords = setOf(
            "the", "a", "an", "and", "but", "if", "when", "then", "chapter", "part", "book",
            "i", "he", "she", "they", "it", "we", "you", "his", "her", "their", "this", "that",
        )

        occurrences.map { it.element.ordinal }.distinct().forEach { ordinal ->
            val element = elementByOrdinal[ordinal] ?: return@forEach
            val limit = charLimitFor(element, cutoff, wholeBook = false) ?: return@forEach
            val visibleText = element.text.substring(0, limit)
            val seenInElement = mutableSetOf<String>()
            pattern.findAll(visibleText).forEach { match ->
                var term = match.value.trim()
                // Do not let a trailing connector become part of a name.
                term = term.replace(Regex("\\s+(of|the|de|van|von|der|den|ten|ter)$", RegexOption.IGNORE_CASE), "")
                val normalized = normalize(term).text
                if (normalized.length < 3 || normalized in stopWords) return@forEach
                if (normalized == queryNormalized || normalized in queryTokens) return@forEach
                if (queryNormalized.contains(normalized) || normalized.contains(queryNormalized)) return@forEach
                if (!seenInElement.add(normalized)) return@forEach
                displayByNormalized.putIfAbsent(normalized, term)
                counts[normalized] = (counts[normalized] ?: 0) + 1
            }
        }
        val repeated = counts.filterValues { it >= 2 }
        val source = if (repeated.isNotEmpty()) repeated else counts
        return source.entries
            .sortedWith(compareByDescending<Map.Entry<String, Int>> { it.value }.thenBy { it.key })
            .take(8)
            .map { (displayByNormalized[it.key] ?: it.key) to it.value }
    }

    private fun findInElement(
        element: IndexedTextElement,
        query: String,
        wholeWord: Boolean,
        charLimit: Int,
    ): List<SearchOccurrence> {
        val limit = charLimit.coerceIn(0, element.text.length)
        if (limit == 0) return emptyList()
        val normalizedText = normalize(element.text.substring(0, limit))
        val normalizedQuery = normalize(query).text.trim()
        if (normalizedQuery.isEmpty()) return emptyList()

        val results = mutableListOf<SearchOccurrence>()
        var searchFrom = 0
        while (searchFrom <= normalizedText.text.length - normalizedQuery.length) {
            val found = normalizedText.text.indexOf(normalizedQuery, searchFrom)
            if (found < 0) break
            val originalStart = normalizedText.originalIndex(found)
            var originalEnd = normalizedText.originalEnd(found + normalizedQuery.length)
            if (!wholeWord || isWholeWord(element.text, originalStart, originalEnd)) {
                originalEnd = possessiveEnd(element.text, originalEnd)
                if (originalEnd <= limit) {
                    results += occurrence(element, originalStart, originalEnd, limit)
                }
            }
            searchFrom = found + maxOf(1, normalizedQuery.length)
        }
        return results
    }

    private fun occurrence(
        element: IndexedTextElement,
        start: Int,
        end: Int,
        charLimit: Int,
    ): SearchOccurrence {
        val beforeStart = maxOf(0, start - 90)
        val afterEnd = minOf(charLimit, end + 90)
        val before = element.text.substring(beforeStart, start).replace(Regex("\\s+"), " ")
        val after = element.text.substring(end, afterEnd).replace(Regex("\\s+"), " ")
        return SearchOccurrence(
            element = element,
            start = start,
            end = end,
            snippetBefore = (if (beforeStart > 0) "…" else "") + before.trimStart(),
            snippetMatch = element.text.substring(start, end),
            snippetAfter = after.trimEnd() + (if (afterEnd < charLimit) "…" else ""),
        )
    }

    private fun isWholeWord(text: String, start: Int, end: Int): Boolean {
        val beforeOk = start == 0 || !text[start - 1].isLetterOrDigit()
        val afterOk = end >= text.length || !text[end].isLetterOrDigit()
        return beforeOk && afterOk
    }

    private fun possessiveEnd(text: String, end: Int): Int {
        if (end + 1 < text.length && (text[end] == '\'' || text[end] == '’') &&
            (text[end + 1] == 's' || text[end + 1] == 'S') &&
            (end + 2 >= text.length || !text[end + 2].isLetterOrDigit())
        ) {
            return end + 2
        }
        return end
    }

    private data class NormalizedText(
        val text: String,
        val originalIndexes: List<Int>,
        val originalLength: Int,
    ) {
        fun originalIndex(normalizedIndex: Int): Int =
            originalIndexes.getOrElse(normalizedIndex) { originalLength }

        fun originalEnd(normalizedEnd: Int): Int =
            if (normalizedEnd <= 0) 0 else originalIndexes.getOrElse(normalizedEnd - 1) { originalLength - 1 } + 1
    }

    private fun normalize(value: String): NormalizedText {
        val output = StringBuilder()
        val indexes = mutableListOf<Int>()
        value.forEachIndexed { index, char ->
            val replacement = when (char) {
                'ß' -> "ss"
                'æ', 'Æ' -> "ae"
                'œ', 'Œ' -> "oe"
                'ø', 'Ø' -> "o"
                'đ', 'Đ' -> "d"
                'ł', 'Ł' -> "l"
                else -> Normalizer.normalize(char.toString(), Normalizer.Form.NFD)
                    .replace(Regex("\\p{Mn}+"), "")
                    .lowercase(Locale.ROOT)
            }
            replacement.forEach { normalizedChar ->
                output.append(normalizedChar)
                indexes += index
            }
        }
        return NormalizedText(output.toString(), indexes, value.length)
    }
}
