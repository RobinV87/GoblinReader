package online.goblin.reader

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

private data class RunNamePrompt(val title: String, val initial: String, val max: Int,
                                 val action: (String) -> Unit)
private data class RunPickerRequest(val runId: String, val slotId: String?)

/** The editor does not mark issues read or modify library files.
 * Reopening it reloads the persistent order and recorded completion. */
@Composable
internal fun ComicRunBuilder(library: List<LibraryItem>, onOpen: (Publication, ComicRunCursor) -> Unit, onClose: () -> Unit,
                             kavita: KavitaClient? = null,
                             onOpenStream: (KavitaStream, ComicRunCursor) -> Unit = { stream, _ -> stream.source.close() },
                             initialRunId: String? = null, onDownloaded: suspend () -> Unit = {}) {
    val context = LocalContext.current
    val store = remember(context) { ComicRunStore(context) }
    val scope = rememberCoroutineScope()
    var state by remember { mutableStateOf<ComicRunState?>(null) }
    var selected by remember(initialRunId) { mutableStateOf(initialRunId) }
    var estimateIndex by remember { mutableStateOf<ComicRunEstimateIndex?>(null) }
    val completed = estimateIndex?.completed
    var busy by remember { mutableStateOf(false) }
    var downloadStatus by remember { mutableStateOf("") }
    var downloading by remember { mutableStateOf(false) }
    var stopDownload by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf("") }
    var namePrompt by remember { mutableStateOf<RunNamePrompt?>(null) }
    var confirm by remember { mutableStateOf<Pair<String, () -> Unit>?>(null) }
    var picker by remember { mutableStateOf<RunPickerRequest?>(null) }
    var remotePicker by remember { mutableStateOf<RunPickerRequest?>(null) }
    var reorderRun by remember { mutableStateOf<String?>(null) }
    var discover by remember { mutableStateOf(false) }
    var reload by remember { mutableIntStateOf(0) }
    val comics = remember(library) { library.filter { it.book.comic }.associateBy { it.book.id } }
    fun localAvailable(id: String): Boolean =
        id in comics && java.io.File(context.filesDir, "books/$id.cbz").isFile
    val localPages = remember(comics) { comics.mapValues { it.value.book.spine.size } }

    LaunchedEffect(reload) {
        busy = true
        error = ""
        estimateIndex = null
        try {
            state = withContext(Dispatchers.IO) { store.read() }
            estimateIndex = withContext(Dispatchers.IO) {
                val events = ComicEventStore(context)
                try { ComicRunEstimateIndex.build(events.historySnapshot()) } finally { events.close() }
            }
        } catch (e: CancellationException) { throw e }
        catch (_: Exception) { error = if (state == null) "Reading orders could not be loaded. Existing data was not changed." else "Completion history unavailable. Reading orders are unchanged." }
        finally { busy = false }
    }

    fun change(edit: (ComicRunState) -> ComicRunState, after: (ComicRunState) -> Unit = {}) {
        val expected = state ?: return
        if (busy) return
        busy = true
        error = ""
        scope.launch {
            try {
                val next = withContext(Dispatchers.IO) { store.save(expected, edit(expected)) }
                state = next
                after(next)
            } catch (e: CancellationException) { throw e }
            catch (e: Exception) { error = e.message ?: "Reading order could not be saved." }
            finally { busy = false }
        }
    }
    fun open(item: LibraryItem, run: ComicRun, slot: ComicRunSlot) {
        if (!busy) onOpen(item.book.copy(title = item.title, author = item.author), ComicRunCursor(run, slot.id))
    }
    fun available(slot: ComicRunSlot): Boolean =
        slot.localId?.let(::localAvailable) == true || slot.remote?.let { ComicRunKavita.matches(kavita, it) } == true

    fun openRemote(run: ComicRun, slot: ComicRunSlot) {
        val remote = slot.remote ?: return
        val api = kavita ?: return
        if (busy || !ComicRunKavita.matches(api, remote)) return
        busy = true
        error = ""
        scope.launch {
            try {
                val stream = withContext(Dispatchers.IO) { ComicRunKavita.open(context, api, remote, slot.label) }
                onOpenStream(stream, ComicRunCursor(run, slot.id))
            } catch (e: CancellationException) { throw e }
            catch (_: Exception) { error = "Could not open online comic. Reconnect in Sources or assign a local copy." }
            finally { busy = false }
        }
    }
    fun downloadRun(run: ComicRun) {
        val api = kavita ?: return
        val initial = state ?: return
        if (busy) return
        val directory = java.io.File(context.filesDir, "books")
        val pending = ComicRunDownloads.pending(run) { id -> id in comics && java.io.File(directory, "$id.cbz").isFile }
        if (pending.isEmpty()) return
        busy = true
        downloading = true
        stopDownload = false
        error = ""
        scope.launch {
            var nextState = initial
            var saved = 0
            var failed = 0
            try {
                for ((index, slot) in pending.withIndex()) {
                    if (stopDownload) break
                    downloadStatus = "Downloading ${index + 1}/${pending.size} · ${slot.label}"
                    try {
                        nextState = withContext(Dispatchers.IO) {
                            ComicRunDownloads.download(context, api, directory, store, nextState, run.id, slot)
                        }
                        state = nextState
                        saved++
                    } catch (e: CancellationException) { throw e }
                    catch (_: Exception) {
                        failed++
                        // Stop at the first error rather than repeatedly hitting
                        // an unreachable server or running out of disk.
                        break
                    }
                }
                downloadStatus = "$saved of ${pending.size} online slots saved offline" +
                    when { failed > 0 -> " · stopped on error"; stopDownload -> " · stopped"; else -> "" }
                if (failed > 0) error = "Download stopped. Check storage, connection or an existing issue link. Saved copies are retained."
                onDownloaded()
                estimateIndex = withContext(Dispatchers.IO) {
                    val events = ComicEventStore(context)
                    try { ComicRunEstimateIndex.build(events.historySnapshot()) } finally { events.close() }
                }
            } catch (e: CancellationException) { throw e }
            catch (_: Exception) { error = "Could not refresh offline downloads. Reopen the run; saved copies are retained." }
            finally { downloading = false; busy = false }
        }
    }

    val current = state?.let { ComicRunRules.active(it).firstOrNull { run -> run.id == selected } }

    Dialog(onDismissRequest = {
        if (!busy) { if (current != null) selected = null else onClose() }
    }, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
            Column(Modifier.fillMaxSize().safeDrawingPadding().padding(horizontal = 16.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Row(Modifier.fillMaxWidth().padding(vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                    if (current != null) TextButton(onClick = { selected = null }, enabled = !busy) { Text("‹ Runs") }
                    Text(if (current == null) "Comic runs" else current.title,
                        modifier = Modifier.weight(1f), style = MaterialTheme.typography.headlineSmall,
                        maxLines = 2, overflow = TextOverflow.Ellipsis)
                    TextButton(onClick = onClose, enabled = !busy) { Text("Close") }
                }
                if (busy) LinearProgressIndicator(Modifier.fillMaxWidth())
                if (downloadStatus.isNotBlank()) Text(downloadStatus, style = MaterialTheme.typography.bodySmall)
                if (downloading) TextButton(onClick = { stopDownload = true }, enabled = !stopDownload) {
                    Text(if (stopDownload) "Stopping after current issue" else "Stop after current issue")
                }
                if (error.isNotBlank()) {
                    Text(error, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall)
                    TextButton(onClick = { reload++ }, enabled = !busy) { Text("Reload") }
                }
                if (state != null && current == null) {
                    Button(onClick = {
                        namePrompt = RunNamePrompt("New reading order", "", 150) { title ->
                            change({ ComicRunRules.create(it, title) }) { next -> selected = next.runs.last().id }
                        }
                    }, enabled = !busy, modifier = Modifier.fillMaxWidth().testTag("comic-run-create")) { Text("Create run") }
                    OutlinedButton(onClick = { discover = true }, enabled = !busy,
                        modifier = Modifier.fillMaxWidth().testTag("comic-run-discover")) { Text("Discover runs · heroes & events") }
                    val runs = ComicRunRules.active(requireNotNull(state))
                    LazyColumn(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(10.dp),
                        contentPadding = PaddingValues(bottom = 20.dp)) {
                        if (runs.isEmpty()) item {
                            Text("Build a reading order across different series. Reserve slots for issues you don't have yet.",
                                color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                        items(runs, key = { it.id }) { run ->
                            val available = run.slots.count { available(it) }
                            val done = completed?.let { ids -> run.slots.count { it.isComplete(ids) } }
                            Surface(onClick = { selected = run.id }, enabled = !busy,
                                modifier = Modifier.fillMaxWidth(), shape = MaterialTheme.shapes.large,
                                color = MaterialTheme.colorScheme.surfaceContainer) {
                                Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                                    Text(run.title, style = MaterialTheme.typography.titleLarge)
                                    Text("${run.slots.size} slots · $available available · ${run.slots.size - available} missing")
                                    if (done != null && run.slots.isNotEmpty()) {
                                        Text("$done / ${run.slots.size} recorded complete", style = MaterialTheme.typography.bodySmall)
                                        LinearProgressIndicator(progress = { done.toFloat() / run.slots.size },
                                            modifier = Modifier.fillMaxWidth())
                                    }
                                }
                            }
                        }
                    }
                } else if (current != null) {
                    val run = current
                    val done = completed?.let { ids -> run.slots.count { it.isComplete(ids) } }
                    val missing = run.slots.count { !available(it) }
                    Text("${run.slots.size} slots · $missing missing" +
                        (done?.let { " · $it recorded complete" } ?: ""), style = MaterialTheme.typography.bodyMedium)
                    if (done != null && run.slots.isNotEmpty()) {
                        LinearProgressIndicator(progress = { done.toFloat() / run.slots.size }, modifier = Modifier.fillMaxWidth())
                    }
                    if (run.slots.isNotEmpty()) estimateIndex?.estimate(run, localPages)?.let { estimate ->
                        Text(estimate.description(), style = MaterialTheme.typography.bodyMedium)
                        if (estimate.historicalCountSlots > 0) Text(
                            "${estimate.historicalCountSlots} slots use recorded edition lengths",
                            style = MaterialTheme.typography.bodySmall)
                    }
                    val resume = completed?.let { ComicRunNavigation.resume(run, it) }
                    if (resume != null) {
                        val index = run.slots.indexOf(resume)
                        Text("Next unread slot · ${index + 1}. ${resume.label}", style = MaterialTheme.typography.titleSmall)
                        Button(onClick = {
                            val local = comics[resume.localId]?.takeIf { localAvailable(it.book.id) }
                            if (local != null) open(local, run, resume) else openRemote(run, resume)
                        }, enabled = !busy && available(resume), modifier = Modifier.fillMaxWidth()) {
                            Text(if (!available(resume)) "Next issue unavailable" else if (resume.remote != null) "Continue online" else "Continue run")
                        }
                        if (!available(resume)) Text("Assign a copy or reconnect in Sources. This slot will not be skipped.",
                            style = MaterialTheme.typography.bodySmall)
                    } else if (completed != null && run.slots.isNotEmpty()) {
                        Text("All slots recorded complete. Read any issue again below.", style = MaterialTheme.typography.bodySmall)
                    }
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        OutlinedButton(onClick = {
                            namePrompt = RunNamePrompt("Missing issue or planned slot", "", 300) { label ->
                                change({ ComicRunRules.placeholder(it, run.id, label) })
                            }
                        }, enabled = !busy, modifier = Modifier.weight(1f)) { Text("Add slot") }
                        Button(onClick = { picker = RunPickerRequest(run.id, null) }, enabled = !busy,
                            modifier = Modifier.weight(1f)) { Text("Add comics") }
                    }
                    val downloadCount = ComicRunDownloads.pending(run, ::localAvailable).size
                    if (downloadCount > 0) OutlinedButton(onClick = {
                        confirm = "Download $downloadCount online issues for this run? Copies will be saved in your local library and linked to the original chapters. File sizes are unknown; use Wi-Fi and check free storage. Missing slots stay in place." to { downloadRun(run) }
                    }, enabled = !busy && kavita?.canStream == true, modifier = Modifier.fillMaxWidth()) {
                        Text("Download run · $downloadCount online")
                    }
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
                        TextButton(onClick = { remotePicker = RunPickerRequest(run.id, null) }, enabled = !busy) { Text("Add online") }
                        TextButton(onClick = { reorderRun = run.id }, enabled = !busy && run.slots.size > 1) { Text("Reorder") }
                        TextButton(onClick = {
                            namePrompt = RunNamePrompt("Rename run", run.title, 150) { title ->
                                change({ ComicRunRules.rename(it, run.id, title) })
                            }
                        }, enabled = !busy) { Text("Rename") }
                        TextButton(onClick = {
                            confirm = "Delete this reading order? Comics and reading history stay intact." to {
                                change({ ComicRunRules.delete(it, run.id) }) { selected = null }
                            }
                        }, enabled = !busy) { Text("Delete run") }
                    }
                    LazyColumn(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(8.dp),
                        contentPadding = PaddingValues(bottom = 24.dp)) {
                        if (run.slots.isEmpty()) item { Text("Add your first slot or select comics from the library.") }
                        itemsIndexed(run.slots, key = { _, slot -> slot.id }) { index, slot ->
                            val item = comics[slot.localId]?.takeIf { localAvailable(it.book.id) }
                            val finished = completed?.let { slot.isComplete(it) } == true
                            Surface(Modifier.fillMaxWidth(), shape = MaterialTheme.shapes.large,
                                color = MaterialTheme.colorScheme.surfaceContainer) {
                                Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                    Row(verticalAlignment = Alignment.CenterVertically) {
                                        Text("${index + 1}.", style = MaterialTheme.typography.titleMedium,
                                            color = MaterialTheme.colorScheme.primary)
                                        Spacer(Modifier.width(8.dp))
                                        Column(Modifier.weight(1f)) {
                                            Text(slot.label, style = MaterialTheme.typography.titleMedium)
                                            Text(when {
                                                item != null && slot.remote != null -> "Downloaded · offline available" +
                                                    if (finished) " · recorded complete" else ""
                                                slot.remote != null -> (if (available(slot)) "Online · matching Kavita login" else "Online · reconnect required") +
                                                    if (finished) " · recorded complete" else ""
                                                item == null && finished -> "Missing local copy · recorded complete"
                                                !slot.assigned -> "Missing · unassigned"
                                                item == null -> "Missing · assigned file unavailable"
                                                finished -> "Available · recorded complete"
                                                completed == null -> "Available · completion unknown"
                                                else -> "Available · not recorded complete"
                                            }, style = MaterialTheme.typography.bodySmall,
                                                color = MaterialTheme.colorScheme.onSurfaceVariant)
                                            if (item != null && item.title != slot.label)
                                                Text(item.title, style = MaterialTheme.typography.bodySmall)
                                        }
                                        Column {
                                            TextButton(onClick = { change({ ComicRunRules.move(it, run.id, slot.id, -1) }) },
                                                enabled = !busy && index > 0) { Text("↑ Up") }
                                            TextButton(onClick = { change({ ComicRunRules.move(it, run.id, slot.id, 1) }) },
                                                enabled = !busy && index < run.slots.lastIndex) { Text("↓ Down") }
                                        }
                                    }
                                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                        if (item != null) TextButton(onClick = { open(item, run, slot) }, enabled = !busy) { Text("Read") }
                                        else if (slot.remote != null) TextButton(onClick = { openRemote(run, slot) }, enabled = !busy && available(slot)) { Text("Stream") }
                                        TextButton(onClick = { picker = RunPickerRequest(run.id, slot.id) }, enabled = !busy) {
                                            Text(if (item == null) "Find copy" else "Change copy")
                                        }
                                        var more by remember(slot.id) { mutableStateOf(false) }
                                        Box {
                                            TextButton(onClick = { more = true }, enabled = !busy) { Text("More") }
                                            DropdownMenu(expanded = more, onDismissRequest = { more = false }) {
                                                DropdownMenuItem(text = { Text("Edit slot label") }, onClick = {
                                                    more = false
                                                    namePrompt = RunNamePrompt("Slot label", slot.label, 300) { label ->
                                                        change({ ComicRunRules.label(it, run.id, slot.id, label) })
                                                    }
                                                })
                                                DropdownMenuItem(text = { Text("Assign online comic") }, onClick = {
                                                    more = false
                                                    remotePicker = RunPickerRequest(run.id, slot.id)
                                                })
                                                if (slot.assigned) DropdownMenuItem(text = { Text("Clear assignment") }, onClick = {
                                                    more = false
                                                    change({ ComicRunRules.assign(it, run.id, slot.id, null) })
                                                })
                                                DropdownMenuItem(text = { Text("Remove slot") }, onClick = {
                                                    more = false
                                                    confirm = "Remove this slot from the reading order? The comic and history are kept." to {
                                                        change({ ComicRunRules.remove(it, run.id, slot.id) })
                                                    }
                                                })
                                            }
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
    }
    if (discover && state != null) ComicRunDiscoveryScreen(
        comics.values.filter { localAvailable(it.book.id) }, ComicRunRules.active(requireNotNull(state)),
        kavita = kavita, onClose = { discover = false }) { guide, assignments, remoteAssignments ->
        discover = false
        change({ ComicRunDiscovery.importGuide(it, guide, assignments, remoteAssignments) }) { next -> selected = next.runs.last().id }
    }
    namePrompt?.let { prompt ->
        var text by remember(prompt) { mutableStateOf(prompt.initial) }
        AlertDialog(onDismissRequest = { namePrompt = null }, title = { Text(prompt.title) },
            text = { OutlinedTextField(text, { text = it.take(prompt.max) }, singleLine = true,
                label = { Text("Name") }, modifier = Modifier.fillMaxWidth()) },
            confirmButton = { Button(onClick = { namePrompt = null; prompt.action(text) },
                enabled = text.isNotBlank() && text.none { it.isISOControl() } && !busy) { Text("Save") } },
            dismissButton = { TextButton(onClick = { namePrompt = null }) { Text("Cancel") } })
    }
    confirm?.let { prompt ->
        AlertDialog(onDismissRequest = { confirm = null }, title = { Text("Confirm") },
            text = { Text(prompt.first) },
            confirmButton = { Button(onClick = { confirm = null; prompt.second() }, enabled = !busy) { Text("Confirm") } },
            dismissButton = { TextButton(onClick = { confirm = null }) { Text("Cancel") } })
    }
    remotePicker?.let { request ->
        val run = state?.let { ComicRunRules.active(it).firstOrNull { row -> row.id == request.runId } }
        if (run != null) ComicRunRemotePicker(kavita,
            run.slots.filter { it.id != request.slotId }.mapNotNull { it.remote?.sourceId }.toSet(),
            onClose = { remotePicker = null }) { remote, label ->
            remotePicker = null
            change({ old ->
                if (request.slotId == null) ComicRunRules.appendRemote(old, run.id, remote, label)
                else ComicRunRules.assignRemote(old, run.id, request.slotId, remote)
            })
        }
    }
    reorderRun?.let { id ->
        val run = state?.let { ComicRunRules.active(it).firstOrNull { row -> row.id == id } }
        if (run != null) ComicRunReorder(run, onClose = { reorderRun = null }) { ids ->
            reorderRun = null
            change({ ComicRunRules.reorder(it, run.id, ids) })
        }
    }
    picker?.let { request ->
        val run = state?.let { ComicRunRules.active(it).firstOrNull { row -> row.id == request.runId } }
        if (run != null) ComicRunLocalPicker(run, request.slotId, comics.values.toList(), onClose = { picker = null }) { rows ->
            picker = null
            change({ old ->
                if (request.slotId == null) ComicRunRules.appendLocal(old, run.id,
                    rows.map { it.book.id to it.title.trim().take(300).ifBlank { "Untitled comic" } })
                else ComicRunRules.assign(old, run.id, request.slotId, rows.single().book.id)
            })
        }
    }
}

@Composable
private fun ComicRunLocalPicker(run: ComicRun, slotId: String?, comics: List<LibraryItem>,
                                onClose: () -> Unit, onPick: (List<LibraryItem>) -> Unit) {
    val bulk = slotId == null
    var query by remember { mutableStateOf("") }
    var unreadOnly by remember { mutableStateOf(false) }
    var selected by remember { mutableStateOf<List<String>>(emptyList()) }
    val already = run.slots.filter { it.id != slotId }.mapNotNull { it.localId }.toSet()
    val eligible = remember(comics, already) {
        comics.filterNot { it.book.id in already }.sortedWith(compareBy<LibraryItem> { LibraryRules.key(it.series) }
            .thenBy { it.number ?: Double.POSITIVE_INFINITY }.thenBy { LibraryRules.key(it.title) }.thenBy { it.book.id })
    }
    val slot = run.slots.firstOrNull { it.id == slotId }
    val suggestions = remember(slot, eligible) {
        if (slot == null) emptyMap() else ComicRunMatching.suggest(slot, eligible).associate { it.item.book.id to it.reason }
    }
    val matches = remember(eligible, query, unreadOnly, suggestions) {
        val terms = query.trim().split(Regex("\\s+")).filter { it.isNotBlank() }
        eligible.filter { item ->
            (!unreadOnly || item.status == "unread") && terms.all { term ->
                listOf(item.title, item.series, item.number?.toString().orEmpty(), item.author)
                    .any { it.contains(term, ignoreCase = true) }
            }
        }.sortedBy { it.book.id !in suggestions }
    }
    val capacity = if (bulk) ComicRunRules.MAX_SLOTS - run.slots.size else 1
    val visible = matches.take(100)
    AlertDialog(onDismissRequest = onClose, title = { Text(if (bulk) "Add local comics" else "Assign local comic") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                if (slot != null) {
                    Text("Slot: ${slot.label}", style = MaterialTheme.typography.titleSmall)
                    if (suggestions.isNotEmpty()) Text(
                        "${suggestions.size} possible ${if (suggestions.size == 1) "match" else "matches"}. Check the issue and edition before assigning.",
                        style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.primary)
                    else Text("No exact title or series/issue suggestion. Search manually.",
                        style = MaterialTheme.typography.bodySmall)
                }
                OutlinedTextField(query, { query = it.take(200) }, modifier = Modifier.fillMaxWidth(),
                    label = { Text("Search comics") }, singleLine = true)
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Checkbox(checked = unreadOnly, onCheckedChange = { unreadOnly = it })
                    Text("Library unread only", style = MaterialTheme.typography.bodySmall)
                }
                if (bulk) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text("${selected.size} selected", Modifier.weight(1f))
                        TextButton(onClick = {
                            selected = (selected + visible.map { it.book.id }).distinct().take(capacity)
                        }, enabled = capacity > 0) { Text("Select shown") }
                    }
                    Text("Added in selection order; Select shown uses series order.", style = MaterialTheme.typography.bodySmall)
                }
                LazyColumn(Modifier.fillMaxWidth().heightIn(max = 260.dp)) {
                    items(visible, key = { it.book.id }) { item ->
                        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                            if (bulk) Checkbox(checked = item.book.id in selected, onCheckedChange = { checked ->
                                selected = if (checked && selected.size < capacity) selected + item.book.id
                                else if (!checked) selected - item.book.id else selected
                            }) else RadioButton(selected = item.book.id in selected, onClick = { selected = listOf(item.book.id) })
                            Column(Modifier.weight(1f)) {
                                Text(item.title, maxLines = 2, overflow = TextOverflow.Ellipsis)
                                Text(listOfNotNull(item.series.takeIf { it.isNotBlank() }, item.number?.let { "#$it" })
                                    .joinToString(" · "), style = MaterialTheme.typography.bodySmall)
                                suggestions[item.book.id]?.let { reason ->
                                    Text("Suggested · $reason", color = MaterialTheme.colorScheme.primary,
                                        style = MaterialTheme.typography.labelSmall)
                                }
                            }
                        }
                    }
                }
                if (matches.size > visible.size) Text("Showing first 100 matches. Narrow your search.", style = MaterialTheme.typography.bodySmall)
                if (matches.isEmpty()) Text("No eligible local comics. Add a placeholder or import the issue first.")
            }
        }, confirmButton = {
            Button(onClick = {
                val byId = eligible.associateBy { it.book.id }
                onPick(selected.mapNotNull(byId::get))
            }, enabled = selected.isNotEmpty()) { Text(if (bulk) "Add ${selected.size}" else "Assign") }
        }, dismissButton = { TextButton(onClick = onClose) { Text("Cancel") } })
}
