package online.goblin.reader

import java.text.Normalizer
import java.util.Locale
import kotlin.math.abs
import kotlin.math.min

/**
 * Pure, offline search/context logic for the EPUB reader.
 *
 * Readium supplies extracted text and locators in ReaderActivity. Keeping
 * matching, premise classification and spoiler-cutoff rules here makes the
 * important behaviour unit-testable without Android, a WebView or a network.
 */
internal enum class MatchKind(val label: String, val rank: Int) {
    EXACT("Exact", 0),
    POSSESSIVE("Possessive", 1),
    VARIANT("Spelling variant", 2),
    ALIAS("Alias / abbreviation", 3),
    PARTIAL("Partial", 4),
    FUZZY("Similar spelling", 5),
}

internal enum class ContextLayer {
    PREMISE_SAFE,
    BOOK_SO_FAR,
    GENERAL_BACKGROUND,
    WHOLE_BOOK,
}

internal data class IndexedTextElement(
    val ordinal: Int,
    val resourceIndex: Int,
    val href: String,
    val chapter: String,
    val text: String,
    val progression: Double? = null,
    val totalProgression: Double? = null,
    val cssSelector: String? = null,
    val role: String = "body",
    val resourceTitle: String = "",
    val rels: Set<String> = emptySet(),
    val sectionTitle: String = "",
    val sceneIndex: Int = 0,
    val headingKind: String = "OTHER",
)

/** Text after [elementOrdinal], or after [charLimit] inside it, is future text. */
internal data class ReadingCutoff(
    val elementOrdinal: Int,
    val charLimit: Int,
    val chapter: String = "",
    val totalProgression: Double? = null,
    val diagnostic: String = "",
) {
    val label: String
        get() {
            val where = chapter.ifBlank { "current section" }
            val percent = totalProgression?.let { " · ${(it.coerceIn(0.0, 1.0) * 100).toInt()}% through book" }.orEmpty()
            return "$where$percent"
        }
}

internal data class SearchOccurrence(
    val element: IndexedTextElement,
    val start: Int,
    val end: Int,
    val snippetBefore: String,
    val snippetMatch: String,
    val snippetAfter: String,
    val matchKind: MatchKind = MatchKind.EXACT,
    val matchedTerm: String = snippetMatch,
) {
    val snippet: String get() = snippetBefore + snippetMatch + snippetAfter
}

internal data class SearchOutcome(
    val totalCount: Int,
    val occurrences: List<SearchOccurrence>,
    val aliases: List<String> = emptyList(),
    val matchBreakdown: List<Pair<MatchKind, Int>> = emptyList(),
)

internal data class SearchOptions(
    val includePartial: Boolean = false,
    val includeFuzzy: Boolean = false,
    val includeAliases: Boolean = true,
    /** Recovery matches are only added when no stronger match exists. */
    val recoveryOnlyWhenNoStrongMatch: Boolean = true,
)

internal enum class PremiseSourceType(val label: String) {
    METADATA_DESCRIPTION("Book description / blurb metadata"),
    METADATA_SUBTITLE("Subtitle metadata"),
    METADATA_SUBJECTS("Subject metadata"),
    METADATA_SERIES("Series metadata"),
    METADATA_TITLE_AUTHOR("Title / author metadata"),
    FRONT_MATTER("Front matter"),
    DRAMATIS_PERSONAE("Dramatis personae (front matter)"),
    FRONT_GLOSSARY("Glossary (front matter)"),
    REFERENCE("Premise reference"),
}

internal data class PremiseSource(
    val type: PremiseSourceType,
    val label: String,
    val text: String,
    val elementOrdinal: Int? = null,
    val href: String = "",
    val resourceIndex: Int = -1,
)

internal data class PremiseEvidence(
    val source: PremiseSource,
    val occurrence: SearchOccurrence,
    val sentence: String,
    val identityHint: String?,
)

internal data class ResourceDescriptor(
    val index: Int,
    val href: String,
    val title: String = "",
    val rels: Set<String> = emptySet(),
    val chapter: String = "",
)

/**
 * Reserved for a future offline knowledge pack / local model. Alpha.26 does
 * not bundle or download either; the layer exists so evidence is never mixed
 * silently with premise or book-so-far evidence later.
 */
internal data class GeneralBackgroundEvidence(
    val title: String,
    val text: String,
    val sourceLabel: String,
)

internal interface GeneralBackgroundProvider {
    fun lookup(query: String): List<GeneralBackgroundEvidence>
}

/**
 * Whether the allowed evidence actually explains the query, or whether the
 * book simply has not got there yet. A selected heading repeating the query
 * back is not information, and the card should say so in one breath instead
 * of dressing the absence up as a report.
 */
internal enum class ContextKnowledge {
    KNOWN,
    UNKNOWN_YET,
}

internal data class ContextSummary(
    val query: String,
    val totalCount: Int,
    val first: SearchOccurrence?,
    val latest: SearchOccurrence?,
    val passages: List<SearchOccurrence>,
    val chapterCounts: List<Pair<String, Int>>,
    val coOccurringTerms: List<Pair<String, Int>>,
    val possibleShorterForms: List<Pair<String, Int>>,
    val premiseEvidence: List<PremiseEvidence> = emptyList(),
    val aliases: List<String> = emptyList(),
    val matchBreakdown: List<Pair<MatchKind, Int>> = emptyList(),
    val cutoffLabel: String = "",
    val cutoffDiagnostic: String = "",
    val wholeBook: Boolean = false,
    val generalBackground: List<GeneralBackgroundEvidence> = emptyList(),
    val knowledge: ContextKnowledge = ContextKnowledge.KNOWN,
    /** Mentions that say something beyond repeating the query itself. */
    val informativeMentionCount: Int = 0,
    /** Evidence passages with the first/latest cards already shown removed. */
    val displayPassages: List<SearchOccurrence> = emptyList(),
    /** Distinctive token worth a one-tap narrower lookup, e.g. InGen. */
    val narrowerQuerySuggestion: String? = null,
    val cutoffChapter: String = "",
    val cutoffPercent: Int? = null,
    val queryWasSelected: Boolean = false,
)

internal object ReaderSearch {
    private val STOP_WORDS = setOf(
        "the", "a", "an", "and", "or", "but", "if", "when", "then", "than", "of", "to", "in",
        "on", "at", "by", "for", "with", "from", "as", "is", "was", "are", "were", "be", "been",
        "it", "its", "this", "that", "these", "those", "i", "he", "she", "they", "we", "you",
        "his", "her", "their", "our", "your", "my", "chapter", "part", "book", "section",
        "de", "het", "een", "van", "der", "den", "ten", "ter", "die", "dat", "en",
    )

    /**
     * Canonicalise an EPUB href for comparison. Handles absolute URLs,
     * leading slashes, fragments/queries, percent-encoding and dot segments.
     */
    fun hrefKey(href: String): String {
        var value = href.trim().substringBefore('#').substringBefore('?')
        value = when {
            "://" in value -> value.substringAfter("://").substringAfter('/', "")
            value.startsWith("//") -> value.removePrefix("//").substringAfter('/', "")
            else -> value
        }
        value = runCatching {
            java.net.URLDecoder.decode(value.replace("+", "%2B"), Charsets.UTF_8.name())
        }.getOrDefault(value)
        val segments = mutableListOf<String>()
        value.replace('\\', '/').split('/').forEach { segment ->
            when (segment) {
                "", "." -> Unit
                ".." -> if (segments.isNotEmpty()) segments.removeAt(segments.lastIndex)
                else -> segments += segment
            }
        }
        return segments.joinToString("/").lowercase(Locale.ROOT)
    }

    /** True for equal paths, or the same path with a different EPUB root prefix. */
    fun hrefMatches(first: String, second: String): Boolean {
        val a = hrefKey(first)
        val b = hrefKey(second)
        if (a.isEmpty() || b.isEmpty()) return false
        return a == b || a.endsWith("/$b") || b.endsWith("/$a")
    }

    fun resourceIndexForHref(resources: List<ResourceDescriptor>, href: String): Int? {
        val exact = resources.filter { hrefKey(it.href) == hrefKey(href) }
        if (exact.size == 1) return exact.single().index
        val suffix = resources.filter { hrefMatches(it.href, href) }
        return suffix.maxByOrNull { hrefKey(it.href).length }?.index
    }

    /**
     * Resolve page/selection to a cutoff.
     *
     * Preference order: selected occurrence end; last visible block supplied
     * by the navigator DOM; first visible block; total progression. If the
     * resource cannot be identified and no progression fallback exists, this
     * returns null instead of silently pretending the reader is at element 0.
     */
    fun resolveCutoff(
        elements: List<IndexedTextElement>,
        href: String,
        progression: Double?,
        totalProgression: Double?,
        cssSelector: String?,
        selectedText: String? = null,
        visibleEndCssSelector: String? = null,
        visibleEndText: String? = null,
        visibleEndProgression: Double? = null,
        resourceIndexHint: Int? = null,
    ): ReadingCutoff? {
        if (elements.isEmpty()) return null
        val sorted = elements.sortedBy { it.ordinal }
        val sameResource = sorted.filter { element ->
            (resourceIndexHint != null && element.resourceIndex == resourceIndexHint) ||
                hrefMatches(element.href, href)
        }

        if (sameResource.isEmpty()) {
            if (totalProgression == null) return null
            val byTotal = sorted.lastOrNull {
                (it.totalProgression ?: Double.POSITIVE_INFINITY) <= totalProgression + 0.000_001
            } ?: return null
            return cutoffFor(byTotal, byTotal.text.length, totalProgression, "resource matched by book progression")
        }

        val base = cssSelector?.let { selector ->
            sameResource.firstOrNull { it.cssSelector == selector }
        } ?: if (progression != null) {
            sameResource.lastOrNull { (it.progression ?: Double.POSITIVE_INFINITY) <= progression + 0.000_001 }
                ?: sameResource.first()
        } else {
            sameResource.first()
        }

        val visibleEnd = visibleEndElement(
            sameResource = sameResource,
            base = base,
            cssSelector = visibleEndCssSelector,
            text = visibleEndText,
            progression = visibleEndProgression,
        )

        val selected = selectedText?.trim()?.takeIf { it.isNotEmpty() }
        if (selected != null) {
            val lastCandidateOrdinal = visibleEnd?.ordinal ?: Int.MAX_VALUE
            val candidates = sameResource.filter { it.ordinal >= base.ordinal && it.ordinal <= lastCandidateOrdinal }
            for (element in candidates) {
                val match = findInElement(
                    element = element,
                    query = selected,
                    options = SearchOptions(includePartial = true, includeFuzzy = false, includeAliases = false),
                    aliases = emptyList(),
                    charLimit = element.text.length,
                ).firstOrNull()
                if (match != null) {
                    return cutoffFor(element, match.end, totalProgression, "end of selected text")
                }
            }
        }

        if (visibleEnd != null) {
            return cutoffFor(visibleEnd, visibleEnd.text.length, totalProgression, "end of visible page/spread")
        }
        return cutoffFor(
            base,
            base.text.length,
            totalProgression,
            "first visible block (page-end unavailable)",
        )
    }

    fun search(
        elements: List<IndexedTextElement>,
        query: String,
        cutoff: ReadingCutoff?,
        wholeBook: Boolean,
        wholeWord: Boolean = true,
        limit: Int = 200,
        premiseSources: List<PremiseSource> = emptyList(),
        options: SearchOptions = SearchOptions(),
    ): SearchOutcome {
        val cleanQuery = cleanQuery(query)
        if (cleanQuery.isEmpty()) return SearchOutcome(0, emptyList())
        val effectiveOptions = if (!wholeWord) {
            options.copy(includePartial = true, recoveryOnlyWhenNoStrongMatch = false)
        } else {
            options
        }
        val allowedTexts = allowedElementTexts(elements, cutoff, wholeBook)
        val aliases = if (effectiveOptions.includeAliases) {
            learnAliases(cleanQuery, allowedTexts + premiseSources.map { it.text })
        } else {
            emptyList()
        }

        var all = collectOccurrences(elements, cleanQuery, cutoff, wholeBook, aliases, effectiveOptions, strongOnly = true)
        val wantsRecovery = effectiveOptions.includePartial || effectiveOptions.includeFuzzy
        if (wantsRecovery && (!effectiveOptions.recoveryOnlyWhenNoStrongMatch || all.isEmpty())) {
            val recovery = collectOccurrences(
                elements, cleanQuery, cutoff, wholeBook, aliases, effectiveOptions, strongOnly = false,
            ).filter { it.matchKind == MatchKind.PARTIAL || it.matchKind == MatchKind.FUZZY }
            all = dedupeOccurrences(all + recovery)
        }
        val breakdown = all.groupingBy { it.matchKind }.eachCount().entries
            .sortedBy { it.key.rank }
            .map { it.key to it.value }
        return SearchOutcome(
            totalCount = all.size,
            occurrences = if (limit <= 0) emptyList() else all.take(limit),
            aliases = aliases,
            matchBreakdown = breakdown,
        )
    }

    fun context(
        elements: List<IndexedTextElement>,
        query: String,
        cutoff: ReadingCutoff?,
        premiseSources: List<PremiseSource> = emptyList(),
        wholeBook: Boolean = false,
        queryWasSelected: Boolean = false,
    ): ContextSummary {
        val cleanQuery = cleanQuery(query)
        // Strong matches first; partial/fuzzy only as labelled recovery when
        // there is no exact/variant/alias evidence in the allowed scope.
        var outcome = search(
            elements = elements,
            query = cleanQuery,
            cutoff = cutoff,
            wholeBook = wholeBook,
            wholeWord = true,
            limit = 10_000,
            premiseSources = premiseSources,
            options = SearchOptions(includePartial = false, includeFuzzy = false),
        )
        if (outcome.totalCount == 0) {
            outcome = search(
                elements = elements,
                query = cleanQuery,
                cutoff = cutoff,
                wholeBook = wholeBook,
                wholeWord = true,
                limit = 10_000,
                premiseSources = premiseSources,
                options = SearchOptions(includePartial = true, includeFuzzy = true),
            )
        }
        val occurrences = outcome.occurrences
        val chapterCounts = linkedMapOf<String, Int>()
        occurrences.forEach { occurrence ->
            val chapter = occurrence.element.chapter.ifBlank { "Untitled section" }
            chapterCounts[chapter] = (chapterCounts[chapter] ?: 0) + 1
        }
        val premise = premiseEvidence(cleanQuery, premiseSources, outcome.aliases)
        val informative = occurrences.filter { isInformativeOccurrence(it, cleanQuery) }
        val informativePremise = premise.filter { isInformativePremise(it, cleanQuery) }
        val knowledge = if (informative.isEmpty() && informativePremise.isEmpty()) {
            ContextKnowledge.UNKNOWN_YET
        } else {
            ContextKnowledge.KNOWN
        }
        val passages = representativePassages(occurrences)
        val first = occurrences.firstOrNull()
        val latest = occurrences.lastOrNull()
        return ContextSummary(
            query = cleanQuery,
            totalCount = outcome.totalCount,
            first = first,
            latest = latest,
            passages = passages,
            chapterCounts = chapterCounts.entries.map { it.key to it.value },
            coOccurringTerms = coOccurringTerms(elements, occurrences, cleanQuery, cutoff, wholeBook),
            possibleShorterForms = possibleShorterForms(
                elements, cleanQuery, occurrences, cutoff, wholeBook, premiseSources,
            ),
            premiseEvidence = premise,
            aliases = outcome.aliases,
            matchBreakdown = outcome.matchBreakdown,
            cutoffLabel = cutoff?.label.orEmpty(),
            cutoffDiagnostic = cutoff?.diagnostic.orEmpty(),
            wholeBook = wholeBook,
            knowledge = knowledge,
            informativeMentionCount = informative.size,
            displayPassages = passages.filterNot { passage ->
                sameOccurrence(passage, first) || sameOccurrence(passage, latest)
            },
            narrowerQuerySuggestion = narrowerQuerySuggestion(cleanQuery),
            cutoffChapter = cutoff?.chapter.orEmpty(),
            cutoffPercent = cutoff?.totalProgression?.let {
                (it.coerceIn(0.0, 1.0) * 100).toInt()
            },
            queryWasSelected = queryWasSelected,
        )
    }

    private fun sameOccurrence(first: SearchOccurrence, second: SearchOccurrence?): Boolean =
        second != null &&
            first.element.ordinal == second.element.ordinal &&
            first.start == second.start &&
            first.end == second.end

    /**
     * A mention is informative when the surrounding text says something the
     * query itself does not. The selected heading "The InGen Incident" found
     * again as its own first mention and evidence passage is not.
     */
    fun isInformativeOccurrence(occurrence: SearchOccurrence, query: String): Boolean {
        val elementText = occurrence.element.text
        val before = elementText.substring(0, occurrence.start.coerceIn(0, elementText.length))
        val after = elementText.substring(occurrence.end.coerceIn(0, elementText.length))
        val surrounding = meaningfulTokens(before) + meaningfulTokens(after)
        if (surrounding.isEmpty()) return false
        val role = occurrence.element.role.lowercase(Locale.ROOT)
        val headingLike = listOf("heading", "title", "caption").any { it in role } ||
            tokenize(elementText).size <= tokenize(query).size + 2
        // A heading needs real explanatory words around the query, not just
        // "Chapter Three" furniture. Body text needs at least a small clause.
        return if (headingLike) surrounding.size >= 4 else surrounding.size >= 2
    }

    /** Premise evidence that merely repeats the title/query explains nothing. */
    fun isInformativePremise(evidence: PremiseEvidence, query: String): Boolean {
        if (evidence.identityHint != null) return true
        val queryTokens = tokenize(query).map { it.normalized }.toSet()
        val extra = meaningfulTokens(evidence.sentence)
            .filter { it !in queryTokens }
        return extra.size >= 3
    }

    /**
     * One distinctive token from a phrase worth trying on its own: a
     * camel-case coinage (InGen), an acronym (NASA) or a token with digits.
     * Ordinary capitalised words are not distinctive enough to suggest.
     */
    fun narrowerQuerySuggestion(query: String): String? {
        val tokens = query.split(Regex("\\s+"))
            .map { it.trim('\'', '’', '"', '“', '”', ',', '.', ';', ':', '(', ')', '[', ']') }
            .filter { it.isNotEmpty() }
        if (tokens.size < 2) return null
        return tokens.firstOrNull { token ->
            val normalized = normalize(token).text.filter { it.isLetterOrDigit() }
            normalized.length >= 3 &&
                normalized !in STOP_WORDS &&
                (camelParts(token).size > 1 ||
                    (token.length >= 2 && token.all { it.isUpperCase() || it.isDigit() } &&
                        token.any { it.isLetter() }) ||
                    token.any { it.isDigit() })
        }
    }

    private fun meaningfulTokens(text: String): List<String> =
        tokenize(text).map { it.normalized }.filter { it.length > 1 && it !in STOP_WORDS }

    /**
     * Conservative premise classification. Front matter before the narrative
     * can be premise-safe; introductions/forewords and back-matter glossaries
     * are excluded because they commonly discuss later plot.
     */
    fun classifyPremiseResources(resources: List<ResourceDescriptor>): Set<Int> {
        if (resources.isEmpty()) return emptySet()
        val sorted = resources.sortedBy { it.index }
        val narrativeStart = sorted.firstOrNull { isNarrativeStart(it) }?.index
        val frontLimit = narrativeStart ?: minOf(sorted.size, maxOf(3, sorted.size / 4))
        return sorted.filter { resource ->
            if (resource.index >= frontLimit) return@filter false
            val signal = descriptorSignal(resource)
            val rels = resource.rels.map { it.lowercase(Locale.ROOT) }.toSet()
            when {
                rels.any { it in setOf("cover", "titlepage", "copyright-page", "toc", "dedication", "epigraph") } -> true
                containsAny(signal, listOf("dramatis personae", "cast of characters", "principal characters")) -> true
                containsAny(signal, listOf("glossary", "appendix", "appendices")) -> true
                containsAny(
                    signal,
                    listOf(
                        "cover", "title page", "titlepage", "copyright", "contents", "table of contents",
                        "dedication", "epigraph", "acknowledgements", "acknowledgments", "about the book",
                        "back cover", "blurb",
                    ),
                ) -> true
                containsAny(signal, listOf("introduction", "foreword", "preface", "afterword")) -> false
                else -> false
            }
        }.map { it.index }.toSet()
    }

    fun premiseSourceTypeFor(resource: ResourceDescriptor): PremiseSourceType {
        val signal = descriptorSignal(resource)
        return when {
            containsAny(signal, listOf("dramatis personae", "cast of characters", "principal characters")) ->
                PremiseSourceType.DRAMATIS_PERSONAE
            containsAny(signal, listOf("glossary", "appendix", "appendices")) ->
                PremiseSourceType.FRONT_GLOSSARY
            else -> PremiseSourceType.FRONT_MATTER
        }
    }

    /** Learn only explicit alias patterns from already-allowed texts. */
    fun learnAliases(query: String, allowedTexts: List<String>): List<String> {
        val clean = cleanQuery(query)
        if (clean.isEmpty()) return emptyList()
        val aliases = linkedMapOf<String, String>()
        fun consider(left: String, right: String) {
            val a = cleanAlias(left)
            val b = cleanAlias(right)
            if (a.length < 2 || b.length < 2) return
            when {
                sameTerm(clean, a) || initialsOf(a) == compact(clean) -> aliases.putIfAbsent(compact(b), b)
                sameTerm(clean, b) || initialsOf(b) == compact(clean) -> aliases.putIfAbsent(compact(a), a)
            }
        }
        val expandedThenShort = Regex(
            """\b([A-Z][A-Za-z0-9&'’.-]*(?:\s+(?:[A-Z][A-Za-z0-9&'’.-]*|of|the|and|for|de|van|von)){0,7})\s*\(([A-Z][A-Za-z0-9&.-]{1,24})\)""",
        )
        val shortThenExpanded = Regex(
            """\b([A-Z][A-Za-z0-9&.-]{1,24})\s*\(([A-Z][A-Za-z0-9&'’.-]*(?:\s+(?:[A-Z][A-Za-z0-9&'’.-]*|of|the|and|for|de|van|von)){0,7})\)""",
        )
        val knownAs = Regex(
            """\b([A-Z][A-Za-z0-9&'’.-]*(?:\s+[A-Z][A-Za-z0-9&'’.-]*){0,7}),?\s+(?:known as|called)\s+([A-Z][A-Za-z0-9&'’.-]*(?:\s+[A-Z][A-Za-z0-9&'’.-]*){0,4})""",
        )
        val shortFor = Regex(
            """\b([A-Z][A-Za-z0-9&.-]{1,24}),?\s+short for\s+([A-Z][A-Za-z0-9&'’.-]*(?:\s+(?:[A-Z][A-Za-z0-9&'’.-]*|of|the|and|for|de|van|von)){0,7})""",
            RegexOption.IGNORE_CASE,
        )
        allowedTexts.forEach { text ->
            expandedThenShort.findAll(text).forEach { consider(it.groupValues[1], it.groupValues[2]) }
            shortThenExpanded.findAll(text).forEach { consider(it.groupValues[1], it.groupValues[2]) }
            knownAs.findAll(text).forEach { consider(it.groupValues[1], it.groupValues[2]) }
            shortFor.findAll(text).forEach { consider(it.groupValues[1], it.groupValues[2]) }
        }
        return aliases.values
            .filterNot { sameTerm(clean, it) }
            .take(6)
    }

    private fun collectOccurrences(
        elements: List<IndexedTextElement>,
        query: String,
        cutoff: ReadingCutoff?,
        wholeBook: Boolean,
        aliases: List<String>,
        options: SearchOptions,
        strongOnly: Boolean,
    ): List<SearchOccurrence> {
        val results = mutableListOf<SearchOccurrence>()
        for (element in elements.sortedBy { it.ordinal }) {
            val charLimit = charLimitFor(element, cutoff, wholeBook) ?: continue
            results += findInElement(element, query, options, aliases, charLimit, strongOnly)
        }
        return dedupeOccurrences(results)
    }

    private fun allowedElementTexts(
        elements: List<IndexedTextElement>,
        cutoff: ReadingCutoff?,
        wholeBook: Boolean,
    ): List<String> = elements.mapNotNull { element ->
        val limit = charLimitFor(element, cutoff, wholeBook) ?: return@mapNotNull null
        element.text.substring(0, limit)
    }

    private fun premiseEvidence(
        query: String,
        sources: List<PremiseSource>,
        aliases: List<String>,
    ): List<PremiseEvidence> {
        if (query.isBlank() || sources.isEmpty()) return emptyList()
        // Title/author repetition is catalogue data, not premise evidence.
        val genuineSources = sources.filter {
            it.type != PremiseSourceType.METADATA_TITLE_AUTHOR
        }
        val evidence = mutableListOf<PremiseEvidence>()
        genuineSources.forEachIndexed { index, source ->
            val pseudo = IndexedTextElement(
                ordinal = source.elementOrdinal ?: (-1000 - index),
                resourceIndex = source.resourceIndex,
                href = source.href,
                chapter = source.label,
                text = source.text,
                role = source.type.label,
            )
            var found = findInElement(
                pseudo, query, SearchOptions(includePartial = false, includeFuzzy = false),
                aliases, source.text.length, strongOnly = true,
            )
            if (found.isEmpty()) {
                found = findInElement(
                    pseudo, query, SearchOptions(includePartial = true, includeFuzzy = true),
                    aliases, source.text.length, strongOnly = false,
                ).filter { it.matchKind == MatchKind.PARTIAL || it.matchKind == MatchKind.FUZZY }
            }
            val preferred = if (found.any { it.matchKind != MatchKind.ALIAS }) {
                found.filter { it.matchKind != MatchKind.ALIAS }
            } else {
                found
            }
            preferred.take(3).forEach { occurrence ->
                val sentence = sentenceAround(source.text, occurrence.start, occurrence.end)
                evidence += PremiseEvidence(
                    source = source,
                    occurrence = occurrence,
                    sentence = sentence,
                    identityHint = identityHint(sentence, occurrence.snippetMatch),
                )
            }
        }
        return evidence
            .sortedWith(compareBy<PremiseEvidence> { it.occurrence.matchKind.rank }.thenBy { it.source.type.ordinal })
            .take(8)
    }

    private fun sentenceAround(text: String, start: Int, end: Int): String {
        var from = start
        while (from > 0 && text[from - 1] !in ".!?\n") from--
        var to = end
        while (to < text.length && text[to] !in ".!?\n") to++
        if (to < text.length && text[to] in ".!?") to++
        val sentence = text.substring(from, to).replace(Regex("\\s+"), " ").trim()
        return if (sentence.length <= 360) sentence else sentence.take(357).trimEnd() + "…"
    }

    private fun identityHint(sentence: String, matchedTerm: String): String? {
        val term = Regex.escape(matchedTerm)
        val patterns = listOf(
            Regex("""(?i)\b$term\b\)?\s+(?:is|was|are|were)\s+((?:a|an|the)\s+[^,.;:]{3,90})"""),
            Regex("""(?i)\b$term\b\)?\s*,\s+((?:a|an|the)\s+[^,.;:]{3,90})"""),
            Regex("""(?i)\b$term\b\)?\s*[-—:]\s+([^.;:]{3,90})"""),
        )
        return patterns.firstNotNullOfOrNull { pattern ->
            pattern.find(sentence)?.groupValues?.getOrNull(1)?.trim()?.takeIf { it.length >= 3 }
        }
    }

    private fun visibleEndElement(
        sameResource: List<IndexedTextElement>,
        base: IndexedTextElement,
        cssSelector: String?,
        text: String?,
        progression: Double?,
    ): IndexedTextElement? {
        val candidates = sameResource.filter { it.ordinal >= base.ordinal }
        cssSelector?.let { selector ->
            candidates.firstOrNull { it.cssSelector == selector }?.let { return it }
        }
        val cleanText = text?.replace(Regex("\\s+"), " ")?.trim().orEmpty()
        if (cleanText.length >= 12) {
            val prefix = normalize(cleanText.take(120)).text
            candidates.firstOrNull { element ->
                normalize(element.text.replace(Regex("\\s+"), " ")).text.startsWith(prefix.take(80))
            }?.let { return it }
        }
        if (progression != null) {
            return candidates.lastOrNull {
                (it.progression ?: Double.POSITIVE_INFINITY) <= progression + 0.000_001
            }
        }
        return null
    }

    private fun cutoffFor(
        element: IndexedTextElement,
        charLimit: Int,
        totalProgression: Double?,
        diagnostic: String,
    ): ReadingCutoff = ReadingCutoff(
        elementOrdinal = element.ordinal,
        charLimit = charLimit.coerceIn(0, element.text.length),
        chapter = element.chapter,
        totalProgression = element.totalProgression ?: totalProgression,
        diagnostic = diagnostic,
    )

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
        val explanatory = listOf(
            " is ", " was ", " are ", " were ", "company", "founded", "called", "known as",
            "because", "worked", "family", "king", "queen", "captain", "doctor",
        )
        val ranked = occurrences.withIndex().sortedWith(
            compareBy<IndexedValue<SearchOccurrence>> { it.value.matchKind.rank }
                .thenByDescending { indexed ->
                    val text = " ${indexed.value.snippet.lowercase(Locale.ROOT)} "
                    explanatory.count { it in text }
                }
                .thenBy { it.index },
        )
        val chosen = linkedSetOf(0, occurrences.lastIndex)
        ranked.forEach { if (chosen.size < 5) chosen += it.index }
        return chosen.sorted().map { occurrences[it] }
    }

    /**
     * Shorter forms only earn a line when they appear on their own, outside
     * the full phrase. Counting the token inside the one selected heading
     * ("The — 6 mentions", "Incident — 1 mention") is noise, and stopwords
     * are never a shorter form of anything.
     */
    private fun possibleShorterForms(
        elements: List<IndexedTextElement>,
        query: String,
        phraseOccurrences: List<SearchOccurrence>,
        cutoff: ReadingCutoff?,
        wholeBook: Boolean,
        premiseSources: List<PremiseSource>,
    ): List<Pair<String, Int>> {
        val tokens = query.split(Regex("\\s+"))
            .map { it.trim('\'', '’', '"', '“', '”', ',', '.', ';', ':', '(', ')', '[', ']') }
            .filter { token ->
                val normalized = normalize(token).text.filter { it.isLetterOrDigit() }
                token.length > 2 &&
                    token.firstOrNull()?.isUpperCase() == true &&
                    normalized !in STOP_WORDS &&
                    normalized !in setOf(
                        "park", "city", "town", "island", "kingdom", "empire", "world",
                        "house", "school", "company", "incident", "project", "group",
                        "order", "council", "court", "palace", "castle",
                    )
            }
            .distinctBy { compact(it) }
        if (tokens.size < 2) return emptyList()
        return tokens.mapNotNull { token ->
            val independent = search(
                elements, token, cutoff, wholeBook = wholeBook, wholeWord = true,
                limit = 10_000, premiseSources = premiseSources,
            ).occurrences.count { candidate ->
                phraseOccurrences.none { phrase ->
                    phrase.element.ordinal == candidate.element.ordinal &&
                        candidate.start >= phrase.start && candidate.end <= phrase.end
                }
            }
            if (independent > 0) token to independent else null
        }
    }

    private fun coOccurringTerms(
        elements: List<IndexedTextElement>,
        occurrences: List<SearchOccurrence>,
        query: String,
        cutoff: ReadingCutoff?,
        wholeBook: Boolean,
    ): List<Pair<String, Int>> {
        if (occurrences.isEmpty()) return emptyList()
        val queryNormalized = normalize(query).text
        val queryTokens = tokenize(query).map { it.normalized }.toSet()
        val elementByOrdinal = elements.associateBy { it.ordinal }
        val counts = linkedMapOf<String, Int>()
        val displayByNormalized = mutableMapOf<String, String>()
        val pattern = Regex(
            """\b\p{Lu}[\p{L}'’-]*(?:\s+(?:\p{Lu}[\p{L}'’-]*|of|the|de|van|von|der|den|ten|ter))*\b""",
        )
        val stopWords = STOP_WORDS
        occurrences.map { it.element.ordinal }.distinct().forEach { ordinal ->
            val element = elementByOrdinal[ordinal] ?: return@forEach
            val limit = charLimitFor(element, cutoff, wholeBook) ?: return@forEach
            val visibleText = element.text.substring(0, limit)
            val seenInElement = mutableSetOf<String>()
            pattern.findAll(visibleText).forEach { match ->
                var term = match.value.trim()
                term = term.replace(
                    Regex("""\s+(of|the|de|van|von|der|den|ten|ter)$""", RegexOption.IGNORE_CASE),
                    "",
                )
                val normalized = normalize(term).text
                if (normalized.length < 3 || normalized in stopWords) return@forEach
                if (normalized == queryNormalized || normalized in queryTokens) return@forEach
                if (queryNormalized.contains(normalized) || normalized.contains(queryNormalized)) return@forEach
                if (!seenInElement.add(normalized)) return@forEach
                displayByNormalized.putIfAbsent(normalized, term)
                counts[normalized] = (counts[normalized] ?: 0) + 1
            }
        }
        // One shared passage is coincidence, not a relationship worth a section.
        val repeated = counts.filterValues { it >= 2 }
        return repeated.entries
            .sortedWith(compareByDescending<Map.Entry<String, Int>> { it.value }.thenBy { it.key })
            .take(8)
            .map { (displayByNormalized[it.key] ?: it.key) to it.value }
    }

    private data class Token(
        val normalized: String,
        val start: Int,
        val end: Int,
        val original: String,
    )

    private fun findInElement(
        element: IndexedTextElement,
        query: String,
        options: SearchOptions,
        aliases: List<String>,
        charLimit: Int,
        strongOnly: Boolean = false,
    ): List<SearchOccurrence> {
        val limit = charLimit.coerceIn(0, element.text.length)
        if (limit == 0 || query.isBlank()) return emptyList()
        val visible = element.text.substring(0, limit)
        val tokens = tokenize(visible)
        if (tokens.isEmpty()) return emptyList()
        val results = mutableListOf<SearchOccurrence>()

        fun add(start: Int, end: Int, kind: MatchKind, matchedTerm: String) {
            if (start < 0 || end <= start || end > limit) return
            val possessive = possessiveEnd(visible, end)
            val finalEnd = if (possessive > end && possessive <= limit) possessive else end
            val finalKind = if (finalEnd > end && kind == MatchKind.EXACT) MatchKind.POSSESSIVE else kind
            results += occurrence(element, start, finalEnd, limit, finalKind, matchedTerm)
        }

        fun addTerm(term: String, alias: Boolean) {
            val queryTokens = tokenize(term)
            if (queryTokens.isEmpty()) return
            val queryNorms = queryTokens.map { it.normalized }
            val queryCompact = queryNorms.joinToString("")
            val maxWindow = min(tokens.size, queryTokens.size + 3)
            for (startIndex in tokens.indices) {
                for (window in 1..maxWindow) {
                    val endIndex = startIndex + window
                    if (endIndex > tokens.size) break
                    val slice = tokens.subList(startIndex, endIndex)
                    val sliceNorms = slice.map { it.normalized }
                    val sliceCompact = sliceNorms.joinToString("")
                    val start = slice.first().start
                    val end = slice.last().end
                    when {
                        sliceNorms == queryNorms -> {
                            val original = visible.substring(start, end)
                            val kind = when {
                                alias -> MatchKind.ALIAS
                                isCamelOrSeparatorVariant(original, term) -> MatchKind.VARIANT
                                else -> MatchKind.EXACT
                            }
                            add(start, end, kind, term)
                        }
                        sliceCompact == queryCompact -> {
                            add(start, end, if (alias) MatchKind.ALIAS else MatchKind.VARIANT, term)
                        }
                        !strongOnly && options.includeFuzzy && window == queryTokens.size &&
                            isFuzzySequence(sliceNorms, queryNorms) -> {
                            add(start, end, MatchKind.FUZZY, term)
                        }
                    }
                }
            }
            if (!strongOnly && options.includePartial && queryCompact.length >= 3) {
                tokens.forEach { token ->
                    if (token.normalized.length > queryCompact.length &&
                        (token.normalized.startsWith(queryCompact) || queryCompact in token.normalized)
                    ) {
                        add(token.start, token.end, MatchKind.PARTIAL, term)
                    }
                }
                // Multi-word partial phrase, e.g. query is a prefix of a longer name.
                if (queryTokens.size > 1) {
                    val normalizedVisible = normalize(visible)
                    val normalizedQuery = normalize(term).text.trim()
                    var from = 0
                    while (from <= normalizedVisible.text.length - normalizedQuery.length) {
                        val found = normalizedVisible.text.indexOf(normalizedQuery, from)
                        if (found < 0) break
                        add(
                            normalizedVisible.originalIndex(found),
                            normalizedVisible.originalEnd(found + normalizedQuery.length),
                            MatchKind.PARTIAL,
                            term,
                        )
                        from = found + maxOf(1, normalizedQuery.length)
                    }
                }
            }
        }

        addTerm(query, alias = false)
        if (options.includeAliases) aliases.forEach { addTerm(it, alias = true) }
        return dedupeOccurrences(results)
    }

    private fun dedupeOccurrences(occurrences: List<SearchOccurrence>): List<SearchOccurrence> {
        val best = linkedMapOf<Pair<Int, Pair<Int, Int>>, SearchOccurrence>()
        occurrences.forEach { occurrence ->
            val key = occurrence.element.ordinal to (occurrence.start to occurrence.end)
            val existing = best[key]
            if (existing == null || occurrence.matchKind.rank < existing.matchKind.rank) {
                best[key] = occurrence
            }
        }
        // Drop a weaker match wholly contained in a stronger/equal match.
        val sorted = best.values.sortedWith(
            compareBy<SearchOccurrence> { it.element.ordinal }
                .thenBy { it.start }
                .thenBy { it.matchKind.rank }
                .thenByDescending { it.end },
        )
        val kept = mutableListOf<SearchOccurrence>()
        sorted.forEach { candidate ->
            val contained = kept.any { existing ->
                existing.element.ordinal == candidate.element.ordinal &&
                    existing.start <= candidate.start && existing.end >= candidate.end &&
                    existing.matchKind.rank <= candidate.matchKind.rank &&
                    (existing.start != candidate.start || existing.end != candidate.end)
            }
            if (!contained) kept += candidate
        }
        return kept.sortedWith(compareBy<SearchOccurrence> { it.element.ordinal }.thenBy { it.start })
    }

    private fun occurrence(
        element: IndexedTextElement,
        start: Int,
        end: Int,
        charLimit: Int,
        matchKind: MatchKind,
        matchedTerm: String,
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
            matchKind = matchKind,
            matchedTerm = matchedTerm,
        )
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

    private fun tokenize(value: String): List<Token> {
        val pattern = Regex("""[\p{L}\p{N}][\p{L}\p{N}\u00AD\u200B\u200C\u200D]*""")
        return pattern.findAll(value).map { match ->
            Token(
                normalized = normalize(match.value).text.filter { it.isLetterOrDigit() },
                start = match.range.first,
                end = match.range.last + 1,
                original = match.value,
            )
        }.filter { it.normalized.isNotEmpty() }.toList()
    }

    private fun isCamelOrSeparatorVariant(original: String, query: String): Boolean {
        if (original.equals(query, ignoreCase = true)) {
            // ingen vs InGen / INGEN is a useful labelled variant, not plain exact.
            return camelParts(original).size > 1 || camelParts(query).size > 1
        }
        return compact(original) == compact(query)
    }

    private fun camelParts(value: String): List<String> {
        val parts = mutableListOf<String>()
        var start = 0
        for (index in 1 until value.length) {
            val previous = value[index - 1]
            val current = value[index]
            val next = value.getOrNull(index + 1)
            if ((previous.isLowerCase() && current.isUpperCase()) ||
                (previous.isUpperCase() && current.isUpperCase() && next?.isLowerCase() == true)
            ) {
                parts += value.substring(start, index)
                start = index
            }
        }
        parts += value.substring(start)
        return parts.filter { it.isNotBlank() }
    }

    private fun isFuzzySequence(candidate: List<String>, query: List<String>): Boolean {
        if (candidate.size != query.size || candidate == query) return false
        var totalDistance = 0
        for (index in candidate.indices) {
            val allowed = allowedEditDistance(query[index].length)
            if (allowed == 0) {
                if (candidate[index] != query[index]) return false
            } else {
                val distance = editDistance(candidate[index], query[index], allowed)
                if (distance > allowed) return false
                totalDistance += distance
            }
        }
        return totalDistance in 1..2
    }

    private fun allowedEditDistance(length: Int): Int = when {
        length < 4 -> 0
        length <= 6 -> 1
        else -> 2
    }

    private fun editDistance(first: String, second: String, maxDistance: Int): Int {
        if (abs(first.length - second.length) > maxDistance) return maxDistance + 1
        var previous = IntArray(second.length + 1) { it }
        for (i in 1..first.length) {
            val current = IntArray(second.length + 1)
            current[0] = i
            var rowMinimum = current[0]
            for (j in 1..second.length) {
                val cost = if (first[i - 1] == second[j - 1]) 0 else 1
                current[j] = minOf(
                    previous[j] + 1,
                    current[j - 1] + 1,
                    previous[j - 1] + cost,
                )
                rowMinimum = min(rowMinimum, current[j])
            }
            if (rowMinimum > maxDistance) return maxDistance + 1
            previous = current
        }
        return previous[second.length]
    }

    private fun isNarrativeStart(resource: ResourceDescriptor): Boolean {
        val rels = resource.rels.map { it.lowercase(Locale.ROOT) }.toSet()
        if (rels.any { it in setOf("bodymatter", "start") }) return true
        val signal = descriptorSignal(resource)
        if (containsAny(signal, listOf("introduction", "foreword", "preface", "dramatis", "glossary", "contents", "copyright"))) {
            return false
        }
        return Regex("""\b(prologue|chapter|part|book)\s+([0-9]+|[ivxlcdm]+|one|two|three|four|five|six|seven|eight|nine|ten)\b""")
            .containsMatchIn(signal) ||
            Regex("""(?:^|[/_-])(prologue|chapter|chap|ch)[/_-]?\d+""").containsMatchIn(signal)
    }

    private fun descriptorSignal(resource: ResourceDescriptor): String =
        listOf(resource.title, resource.chapter, hrefKey(resource.href), resource.rels.joinToString(" "))
            .joinToString(" ")
            .replace('_', ' ')
            .replace('-', ' ')
            .lowercase(Locale.ROOT)

    private fun containsAny(value: String, needles: List<String>): Boolean =
        needles.any { it in value }

    private fun cleanQuery(query: String): String =
        query.trim().replace(Regex("\\s+"), " ")

    private fun cleanAlias(value: String): String =
        value.trim().trim(',', '.', ';', ':', '(', ')')
            .removePrefix("The ")
            .replace(Regex("\\s+"), " ")
            .trim()

    private fun sameTerm(first: String, second: String): Boolean =
        compact(first).isNotEmpty() && compact(first) == compact(second)

    private fun compact(value: String): String =
        tokenize(value).joinToString("") { it.normalized }

    private fun initialsOf(value: String): String =
        tokenize(value).mapNotNull { it.normalized.firstOrNull() }.joinToString("")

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
            if (char in setOf('\u00AD', '\u200B', '\u200C', '\u200D', '\uFEFF')) return@forEachIndexed
            val replacement = when (char) {
                'ß' -> "ss"
                'æ', 'Æ' -> "ae"
                'œ', 'Œ' -> "oe"
                'ø', 'Ø' -> "o"
                'đ', 'Đ' -> "d"
                'ł', 'Ł' -> "l"
                '’', '‘' -> "'"
                '“', '”' -> "\""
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
