package online.goblin.reader

import android.content.Context
import android.os.Bundle

internal data class ComicHistorySummary(val sessions: Long, val pages: Long, val issues: Long, val finished: Long)

internal object ComicHistoryBridge {
    const val METHOD = "comic-summary.v1"
    const val PERIOD_METHOD = "comic-period.v1"
    private const val PREFS = "comic_bridge_privacy"
    private const val KEY = "allow_summary"

    fun allowed(context: Context): Boolean =
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getBoolean(KEY, false)

    fun setAllowed(context: Context, value: Boolean): Boolean =
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().putBoolean(KEY, value).commit()

    /** Period aggregates only, with the same opt-in as the existing summary.
     * No edition IDs, titles, series, characters or individual event rows. */
    fun periodResponse(context: Context, arg: String?): Bundle {
        fun state(value: String) = Bundle().apply {
            putInt("version", 1); putString("state", value)
        }
        val period = ComicStatsPeriod.entries.firstOrNull { it.name == arg } ?: return state("invalid")
        if (!allowed(context)) return state("disabled")
        val zone = java.time.ZoneId.systemDefault()
        val today = java.time.LocalDate.now(zone)
        val report = try {
            val store = ComicEventStore(context)
            val snapshot = try { store.historySnapshot() } finally { store.close() }
            ComicStatistics.report(snapshot, period, today, zone)
        } catch (_: Exception) { return state("unavailable") }
        if (!allowed(context)) return state("disabled")
        return state("ok").apply {
            putString("period", period.name)
            putString("today", today.toString())
            putString("zone", zone.id)
            putLong("sessions", report.sessions.toLong())
            putLong("pages", report.pages)
            putLong("issues", report.activeIssues.toLong())
            putLong("finished", report.completedIssues.toLong())
            putLong("activeDays", report.activeDays.toLong())
            putLong("uniqueEditionPages", report.uniqueEditionPages)
            putStringArray("labels", report.buckets.map { it.label }.toTypedArray())
            putLongArray("bucketPages", report.buckets.map { it.pages }.toLongArray())
            putLongArray("bucketIssues", report.buckets.map { it.completed.toLong() }.toLongArray())
            putBoolean("limitedYears", report.limitedYears)
        }
    }

    /** Called only after the provider has verified the caller UID and certificate. */
    fun response(context: Context): Bundle {
        fun state(value: String) = Bundle().apply { putInt("version", 1); putString("state", value) }
        if (!allowed(context)) return state("disabled")
        val summary = try {
            val store = ComicEventStore(context)
            try { store.summary() } finally { store.close() }
        } catch (_: Exception) { return state("unavailable") }
        if (!allowed(context)) return state("disabled")
        return state("ok").apply {
            putLong("sessions", summary.sessions)
            putLong("pages", summary.pages)
            putLong("issues", summary.issues)
            putLong("finished", summary.finished)
        }
    }
}
