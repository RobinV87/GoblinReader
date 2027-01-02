package online.goblin.reader

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

@Composable
internal fun ComicDen(
    library: List<LibraryItem>, ready: Boolean, busy: Boolean, refreshToken: Int,
    kavita: KavitaClient?, cover: @Composable (Publication, Modifier) -> Unit,
    onOpen: (Publication) -> Unit, onContinue: (ComicRunCursor) -> Unit,
    onRuns: (String?) -> Unit, onStats: () -> Unit, onHistory: () -> Unit, onSources: () -> Unit,
    onImport: () -> Unit
) {
    val context = LocalContext.current
    val pinsStore = remember(context) { ComicDenPins(context) }
    val scope = rememberCoroutineScope()
    var state by remember { mutableStateOf<ComicRunState?>(null) }
    var pins by remember { mutableStateOf<Set<String>>(emptySet()) }
    var estimateIndex by remember { mutableStateOf<ComicRunEstimateIndex?>(null) }
    val completed = estimateIndex?.completed
    var loading by remember { mutableStateOf(true) }
    var pinBusy by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf("") }
    var reload by remember { mutableIntStateOf(0) }
    val comics = remember(library) { library.filter { it.book.comic } }
    val localIds = remember(comics) { comics.map { it.book.id }.toSet() }
    val localPages = remember(comics) { comics.associate { it.book.id to it.book.spine.size } }

    LaunchedEffect(refreshToken, reload, ready) {
        loading = true
        state = null
        estimateIndex = null
        error = ""
        try {
            val result = withContext(Dispatchers.IO) {
                ComicRunStore(context).read() to pinsStore.read()
            }
            state = result.first
            pins = result.second
            estimateIndex = withContext(Dispatchers.IO) {
                val store = ComicEventStore(context)
                try { ComicRunEstimateIndex.build(store.historySnapshot()) } finally { store.close() }
            }
        } catch (e: CancellationException) { throw e }
        catch (_: Exception) {
            error = if (state == null) "Reading orders unavailable. Your saved runs have not been changed."
                else "Reading history unavailable. Completion is unknown."
        } finally { loading = false }
    }
    val rows = remember(state, pins, completed, localIds, kavita) {
        state?.let { ComicDenRules.rows(it, pins, completed, localIds) { remote -> ComicRunKavita.matches(kavita, remote) } }.orEmpty()
    }
    val recent = remember(comics) { comics.filter { it.recent > 0L }.sortedByDescending { it.recent }.take(8) }
    val enabled = ready && !busy && !loading && !pinBusy
    LazyColumn(Modifier.fillMaxSize().testTag("comic-den"),
        verticalArrangement = Arrangement.spacedBy(12.dp),
        contentPadding = PaddingValues(top = 8.dp, bottom = 24.dp)) {
        item {
            Text("Comic Den", style = MaterialTheme.typography.headlineMedium)
            Text("${comics.size} local comics · ${rows.size} reading orders", style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        item {
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Button(onClick = { onRuns(null) }, enabled = ready && !busy && !pinBusy, modifier = Modifier.weight(1f)) { Text("Comic runs") }
                OutlinedButton(onClick = onStats, enabled = !busy && !pinBusy, modifier = Modifier.weight(1f)) { Text("Statistics") }
            }
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedButton(onClick = onSources, enabled = !busy && !pinBusy, modifier = Modifier.weight(1f)) { Text("Kavita / sources") }
                OutlinedButton(onClick = onImport, enabled = !busy && !pinBusy, modifier = Modifier.weight(1f)) { Text("Import comics") }
            }
            OutlinedButton(onClick = onHistory, enabled = !busy && !pinBusy,
                modifier = Modifier.fillMaxWidth().testTag("comic-history-open")) { Text("Reading history") }
        }
        if (loading) item { LinearProgressIndicator(Modifier.fillMaxWidth()) }
        if (error.isNotBlank()) item {
            Text(error, color = MaterialTheme.colorScheme.error)
            TextButton(onClick = { reload++ }, enabled = !busy && !pinBusy && !loading) { Text("Reload") }
        }
        if (state != null && rows.isEmpty() && !loading) item {
            Surface(color = MaterialTheme.colorScheme.surfaceContainer, shape = MaterialTheme.shapes.large) {
                Column(Modifier.fillMaxWidth().padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text("Your reading orders", style = MaterialTheme.typography.titleLarge)
                    Text("Create a run, reserve missing issues, and pin the stories you want to read next.")
                    TextButton(onClick = { onRuns(null) }, enabled = enabled) { Text("Build a run") }
                }
            }
        }
        if (rows.any { it.pinned }) item { Text("Pinned runs", style = MaterialTheme.typography.titleLarge) }
        items(rows.filter { it.pinned }, key = { it.run.id }) { row ->
            ComicDenRunCard(row, enabled, estimateIndex?.estimate(row.run, localPages), onPin = {
                if (enabled) {
                    pinBusy = true
                    scope.launch {
                        try {
                            val activeIds = rows.map { it.run.id }.toSet()
                            pins = withContext(Dispatchers.IO) { pinsStore.toggle(row.run.id, activeIds) }
                        } catch (e: CancellationException) { throw e }
                        catch (_: Exception) { error = "Could not update pinned runs." }
                        finally { pinBusy = false }
                    }
                }
            }, onManage = { onRuns(row.run.id) }, onContinue = onContinue, onSources = onSources)
        }
        if (rows.any { !it.pinned }) item { Text("Your runs", style = MaterialTheme.typography.titleLarge) }
        items(rows.filterNot { it.pinned }, key = { it.run.id }) { row ->
            ComicDenRunCard(row, enabled, estimateIndex?.estimate(row.run, localPages), onPin = {
                if (enabled) {
                    pinBusy = true
                    scope.launch {
                        try {
                            val activeIds = rows.map { it.run.id }.toSet()
                            pins = withContext(Dispatchers.IO) { pinsStore.toggle(row.run.id, activeIds) }
                        } catch (e: CancellationException) { throw e }
                        catch (_: Exception) { error = "Could not update pinned runs." }
                        finally { pinBusy = false }
                    }
                }
            }, onManage = { onRuns(row.run.id) }, onContinue = onContinue, onSources = onSources)
        }
        if (recent.isNotEmpty()) item {
            Text("Recently opened local comics", style = MaterialTheme.typography.titleLarge)
            Text("Standalone reading, outside a run.", style = MaterialTheme.typography.bodySmall)
        }
        items(recent, key = { "recent:" + it.book.id }) { item ->
            Surface(onClick = { onOpen(item.book.copy(title = item.title, author = item.author)) },
                enabled = enabled, color = MaterialTheme.colorScheme.surfaceContainer,
                shape = MaterialTheme.shapes.medium) {
                Row(Modifier.fillMaxWidth().padding(12.dp), verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    cover(item.book, Modifier.width(54.dp))
                    Column(Modifier.weight(1f)) {
                        Text(item.title, style = MaterialTheme.typography.titleMedium, maxLines = 2,
                            overflow = TextOverflow.Ellipsis)
                        Text(if (item.progress == null) "Local comic" else "Saved position · ${(item.progress * 100).toInt()}%",
                            style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                    Text("›")
                }
            }
        }
        item {
            Text("Run completion uses recorded reading history. A matching Kavita login permits an attempt to stream; it does not guarantee server availability.",
                style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            TextButton(onClick = { reload++ }, enabled = !busy && !loading && !pinBusy) { Text("Refresh den") }
        }
    }
}

@Composable
private fun ComicDenRunCard(row: ComicDenRun, enabled: Boolean, estimate: ComicRunPageEstimate?, onPin: () -> Unit,
                            onManage: () -> Unit, onContinue: (ComicRunCursor) -> Unit, onSources: () -> Unit) {
    Surface(Modifier.fillMaxWidth(), shape = MaterialTheme.shapes.large,
        color = MaterialTheme.colorScheme.surfaceContainer) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(row.run.title, Modifier.weight(1f), style = MaterialTheme.typography.titleLarge, maxLines = 2,
                    overflow = TextOverflow.Ellipsis)
                TextButton(onClick = onPin, enabled = enabled, modifier = Modifier.testTag("pin-run-" + row.run.id)) {
                    Text(if (row.pinned) "Unpin" else "Pin")
                }
            }
            val total = row.run.slots.size
            if (row.completed != null && total > 0) {
                Text("${row.completed} / $total recorded complete · ${row.unavailable} unavailable",
                    style = MaterialTheme.typography.bodySmall)
                LinearProgressIndicator(progress = { row.completed.toFloat() / total }, modifier = Modifier.fillMaxWidth())
            } else {
                Text("$total slots · ${row.unavailable} unavailable" +
                    if (row.completed == null) " · completion unknown" else "", style = MaterialTheme.typography.bodySmall)
            }
            if (total > 0 && estimate != null) {
                Text(estimate.description(), style = MaterialTheme.typography.bodyMedium)
                if (estimate.historicalCountSlots > 0) Text(
                    "${estimate.historicalCountSlots} slots use recorded edition lengths",
                    style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            val next = row.next
            when {
                total == 0 -> Text("Add issues to start this reading order.")
                row.completed == null -> Text("Reading history unavailable. Open the run to choose an issue manually.")
                next == null -> Text("All slots recorded complete.", color = MaterialTheme.colorScheme.primary)
                else -> {
                    Text("UP NEXT · ${row.run.slots.indexOf(next) + 1}/$total", style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.primary)
                    Text(next.label, style = MaterialTheme.typography.titleMedium)
                    when (row.availability) {
                        ComicDenAvailability.LOCAL, ComicDenAvailability.ONLINE ->
                            Button(onClick = { onContinue(ComicRunCursor(row.run, next.id)) }, enabled = enabled,
                                modifier = Modifier.fillMaxWidth()) {
                                Text(if (row.availability == ComicDenAvailability.ONLINE) "Stream next issue" else "Continue run")
                            }
                        ComicDenAvailability.RECONNECT -> {
                            Text("Matching Kavita login required. The next slot will not be skipped.", style = MaterialTheme.typography.bodySmall)
                            OutlinedButton(onClick = onSources, enabled = enabled) { Text("Reconnect in Sources") }
                        }
                        else -> {
                            Text("Next issue missing. Assign a copy before continuing.", color = MaterialTheme.colorScheme.error,
                                style = MaterialTheme.typography.bodySmall)
                            OutlinedButton(onClick = onManage, enabled = enabled) { Text("Find copy in run") }
                        }
                    }
                    if (row.upcoming.isNotEmpty()) {
                        HorizontalDivider()
                        Text("Coming up", style = MaterialTheme.typography.labelMedium)
                        row.upcoming.forEach { slot ->
                            Text("${row.run.slots.indexOf(slot) + 1}. ${slot.label}" + if (!slot.assigned) " · unassigned" else "",
                                style = MaterialTheme.typography.bodySmall, maxLines = 2, overflow = TextOverflow.Ellipsis)
                        }
                    }
                }
            }
            TextButton(onClick = onManage, enabled = enabled) { Text("View / edit run") }
        }
    }
}
