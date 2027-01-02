package online.goblin.reader

import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

@Composable
internal fun ComicEditionReviewPanel(issue: ComicHistoryIssue, history: List<ComicHistoryIssue>,
                                     library: List<LibraryItem>, onHistory: (String) -> Unit,
                                     onOpen: (Publication) -> Unit) {
    var reveal by remember(issue.id) { mutableStateOf(false) }
    var results by remember(issue.id) { mutableStateOf<List<ComicEditionSuggestion>?>(null) }
    var failed by remember(issue.id) { mutableStateOf(false) }
    val local = remember(library) { library.filter { it.book.comic }.associateBy { it.book.id } }
    LaunchedEffect(reveal, issue, history, library) {
        results = null; failed = false
        if (reveal) {
            try { results = withContext(Dispatchers.Default) { ComicEditionReview.suggest(issue, history, library) } }
            catch (e: CancellationException) { throw e }
            catch (_: Exception) { failed = true }
        }
    }
    Surface(Modifier.fillMaxWidth(), shape = MaterialTheme.shapes.large,
        color = MaterialTheme.colorScheme.surfaceContainer) {
        Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text("Possible duplicate editions", style = MaterialTheme.typography.titleMedium)
            if (!reveal) {
                Text("Compare other recorded editions and local copies. This may reveal unread comic titles.",
                    style = MaterialTheme.typography.bodySmall)
                OutlinedButton(onClick = { reveal = true }) { Text("Review possible duplicates") }
            } else {
                Text("Suggestions only. Different page counts, covers and reprints may represent different editions. Nothing is linked or deleted.",
                    style = MaterialTheme.typography.bodySmall)
                TextButton(onClick = { reveal = false }) { Text("Hide suggestions") }
                val rows = results
                when {
                    failed -> Text("Could not compare edition metadata.", color = MaterialTheme.colorScheme.error)
                    rows == null -> LinearProgressIndicator(Modifier.fillMaxWidth())
                    rows.isEmpty() -> Text("No matching unlinked copies found in recorded history or your local library.")
                    else -> {
                        Text("${rows.size}${if (rows.size == 50) "+" else ""} possible matches shown")
                        // Bound the composed list inside the surrounding history LazyColumn.
                        var limit by remember(issue.id) { mutableIntStateOf(8) }
                        rows.take(limit).forEach { suggestion ->
                            val e = suggestion.candidate
                            HorizontalDivider()
                            Text(e.title, style = MaterialTheme.typography.titleSmall)
                            Text(listOf(e.series, e.number.takeIf { it.isNotBlank() }?.let { "#$it" }.orEmpty(),
                                e.year?.toString().orEmpty(), e.volume?.let { "Vol. $it" }.orEmpty(), e.publisher,
                                "${e.pages} pages").filter { it.isNotBlank() }.joinToString(" · "),
                                style = MaterialTheme.typography.bodySmall)
                            Text(suggestion.reason + if (e.year == null || e.volume == null) " · Some edition metadata unknown" else "",
                                style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.primary)
                            val item = if (e.remote) null else local[e.source]
                            Text(when {
                                e.remote -> "Recorded Kavita source"
                                item == null -> "Recorded local copy unavailable"
                                e.recorded -> "Local copy · recorded history"
                                else -> "Local copy · no recorded history"
                            }, style = MaterialTheme.typography.bodySmall)
                            if (e.recorded) TextButton(onClick = { onHistory(e.issueId) }) { Text("View recorded issue") }
                            if (item != null) TextButton(onClick = { onOpen(item.book.copy(title = item.title, author = item.author)) }) { Text("Open copy") }
                        }
                        if (rows.size > limit) TextButton(onClick = { limit += 8 }) { Text("Show more") }
                    }
                }
                Text("To associate a verified local and Kavita issue, use Link local comic in the streamed reader. Local-to-local history merging is not supported.",
                    style = MaterialTheme.typography.bodySmall)
            }
        }
    }
}
