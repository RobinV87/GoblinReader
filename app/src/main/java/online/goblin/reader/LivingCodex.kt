package online.goblin.reader

/** Presentation only: never reads book text or a graph outside the already scoped BrainCard. */
internal data class CodexDiscovery(
    val title: String,
    val evidence: BrainEvidence,
)

internal data class CodexProfile(
    val name: String,
    val category: String,
    val names: List<String>,
    val overview: List<String>,
    val discoveries: List<CodexDiscovery>,
    val sources: List<BrainEvidence>,
    val confirmedConnections: List<BrainRelationship>,
    val nearbyMentions: List<BrainRelationship>,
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
        val overview = facts.distinctBy { key(it.first) }.take(4).map { display(it.first) }
        val discoveries = card.discoveries
            .sortedWith(compareBy<Pair<BrainFact, BrainEvidence>> { it.first.elementOrdinal }.thenBy { it.first.start })
            .distinctBy { key(it.first) }
            .takeLast(12)
            .map { (fact, evidence) -> CodexDiscovery(display(fact), evidence) }
        val sources = (facts.map { it.second } +
            card.discoveries.map { it.second } +
            listOfNotNull(card.firstIntroduced, card.latestDevelopment) +
            card.evidencePassages + card.premiseFacts.map { it.second })
            .distinctBy { Triple(it.elementOrdinal, it.chapter, BookBrain.normalize(it.text)) }
        return CodexProfile(
            name = entity.name,
            category = listOfNotNull(entity.type.label, descriptor?.replaceFirstChar { it.uppercase() }).distinct().joinToString(" · "),
            names = names,
            overview = overview,
            discoveries = discoveries,
            sources = sources,
            confirmedConnections = card.relationships.filterNot { it.heuristic },
            nearbyMentions = card.relationships.filter { it.heuristic },
        )
    }
}
