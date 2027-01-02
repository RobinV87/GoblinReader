package online.goblin.reader

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.time.format.FormatStyle

@Composable
internal fun ComicReadingHistory(library: List<LibraryItem>, onOpen: (Publication) -> Unit,
                                 onRun: (String) -> Unit, onSources: () -> Unit, onClose: () -> Unit) {
    val context = LocalContext.current
    var rows by remember { mutableStateOf<List<ComicHistoryIssue>?>(null) }
    var runs by remember { mutableStateOf<ComicRunState?>(null) }
    var error by remember { mutableStateOf("") }
    var runError by remember { mutableStateOf(false) }
    var query by remember { mutableStateOf("") }
    var filter by remember { mutableStateOf(ComicHistoryFilter.ALL) }
    var selected by remember { mutableStateOf<String?>(null) }
    var reload by remember { mutableIntStateOf(0) }
    val locals = remember(library) { library.filter { it.book.comic }.associateBy { it.book.id } }
    val formatter = remember { DateTimeFormatter.ofLocalizedDateTime(FormatStyle.MEDIUM, FormatStyle.SHORT)
        .withZone(ZoneId.systemDefault()) }
    fun date(value: Long) = formatter.format(Instant.ofEpochMilli(value))

    LaunchedEffect(reload) {
        rows = null
        runs = null
        error = ""
        runError = false
        try {
            rows = withContext(Dispatchers.IO) {
                val store = ComicEventStore(context)
                try { ComicHistoryRules.build(store.historySnapshot()) } finally { store.close() }
            }
        } catch (e: CancellationException) { throw e }
        catch (_: Exception) { error = "Could not read comic history. Existing data was not changed." }
        try { runs = withContext(Dispatchers.IO) { ComicRunStore(context).read() } }
        catch (e: CancellationException) { throw e }
        catch (_: Exception) { runError = true }
    }
    val filtered = remember(rows, query, filter) { ComicHistoryRules.filter(rows.orEmpty(), query, filter) }
    val detail = rows?.firstOrNull { it.id == selected }

    Dialog(onDismissRequest = { if (detail != null) selected = null else onClose() },
        properties = DialogProperties(usePlatformDefaultWidth = false)) {
        Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
            Column(Modifier.fillMaxSize().safeDrawingPadding().padding(horizontal = 16.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Row(Modifier.fillMaxWidth().padding(vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                    if (detail != null) TextButton(onClick = { selected = null }) { Text("‹ History") }
                    Text("Comic history", Modifier.weight(1f), style = MaterialTheme.typography.headlineSmall)
                    TextButton(onClick = onClose) { Text("Close") }
                }
                if (error.isNotBlank()) {
                    Text(error, color = MaterialTheme.colorScheme.error)
                    TextButton(onClick = { reload++ }) { Text("Retry") }
                } else if (rows == null) {
                    LinearProgressIndicator(Modifier.fillMaxWidth())
                } else if (detail == null) {
                    OutlinedTextField(query, { query = it.take(200) }, modifier = Modifier.fillMaxWidth(),
                        singleLine = true, label = { Text("Search read issues, series or publisher") })
                    LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        items(ComicHistoryFilter.entries) { item ->
                            FilterChip(selected = filter == item, onClick = { filter = item }, label = { Text(item.label) })
                        }
                    }
                    Text("${filtered.size} recorded issues", style = MaterialTheme.typography.labelLarge)
                    LazyColumn(Modifier.weight(1f).testTag("comic-history-list"),
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                        contentPadding = PaddingValues(bottom = 24.dp)) {
                        if (filtered.isEmpty()) item {
                            Text(if (rows.orEmpty().isEmpty()) "No recorded comic reading yet. Saved positions from older versions are not historical events."
                                else "No matching recorded issues.")
                        }
                        items(filtered, key = { it.id }) { row ->
                            Surface(onClick = { selected = row.id }, modifier = Modifier.fillMaxWidth(),
                                shape = MaterialTheme.shapes.large, color = MaterialTheme.colorScheme.surfaceContainer) {
                                Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(5.dp)) {
                                    Text(row.title, style = MaterialTheme.typography.titleMedium)
                                    Text(listOf(row.series, row.number.takeIf { it.isNotBlank() }?.let { "#$it" }.orEmpty(),
                                        row.publisher, row.year?.toString().orEmpty()).filter { it.isNotBlank() }.joinToString(" · "),
                                        style = MaterialTheme.typography.bodySmall)
                                    Text(if (row.firstCompleted != null) "Recorded complete" else "Not recorded complete",
                                        style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.primary)
                                    Text("Last read: " + date(row.lastRead), style = MaterialTheme.typography.bodySmall)
                                    Text("${row.sessions} sessions · ${row.editions.size} recorded editions", style = MaterialTheme.typography.bodySmall)
                                }
                            }
                        }
                        item {
                            Text("Only issues with recorded activity are shown. No synopses, future issues or character lists are loaded.",
                                style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            TextButton(onClick = { reload++ }) { Text("Refresh history") }
                        }
                    }
                } else {
                    val issue = detail
                    LazyColumn(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(12.dp),
                        contentPadding = PaddingValues(bottom = 24.dp)) {
                        item {
                            Text(issue.title, style = MaterialTheme.typography.headlineMedium)
                            Text(issue.firstCompleted?.let { "First recorded completion: " + date(it) } ?: "Not recorded complete")
                            Text("${issue.pagesViewed} page observations · ${issue.sessions} sessions")
                            Text("Last read: " + date(issue.lastRead), style = MaterialTheme.typography.bodySmall)
                        }
                        items(issue.editions, key = { it.edition.edition.id }) { row ->
                            val e = row.edition
                            val local = if (e.remote) null else locals[e.source]
                            val matches = runs?.let { ComicHistoryRules.runMatches(it, e) }.orEmpty()
                            Surface(Modifier.fillMaxWidth(), shape = MaterialTheme.shapes.large,
                                color = MaterialTheme.colorScheme.surfaceContainer) {
                                Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                    Text(if (e.remote) "Kavita edition" else "Local edition", style = MaterialTheme.typography.titleMedium)
                                    Text(e.metadata.title.ifBlank { issue.title })
                                    Text("${row.distinctPages} / ${e.edition.pageCount} distinct pages observed")
                                    LinearProgressIndicator(progress = { row.distinctPages.toFloat() / e.edition.pageCount },
                                        modifier = Modifier.fillMaxWidth())
                                    Text("${row.remainingUnobserved} pages not observed · ${row.sessions} sessions",
                                        style = MaterialTheme.typography.bodySmall)
                                    Text(row.firstCompleted?.let { "Completed: " + date(it) } ?: "No recorded completion for this edition",
                                        style = MaterialTheme.typography.bodySmall)
                                    if (local != null) {
                                        Button(onClick = { onOpen(local.book.copy(title = local.title, author = local.author)) }) { Text("Open local comic") }
                                        if (local.book.spine.size != e.edition.pageCount)
                                            Text("Current copy has a different page count. Historical coverage is not transferred.",
                                                style = MaterialTheme.typography.bodySmall)
                                    } else if (e.remote) {
                                        Text("Open through a matching run or browse the authenticated server.")
                                        TextButton(onClick = onSources) { Text("Browse Kavita / sources") }
                                    } else Text("Local copy no longer available. History retained.")
                                    matches.forEach { run ->
                                        TextButton(onClick = { onRun(run.id) }) { Text("View run: " + run.title) }
                                    }
                                }
                            }
                        }
                        item(key = "edition-review:" + issue.id) {
                            ComicEditionReviewPanel(issue, rows.orEmpty(), library, onHistory = { selected = it }, onOpen = onOpen)
                        }
                        if (runError) item { Text("Run lookup unavailable. History is still readable.", style = MaterialTheme.typography.bodySmall) }
                        item {
                            Text("Coverage is not a reading-position estimate. Fast page turns may not be recorded. Explicitly linked editions share issue completion, but their page sequences remain separate.",
                                style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                    }
                }
            }
        }
    }
}
