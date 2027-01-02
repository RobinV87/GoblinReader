package online.goblin.reader

import android.content.Context
import org.json.JSONObject

/** A complete run revision is the recovery unit. Combining independently
 * edited slot lists would invent an order the user never selected. */
internal data class ComicRunMergePlan(
    val state: ComicRunState,
    val added: Int, val replaced: Int, val deleted: Int, val retained: Int,
    val unchanged: Int
)
internal object ComicRunRecovery {
    const val KEY = "comicRuns"

    fun export(context: Context): JSONObject =
        JSONObject(ComicRunRules.encode(ComicRunStore(context).read()))

    /** Missing on legacy backups means preserve local state, not delete runs. */
    fun decode(root: JSONObject): ComicRunState? =
        if (root.has(KEY)) ComicRunRules.decode(root.getJSONObject(KEY).toString()) else null

    data class Prepared(val expected: ComicRunState, val plan: ComicRunMergePlan)

    fun prepare(context: Context, incoming: ComicRunState?): Prepared? {
        if (incoming == null) return null
        val expected = ComicRunStore(context).read()
        return Prepared(expected, plan(expected, incoming))
    }

    fun apply(context: Context, prepared: Prepared?, finish: () -> Unit) {
        if (prepared == null) finish()
        else ComicRunStore(context).recover(prepared.expected, prepared.plan.state, finish)
    }

    fun description(prepared: Prepared?): String {
        if (prepared == null) return "No reading orders in this older backup; local runs retained."
        val plan = prepared.plan
        return "${plan.added} new runs · ${plan.replaced} newer revisions · ${plan.deleted} deletion records · " +
            "${plan.retained} older revisions ignored · ${plan.unchanged} identical records. " +
            "Newer revisions replace the complete run; timestamps determine revision order."
    }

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
