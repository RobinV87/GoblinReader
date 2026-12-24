package online.goblin.reader

/** Weighted stage completion, not a time estimate or the reader's book percentage.
 * No names, chapter titles, facts or excerpts are included in progress events. */
internal enum class CodexStage(val label: String, val start: Int, val end: Int) {
    CHECK("Checking local index", 0, 5),
    TEXT("Extracting EPUB text", 5, 25),
    SAVE("Organising and saving text index", 25, 35),
    NAMES("Finding names and places", 35, 55),
    ALIASES("Resolving names and aliases", 55, 68),
    FACTS("Extracting facts and descriptions", 68, 90),
    CONNECTIONS("Building connections", 90, 96),
    RESULTS("Preparing Codex results", 96, 100),
}

internal data class CodexProgress(
    val stage: CodexStage,
    val completed: Int = 0,
    val total: Int = 0,
    val unit: String = "",
    val detail: String = "",
) {
    init { require(completed >= 0 && total >= 0 && (total == 0 || completed <= total)) }
    val percent: Int get() = if (total == 0) stage.start else
        stage.start + ((stage.end - stage.start).toLong() * completed / total).toInt()
    val label: String get() = "Step ${stage.ordinal + 1}/${CodexStage.entries.size} · ${stage.label}"
    val description: String get() = buildString {
        if (total > 0) append("$completed / $total $unit".trim())
        if (detail.isNotBlank()) {
            if (isNotEmpty()) append(" · ")
            append(detail)
        }
    }
}

/** A per-operation mailbox: CPU and IO threads publish immutable snapshots;
 * the dialog samples them on the main thread, never retaining an Activity. */
internal class CodexProgressTracker(initial: CodexProgress? = null) {
    @Volatile var value: CodexProgress? = initial
        private set
    fun report(progress: CodexProgress) { value = progress }
}

internal fun reportCodexWork(
    report: (CodexProgress) -> Unit, stage: CodexStage,
    completed: Int, total: Int, unit: String,
) {
    // At most about 200 progress events per long loop; always report both ends.
    if (completed == total || completed % maxOf(1, total / 200) == 0)
        report(CodexProgress(stage, completed, total, unit))
}
