package online.goblin.reader

/** A reading session carries an explicit run and slot, never inferred from
 * a comic that might belong to several runs. The immediate successor is
 * authoritative even when missing or already completed. */
internal data class ComicRunCursor(val run: ComicRun, val slotId: String) {
    val index: Int = run.slots.indexOfFirst { it.id == slotId }
    init { require(!run.deleted && index >= 0) }
    val slot get() = run.slots[index]
    val next get() = run.slots.getOrNull(index + 1)
    val label get() = "${run.title} · ${index + 1}/${run.slots.size}"
}

internal enum class RunNextKind { LOCAL, ONLINE, BLOCKED, END }
internal data class RunNext(val kind: RunNextKind, val slot: ComicRunSlot?, val title: String, val prefix: String)

internal object ComicRunNavigation {
    fun resume(run: ComicRun, completed: Set<String>): ComicRunSlot? =
        run.slots.firstOrNull { it.sourceKey !in completed }

    fun next(cursor: ComicRunCursor, localAvailable: (String) -> Boolean,
             remoteAvailable: (ComicRunRemote) -> Boolean): RunNext {
        val slot = cursor.next ?: return RunNext(RunNextKind.END, null, cursor.run.title, "End of run")
        val kind = when {
            slot.localId?.let(localAvailable) == true -> RunNextKind.LOCAL
            slot.remote?.let(remoteAvailable) == true -> RunNextKind.ONLINE
            else -> RunNextKind.BLOCKED
        }
        val prefix = when (kind) {
            RunNextKind.LOCAL -> "Next in run"
            RunNextKind.ONLINE -> "Stream next in run"
            RunNextKind.BLOCKED -> "Next unavailable · view run"
            RunNextKind.END -> "End of run"
        }
        return RunNext(kind, slot, slot.label, prefix)
    }
}
