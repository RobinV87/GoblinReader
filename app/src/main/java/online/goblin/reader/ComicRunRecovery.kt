package online.goblin.reader

/** A complete run revision is the recovery unit. Combining independently
 * edited slot lists would invent an order the user never selected. */
internal data class ComicRunMergePlan(
    val state: ComicRunState,
    val added: Int, val replaced: Int, val deleted: Int, val retained: Int,
    val unchanged: Int
)
internal object ComicRunRecovery {
    fun plan(local: ComicRunState, incoming: ComicRunState): ComicRunMergePlan {
        ComicRunRules.validate(local)
        ComicRunRules.validate(incoming)
        val merged = local.runs.associateBy { it.id }.toMutableMap()
        var added = 0
        var replaced = 0
        var deleted = 0
        var retained = 0
        var unchanged = 0
        for (next in incoming.runs) {
            val old = merged[next.id]
            when {
                old == null -> {
                    merged[next.id] = next
                    if (next.deleted) deleted++ else added++
                }
                old == next -> unchanged++
                next.modified < old.modified -> retained++
                next.modified == old.modified -> {
                    // Equal-clock conflicts cannot be resolved by arbitrary
                    // device order, including competing deletion records.
                    error("Conflicting run revisions. No runs were changed.")
                }
                else -> {
                    merged[next.id] = next
                    if (next.deleted) deleted++ else replaced++
                }
            }
        }
        val state = ComicRunState(merged.values.toList())
        // Validate merged identities, collection limits AND encoded byte limit.
        ComicRunRules.decode(ComicRunRules.encode(state))
        return ComicRunMergePlan(state, added, replaced, deleted, retained, unchanged)
    }
}
