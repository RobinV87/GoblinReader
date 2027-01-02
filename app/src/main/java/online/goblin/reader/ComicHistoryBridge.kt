package online.goblin.reader

import android.content.Context
import android.os.Bundle

internal data class ComicHistorySummary(val sessions: Long, val pages: Long, val issues: Long, val finished: Long)

internal object ComicHistoryBridge {
    const val METHOD = "comic-summary.v1"
    private const val PREFS = "comic_bridge_privacy"
    private const val KEY = "allow_summary"

    fun allowed(context: Context): Boolean =
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getBoolean(KEY, false)

    fun setAllowed(context: Context, value: Boolean): Boolean =
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().putBoolean(KEY, value).commit()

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
