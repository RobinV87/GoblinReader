package online.goblin.reader

import java.text.Normalizer
import java.util.Locale
import kotlin.math.max
import kotlin.math.min

/**
 * Deterministic, offline "Book Brain".
 *
 * This is deliberately not a language model. It reads the owned EPUB text
 * already extracted by Readium, builds a persistent entity/fact graph, and
 * answers only from evidence revealed at or before the reader's cutoff.
 * A future local summariser can implement [BookBrainSummaryProvider] over
 * the same cited evidence; no model is bundled or downloaded here.
 */
internal enum class BrainEntityType(val label: String) {
    CHARACTER("Character"),
    PLACE("Place"),
    ORGANISATION("Organisation"),
    OBJECT("Object"),
    SPECIES("Species"),
    FACTION("Faction"),
    CONCEPT("Concept"),
    UNKNOWN("Unknown"),
}

internal enum class BrainFactKind(val label: String, val rank: Int) {
    DEFINITION("Definition", 0),
    ROLE("Role", 1),
    AFFILIATION("Affiliation", 2),
    RELATIONSHIP("Relationship", 3),
    LOCATION("Location", 4),
    OWNERSHIP("Ownership", 5),
    MEMBERSHIP("Membership", 6),
    CREATOR_OPERATOR("Creator / operator", 7),
    EVENT("Development", 8),
    DESCRIPTION("Description", 2),
}

internal enum class HeadingKind {
    STRUCTURAL,
    DOCUMENT,
    OTHER,
}

internal data class BrainAlias(
    val name: String,
    val normalized: String,
    val firstOrdinal: Int,
    val firstStart: Int,
    val explicit: Boolean = false,
    val premise: Boolean = false,
)

internal data class BrainEntity(
    val id: String,
    val name: String,
    val type: BrainEntityType,
    val confidence: Double,
    val aliases: List<BrainAlias> = emptyList(),
    val firstOrdinal: Int = Int.MAX_VALUE,
    val firstStart: Int = 0,
    val hidden: Boolean = false,
)

internal data class BrainMention(
    val entityId: String,
    val alias: String,
    val elementOrdinal: Int,
    val start: Int,
    val end: Int,
    val chapter: String,
    val sentence: String,
    val explanatoryScore: Int,
    val premise: Boolean = false,
    val sourceLabel: String = "",
)

internal data class BrainFact(
    val subjectId: String,
    val kind: BrainFactKind,
    val statement: String,
    val objectId: String? = null,
    val objectText: String = "",
    val elementOrdinal: Int,
    val start: Int,
    val end: Int,
    val chapter: String,
    val evidence: String,
    val confidence: Double,
    val premise: Boolean = false,
    val sourceLabel: String = "",
)

internal data class BrainEdge(
    val firstId: String,
    val secondId: String,
    val weight: Int,
    val firstOrdinal: Int,
    val lastOrdinal: Int,
    val heuristic: Boolean = true,
)

internal data class BrainOverride(
    val action: String,
    val entityId: String,
    val targetId: String = "",
    val value: String = "",
)

internal data class BookBrainData(
    val bookKey: String,
    val fileHash: String,
    val indexVersion: Int,
    val elements: List<IndexedTextElement>,
    val descriptors: List<ResourceDescriptor>,
    val premiseSources: List<PremiseSource>,
    val entities: List<BrainEntity>,
    val mentions: List<BrainMention>,
    val facts: List<BrainFact>,
    val edges: List<BrainEdge>,
    // Legacy analysis is retained only for internal regression coverage.
    val journalOnly: Boolean = false,
    val prefixCache: PrefixGraphCache? = null,
)

internal data class BrainEvidence(
    val label: String,
    val chapter: String,
    val text: String,
    val elementOrdinal: Int?,
    val start: Int,
    val end: Int,
    val premise: Boolean = false,
)

internal data class BrainRelationship(
    val entityId: String?,
    val name: String,
    val label: String,
    val heuristic: Boolean,
    val evidence: BrainEvidence? = null,
)

internal data class BrainCard(
    val query: String,
    val entity: BrainEntity?,
    val knowledge: ContextKnowledge,
    val aliases: List<String>,
    val factBullets: List<Pair<BrainFact, BrainEvidence>>,
    val premiseFacts: List<Pair<BrainFact, BrainEvidence>>,
    val relationships: List<BrainRelationship>,
    val firstIntroduced: BrainEvidence?,
    val latestDevelopment: BrainEvidence?,
    val evidencePassages: List<BrainEvidence>,
    val mentionCount: Int,
    val informativeMentionCount: Int,
    val narrowerQuerySuggestion: String?,
    val wholeBook: Boolean,
    val discoveries: List<Pair<BrainFact, BrainEvidence>> = emptyList(),
    val scopedFacts: List<Pair<BrainFact, BrainEvidence>> = emptyList(),
    val mentionPassages: List<BrainEvidence> = emptyList(),
)

internal data class BrainBrowserEntry(
    val entity: BrainEntity,
    val mentionCount: Int,
    val latestFact: String?,
    val firstChapter: String,
)

internal data class BrainSummaryRequest(
    val query: String,
    val entity: BrainEntity?,
    val facts: List<BrainFact>,
    val evidence: List<BrainEvidence>,
    val cutoffLabel: String,
    val wholeBook: Boolean,
)

internal data class BrainSummary(
    val bullets: List<String>,
    val providerLabel: String,
)

/** Later local-AI seam. Implementations must cite/use only supplied evidence. */
internal interface BookBrainSummaryProvider {
    suspend fun summarize(request: BrainSummaryRequest): BrainSummary
}

internal object DeterministicBookBrainSummaryProvider : BookBrainSummaryProvider {
    override suspend fun summarize(request: BrainSummaryRequest): BrainSummary =
        BrainSummary(
            bullets = request.facts.map { it.statement }.distinct().take(6),
            providerLabel = "Deterministic Book Brain",
        )
}

internal object BookBrain {
    const val INDEX_VERSION = 7

    private val STOP_WORDS = setOf(
        "the", "a", "an", "and", "or", "but", "if", "when", "then", "than", "of", "to", "in",
        "on", "at", "by", "for", "with", "from", "as", "is", "was", "are", "were", "be", "been",
        "it", "its", "this", "that", "these", "those", "i", "he", "she", "they", "we", "you",
        "his", "her", "their", "our", "your", "my", "chapter", "part", "book", "section",
        "de", "het", "een", "van", "der", "den", "ten", "ter", "die", "dat", "en",
    )
    private val NON_NAME_WORDS = setOf(
        "i", "he", "she", "it", "we", "you", "they", "who", "what", "where", "why", "how",
        "like", "so", "well", "yes", "no", "okay", "ok", "oh", "hey", "hello", "now", "later",
        "there", "here", "look", "listen", "please", "sorry", "thanks", "thank", "per",
        "however", "although", "because", "meanwhile", "perhaps", "maybe", "instead", "apparently",
        "really", "just", "even", "never", "always", "still", "suddenly", "finally", "actually",
        "someone", "something", "everyone", "everything", "nothing", "nobody",
    )
    private val PRONOUN_CONTRACTION = Regex(
        """(?i)^(?:i|you|he|she|it|we|they|that|there|what|who|where|how)['’](?:m|d|ll|re|ve|s)\b""",
    )
    private val GENERIC_TOKENS = setOf(
        "park", "city", "town", "village", "island", "kingdom", "empire", "world", "house",
        "school", "company", "corporation", "incident", "files", "file", "project", "group",
        "order", "council", "court", "palace", "castle", "mountain", "river", "sea", "ocean",
        "north", "south", "east", "west", "new", "old", "great", "little", "first", "second",
        "third", "last", "secret", "hidden", "warning", "error", "command", "search", "version",
    )
    private val TITLES = setOf(
        "dr", "doctor", "mr", "mrs", "ms", "miss", "professor", "captain", "king", "queen",
        "prince", "princess", "lord", "lady", "sir", "dame", "father", "mother", "sister",
        "brother", "general", "colonel", "major", "sergeant", "officer", "judge", "senator",
    )
    private val ORG_WORDS = setOf(
        "company", "corporation", "corp", "inc", "ltd", "technologies", "technology", "systems",
        "laboratories", "labs", "institute", "university", "bank", "agency", "department",
        "ministry", "foundation", "industries", "enterprises", "group", "holdings", "syndicate",
    )
    private val PLACE_WORDS = setOf(
        "park", "island", "city", "town", "village", "kingdom", "empire", "palace", "castle",
        "mountain", "mountains", "river", "lake", "sea", "ocean", "forest", "desert", "valley",
        "harbour", "harbor", "port", "station", "school", "academy", "hospital", "prison", "dungeon",
    )
    private val FACTION_WORDS = setOf(
        "order", "council", "clan", "tribe", "guild", "house", "family", "army", "fleet",
        "rebellion", "resistance", "cult", "brotherhood", "sisterhood", "faction",
    )
    private val OBJECT_WORDS = setOf(
        "sword", "crown", "ring", "key", "book", "ship", "machine", "device", "weapon",
        "stone", "crystal", "amulet", "throne", "gate", "door", "computer", "system",
    )
    private val SPECIES_CUES = setOf(
        "dinosaur", "dinosaurs", "animal", "animals", "species", "creature", "creatures",
        "predator", "predators", "herbivore", "herbivores", "carnivore", "carnivores",
    )

    fun normalize(value: String): String {
        val stripped = value.replace(Regex("['’]s\\b", RegexOption.IGNORE_CASE), "")
        val decomposed = Normalizer.normalize(stripped, Normalizer.Form.NFD)
            .replace(Regex("\\p{Mn}+"), "")
            .replace(Regex("[\\u00AD\\u200B\\u200C\\u200D\\uFEFF]"), "")
            .lowercase(Locale.ROOT)
        return decomposed.replace(Regex("[^\\p{L}\\p{N}]+"), " ").trim()
            .replace(Regex("\\s+"), " ")
    }

    fun compact(value: String): String = normalize(value).replace(" ", "")

    fun entityId(name: String): String = compact(name).ifBlank { "unknown" }

    fun headingKind(text: String, role: String = "heading"): HeadingKind {
        val clean = text.replace(Regex("\\s+"), " ").trim()
        val lower = clean.lowercase(Locale.ROOT)
        if (role.lowercase(Locale.ROOT).contains("caption")) return HeadingKind.DOCUMENT
        val documentPatterns = listOf(
            Regex("""^(warning|error|alert|notice|message|command|search params|dna:|version search|system|computer|terminal|file|document|letter|memo|report|transcript|log)\b"""),
            Regex("""\b(command execution|search params|version search criteria|access denied|abort|aborted|parameters:|criteria:)\b"""),
            Regex("""^[A-Z0-9 .:_/\-]{8,}$"""),
        )
        if (documentPatterns.any { it.containsMatchIn(lower) || it.containsMatchIn(clean) }) {
            return HeadingKind.DOCUMENT
        }
        val structural = listOf(
            Regex("""^(prologue|epilogue|interlude|appendix|chapter|part|book|section|act|scene)\b"""),
            Regex("""^(chapter|part|book)\s+([0-9]+|[ivxlcdm]+|one|two|three|four|five|six|seven|eight|nine|ten)\b"""),
            Regex("""^[0-9]{1,3}$"""),
            Regex("""^[ivxlcdm]{1,8}$""", RegexOption.IGNORE_CASE),
        )
        if (structural.any { it.containsMatchIn(lower) }) return HeadingKind.STRUCTURAL
        return HeadingKind.OTHER
    }

    fun isStructuralHeading(text: String, role: String = "heading"): Boolean =
        headingKind(text, role) == HeadingKind.STRUCTURAL

    fun isDocumentHeading(text: String, role: String = "heading"): Boolean =
        headingKind(text, role) == HeadingKind.DOCUMENT

    private data class SentenceSpan(val text: String, val start: Int, val end: Int)
    private data class CandidateSpan(
        val name: String,
        val element: IndexedTextElement,
        val start: Int,
        val end: Int,
        val sentence: SentenceSpan,
        val premise: Boolean = false,
        val sourceLabel: String = "",
        val forced: Boolean = false,
    )

    private class UnionFind {
        private val parent = mutableMapOf<String, String>()
        fun find(value: String): String {
            val p = parent.getOrPut(value) { value }
            if (p == value) return value
            val root = find(p)
            parent[value] = root
            return root
        }
        fun union(first: String, second: String) {
            val a = find(first)
            val b = find(second)
            if (a != b) parent[b] = a
        }
    }

    fun build(
        bookKey: String,
        fileHash: String,
        elements: List<IndexedTextElement>,
        descriptors: List<ResourceDescriptor>,
        premiseSources: List<PremiseSource>,
        progress: (Int, String) -> Unit = { _, _ -> },
        onProgress: (CodexProgress) -> Unit = {},
        journalOnly: Boolean = false,
    ): BookBrainData {
        onProgress(CodexProgress(CodexStage.NAMES, detail = "Preparing text structure"))
        val structured = structureElements(elements, descriptors)
        val genuinePremise = premiseSources.filter {
            it.type != PremiseSourceType.METADATA_TITLE_AUTHOR
        }
        progress(10, "Reading book structure")
        val spans = mutableListOf<CandidateSpan>()
        val nameTotal = structured.size + genuinePremise.size
        structured.forEachIndexed { index, element ->
            reportCodexWork(onProgress, CodexStage.NAMES, index, nameTotal, "passages")
            if (index % 250 == 0) {
                progress(10 + (index * 35 / max(1, structured.size)), "Finding names and places")
            }
            spans += candidateSpans(element)
        }
        genuinePremise.forEachIndexed { index, source ->
            reportCodexWork(onProgress, CodexStage.NAMES, structured.size + index, nameTotal, "passages")
            val pseudo = IndexedTextElement(
                ordinal = source.elementOrdinal ?: -10_000,
                resourceIndex = source.resourceIndex,
                href = source.href,
                chapter = source.label,
                text = source.text,
                role = source.type.label,
            )
            spans += candidateSpans(pseudo, premise = true, sourceLabel = source.label, forced = true)
        }

        reportCodexWork(onProgress, CodexStage.NAMES, nameTotal, nameTotal, "passages")
        onProgress(CodexProgress(CodexStage.ALIASES, detail = "Checking alias patterns"))
        val explicitAliases = explicitAliasPairs(structured, genuinePremise)
        onProgress(CodexProgress(CodexStage.ALIASES, detail = "Grouping matching names"))
        val groups = groupCandidates(spans, explicitAliases)
        progress(55, "Resolving aliases")
        val entities = mutableListOf<BrainEntity>()
        val mentions = mutableListOf<BrainMention>()
        val aliasToEntity = mutableMapOf<String, String>()

        groups.forEachIndexed { index, group ->
            reportCodexWork(onProgress, CodexStage.ALIASES, index, groups.size, "name groups")
            val canonical = canonicalName(group)
            val id = entityId(canonical)
            val aliases = group.map { it.name }
                .distinctBy { normalize(it) }
                .filter { normalize(it) != normalize(canonical) }
                .map { alias ->
                    val first = group.filter { normalize(it.name) == normalize(alias) }
                        .minWith(compareBy<CandidateSpan> { if (it.premise) -1 else it.element.ordinal }
                            .thenBy { it.start })
                    BrainAlias(
                        name = alias,
                        normalized = normalize(alias),
                        firstOrdinal = if (first.premise) -1 else first.element.ordinal,
                        firstStart = first.start,
                        explicit = explicitAliases.any { pair ->
                            normalize(pair.first) == normalize(alias) ||
                                normalize(pair.second) == normalize(alias)
                        },
                        premise = first.premise,
                    )
                }
            val firstSpan = group.minWith(
                compareBy<CandidateSpan> { if (it.premise) -1 else it.element.ordinal }.thenBy { it.start },
            )
            val typeAndConfidence = classify(canonical, group)
            entities += BrainEntity(
                id = id,
                name = canonical,
                type = typeAndConfidence.first,
                confidence = typeAndConfidence.second,
                aliases = aliases,
                firstOrdinal = if (firstSpan.premise) -1 else firstSpan.element.ordinal,
                firstStart = firstSpan.start,
            )
            aliasToEntity[normalize(canonical)] = id
            aliasToEntity[compact(canonical)] = id
            aliases.forEach {
                aliasToEntity[it.normalized] = id
                aliasToEntity[compact(it.name)] = id
            }
            group.forEach { span ->
                mentions += BrainMention(
                    entityId = id,
                    alias = span.name,
                    elementOrdinal = if (span.premise) -1 else span.element.ordinal,
                    start = span.start,
                    end = span.end,
                    chapter = span.element.chapter,
                    sentence = span.sentence.text,
                    explanatoryScore = explanatoryScore(span),
                    premise = span.premise,
                    sourceLabel = span.sourceLabel,
                )
            }
        }

        reportCodexWork(onProgress, CodexStage.ALIASES, groups.size, groups.size, "name groups")
        val facts: List<BrainFact>
        val edges: List<BrainEdge>
        if (journalOnly) {
            facts = emptyList()
            edges = emptyList()
        } else {
            progress(70, "Extracting facts and relationships")
            onProgress(CodexProgress(CodexStage.FACTS, detail = "Preparing fact patterns"))
            facts = extractFacts(structured, genuinePremise, entities, aliasToEntity, onProgress)
            onProgress(CodexProgress(CodexStage.CONNECTIONS, detail = "Grouping shared passages"))
            edges = coOccurrenceEdges(mentions, onProgress)
        }
        progress(90, "Finishing Book Brain")
        onProgress(CodexProgress(CodexStage.RESULTS, detail = "Sorting indexed evidence"))
        return BookBrainData(
            bookKey = bookKey,
            fileHash = fileHash,
            indexVersion = INDEX_VERSION,
            elements = structured,
            descriptors = descriptors,
            premiseSources = genuinePremise,
            entities = entities.sortedWith(compareBy<BrainEntity> { it.firstOrdinal }.thenBy { it.name }),
            mentions = mentions.sortedWith(
                compareBy<BrainMention> { it.elementOrdinal }.thenBy { it.start },
            ),
            facts = facts.sortedWith(
                compareBy<BrainFact> { it.elementOrdinal }.thenBy { it.start }
                    .thenBy { it.kind.rank },
            ),
            edges = edges,
            journalOnly = journalOnly,
        )
    }

    fun structureElements(
        elements: List<IndexedTextElement>,
        descriptors: List<ResourceDescriptor>,
    ): List<IndexedTextElement> {
        var currentSection = ""
        var scene = 0
        var previousResource = -1
        return elements.sortedBy { it.ordinal }.map { element ->
            if (element.resourceIndex != previousResource) {
                scene = 0
                previousResource = element.resourceIndex
                val descriptor = descriptors.getOrNull(element.resourceIndex)
                currentSection = descriptor?.chapter?.takeIf { it.isNotBlank() }
                    ?: descriptor?.title?.takeIf {
                        it.isNotBlank() && headingKind(it) != HeadingKind.DOCUMENT
                    }
                    ?: element.chapter.takeIf { it.isNotBlank() && headingKind(it) != HeadingKind.DOCUMENT }
                    ?: "Section ${element.resourceIndex + 1}"
            }
            val kind = if (element.role.contains("heading", ignoreCase = true)) {
                headingKind(element.text, element.role)
            } else {
                HeadingKind.OTHER
            }
            if (kind == HeadingKind.STRUCTURAL) {
                currentSection = element.text.trim()
                scene = 0
            }
            if (element.text.trim() in setOf("* * *", "***", "• • •", "---")) scene++
            val chapter = when {
                kind == HeadingKind.DOCUMENT -> currentSection
                currentSection.isNotBlank() -> currentSection
                else -> element.chapter
            }
            element.copy(
                chapter = chapter,
                sectionTitle = currentSection,
                sceneIndex = scene,
                headingKind = kind.name,
            )
        }
    }

    private fun sentences(text: String): List<SentenceSpan> {
        if (text.isBlank()) return emptyList()
        val result = mutableListOf<SentenceSpan>()
        var start = 0
        var i = 0
        while (i < text.length) {
            val c = text[i]
            val abbreviatedTitle = c == '.' && i + 1 < text.length &&
                text[i + 1].isWhitespace() &&
                text.substring(maxOf(start, i - 10), i).takeLastWhile { it.isLetter() }.lowercase(Locale.ROOT) in
                    setOf("dr", "mr", "mrs", "ms", "prof", "sr", "jr")
            val boundary = c == '\n' || (!abbreviatedTitle && (c == '.' || c == '!' || c == '?') &&
                (i + 1 >= text.length || text[i + 1].isWhitespace() || text[i + 1] in "\"”’)]"))
            if (boundary) {
                val end = if (c == '\n') i else i + 1
                val raw = text.substring(start, end)
                val trimmed = raw.trim()
                if (trimmed.isNotEmpty()) {
                    val offset = raw.indexOf(trimmed)
                    result += SentenceSpan(trimmed, start + offset, start + offset + trimmed.length)
                }
                start = i + 1
            }
            i++
        }
        if (start < text.length) {
            val raw = text.substring(start)
            val trimmed = raw.trim()
            if (trimmed.isNotEmpty()) {
                val offset = raw.indexOf(trimmed)
                result += SentenceSpan(trimmed, start + offset, start + offset + trimmed.length)
            }
        }
        return result
    }

    private fun candidateSpans(
        element: IndexedTextElement,
        premise: Boolean = false,
        sourceLabel: String = "",
        forced: Boolean = false,
    ): List<CandidateSpan> {
        if (!premise && element.headingKind == HeadingKind.DOCUMENT.name) return emptyList()
        val result = mutableListOf<CandidateSpan>()
        val titlePattern = "(?:Dr|Doctor|Mr|Mrs|Ms|Miss|Professor|Captain|King|Queen|Prince|Princess|Lord|Lady|Sir|Dame|Father|Mother|Sister|Brother|General|Colonel|Major|Sergeant|Officer|Judge|Senator)\\.?"
        val nameToken = "(?:\\p{Lu}[\\p{L}'’.-]*|\\p{Lu}{2,}[0-9]*|[A-Z][a-z]+[A-Z][A-Za-z0-9]*)"
        val connector = "(?:of|the|de|van|von|der|den|ten|ter|and|for)"
        val pattern = Regex(
            """\b(?:$titlePattern\s+)?$nameToken(?:\s+(?:$connector\s+)?$nameToken){0,5}(?:['’]s)?\b""",
        )
        sentences(element.text).forEach { sentence ->
            pattern.findAll(sentence.text).forEach { match ->
                var name = match.value.trim().trim(',', ';', ':', '(', ')', '[', ']', '"', '“', '”')
                if (PRONOUN_CONTRACTION.containsMatchIn(name)) return@forEach
                val article = Regex("""^(?:The|A|An)\s+""").find(name)?.value.orEmpty()
                name = name.removePrefix(article)
                name = name.replace(Regex("""['’]s$"""), "").trimEnd('.')
                name = name.replace(Regex("""\s+(of|the|de|van|von|der|den|ten|ter|and|for)$""", RegexOption.IGNORE_CASE), "")
                val nameStart = match.range.first + article.length
                if (!isCandidateName(name, sentence.text, nameStart, forced)) return@forEach
                result += CandidateSpan(
                    name = name,
                    element = element,
                    start = sentence.start + nameStart,
                    end = sentence.start + nameStart + name.length,
                    sentence = sentence,
                    premise = premise,
                    sourceLabel = sourceLabel,
                    forced = forced,
                )
            }
            // Lowercase species/concepts only with explicit biological cues.
            val lower = sentence.text.lowercase(Locale.ROOT)
            if (SPECIES_CUES.any { Regex("""\b$it\b""").containsMatchIn(lower) }) {
                Regex("""\b(?:a|an|the)\s+([a-z][a-z-]{3,}s?)\b""").findAll(sentence.text)
                    .forEach { match ->
                        val name = match.groupValues[1]
                        if (name in STOP_WORDS || name in GENERIC_TOKENS || name in SPECIES_CUES) {
                            return@forEach
                        }
                        val start = sentence.start + match.range.first +
                            match.value.indexOf(name)
                        result += CandidateSpan(
                            name = name,
                            element = element,
                            start = start,
                            end = start + name.length,
                            sentence = sentence,
                            premise = premise,
                            sourceLabel = sourceLabel,
                            forced = true,
                        )
                    }
            }
            // Dramatis/glossary lines: "Name — description".
            if (premise) {
                Regex("""^([A-Z][A-Za-z0-9'’.-]*(?:\s+[A-Z][A-Za-z0-9'’.-]*){0,4})\s*(?:—|–|-|:)\s+(.+)$""")
                    .find(sentence.text)?.let { match ->
                        val name = match.groupValues[1].trim()
                        if (isCandidateName(name, sentence.text, 0, forced = true)) {
                            result += CandidateSpan(
                                name, element, sentence.start, sentence.start + name.length,
                                sentence, premise, sourceLabel, forced = true,
                            )
                        }
                    }
            }
        }
        return result.distinctBy { Triple(normalize(it.name), it.start, it.end) }
    }

    private fun isCandidateName(
        name: String,
        sentence: String,
        offsetInSentence: Int,
        forced: Boolean,
    ): Boolean {
        val tokens = normalize(name).split(' ').filter { it.isNotBlank() }
        if (tokens.isEmpty()) return false
        if (PRONOUN_CONTRACTION.containsMatchIn(name)) return false
        if (tokens.first() in NON_NAME_WORDS || tokens.first() in STOP_WORDS) return false
        if (tokens.any { it in NON_NAME_WORDS }) return false
        if (tokens.size == 1 && tokens.single() in TITLES) return false
        if (tokens.all { it in STOP_WORDS }) return false
        if (tokens.size == 1 && tokens.single() in GENERIC_TOKENS) return false
        if (tokens.size == 1 && tokens.single() in STOP_WORDS) return false
        val distinctive = name.any { it.isDigit() } ||
            Regex("""[a-z][A-Z]""").containsMatchIn(name) ||
            (name.length >= 2 && name.all { it.isUpperCase() || it.isDigit() } && name.any { it.isLetter() })
        if (distinctive || tokens.size > 1 || forced) return true
        // Keep sentence-initial candidates provisionally. The grouping pass
        // requires independent evidence before accepting ordinary single words.
        return true
    }

    private fun explicitAliasPairs(
        elements: List<IndexedTextElement>,
        premiseSources: List<PremiseSource>,
    ): List<Pair<String, String>> {
        val texts = elements.filter { it.headingKind != HeadingKind.DOCUMENT.name }.map { it.text } +
            premiseSources.map { it.text }
        val pairs = linkedMapOf<String, Pair<String, String>>()
        fun add(first: String, second: String) {
            val a = cleanName(first)
            val b = cleanName(second)
            if (a.length < 2 || b.length < 2 || normalize(a) == normalize(b)) return
            pairs.putIfAbsent(listOf(normalize(a), normalize(b)).sorted().joinToString("|"), a to b)
        }
        val expanded = """([A-Z][A-Za-z0-9&'’.-]*(?:\s+(?:[A-Z][A-Za-z0-9&'’.-]*|of|the|and|for|de|van|von)){0,7})"""
        val short = """([A-Z][A-Za-z0-9&.-]{1,24})"""
        val patterns = listOf(
            Regex("""\b$expanded\s*\($short\)"""),
            Regex("""\b$short\s*\($expanded\)"""),
            Regex("""\b$expanded,?\s+(?:known as|called|nicknamed)\s+$expanded"""),
            Regex("""\b$short,?\s+short for\s+$expanded""", RegexOption.IGNORE_CASE),
        )
        texts.forEach { text ->
            patterns.forEach { pattern ->
                pattern.findAll(text).forEach { add(it.groupValues[1], it.groupValues[2]) }
            }
        }
        return pairs.values.toList()
    }

    private fun cleanName(value: String): String = value.trim()
        .trim(',', '.', ';', ':', '(', ')', '[', ']', '"', '“', '”')
        .replace(Regex("""['’]s$"""), "")
        .replace(Regex("\\s+"), " ")
        .trim()

    private fun groupCandidates(
        spans: List<CandidateSpan>,
        explicitAliases: List<Pair<String, String>>,
    ): List<List<CandidateSpan>> {
        val byName = spans.groupBy { normalize(it.name) }
        val keptNames = byName.filter { (normalized, occurrences) ->
            val display = occurrences.first().name
            val tokens = normalized.split(' ')
            val distinctive = Regex("""[a-z][A-Z]""").containsMatchIn(display) ||
                (display.length >= 2 && display.all { it.isUpperCase() || it.isDigit() } &&
                    display.any { it.isLetter() }) || display.any { it.isDigit() }
            val titlePattern = tokens.firstOrNull() in TITLES
            val dialogue = occurrences.any {
                Regex("""\b(said|asked|replied|whispered|shouted|called)\b""", RegexOption.IGNORE_CASE)
                    .containsMatchIn(it.sentence.text)
            }
            val definition = occurrences.any { explanatoryScore(it) >= 5 }
            val explicitSubject = occurrences.any { span ->
                CodexIntelligence.directSubjectCue(span.sentence.text.substring((span.end - span.sentence.start).coerceIn(0, span.sentence.text.length)))
            }
            val independentMention = occurrences.any { span ->
                val before = span.element.text.substring(span.sentence.start, span.start).trim()
                before.any { it.isLetterOrDigit() }
            }
            occurrences.any { it.forced } || (occurrences.size >= 2 && independentMention) || distinctive ||
                tokens.size > 1 || titlePattern || dialogue || definition || explicitSubject
        }.keys.toMutableSet()

        // Explicit alias targets are entities even if only named once.
        explicitAliases.forEach { (a, b) ->
            if (normalize(a) in byName || normalize(b) in byName) {
                if (normalize(a) in byName) keptNames += normalize(a)
                if (normalize(b) in byName) keptNames += normalize(b)
            }
        }

        val union = UnionFind()
        keptNames.forEach { union.find(it) }
        explicitAliases.forEach { (a, b) ->
            val na = normalize(a)
            val nb = normalize(b)
            if (na in keptNames && nb in keptNames) union.union(na, nb)
        }
        // Title + name merges with the bare name.
        keptNames.toList().forEach { normalized ->
            val tokens = normalized.split(' ')
            if (tokens.size > 1 && tokens.first() in TITLES) {
                val bare = tokens.drop(1).joinToString(" ")
                if (bare in keptNames) union.union(normalized, bare)
            }
        }
        // A named full epithet may extend an already observed title/name.
        // Require an explicit naming cue on the long form and an exact token prefix.
        // The readable-prefix graph prevents future names leaking into early profiles.
        keptNames.filter { " the " in it }.forEach { full ->
            val base = full.substringBefore(" the ")
            if (base in keptNames && base.split(' ').size >= 2 &&
                byName[full].orEmpty().any { span ->
                    val before = span.element.text.substring(span.sentence.start, span.start)
                    Regex("""\b(?:named|called|known as)\s+$""", RegexOption.IGNORE_CASE).containsMatchIn(before)
                }) {
                union.union(base, full)
            }
        }
        // First/last name only when it unambiguously belongs to one full
        // person-like name. Generic place tokens such as Park never merge.
        val ownersByToken = mutableMapOf<String, MutableList<String>>()
        keptNames.filter { ' ' in it }.forEach { full ->
            val tokens = full.split(' ').filter { it !in TITLES }
            listOfNotNull(tokens.firstOrNull(), tokens.lastOrNull()).distinct().forEach { token ->
                ownersByToken.getOrPut(token) { mutableListOf() } += full
            }
        }
        keptNames.filter { ' ' !in it && it !in GENERIC_TOKENS }.forEach { single ->
            val owners = ownersByToken[single].orEmpty().distinctBy { full -> union.find(full) }
            if (owners.size == 1) {
                val ownerSpans = byName[owners.single()].orEmpty()
                val personLike = ownerSpans.any {
                    Regex("""\b(said|asked|replied|he|she|his|her|doctor|mr|mrs|miss|captain)\b""", RegexOption.IGNORE_CASE)
                        .containsMatchIn(it.sentence.text)
                } || owners.single().split(' ').first() in TITLES
                if (personLike) union.union(single, owners.single())
            }
        }
        return keptNames.groupBy { union.find(it) }.values.map { names ->
            names.flatMap { byName[it].orEmpty() }
                .sortedWith(compareBy<CandidateSpan> { if (it.premise) -1 else it.element.ordinal }
                    .thenBy { it.start })
        }.filter { it.isNotEmpty() }
    }

    private fun canonicalName(group: List<CandidateSpan>): String {
        val counts = group.groupingBy { it.name }.eachCount()
        // Prefer a usable everyday name to a verbose named epithet when both are observed.
        val ordinary = counts.filterKeys { name -> " the " !in normalize(name) }
        return ordinary.ifEmpty { counts }.entries.sortedWith(
            compareByDescending<Map.Entry<String, Int>> { entry ->
                val tokens = normalize(entry.key).split(' ').filter { it !in TITLES }
                var score = entry.value * 2 + tokens.size * 4
                if (Regex("""[a-z][A-Z]""").containsMatchIn(entry.key)) score += 16
                if (normalize(entry.key).split(' ').firstOrNull() in TITLES) score += 2
                score
            }.thenByDescending { it.key.length },
        ).first().key
    }

    private fun classify(name: String, group: List<CandidateSpan>): Pair<BrainEntityType, Double> {
        val tokens = normalize(name).split(' ').toSet()
        val context = group.joinToString(" ") { it.sentence.text.lowercase(Locale.ROOT) }
        val scores = mutableMapOf<BrainEntityType, Int>()
        fun add(type: BrainEntityType, points: Int) {
            scores[type] = (scores[type] ?: 0) + points
        }
        // A named military unit is not a person merely because another
        // character speaks nearby. "Guard" alone can still be a surname.
        val militarySuffix = tokens.size > 1 && normalize(name).substringAfterLast(' ') in
            setOf("guard", "guards", "regiment", "battalion", "brigade", "legion", "corps", "garrison", "squadron", "militia")
        val militaryContext = group.any { span ->
            val before = span.element.text.substring(span.sentence.start, span.start)
            Regex("""\b(?:the\s+|(?:regalia|uniforms?)\s+of\s+(?:the\s+)?)$""", RegexOption.IGNORE_CASE)
                .containsMatchIn(before)
        }
        if (militarySuffix && militaryContext) add(BrainEntityType.ORGANISATION, 18)
        if (tokens.any { it in ORG_WORDS }) add(BrainEntityType.ORGANISATION, 12)
        if (tokens.any { it in PLACE_WORDS }) add(BrainEntityType.PLACE, 12)
        if (tokens.any { it in FACTION_WORDS }) add(BrainEntityType.FACTION, 4)
        if (tokens.any { it in OBJECT_WORDS }) add(BrainEntityType.OBJECT, 4)
        // Canonical names often drop honorifics ("Grant" vs "Dr. Grant").
        // Evidence from an observed alias must survive that canonicalisation.
        val titled = group.any { span ->
            val parts = normalize(span.name).split(' ')
            parts.size > 1 && parts.first() in TITLES
        }
        if (titled) add(BrainEntityType.CHARACTER, 14)
        val humanAction = Regex("""^\s+(?:said|asked|replied|whispered|shouted|smiled|nodded|looked|stood|sat|walked|thought|wondered|answered)\b""", RegexOption.IGNORE_CASE)
        if (group.any { span ->
            val after = span.element.text.substring(span.end, span.sentence.end)
            humanAction.containsMatchIn(after)
        }) add(BrainEntityType.CHARACTER, 8)
        if (group.any { span ->
                Regex("""\b${Regex.escape(span.name)}\s+(?:(?:is|was)\s+)?(?:the|a|an)\s+(?:cat|dog|horse|bird|rabbit|pet)\b""",
                    RegexOption.IGNORE_CASE).containsMatchIn(span.sentence.text)
            }) add(BrainEntityType.CHARACTER, 12)
        if (Regex("""\b(company|corporation|founded|hired|employees|chief executive|director of)\b""").containsMatchIn(context)) {
            add(BrainEntityType.ORGANISATION, 4)
        }
        if (Regex("""\b(said|asked|replied|whispered|shouted|smiled|nodded|he|she|his|her)\b""").containsMatchIn(context)) {
            add(BrainEntityType.CHARACTER, 3)
        }
        if (Regex("""\b(located in|island|city|town|village|park|kingdom|empire|arrived at|travelled to|traveled to)\b""").containsMatchIn(context)) {
            add(BrainEntityType.PLACE, 3)
        }
        // Nearby animals are not an identity claim: a scientist studying
        // dinosaurs is not a species. Require a species name or direct
        // grammatical classification of this specific entity.
        val speciesPredicate = Regex("""^\s+(?:is|was|are|were)\s+(?:(?:a|an|the)\s+)?(?:dangerous\s+|large\s+|small\s+|predatory\s+)?(?:dinosaur[s]?|species|creature[s]?|animal[s]?|predator[s]?|herbivore[s]?|carnivore[s]?)\b""", RegexOption.IGNORE_CASE)
        if (tokens.any { it in SPECIES_CUES } || group.any { span ->
                CodexIntelligence.certain(span.sentence.text) &&
                    speciesPredicate.containsMatchIn(span.element.text.substring(span.end, span.sentence.end))
            }) add(BrainEntityType.SPECIES, 11)
        if (Regex("""\b(member of|clan|guild|faction|rebellion|resistance)\b""").containsMatchIn(context)) {
            add(BrainEntityType.FACTION, 3)
        }
        val best = scores.entries.maxByOrNull { it.value }
        if (best == null || best.value <= 0) {
            val fallback = if (tokens.size > 1 && tokens.none { it in GENERIC_TOKENS }) {
                BrainEntityType.CHARACTER
            } else {
                BrainEntityType.UNKNOWN
            }
            return fallback to if (fallback == BrainEntityType.CHARACTER) 0.45 else 0.3
        }
        val confidence = min(0.95, 0.45 + best.value * 0.06 + min(0.15, group.size * 0.01))
        return best.key to confidence
    }

    private fun explanatoryScore(span: CandidateSpan): Int {
        val sentence = span.sentence.text
        val lower = sentence.lowercase(Locale.ROOT)
        var score = 0
        if (span.element.role.contains("heading", ignoreCase = true)) score -= 6
        if (span.element.headingKind == HeadingKind.DOCUMENT.name) score -= 10
        if (Regex("""\b(is|was|are|were)\s+(a|an|the)\b""").containsMatchIn(lower)) score += 5
        if (Regex("""\b${Regex.escape(span.name)}\s+(?:the|a|an)\s+(?:cat|dog|horse|bird|rabbit|pet|doctor|captain|king|queen|prince|princess|soldier|wizard|teacher|scientist|engineer)\b""",
                RegexOption.IGNORE_CASE).containsMatchIn(sentence)) score += 6
        if (Regex(""",\s+(a|an|the)\s+[^,]{3,80},""").containsMatchIn(sentence)) score += 5
        if (Regex("""\b(founded|created|built|owned|operated|runs|ran|hired|works for|worked for|member of|located in|lives in|lived in|wife|husband|sister|brother|mother|father|daughter|son)\b""").containsMatchIn(lower)) score += 4
        if (Regex("""\b(said|asked|replied|whispered|shouted)\b""").containsMatchIn(lower)) score += 2
        if (sentence.length in 40..320) score += 1
        if (normalize(sentence) == normalize(span.name)) score -= 8
        return score
    }

    // Evidence presentation must not change which entities the graph accepts.
    private fun profileEvidenceScore(mention: BrainMention): Int {
        val sentence = mention.sentence
        val lower = sentence.lowercase(Locale.ROOT)
        val subject = Regex.escape(mention.alias.lowercase(Locale.ROOT))
        var score = mention.explanatoryScore
        if (Regex("""\b$subject\s+(?:said|asked|replied|whispered|shouted|told)\b""").containsMatchIn(lower)) score -= 7
        if (Regex("""\b$subject\s+(?:was|is|had|has|wore|wears|loved|liked|enjoyed|studied|worked|lived|wanted|grew up)\b""").containsMatchIn(lower)) score += 7
        if (Regex("""\b$subject['’]s\s+(?:mother|father|sister|brother|parents|hair|eyes|age)\b""").containsMatchIn(lower)) score += 6
        if (sentence.length < 35 || sentence.trimStart().firstOrNull()?.isUpperCase() != true) score -= 3
        return score
    }

    private fun coOccurrenceEdges(mentions: List<BrainMention>, onProgress: (CodexProgress) -> Unit): List<BrainEdge> {
        val bySentence = mentions.filter { !it.premise }
            .groupBy { it.elementOrdinal to it.sentence }
        val weights = mutableMapOf<Pair<String, String>, MutableList<Int>>()
        bySentence.values.forEachIndexed { index, sentenceMentions ->
            reportCodexWork(onProgress, CodexStage.CONNECTIONS, index, bySentence.size, "passages")
            val ids = sentenceMentions.map { it.entityId }.distinct().sorted()
            for (i in ids.indices) for (j in i + 1 until ids.size) {
                val key = ids[i] to ids[j]
                weights.getOrPut(key) { mutableListOf() } += sentenceMentions.first().elementOrdinal
            }
        }
        reportCodexWork(onProgress, CodexStage.CONNECTIONS, bySentence.size, bySentence.size, "passages")
        return weights.map { (pair, ordinals) ->
            BrainEdge(pair.first, pair.second, ordinals.size, ordinals.min(), ordinals.max())
        }.sortedByDescending { it.weight }
    }

    private data class FactSource(
        val element: IndexedTextElement,
        val premise: Boolean,
        val sourceLabel: String,
    )

    private fun extractFacts(
        elements: List<IndexedTextElement>,
        premiseSources: List<PremiseSource>,
        entities: List<BrainEntity>,
        aliasToEntity: Map<String, String>,
        onProgress: (CodexProgress) -> Unit,
    ): List<BrainFact> {
        val sources = elements.filter { it.headingKind != HeadingKind.DOCUMENT.name }
            .map { FactSource(it, false, "") } +
            premiseSources.map { source ->
                FactSource(
                    IndexedTextElement(
                        ordinal = source.elementOrdinal ?: -10_000,
                        resourceIndex = source.resourceIndex,
                        href = source.href,
                        chapter = source.label,
                        text = source.text,
                        role = source.type.label,
                    ),
                    true,
                    source.label,
                )
            }
        val names = entities.flatMap { entity ->
            listOf(entity.name) + entity.aliases.map { it.name }
        }.distinctBy { normalize(it) }.sortedByDescending { it.length }
        if (names.isEmpty()) return emptyList()
        val nameAlternation = names.joinToString("|") { Regex.escape(it) }
        val intelligence = CodexIntelligence(nameAlternation)
        val facts = mutableListOf<BrainFact>()

        val entitiesById = entities.associateBy { it.id }
        fun resolve(name: String): BrainEntity? {
            val id = aliasToEntity[normalize(name)] ?: aliasToEntity[compact(name)] ?: return null
            return entitiesById[id]
        }
        fun addFact(
            source: FactSource,
            sentence: SentenceSpan,
            subjectName: String,
            kind: BrainFactKind,
            statement: String,
            objectName: String? = null,
            objectText: String = "",
            confidence: Double = 0.85,
        ) {
            val subject = resolve(subjectName) ?: return
            val cleanStatement = statement.replace(Regex("\\s+"), " ").trim()
                .trim(',', ';', ':')
            if (cleanStatement.length < 8) return
            if (objectName != null && resolve(objectName)?.id == subject.id) return
            facts += BrainFact(
                subjectId = subject.id,
                kind = kind,
                statement = cleanStatement.replaceFirstChar { it.uppercase(Locale.ROOT) } +
                    if (cleanStatement.endsWith('.')) "" else ".",
                objectId = objectName?.let { resolve(it)?.id },
                objectText = objectText.ifBlank { objectName.orEmpty() },
                elementOrdinal = if (source.premise) -1 else source.element.ordinal,
                start = sentence.start,
                end = sentence.end,
                chapter = source.element.chapter,
                evidence = sentence.text,
                confidence = confidence,
                premise = source.premise,
                sourceLabel = source.sourceLabel,
            )
        }

        // Compile the potentially large name alternation once per graph, not once per sentence.
        val endOfTarget = """(?![\p{L}\p{N}'’])(?=\s*(?:[.!?,;:]|$))"""
        val subjectGap = """(?:\s*\([^)]{1,60}\))?(?:,\s+(?:a|an|the)\s+[^,.;:]{3,100},)?\s+"""
        val factPattern0 = Regex("""\b($nameAlternation)\b(?:\s*\([^)]{1,60}\))?\s*,\s+((?:a|an|the)\s+[^,.;:]{3,100})(?:,|\.|;|:)""", RegexOption.IGNORE_CASE)
        val factPattern1 = Regex("""\b($nameAlternation)\b(?:\s*\([^)]{1,60}\))?\s+(is|was|are|were)\s+((?:a|an|the)\s+[^.;:]{3,110})(?=[.;:]|$)""", RegexOption.IGNORE_CASE)
        val factPattern2 = Regex("""\b(chief|director|manager|leader|king|queen|captain|doctor|scientist|engineer|founder|owner|head)\b""", RegexOption.IGNORE_CASE)
        val factPattern3 = Regex("""^($nameAlternation)\s*(?:—|–|-|:)\s+(.+)$""", RegexOption.IGNORE_CASE)
        val factPattern4 = Regex("""\b($nameAlternation)\b$subjectGap(works|worked)\s+for\s+($nameAlternation)$endOfTarget""", RegexOption.IGNORE_CASE)
        val factPattern5 = Regex("""\b($nameAlternation)\b\s*,\s+(?:the\s+)?(chief|director|manager|leader|king|queen|captain|doctor|scientist|engineer|founder|owner|head|commander)\s+(?:of|at|for)\s+($nameAlternation)$endOfTarget""", RegexOption.IGNORE_CASE)
        val factPattern6 = Regex("""\b($nameAlternation)\b$subjectGap(is|was)\s+(?:a\s+)?member\s+of\s+($nameAlternation)$endOfTarget""", RegexOption.IGNORE_CASE)
        val factPattern7 = Regex("""\b($nameAlternation)\b$subjectGap(founded|created|built|owns|owned|operates|operated|runs|ran)\s+($nameAlternation)$endOfTarget""", RegexOption.IGNORE_CASE)
        val factPattern8 = Regex("""\b($nameAlternation)\b$subjectGap(was|were)\s+(founded|created|built|owned|operated|run)\s+by\s+($nameAlternation)$endOfTarget""", RegexOption.IGNORE_CASE)
        val factPattern9 = Regex("""\b($nameAlternation)\b$subjectGap(lives|lived|is located|was located|is based|was based|is situated|was situated)\s+(?:in|at|on)\s+($nameAlternation)$endOfTarget""", RegexOption.IGNORE_CASE)
        // Restrict unpunctuated apposition to explicit identity nouns, not arbitrary following prose.
        val identityNouns = "cat|dog|horse|bird|rabbit|pet|doctor|captain|king|queen|prince|princess|soldier|wizard|teacher|scientist|engineer|palaeontologist|paleontologist|palaeobotanist|paleobotanist|archaeologist|biologist|mathematician|professor|researcher|physician|geologist|geneticist|botanist|technician"
        // Case-sensitive descriptive nouns: "the Queen Anne Chonk" is a name,
        // not an assertion of royal status. Never interpret a prefix of a longer known name.
        val identityPattern = Regex("""\b($nameAlternation)\b\s+(the|a|an)\s+($identityNouns)\b(?!\s+\p{Lu})""")
        val namedIdentityPattern = Regex("""\b($identityNouns)\s+(?:named|called)\s+($nameAlternation)\b""")
        val professionPattern = Regex("""\b($nameAlternation)\b\s+(?:works|worked|trained|practiced|practised)\s+as\s+(?:a|an|the)\s+($identityNouns)\b""", RegexOption.IGNORE_CASE)
        val professionBeforeName = Regex("""\b(?:the\s+)?(palaeontologist|paleontologist|palaeobotanist|paleobotanist|archaeologist|biologist|mathematician|researcher|physician|geologist|geneticist|botanist|technician)\s+($nameAlternation)\b(?!\s+\p{Lu})""")

        sources.forEachIndexed { index, source ->
            reportCodexWork(onProgress, CodexStage.FACTS, index, sources.size, "passages")
            var quoted = false
            var scanned = 0
            sentences(source.element.text).forEach { sentence ->
                // Track double-quoted dialogue across sentence boundaries inside a text block.
                while (scanned < sentence.start) {
                    when (source.element.text[scanned++]) { '“' -> quoted = true; '”' -> quoted = false; '"' -> quoted = !quoted }
                }
                val originalText = sentence.text
                val insideQuote = quoted
                while (scanned < sentence.end) {
                    when (source.element.text[scanned++]) { '“' -> quoted = true; '”' -> quoted = false; '"' -> quoted = !quoted }
                }
                if (insideQuote) return@forEach
                intelligence.regaliaEvidence(originalText).forEach { assertion ->
                    addFact(source, sentence, assertion.subject, assertion.kind, assertion.statement,
                        objectText = assertion.detail, confidence = 0.85)
                }
                for (text in CodexIntelligence.narrativeClauses(originalText)) {
                    // Explicit epithet, e.g. "Donut the cat". Retain the source wording.
                    identityPattern.findAll(text).forEach { match ->
                        val subject = resolve(match.groupValues[1]) ?: return@forEach
                        val noun = match.groupValues[3]
                        addFact(source, sentence, subject.name, BrainFactKind.DEFINITION,
                            "${subject.name} is ${match.groupValues[2]} $noun",
                            objectText = noun, confidence = 0.90)
                    }
                    namedIdentityPattern.findAll(text).forEach { match ->
                        val subject = resolve(match.groupValues[2]) ?: return@forEach
                        val noun = match.groupValues[1]
                        addFact(source, sentence, subject.name, BrainFactKind.DEFINITION,
                            "${subject.name} is ${if (noun.first() in "aeiou") "an" else "a"} $noun",
                            objectText = noun, confidence = 0.95)
                    }
                    professionPattern.findAll(text).forEach { match ->
                        addFact(source, sentence, match.groupValues[1], BrainFactKind.ROLE, match.value, confidence = 0.9)
                    }
                    professionBeforeName.findAll(text).forEach { match ->
                        val noun = match.groupValues[1]
                        val subject = resolve(match.groupValues[2]) ?: return@forEach
                        if (subject.type == BrainEntityType.CHARACTER) {
                            addFact(source, sentence, subject.name, BrainFactKind.ROLE,
                                "${subject.name} is ${if (noun.first() in "aeiou") "an" else "a"} $noun", confidence = 0.9)
                        }
                    }
                    // Definition / apposition.
                    factPattern0
                        .findAll(text).forEach { match ->
                            addFact(
                                source, sentence, match.groupValues[1], BrainFactKind.DEFINITION,
                                "${match.groupValues[1]} is ${match.groupValues[2]}",
                            )
                        }
                    factPattern1
                        .findAll(text).forEach { match ->
                            val description = match.groupValues[3].trim()
                            val kind = if (factPattern2.containsMatchIn(description)) {
                                BrainFactKind.ROLE
                            } else {
                                BrainFactKind.DEFINITION
                            }
                            addFact(
                                source, sentence, match.groupValues[1], kind,
                                "${match.groupValues[1]} ${match.groupValues[2]} $description",
                            )
                        }
                    // Dramatis/glossary definition.
                    if (source.premise) {
                        factPattern3
                            .find(text)?.let { match ->
                                addFact(
                                    source, sentence, match.groupValues[1], BrainFactKind.DEFINITION,
                                    "${match.groupValues[1]}: ${match.groupValues[2]}",
                                    confidence = 0.9,
                                )
                            }
                    }
                    // Affiliation / role at organisation.
                    factPattern4
                        .findAll(text).forEach { match ->
                            addFact(
                                source, sentence, match.groupValues[1], BrainFactKind.AFFILIATION,
                                match.value,
                                objectName = match.groupValues[3],
                            )
                        }
                    factPattern5
                        .findAll(text).forEach { match ->
                            addFact(
                                source, sentence, match.groupValues[1], BrainFactKind.ROLE,
                                "${match.groupValues[1]} is ${match.groupValues[2].trim()} of ${match.groupValues[3]}",
                                objectName = match.groupValues[3],
                            )
                        }
                    factPattern6
                        .findAll(text).forEach { match ->
                            addFact(
                                source, sentence, match.groupValues[1], BrainFactKind.MEMBERSHIP,
                                match.value,
                                objectName = match.groupValues[3],
                            )
                        }
                    // Creator / owner / operator, both directions.
                    factPattern7
                        .findAll(text).forEach { match ->
                            val verb = match.groupValues[2].lowercase(Locale.ROOT)
                            val kind = if (verb in setOf("owns", "owned")) {
                                BrainFactKind.OWNERSHIP
                            } else {
                                BrainFactKind.CREATOR_OPERATOR
                            }
                            addFact(
                                source, sentence, match.groupValues[1], kind,
                                "${match.groupValues[1]} $verb ${match.groupValues[3]}",
                                objectName = match.groupValues[3],
                            )
                            addFact(
                                source, sentence, match.groupValues[3], kind,
                                "${match.groupValues[1]} $verb ${match.groupValues[3]}",
                                objectName = match.groupValues[1],
                                confidence = 0.8,
                            )
                        }
                    factPattern8
                        .findAll(text).forEach { match ->
                            addFact(
                                source, sentence, match.groupValues[1], if (match.groupValues[3].equals("owned", true)) BrainFactKind.OWNERSHIP else BrainFactKind.CREATOR_OPERATOR,
                                match.value,
                                objectName = match.groupValues[4],
                            )
                        }
                    // Location.
                    factPattern9
                        .findAll(text).forEach { match ->
                            addFact(
                                source, sentence, match.groupValues[1], BrainFactKind.LOCATION,
                                match.value,
                                objectName = match.groupValues[3],
                            )
                        }
                    // Explicit assertions are independent of proximity; preserve the actual claim on both profiles.
                    intelligence.extract(text).forEach { assertion ->
                        addFact(source, sentence, assertion.subject, assertion.kind, assertion.statement,
                            objectName = assertion.target, objectText = assertion.detail, confidence = 0.9)
                        if (assertion.reciprocal) assertion.target?.let { target ->
                            addFact(source, sentence, target, assertion.kind, assertion.statement,
                                objectName = assertion.subject, objectText = assertion.detail, confidence = 0.9)
                        }
                    }
                }
            }
        }
        reportCodexWork(onProgress, CodexStage.FACTS, sources.size, sources.size, "passages")
        return facts.distinctBy {
            listOf(it.subjectId, it.kind.name, normalize(it.statement), it.elementOrdinal, it.premise)
                .joinToString("|")
        }
    }

    private fun revealed(ordinal: Int, start: Int, cutoff: ReadingCutoff?, wholeBook: Boolean): Boolean {
        if (wholeBook) return true
        if (ordinal < 0) return true
        val shield = cutoff ?: return false
        return ordinal < shield.elementOrdinal ||
            (ordinal == shield.elementOrdinal && start < shield.charLimit)
    }

    private fun applyOverrides(data: BookBrainData, overrides: List<BrainOverride>): BookBrainData {
        if (overrides.isEmpty()) return data
        var entities = data.entities
        var mentions = data.mentions
        var facts = data.facts
        var edges = data.edges
        overrides.forEach { override ->
            when (override.action) {
                "rename" -> entities = entities.map {
                    if (it.id == override.entityId && override.value.isNotBlank()) {
                        it.copy(name = override.value, aliases = (it.aliases + BrainAlias(
                            it.name, normalize(it.name), it.firstOrdinal, it.firstStart,
                            explicit = true, premise = it.firstOrdinal < 0,
                        )).distinctBy { alias -> alias.normalized })
                    } else it
                }
                "hide" -> entities = entities.map {
                    if (it.id == override.entityId) it.copy(hidden = true) else it
                }
                "unhide" -> entities = entities.map {
                    if (it.id == override.entityId) it.copy(hidden = false) else it
                }
                "merge" -> {
                    val source = entities.firstOrNull { it.id == override.entityId }
                    val target = entities.firstOrNull { it.id == override.targetId }
                    if (source != null && target != null && source.id != target.id) {
                        entities = entities.filterNot { it.id == source.id }.map {
                            if (it.id == target.id) {
                                it.copy(
                                    aliases = (it.aliases + BrainAlias(
                                        source.name, normalize(source.name),
                                        source.firstOrdinal, source.firstStart, explicit = true,
                                    ) + source.aliases).distinctBy { alias -> alias.normalized },
                                    firstOrdinal = min(it.firstOrdinal, source.firstOrdinal),
                                )
                            } else it
                        }
                        mentions = mentions.map {
                            if (it.entityId == source.id) it.copy(entityId = target.id) else it
                        }
                        facts = facts.map {
                            it.copy(
                                subjectId = if (it.subjectId == source.id) target.id else it.subjectId,
                                objectId = if (it.objectId == source.id) target.id else it.objectId,
                            )
                        }
                        edges = edges.map {
                            it.copy(
                                firstId = if (it.firstId == source.id) target.id else it.firstId,
                                secondId = if (it.secondId == source.id) target.id else it.secondId,
                            )
                        }.filter { it.firstId != it.secondId }
                    }
                }
                "split" -> {
                    val parent = entities.firstOrNull { it.id == override.entityId }
                    val aliasName = override.value
                    if (parent != null && aliasName.isNotBlank()) {
                        val splitId = entityId(aliasName) + "-split"
                        val moved = mentions.filter {
                            it.entityId == parent.id && normalize(it.alias) == normalize(aliasName)
                        }
                        if (moved.isNotEmpty() && entities.none { it.id == splitId }) {
                            entities = entities.map {
                                if (it.id == parent.id) {
                                    it.copy(aliases = it.aliases.filterNot { alias ->
                                        normalize(alias.name) == normalize(aliasName)
                                    })
                                } else it
                            } + parent.copy(
                                id = splitId,
                                name = aliasName,
                                aliases = emptyList(),
                                firstOrdinal = moved.minOf { it.elementOrdinal },
                                firstStart = moved.minOf { it.start },
                                hidden = false,
                            )
                            mentions = mentions.map {
                                if (it.entityId == parent.id &&
                                    normalize(it.alias) == normalize(aliasName)
                                ) it.copy(entityId = splitId) else it
                            }
                        }
                    }
                }
            }
        }
        return data.copy(entities = entities, mentions = mentions, facts = facts, edges = edges)
    }

    // Derive identities, facts and relationship weights from the readable prefix,
    // never from the full-book graph. Exclude unread partial paragraphs entirely.
    // One bounded, unmodified graph cache. Identity protects against stale data after
    // re-extraction, even when book key/hash are identical. Overrides are applied afterwards.
    private var prefixSource: BookBrainData? = null
    private var prefixLastOrdinal: Int? = null
    private var prefixGraph: BookBrainData? = null

    @Synchronized
    internal fun readablePrefix(data: BookBrainData, cutoff: ReadingCutoff?, onProgress: (CodexProgress) -> Unit = {}): BookBrainData {
        // Indexed elements are structured in ordinal order by the builder/store.
        // On a cache hit, avoid allocating a second list of the entire readable book.
        val boundaryIndex = if (cutoff == null) -1 else {
            var low = 0
            var high = data.elements.size
            while (low < high) {
                val mid = (low + high) ushr 1
                val ordinal = data.elements[mid].ordinal
                if (com.goblinengine.codex.CodexCacheKey.completeElement(ordinal, data.elements[mid].text.length, cutoff.elementOrdinal, cutoff.charLimit)) low = mid + 1
                else high = mid
            }
            low - 1
        }
        val lastOrdinal = data.elements.getOrNull(boundaryIndex)?.ordinal
        if (prefixSource === data && prefixLastOrdinal == lastOrdinal) {
            prefixGraph?.let {
                onProgress(CodexProgress(CodexStage.RESULTS, detail = "Reusing spoiler-safe index"))
                return it
            }
        }
        val elements = data.elements.subList(0, boundaryIndex + 1)
        // A persistent cache hit is permitted only for this exact fully-read prefix.
        // Never derive a safe graph from the whole-book graph.
        val key = lastOrdinal?.takeIf { data.prefixCache != null && data.fileHash.matches(Regex("[a-f0-9]{64}")) && it >= 0 }?.let {
            com.goblinengine.codex.CodexCacheKey(data.fileHash, data.indexVersion, it, data.journalOnly)
        }
        val cache = data.prefixCache
        val cached = if (key != null && cache != null) cache.load(data.bookKey, key, elements) else null
        val graph = cached?.also {
            onProgress(CodexProgress(CodexStage.RESULTS, detail = "Loaded saved spoiler-safe analysis"))
        } ?: build(data.bookKey, data.fileHash, elements, emptyList(), emptyList(), onProgress = onProgress, journalOnly = data.journalOnly).also {
            if (key != null && cache != null) {
                onProgress(CodexProgress(CodexStage.SAVE, detail = "Keeping analysis for next time"))
                cache.save(key, it)
            }
        }
        prefixSource = data
        prefixLastOrdinal = lastOrdinal
        prefixGraph = graph
        return graph
    }

    fun resolveEntity(
        data: BookBrainData,
        query: String,
        cutoff: ReadingCutoff?,
        wholeBook: Boolean,
        overrides: List<BrainOverride> = emptyList(),
    ): BrainEntity? {
        val effective = applyOverrides(if (wholeBook) data else readablePrefix(data, cutoff), overrides)
        val normalized = normalize(query).removePrefix("the ").removePrefix("a ").removePrefix("an ")
        val compactQuery = normalized.replace(" ", "")
        val visibleMentionIds = if (wholeBook) emptySet() else effective.mentions.asSequence()
            .filter { revealed(it.elementOrdinal, it.start, cutoff, false) }.map { it.entityId }.toSet()
        val visibleEntities = effective.entities.filter { entity ->
            !entity.hidden && (wholeBook || entity.firstOrdinal < 0 ||
                revealed(entity.firstOrdinal, entity.firstStart, cutoff, false) ||
                entity.id in visibleMentionIds)
        }
        return visibleEntities.firstOrNull { normalize(it.name) == normalized } ?:
            visibleEntities.firstOrNull { compact(it.name) == compactQuery } ?:
            visibleEntities.firstOrNull { entity ->
                entity.aliases.any { alias ->
                    (alias.normalized == normalized || compact(alias.name) == compactQuery) &&
                        (wholeBook || alias.premise ||
                            revealed(alias.firstOrdinal, alias.firstStart, cutoff, false))
                }
            } ?:
            visibleEntities.singleOrNull { entity ->
                val tokens = normalize(entity.name).split(' ')
                tokens.firstOrNull() in TITLES && tokens.drop(1).joinToString(" ") == normalized
            } ?:
            visibleEntities.filter {
                normalize(it.name).startsWith(normalized) && normalized.length >= 4
            }.minByOrNull { it.name.length }
    }

    fun card(
        data: BookBrainData,
        query: String,
        cutoff: ReadingCutoff?,
        wholeBook: Boolean = false,
        overrides: List<BrainOverride> = emptyList(),
        onProgress: (CodexProgress) -> Unit = {},
    ): BrainCard {
        val effective = applyOverrides(if (wholeBook) data else readablePrefix(data, cutoff, onProgress), overrides)
        onProgress(CodexProgress(CodexStage.RESULTS, detail = "Preparing profile"))
        val entity = resolveEntity(effective, query, cutoff, true, emptyList())
        val narrower = ReaderSearch.narrowerQuerySuggestion(query)
        if (entity == null) {
            return BrainCard(
                query = query,
                entity = null,
                knowledge = ContextKnowledge.UNKNOWN_YET,
                aliases = emptyList(),
                factBullets = emptyList(),
                premiseFacts = emptyList(),
                relationships = emptyList(),
                firstIntroduced = null,
                latestDevelopment = null,
                evidencePassages = emptyList(),
                mentionCount = 0,
                informativeMentionCount = 0,
                narrowerQuerySuggestion = narrower,
                wholeBook = wholeBook,
            )
        }
        val mentions = effective.mentions.filter {
            it.entityId == entity.id &&
                revealed(it.elementOrdinal, it.start, cutoff, wholeBook)
        }.sortedWith(compareBy<BrainMention> { it.elementOrdinal }.thenBy { it.start })
        val storyMentions = mentions.filter { !it.premise }
        val facts = effective.facts.filter {
            it.subjectId == entity.id &&
                revealed(it.elementOrdinal, it.start, cutoff, wholeBook)
        }
        val premiseFacts = facts.filter { it.premise }
            .sortedWith(compareBy<BrainFact> { it.kind.rank }.thenByDescending { it.confidence })
            .distinctBy { normalize(it.statement) }
            .take(4)
        val storyFacts = facts.filter { !it.premise }
            .sortedWith(
                compareBy<BrainFact> { it.kind.rank }
                    .thenByDescending { it.confidence }
                    .thenBy { it.elementOrdinal },
            )
            .distinctBy { normalize(it.statement) }
            .take(6)
        // One assertion can be both a membership/relationship and a development.
        // Keep the relationship in the connection graph, but prefer EVENT in the
        // chronological timeline even when another fact kind has a lower rank.
        val discoveries = facts.filter { !it.premise }
            .sortedWith(compareBy<BrainFact> { it.elementOrdinal }.thenBy { it.start }
                .thenBy { if (it.kind == BrainFactKind.EVENT) 0 else 1 })
            .distinctBy { normalize(it.statement) }
            .takeLast(48)
        val informative = if (effective.journalOnly) emptyList() else storyMentions.filter { profileEvidenceScore(it) > 0 }
        val knowledge = if (storyFacts.isEmpty() && premiseFacts.isEmpty() && informative.isEmpty()) {
            ContextKnowledge.UNKNOWN_YET
        } else {
            ContextKnowledge.KNOWN
        }
        val aliases = entity.aliases.filter { alias ->
            wholeBook || alias.premise ||
                revealed(alias.firstOrdinal, alias.firstStart, cutoff, false)
        }.map { it.name }.distinctBy { normalize(it) }
            .filter { normalize(it) !in GENERIC_TOKENS }
        val relationships = mutableListOf<BrainRelationship>()
        val visibleById = effective.entities.filterNot { it.hidden }.associateBy { it.id }
        facts.filter { it.objectId != null && it.kind != BrainFactKind.EVENT }
            .sortedWith(compareByDescending<BrainFact> { it.elementOrdinal }.thenByDescending { it.start })
            .forEach { fact ->
            val other = visibleById[fact.objectId]
            if (other != null && relationships.none { it.entityId == other.id && !it.heuristic }) {
                relationships += BrainRelationship(
                    entityId = other.id,
                    name = other.name,
                    label = fact.statement,
                    heuristic = false,
                    evidence = factEvidence(fact),
                )
            }
        }
        effective.edges.filter {
            it.weight >= 2 && (it.firstId == entity.id || it.secondId == entity.id) &&
                (wholeBook || revealed(it.firstOrdinal, 0, cutoff, false))
        }.sortedByDescending { it.weight }.take(5).forEach { edge ->
            val otherId = if (edge.firstId == entity.id) edge.secondId else edge.firstId
            val other = visibleById[otherId]
            if (other != null && relationships.none { it.entityId == other.id }) {
                relationships += BrainRelationship(
                    entityId = other.id,
                    name = other.name,
                    label = "Mentioned together in ${edge.weight} passages",
                    heuristic = true,
                )
            }
        }
        val rankedMentions = informative.sortedWith(
            compareByDescending<BrainMention> { profileEvidenceScore(it) }
                .thenBy { it.elementOrdinal },
        )
        val firstMention = storyMentions.firstOrNull()
        val latestFact = facts.filter { !it.premise && it.kind == BrainFactKind.EVENT }
            .maxWithOrNull(compareBy<BrainFact> { it.elementOrdinal }.thenBy { it.start })
        val evidence = (rankedMentions + listOfNotNull(storyMentions.lastOrNull()))
            .distinctBy { normalize(it.sentence) }
            .take(4)
            .map { mentionEvidence(it) }
        return BrainCard(
            query = query,
            entity = entity,
            knowledge = knowledge,
            aliases = aliases,
            factBullets = storyFacts.map { it to factEvidence(it) },
            premiseFacts = premiseFacts.map { it to factEvidence(it) },
            relationships = relationships.take(8),
            firstIntroduced = firstMention?.let { mentionEvidence(it, "First introduced") },
            latestDevelopment = latestFact?.takeIf { fact ->
                normalize(fact.evidence) != firstMention?.let { normalize(it.sentence) }
            }?.let { factEvidence(it, "Latest development") },
            evidencePassages = evidence,
            mentionCount = storyMentions.size,
            informativeMentionCount = informative.size,
            narrowerQuerySuggestion = narrower,
            wholeBook = wholeBook,
            discoveries = discoveries.map { it to factEvidence(it) },
            mentionPassages = if (effective.journalOnly) storyMentions
                .distinctBy { it.elementOrdinal to normalize(it.sentence) }
                .map { mentionEvidence(it, "Mention") } else emptyList(),
            // The facts journal uses the complete readable set, not the old
            // six-item summary or recent-event limit.
            scopedFacts = facts.filterNot { it.premise }.sortedWith(
                compareBy<BrainFact> { it.elementOrdinal }.thenBy { it.start }
                    .thenBy { it.kind.rank }.thenByDescending { it.confidence }
            ).map { it to factEvidence(it) },
        )
    }

    private fun factEvidence(fact: BrainFact, label: String = "Source"): BrainEvidence =
        BrainEvidence(
            label = if (fact.premise) fact.sourceLabel.ifBlank { "Premise evidence" } else label,
            chapter = fact.chapter,
            text = fact.evidence,
            elementOrdinal = if (fact.premise && fact.elementOrdinal < 0) null else fact.elementOrdinal,
            start = fact.start,
            end = fact.end,
            premise = fact.premise,
        )

    private fun mentionEvidence(mention: BrainMention, label: String = "Evidence"): BrainEvidence =
        BrainEvidence(
            label = label,
            chapter = mention.chapter,
            text = mention.sentence,
            elementOrdinal = if (mention.premise && mention.elementOrdinal < 0) null else mention.elementOrdinal,
            start = mention.start,
            end = mention.end,
            premise = mention.premise,
        )

    fun browser(
        data: BookBrainData,
        cutoff: ReadingCutoff?,
        query: String = "",
        type: BrainEntityType? = null,
        overrides: List<BrainOverride> = emptyList(),
        onProgress: (CodexProgress) -> Unit = {},
    ): List<BrainBrowserEntry> {
        val effective = applyOverrides(readablePrefix(data, cutoff, onProgress), overrides)
        onProgress(CodexProgress(CodexStage.RESULTS, detail = "Filtering visible entities"))
        val normalizedQuery = normalize(query)
        return effective.entities.filter { entity ->
            !entity.hidden &&
                (type == null || entity.type == type) &&
                (normalizedQuery.isBlank() ||
                    normalize(entity.name).contains(normalizedQuery) ||
                    entity.aliases.any { it.normalized.contains(normalizedQuery) })
        }.mapNotNull { entity ->
            val mentions = effective.mentions.filter {
                it.entityId == entity.id && !it.premise &&
                    revealed(it.elementOrdinal, it.start, cutoff, false)
            }
            val premiseKnown = entity.firstOrdinal < 0 ||
                effective.facts.any { it.subjectId == entity.id && it.premise }
            if (mentions.isEmpty() && !premiseKnown) return@mapNotNull null
            val latestFact = effective.facts.filter {
                it.subjectId == entity.id && !it.premise &&
                    revealed(it.elementOrdinal, it.start, cutoff, false)
            }.maxByOrNull { it.elementOrdinal }?.statement
            BrainBrowserEntry(
                entity = entity,
                mentionCount = mentions.size,
                latestFact = latestFact,
                firstChapter = mentions.minByOrNull { it.elementOrdinal }?.chapter
                    ?: "Premise",
            )
        }.sortedWith(
            compareByDescending<BrainBrowserEntry> { it.mentionCount }
                .thenBy { it.entity.name },
        )
    }
}
