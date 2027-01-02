package online.goblin.reader

import android.content.Context
import java.util.UUID

internal enum class ComicDenAvailability { LOCAL, ONLINE, RECONNECT, MISSING }

internal data class ComicDenRun(
    val run: ComicRun, val pinned: Boolean, val completed: Int?,
    val next: ComicRunSlot?, val availability: ComicDenAvailability?,
    val unavailable: Int, val upcoming: List<ComicRunSlot>
)

internal object ComicDenRules {
    fun availability(slot: ComicRunSlot, localIds: Set<String>,
                     remoteMatches: (ComicRunRemote) -> Boolean): ComicDenAvailability = when {
        slot.localId?.let { it in localIds } == true -> ComicDenAvailability.LOCAL
        slot.remote?.let(remoteMatches) == true -> ComicDenAvailability.ONLINE
        slot.remote != null -> ComicDenAvailability.RECONNECT
        else -> ComicDenAvailability.MISSING
    }

    /** Unknown history remains unknown; the first incomplete slot is never
     * replaced with a later available one. Pinning changes display order only. */
    fun rows(state: ComicRunState, pins: Set<String>, completed: Set<String>?,
             localIds: Set<String>, remoteMatches: (ComicRunRemote) -> Boolean): List<ComicDenRun> =
        ComicRunRules.active(state).map { run ->
            val next = completed?.let { ComicRunNavigation.resume(run, it) }
            val index = next?.let { run.slots.indexOf(it) } ?: -1
            ComicDenRun(run, run.id in pins,
                completed?.let { keys -> run.slots.count { it.sourceKey in keys } },
                next, next?.let { availability(it, localIds, remoteMatches) },
                run.slots.count {
                    val status = availability(it, localIds, remoteMatches)
                    status == ComicDenAvailability.MISSING || status == ComicDenAvailability.RECONNECT
                },
                if (index >= 0) run.slots.drop(index + 1).take(3) else emptyList())
        }.sortedWith(compareByDescending<ComicDenRun> { it.pinned }
            .thenBy { it.completed != null && it.run.slots.isNotEmpty() && it.completed == it.run.slots.size }
            .thenByDescending { it.run.modified }.thenBy { it.run.id })

    fun togglePin(pins: Set<String>, id: String, activeIds: Set<String>): Set<String> {
        require(id in activeIds && UUID.fromString(id).toString() == id)
        val valid = pins.intersect(activeIds)
        return if (id in valid) valid - id else valid + id
    }
}

/** Pins are device-local presentation preferences, not reading history. */
internal class ComicDenPins(context: Context) {
    private val prefs = context.applicationContext.getSharedPreferences("comic_den", Context.MODE_PRIVATE)
    fun read(): Set<String> = synchronized(lock) {
        prefs.getStringSet("pins", emptySet()).orEmpty().toSet()
    }
    fun toggle(id: String, activeIds: Set<String>): Set<String> = synchronized(lock) {
        val next = ComicDenRules.togglePin(read(), id, activeIds)
        check(prefs.edit().putStringSet("pins", next).commit()) { "Could not save pinned runs" }
        next
    }
    companion object { private val lock = Any() }
}
