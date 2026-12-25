package online.goblin.reader

/** Presentation only: never reads book text or a graph outside the already scoped BrainCard. */
internal data class CodexDiscovery(
    val title: String,
    val evidence: BrainEvidence,
    val kind: BrainFactKind = BrainFactKind.EVENT,
)

internal data class CodexFactGroup(val title: String, val entries: List<CodexDiscovery>)

internal data class CodexProfile(
    val name: String,
    val category: String,
    val names: List<String>,
    val overview: List<String>,
    val discoveries: List<CodexDiscovery>,
    val sources: List<BrainEvidence>,
    val confirmedConnections: List<BrainRelationship>,
    val nearbyMentions: List<BrainRelationship>,
    val overviewEvidence: List<BrainEvidence> = emptyList(),
    val factGroups: List<CodexFactGroup> = emptyList(),
)

internal object LivingCodex {
    fun profile(card: BrainCard): CodexProfile? {
        val entity = card.entity ?: return null
        val facts = card.factBullets
        val identities = facts.map { it.first }.filter {
            it.kind == BrainFactKind.DEFINITION && it.objectId == null && it.objectText.isNotBlank()
        }
        val descriptor = identities.firstOrNull()?.objectText
        val names = (listOf(entity.name) + card.aliases).distinctBy(BookBrain::normalize)
        fun key(fact: BrainFact): String =
            if (fact.kind == BrainFactKind.DEFINITION && fact.objectId == null && fact.objectText.isNotBlank())
                "identity:" + BookBrain.normalize(fact.objectText)
            else BookBrain.normalize(fact.statement)
        fun display(fact: BrainFact): String {
            if (fact.kind == BrainFactKind.DEFINITION && fact.objectId == null && fact.objectText.isNotBlank()) {
                val noun = fact.objectText
                val article = if (noun.first().lowercaseChar() in "aeiou") "an" else "a"
                return "${entity.name} is $article $noun."
            }
            return fact.statement
        }
        val overviewFacts = facts.filter { it.first.kind != BrainFactKind.EVENT }.distinctBy { key(it.first) }.take(5)
        val overview = overviewFacts.map { display(it.first) }
        val overviewKeys = overviewFacts.map { key(it.first) }.toSet()
        val discoveries = card.discoveries
            .sortedWith(compareBy<Pair<BrainFact, BrainEvidence>> { it.first.elementOrdinal }.thenBy { it.first.start })
            .filter { it.first.kind == BrainFactKind.EVENT || key(it.first) !in overviewKeys }
            .distinctBy { key(it.first) }
            .takeLast(16)
            .map { (fact, evidence) -> CodexDiscovery(display(fact), evidence, fact.kind) }
        val sources = (facts.map { it.second } +
            card.discoveries.map { it.second } +
            listOfNotNull(card.firstIntroduced, card.latestDevelopment) +
            card.evidencePassages + card.premiseFacts.map { it.second })
            .distinctBy { Triple(it.elementOrdinal, it.chapter, BookBrain.normalize(it.text)) }
        // Use the original evidence-backed assertion rather than synthesize
        // a description. Dedupe the same assertion across categories, retaining
        // its first observed source and the more specific category.
        val entries = (card.scopedFacts.ifEmpty { facts + card.discoveries })
            .filter { !it.first.premise && !it.second.premise && it.first.statement.isNotBlank() }
            .sortedWith(compareBy<Pair<BrainFact, BrainEvidence>> { it.first.elementOrdinal }
                .thenBy { it.first.start }.thenBy { it.first.kind.rank })
            .distinctBy { BookBrain.normalize(it.first.statement) }
            .map { (fact, evidence) -> CodexDiscovery(fact.statement, evidence, fact.kind) }
        val sections = listOf(
            "Identity and roles" to setOf(BrainFactKind.DEFINITION, BrainFactKind.ROLE),
            "Appearance and details" to setOf(BrainFactKind.DESCRIPTION),
            "Relationships" to setOf(BrainFactKind.RELATIONSHIP),
            "Affiliations" to setOf(BrainFactKind.AFFILIATION, BrainFactKind.MEMBERSHIP),
            "Places" to setOf(BrainFactKind.LOCATION),
            "Possessions and creations" to setOf(BrainFactKind.OWNERSHIP, BrainFactKind.CREATOR_OPERATOR),
            "Story developments" to setOf(BrainFactKind.EVENT),
        )
        val factGroups = sections.mapNotNull { (title, kinds) ->
            entries.filter { it.kind in kinds }.takeIf { it.isNotEmpty() }?.let { CodexFactGroup(title, it) }
        }
        return CodexProfile(
            name = entity.name,
            category = listOfNotNull(entity.type.label, descriptor?.replaceFirstChar { it.uppercase() }).distinct().joinToString(" · "),
            names = names,
            overview = overview,
            discoveries = discoveries,
            sources = sources,
            confirmedConnections = card.relationships.filterNot { it.heuristic },
            nearbyMentions = card.relationships.filter { it.heuristic },
            factGroups = factGroups,
            overviewEvidence = if (overview.isEmpty()) card.evidencePassages
                .filter { !it.premise && it.text.isNotBlank() }
                .distinctBy { BookBrain.normalize(it.text) }.take(3) else emptyList(),
        )
    }
}
