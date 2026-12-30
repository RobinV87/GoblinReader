package online.goblin.reader

import android.content.SharedPreferences
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun LibraryBrowser(
    items: List<LibraryItem>,
    state: LibraryOrganisation,
    prefs: SharedPreferences,
    query: String,
    busy: Boolean,
    change: ((LibraryOrganisation) -> LibraryOrganisation) -> Unit,
    cover: @Composable (Publication, Modifier) -> Unit,
    open: (Publication) -> Unit,
    remove: (Publication) -> Unit,
    modifier: Modifier = Modifier,
) {
    var mode by rememberSaveable { mutableStateOf(prefs.getString("libraryGroup", "BOOKS") ?: "BOOKS") }
    var order by rememberSaveable { mutableStateOf(prefs.getString("librarySort", "TITLE") ?: "TITLE") }
    var asc by rememberSaveable { mutableStateOf(prefs.getBoolean("libraryAscending", true)) }
    var view by rememberSaveable { mutableStateOf(prefs.getString("libraryView", "GRID") ?: "GRID") }
    var status by rememberSaveable { mutableStateOf(prefs.getString("libraryFilter", "ALL") ?: "ALL") }
    var format by rememberSaveable { mutableStateOf(prefs.getString("libraryFormat", "ALL") ?: "ALL") }
    var folderId by rememberSaveable { mutableStateOf<String?>(null) }
    var groupName by rememberSaveable { mutableStateOf<String?>(null) }
    var selected by remember { mutableStateOf<Set<String>>(emptySet()) }
    var editing by remember { mutableStateOf<LibraryItem?>(null) }
    var newFolder by remember { mutableStateOf(false) }
    var editingFolder by remember { mutableStateOf<LibraryFolder?>(null) }
    var deletingFolder by remember { mutableStateOf<LibraryFolder?>(null) }
    var assign by remember { mutableStateOf(false) }
    var menuBook by remember { mutableStateOf<LibraryItem?>(null) }
    var dialogError by remember { mutableStateOf("") }
    var filtersOpen by rememberSaveable { mutableStateOf(false) }
    var selecting by rememberSaveable { mutableStateOf(false) }

    val group = LibraryGroup.entries.firstOrNull { it.name == mode } ?: LibraryGroup.BOOKS
    val sort = LibrarySort.entries.firstOrNull { it.name == order } ?: LibrarySort.TITLE
    val display = LibraryView.entries.firstOrNull { it.name == view } ?: LibraryView.GRID
    val currentStatus = LibraryFilter.entries.firstOrNull { it.name == status } ?: LibraryFilter.ALL
    val currentFormat = if (group == LibraryGroup.COMICS) LibraryFormat.COMIC else LibraryFormat.entries.firstOrNull { it.name == format } ?: LibraryFormat.ALL
    val active = remember(state) { LibraryRules.activeFolders(state) }
    val currentFolder = active.firstOrNull { it.id == folderId }
    val activeIds = remember(active) { active.map { it.id }.toSet() }
    val base = remember(items, query, currentStatus, currentFormat) { LibraryRules.filter(items, query, currentStatus, currentFormat) }
    val groups = remember(base, group) { LibraryRules.groups(base, group) }
    val folders = if (group == LibraryGroup.FOLDERS) active.filter { LibraryRules.parent(state, it) == currentFolder?.id }
        .sortedBy { LibraryRules.key(it.name) } else emptyList()
    val shown = remember(base, groups, currentFolder, group, groupName, sort, asc, activeIds, query) {
        val scope = when (group) {
            LibraryGroup.BOOKS -> base
            LibraryGroup.FOLDERS -> if (currentFolder != null) base.filter { currentFolder.id in it.data?.folders.orEmpty() }
                else if (query.isNotBlank()) base
                else base.filter { item -> item.data?.folders.orEmpty().none { it in activeIds } }
            else -> if (groupName == null) emptyList() else groups.entries.firstOrNull { LibraryRules.key(it.key) == LibraryRules.key(groupName.orEmpty()) }?.value.orEmpty()
        }
        if (group == LibraryGroup.COMICS && sort == LibrarySort.SERIES) ComicShelfRules.order(scope, asc)
        else LibraryRules.sort(scope, sort, asc)
    }
    fun saveChoice(key: String, value: String) { prefs.edit().putString(key, value).apply() }
    fun switchMode(next: LibraryGroup) {
        mode = next.name; folderId = null; groupName = null; selected = emptySet()
        saveChoice("libraryGroup", mode)
        if (next in setOf(LibraryGroup.SERIES, LibraryGroup.COMICS)) { order = LibrarySort.SERIES.name; asc = true; saveChoice("librarySort", order); prefs.edit().putBoolean("libraryAscending", true).apply() }
    }
    fun toggle(id: String) { selected = if (id in selected) selected - id else selected + id }
    fun enter(id: String?) { folderId = id; selected = emptySet() }
    fun path(folder: LibraryFolder): String {
        val parts = mutableListOf(folder.name)
        var parent = LibraryRules.parent(state, folder)
        val seen = hashSetOf(folder.id)
        while (parent != null && seen.add(parent)) {
            val p = active.firstOrNull { it.id == parent } ?: break
            parts.add(0, p.name); parent = LibraryRules.parent(state, p)
        }
        return parts.joinToString(" / ")
    }
    LaunchedEffect(activeIds) { if (folderId != null && folderId !in activeIds) folderId = null }
    LaunchedEffect(items.map { it.book.id }) { selected = selected.intersect(items.map { it.book.id }.toSet()) }
    Column(modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text(group.label, style = MaterialTheme.typography.titleMedium)
                Text(listOf(sort.label, currentStatus.label, currentFormat.label, display.label).joinToString(" · "), maxLines = 2, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            TextButton(onClick = { filtersOpen = !filtersOpen }) { Text(if (filtersOpen) "Hide filters" else "Filters") }
            TextButton(onClick = { selecting = !selecting; if (!selecting) selected = emptySet() }) { Text(if (selecting) "Done" else "Select") }
        }
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            FilterChip(selected = group != LibraryGroup.COMICS, onClick = { if (group == LibraryGroup.COMICS) switchMode(LibraryGroup.BOOKS) }, label = { Text("Library") })
            FilterChip(selected = group == LibraryGroup.COMICS, onClick = { if (group != LibraryGroup.COMICS) switchMode(LibraryGroup.COMICS) }, label = { Text("Comics") })
        }
        if (filtersOpen) {
        Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
            LibraryChoice(group.label, LibraryGroup.entries.map { it.label }) { i -> switchMode(LibraryGroup.entries[i]) }
            LibraryChoice("Sort: " + sort.label, LibrarySort.entries.map { it.label }) { i ->
                val next = LibrarySort.entries[i]
                order = next.name; asc = next in setOf(LibrarySort.TITLE, LibrarySort.AUTHOR, LibrarySort.SERIES)
                saveChoice("librarySort", order); prefs.edit().putBoolean("libraryAscending", asc).apply()
            }
            OutlinedButton(onClick = { asc = !asc; prefs.edit().putBoolean("libraryAscending", asc).apply() }) { Text(if (asc) "↑" else "↓") }
            LibraryChoice(display.label, LibraryView.entries.map { it.label }) { i -> view = LibraryView.entries[i].name; saveChoice("libraryView", view) }
        }
        Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
            LibraryChoice(currentStatus.label, LibraryFilter.entries.map { it.label }) { i -> status = LibraryFilter.entries[i].name; saveChoice("libraryFilter", status); selected = emptySet() }
            if (group != LibraryGroup.COMICS) LibraryChoice(currentFormat.label, LibraryFormat.entries.map { it.label }) { i -> format = LibraryFormat.entries[i].name; saveChoice("libraryFormat", format); selected = emptySet() }
            if (group == LibraryGroup.FOLDERS) TextButton(enabled = !busy, onClick = { dialogError = ""; newFolder = true }) { Text("+ Folder") }
            else TextButton(enabled = !busy, onClick = { switchMode(LibraryGroup.FOLDERS); dialogError = ""; newFolder = true }) { Text("+ Folder") }
        }
        }
        if (group == LibraryGroup.FOLDERS && currentFolder != null) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                TextButton(onClick = { enter(LibraryRules.parent(state, currentFolder)) }) { Text("‹ Back") }
                Text(path(currentFolder), Modifier.weight(1f), maxLines = 2, overflow = TextOverflow.Ellipsis)
                TextButton(enabled = !busy, onClick = { dialogError = ""; editingFolder = currentFolder }) { Text("Edit") }
            }
        } else if (groupName != null && group !in setOf(LibraryGroup.BOOKS, LibraryGroup.FOLDERS)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                TextButton(onClick = { groupName = null; selected = emptySet() }) { Text("‹ Back") }
                Text(groupName.orEmpty(), Modifier.weight(1f), maxLines = 2, overflow = TextOverflow.Ellipsis)
            }
        }
        if (selecting || selected.isNotEmpty()) {
            Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()), verticalAlignment = Alignment.CenterVertically) {
                Text("${selected.size} selected")
                TextButton(onClick = { selected = selected + shown.map { it.book.id } }) { Text("Select all shown") }
                TextButton(enabled = !busy, onClick = { assign = true }) { Text("File in folders") }
                if (currentFolder != null) TextButton(enabled = !busy, onClick = {
                    val ids = selected; val folder = currentFolder.id
                    change { LibraryRules.assign(it, ids, folder, false) }; selected = emptySet()
                }) { Text("Remove from folder") }
                TextButton(onClick = { selected = emptySet() }) { Text("Clear") }
            }
        }
        val listingGroups = group in setOf(LibraryGroup.GENRES, LibraryGroup.AUTHORS, LibraryGroup.SERIES, LibraryGroup.COMICS) && groupName == null
        Text(if (listingGroups) "${groups.size} collections" else "${shown.size} publications" +
            if (group == LibraryGroup.FOLDERS && currentFolder == null && query.isBlank()) " · unfiled" else "",
            style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        LazyVerticalGrid(columns = if (display == LibraryView.GRID) GridCells.Adaptive(104.dp) else GridCells.Fixed(1),
            modifier = Modifier.weight(1f), horizontalArrangement = Arrangement.spacedBy(10.dp), verticalArrangement = Arrangement.spacedBy(12.dp),
            contentPadding = PaddingValues(bottom = 16.dp)) {
            if (listingGroups) {
                items(groups.entries.toList(), key = { "group:" + LibraryRules.key(it.key) }, span = { GridItemSpan(maxLineSpan) }) { entry ->
                    Card(onClick = { groupName = entry.key; selected = emptySet() }, modifier = Modifier.fillMaxWidth()) {
                        Row(Modifier.padding(14.dp), verticalAlignment = Alignment.CenterVertically) {
                            if (group == LibraryGroup.COMICS) cover(ComicShelfRules.order(entry.value).first().book, Modifier.width(64.dp))
                            else Text(if (group == LibraryGroup.SERIES) "▥" else "▤", style = MaterialTheme.typography.headlineSmall, color = MaterialTheme.colorScheme.primary)
                            Column(Modifier.weight(1f).padding(start = 12.dp)) {
                                Text(entry.key, style = MaterialTheme.typography.titleMedium)
                                if (group == LibraryGroup.COMICS) {
                                    val finished = entry.value.count { it.status == "finished" }
                                    Text("${entry.value.size} issues · $finished finished", style = MaterialTheme.typography.labelSmall)
                                    RoomProgress(finished.toFloat() / entry.value.size)
                                } else Text("${entry.value.size} publications", style = MaterialTheme.typography.labelSmall)
                            }
                            Text("›")
                        }
                    }
                }
            }
            if (group == LibraryGroup.COMICS && groupName != null && !selecting && selected.isEmpty()) {
                val resume = ComicShelfRules.resume(shown)
                if (resume != null) item(span = { GridItemSpan(maxLineSpan) }) {
                    FilledTonalButton(onClick = { open(resume.book.copy(title = resume.title, author = resume.author)) }, enabled = !busy, modifier = Modifier.fillMaxWidth()) {
                        Text((if (resume.status == "reading") "Continue · " else "Read next · ") + resume.title, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                }
            }
            items(folders, key = { "folder:" + it.id }, span = { GridItemSpan(maxLineSpan) }) { folder ->
                Card(onClick = { enter(folder.id) }, modifier = Modifier.fillMaxWidth()) {
                    Row(Modifier.padding(12.dp), verticalAlignment = Alignment.CenterVertically) {
                        Text("▰", style = MaterialTheme.typography.headlineSmall, color = MaterialTheme.colorScheme.primary)
                        Column(Modifier.weight(1f).padding(start = 12.dp)) {
                            Text(folder.name, style = MaterialTheme.typography.titleMedium)
                            val count = items.count { folder.id in it.data?.folders.orEmpty() }
                            val children = active.count { it.parent == folder.id }
                            Text("$count publications · $children folders", style = MaterialTheme.typography.labelSmall)
                        }
                        TextButton(enabled = !busy, onClick = { dialogError = ""; editingFolder = folder }) { Text("Edit") }
                        Text("›")
                    }
                }
            }
            items(shown, key = { "book:" + it.book.id }) { item ->
                val book = item.book.copy(title = item.title, author = item.author)
                val isSelected = item.book.id in selected
                Card(onClick = { if (selecting || selected.isNotEmpty()) toggle(book.id) else open(book) },
                    colors = CardDefaults.cardColors(containerColor = if (isSelected) MaterialTheme.colorScheme.secondaryContainer else MaterialTheme.colorScheme.background)) {
                    @Composable fun details() {
                        Text(item.title, maxLines = 2, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.titleSmall)
                        if (item.author.isNotBlank()) Text(item.author, maxLines = 1, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.bodySmall)
                        if (item.series.isNotBlank()) Text(item.series + (item.number?.let { " #"+ if (it % 1.0 == 0.0) it.toLong().toString() else it.toString() } ?: ""),
                            style = MaterialTheme.typography.labelSmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        if (item.status == "reading") item.progress?.let { Spacer(Modifier.height(4.dp)); RoomProgress(it) }
                        Text(if (item.status == "finished") "Finished" else if (item.status == "unread") "Unread" else item.progress?.let { "${(it * 100).toInt()}% read" } ?: "Reading",
                            style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.primary)
                    }
                    @Composable fun actions() {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            if (selecting || selected.isNotEmpty()) IconButton(onClick = { toggle(book.id) }, modifier = Modifier.size(48.dp).semantics { contentDescription = if (isSelected) "Deselect " + item.title else "Select " + item.title }) { Text(if (isSelected) "☑" else "☐", style = MaterialTheme.typography.titleLarge) }
                            IconButton(enabled = !busy, onClick = { menuBook = item }, modifier = Modifier.size(48.dp).semantics { contentDescription = "Options for " + item.title }) { Text("⋮", style = MaterialTheme.typography.titleLarge) }
                        }
                    }
                    if (display == LibraryView.GRID) Column(Modifier.padding(2.dp)) {
                        cover(book, Modifier.fillMaxWidth())
                        Spacer(Modifier.height(6.dp))
                        details()
                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) { actions() }
                    } else Row(Modifier.fillMaxWidth().padding(10.dp), verticalAlignment = Alignment.CenterVertically) {
                        if (display == LibraryView.LIST) { cover(book, Modifier.width(54.dp)); Spacer(Modifier.width(10.dp)) }
                        Column(Modifier.weight(1f)) { details() }
                        actions()
                    }
                }
            }
            if (shown.isEmpty() && folders.isEmpty() && (!listingGroups || groups.isEmpty())) item(span = { GridItemSpan(maxLineSpan) }) {
                Column(Modifier.fillMaxWidth().padding(20.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    RoomHeading("Nothing on this shelf", if (group == LibraryGroup.FOLDERS) "Select publications in All books to file them into folders." else "Try another search or reset your filters.")
                    TextButton(onClick = { status = LibraryFilter.ALL.name; format = LibraryFormat.ALL.name; saveChoice("libraryFilter", status); saveChoice("libraryFormat", format); switchMode(LibraryGroup.BOOKS) }) { Text("Reset filters") }
                }
            }
        }
    }

    menuBook?.let { item ->
        ModalBottomSheet(onDismissRequest = { menuBook = null }) {
            Column(Modifier.fillMaxWidth().padding(horizontal = 16.dp).padding(bottom = 24.dp)) {
                Text(item.title, style = MaterialTheme.typography.titleLarge, maxLines = 2, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(vertical = 12.dp))
                HorizontalDivider()
                ListItem(headlineContent = { Text("Edit metadata") }, modifier = Modifier.clickable { menuBook = null; editing = item })
                ListItem(headlineContent = { Text("File in folders") }, modifier = Modifier.clickable { menuBook = null; selected = setOf(item.book.id); assign = true })
                ListItem(headlineContent = { Text("Select") }, modifier = Modifier.clickable { menuBook = null; selecting = true; toggle(item.book.id) })
                HorizontalDivider()
                ListItem(headlineContent = { Text("Remove from device", color = MaterialTheme.colorScheme.error) }, modifier = Modifier.clickable { menuBook = null; remove(item.book) })
            }
        }
    }
    if (newFolder || editingFolder != null) {
        val original = editingFolder
        var name by remember(original?.id, newFolder) { mutableStateOf(original?.name.orEmpty()) }
        var parent by remember(original?.id, newFolder) { mutableStateOf(if (original == null) currentFolder?.id else LibraryRules.parent(state, original)) }
        val allowed = active.filter { original == null || it.id !in LibraryRules.descendants(state, original.id) }.sortedBy { path(it) }
        AlertDialog(onDismissRequest = { newFolder = false; editingFolder = null }, title = { Text(if (original == null) "New folder" else "Edit folder") }, text = {
            Column(Modifier.verticalScroll(rememberScrollState())) {
                OutlinedTextField(name, { if (it.length <= 100) name = it }, label = { Text("Folder name") }, singleLine = true)
                LibraryChoice("Parent: " + (active.firstOrNull { it.id == parent }?.let(::path) ?: "Library root"),
                    listOf("Library root") + allowed.map(::path)) { i -> parent = allowed.getOrNull(i - 1)?.id }
                if (dialogError.isNotBlank()) Text(dialogError, color = MaterialTheme.colorScheme.error)
                if (original != null) TextButton(onClick = { editingFolder = null; deletingFolder = original }) { Text("Delete folder") }
            }
        }, confirmButton = { TextButton(enabled = !busy && name.isNotBlank(), onClick = {
            try {
                val transform: (LibraryOrganisation) -> LibraryOrganisation = if (original == null) { latest -> LibraryRules.createFolder(latest, name, parent) }
                    else { latest -> LibraryRules.editFolder(latest, original.id, name, parent) }
                transform(state)
                change(transform); newFolder = false; editingFolder = null
            } catch (e: Exception) { dialogError = e.message ?: "Invalid folder" }
        }) { Text("Save") } }, dismissButton = { TextButton(onClick = { newFolder = false; editingFolder = null }) { Text("Cancel") } })
    }
    deletingFolder?.let { folder ->
        AlertDialog(onDismissRequest = { deletingFolder = null }, title = { Text("Delete folder?") },
            text = { Text("Delete ${folder.name} and its subfolders? Publications remain in your library and other folders. No book files are deleted.") },
            confirmButton = { TextButton(enabled = !busy, onClick = {
                deletingFolder = null; change { LibraryRules.deleteFolder(it, folder.id) }; if (currentFolder?.id == folder.id) enter(LibraryRules.parent(state, folder))
            }) { Text("Delete folder") } }, dismissButton = { TextButton(onClick = { deletingFolder = null }) { Text("Cancel") } })
    }
    if (assign) {
        val available = active.sortedBy(::path)
        var folder by remember { mutableStateOf(currentFolder?.id ?: available.firstOrNull()?.id) }
        AlertDialog(onDismissRequest = { assign = false }, title = { Text("File ${selected.size} publication(s)") }, text = {
            Column(Modifier.verticalScroll(rememberScrollState())) {
                Text("A book can belong to several folders without creating copies.")
                if (available.isEmpty()) Text("Create a folder first.")
                else LibraryChoice(active.firstOrNull { it.id == folder }?.let(::path) ?: "Choose folder", available.map(::path)) { i -> folder = available[i].id }
                TextButton(onClick = { assign = false; dialogError = ""; newFolder = true }) { Text("+ New folder") }
                TextButton(enabled = !busy && folder != null && selected.isNotEmpty(), onClick = {
                    val target = folder ?: return@TextButton; val ids = selected
                    change { LibraryRules.assign(it, ids, target, false) }; assign = false; selected = emptySet()
                }) { Text("Remove selected from this folder") }
            }
        }, confirmButton = { TextButton(enabled = !busy && folder != null && selected.isNotEmpty(), onClick = {
            val target = folder ?: return@TextButton; val ids = selected
            change { LibraryRules.assign(it, ids, target, true) }; assign = false; selected = emptySet()
        }) { Text("Add to folder") } }, dismissButton = { TextButton(onClick = { assign = false }) { Text("Cancel") } })
    }
    editing?.let { item ->
        LibraryMetadataDialog(item, busy, { editing = null }, { title, author, genres, series, number, readingStatus, reset ->
            change { latest ->
                val old = latest.books.firstOrNull { it.id == item.book.id } ?: LibraryBookData(item.book.id)
                val data = if (reset) old.copy(title = null, author = null, genres = null, series = null, seriesNumber = null, seriesNumberSet = false, status = "auto")
                    else old.copy(title = title, author = author, genres = genres, series = series, seriesNumber = number, seriesNumberSet = true, status = readingStatus)
                LibraryRules.updateBook(latest, data)
            }
            editing = null
        })
    }
}

@Composable
private fun LibraryChoice(label: String, choices: List<String>, choose: (Int) -> Unit) {
    var expanded by remember { mutableStateOf(false) }
    Box {
        OutlinedButton(onClick = { expanded = true }) { Text(label, maxLines = 1, overflow = TextOverflow.Ellipsis) }
        DropdownMenu(expanded, { expanded = false }) {
            choices.forEachIndexed { index, text ->
                DropdownMenuItem(text = { Text(text) }, onClick = { expanded = false; choose(index) })
            }
        }
    }
}

@Composable
private fun LibraryMetadataDialog(item: LibraryItem, busy: Boolean, close: () -> Unit,
                                  save: (String, String, List<String>, String, Double?, String, Boolean) -> Unit) {
    var title by remember { mutableStateOf(item.title.take(500)) }
    var author by remember { mutableStateOf(item.author.take(500)) }
    var genres by remember { mutableStateOf(item.genres.joinToString(", ")) }
    var series by remember { mutableStateOf(item.series.take(200)) }
    var number by remember { mutableStateOf(item.number?.toString().orEmpty()) }
    var status by remember { mutableStateOf(item.data?.status ?: "auto") }
    val statuses = linkedMapOf("auto" to "Automatic from progress", "unread" to "Unread", "reading" to "Reading", "finished" to "Finished")
    val parsed = number.trim().toDoubleOrNull()
    val validNumber = number.isBlank() || (parsed != null && parsed.isFinite() && parsed in 0.0..100000.0)
    val tags = LibraryRules.normalGenres(genres.split(','))
    val validGenres = tags.size <= 32 && tags.all { it.length <= 120 }
    AlertDialog(onDismissRequest = close, title = { Text("Edit library metadata") }, text = {
        Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            OutlinedTextField(title, { if (it.length <= 500) title = it }, label = { Text("Title") })
            OutlinedTextField(author, { if (it.length <= 500) author = it }, label = { Text("Author") })
            OutlinedTextField(genres, { if (it.length <= 4000) genres = it }, label = { Text("Genres (comma-separated)") }, isError = !validGenres)
            OutlinedTextField(series, { if (it.length <= 200) series = it }, label = { Text("Series") })
            OutlinedTextField(number, { if (it.length <= 20) number = it }, label = { Text(if (item.book.comic) "Issue number" else "Series number") }, isError = !validNumber, singleLine = true)
            LibraryChoice(statuses[status] ?: "Automatic", statuses.values.toList()) { i -> status = statuses.keys.elementAt(i) }
            Text("Changes affect your local library only. The EPUB or comic stays unchanged.", style = MaterialTheme.typography.bodySmall)
            TextButton(enabled = !busy, onClick = { save("", "", emptyList(), "", null, "auto", true) }) { Text("Reset to file metadata") }
        }
    }, confirmButton = { TextButton(enabled = !busy && title.isNotBlank() && validNumber && validGenres, onClick = {
        save(title.trim(), author.trim(), tags, series.trim(), parsed, status, false)
    }) { Text("Save") } }, dismissButton = { TextButton(onClick = close) { Text("Cancel") } })
}
