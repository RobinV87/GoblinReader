package online.goblin.reader

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

@Composable
internal fun ComicRunDiscoveryScreen(comics: List<LibraryItem>, existing: List<ComicRun>,
    onClose: () -> Unit, onImport: (ComicRunGuide, Map<String, String>) -> Unit) {
    var query by remember { mutableStateOf("") }
    var selected by remember { mutableStateOf<ComicRunGuide?>(null) }
    var reviewed by remember(selected) { mutableStateOf<Map<String, String>>(emptyMap()) }
    val scope = rememberCoroutineScope()
    val uri = LocalUriHandler.current
    var online by remember { mutableStateOf<List<ComicRunReference>>(emptyList()) }
    var onlineQuery by remember { mutableStateOf("") }
    var searching by remember { mutableStateOf(false) }
    var message by remember { mutableStateOf("") }
    val guide = selected
    val candidates by produceState<Map<String, List<ComicRunMatching.Candidate>>?>(null, guide, comics) {
        value = null
        if (guide != null) value = withContext(Dispatchers.Default) {
            guide.issues.associateWith { label ->
                ComicRunMatching.suggest(ComicRunSlot("preview", label), comics)
            }
        }
    }
    Dialog(onDismissRequest = { if (guide != null) selected = null else onClose() },
        properties = DialogProperties(usePlatformDefaultWidth = false)) {
        Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
            Column(Modifier.fillMaxSize().safeDrawingPadding().padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    if (guide != null) TextButton(onClick = { selected = null }) { Text("‹ Discover") }
                    Text(guide?.title ?: "Discover runs", Modifier.weight(1f),
                        style = MaterialTheme.typography.headlineSmall)
                    TextButton(onClick = onClose) { Text("Close") }
                }
                if (guide == null) {
                    OutlinedTextField(query, { query = it.take(100) }, Modifier.fillMaxWidth(),
                        singleLine = true, label = { Text("Hero, villain, team or run") })
                    Text("Offline starter collection · editorial picks, not live rankings",
                        style = MaterialTheme.typography.bodySmall)
                    val matches = ComicRunDiscovery.search(query)
                    LazyColumn(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        items(matches, key = { it.title }) { entry ->
                            Surface(onClick = { selected = entry }, shape = MaterialTheme.shapes.large,
                                color = MaterialTheme.colorScheme.surfaceContainer, modifier = Modifier.fillMaxWidth()) {
                                Column(Modifier.padding(12.dp)) {
                                    Text(entry.title, style = MaterialTheme.typography.titleMedium)
                                    Text(entry.publisher + " · " + entry.kind + " · " + entry.issues.size + " issues")
                                    Text(entry.characters.joinToString(" · "), style = MaterialTheme.typography.bodySmall)
                                }
                            }
                        }
                        if (matches.isEmpty()) item { Text("No curated order matches. Try online references below.") }
                        item {
                            HorizontalDivider()
                            Text("Online discovery", style = MaterialTheme.typography.titleMedium)
                            Text("Optional Wikipedia search sends only your search text. Results are references, not verified reading orders.",
                                style = MaterialTheme.typography.bodySmall)
                            OutlinedButton(onClick = {
                                val requested = query.trim()
                                searching = true
                                onlineQuery = requested
                                online = emptyList()
                                message = ""
                                scope.launch {
                                    try {
                                        online = withContext(Dispatchers.IO) { ComicRunOnline.search(requested) }
                                        if (online.isEmpty()) message = "No references found."
                                    } catch (e: CancellationException) { throw e }
                                    catch (_: Exception) { message = "Online lookup unavailable. Offline orders still work." }
                                    finally { searching = false }
                                }
                            }, enabled = !searching && query.isNotBlank()) {
                                Text(if (searching) "Searching…" else "Search online references")
                            }
                            if (searching) LinearProgressIndicator(Modifier.fillMaxWidth())
                            if (message.isNotBlank()) Text(message, style = MaterialTheme.typography.bodySmall)
                            if (online.isNotEmpty()) Text("Wikipedia results for " + onlineQuery,
                                style = MaterialTheme.typography.labelMedium)
                        }
                        items(online, key = { it.pageId }) { reference ->
                            OutlinedButton(onClick = {
                                runCatching { uri.openUri("https://en.wikipedia.org/?curid=" + reference.pageId) }
                                    .onFailure { message = "No browser available." }
                            }, modifier = Modifier.fillMaxWidth()) { Text(reference.title) }
                        }
                    }
                } else {
                    val current = candidates
                    Text(guide.note)
                    Text("Review possible local matches before importing. Unchecked and ambiguous issues remain unassigned.",
                        style = MaterialTheme.typography.bodySmall)
                    if (current == null) LinearProgressIndicator(Modifier.fillMaxWidth())
                    else Text("${current.values.count { it.isNotEmpty() }} of ${guide.issues.size} issues have possible local matches · ${reviewed.size} selected",
                        style = MaterialTheme.typography.bodySmall)
                    LazyColumn(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        items(guide.issues) { label ->
                            val possible = current?.get(label).orEmpty()
                            val unique = possible.singleOrNull()
                            Column(Modifier.fillMaxWidth()) {
                                Text(label, style = MaterialTheme.typography.titleSmall)
                                if (unique != null) {
                                    val id = unique.item.book.id
                                    val checked = reviewed[label] == id
                                    Row(verticalAlignment = Alignment.CenterVertically) {
                                        Checkbox(checked = checked,
                                            enabled = checked || id !in reviewed.values,
                                            onCheckedChange = { yes ->
                                                reviewed = if (yes) reviewed + (label to id) else reviewed - label
                                            })
                                        Text(unique.item.title + " · " + unique.reason,
                                            style = MaterialTheme.typography.bodySmall)
                                    }
                                } else Text(when {
                                    current == null -> "Checking library…"
                                    possible.isEmpty() -> "No local match · add a copy later"
                                    else -> "${possible.size} possible editions · choose after import"
                                }, style = MaterialTheme.typography.bodySmall)
                            }
                        }
                    }
                    val duplicate = existing.any { it.title.equals(guide.title, ignoreCase = true) }
                    Button(onClick = { onImport(guide, reviewed) }, enabled = current != null && !duplicate,
                        modifier = Modifier.fillMaxWidth()) { Text(if (duplicate) "Already in your runs" else "Import reading order") }
                }
            }
        }
    }
}
