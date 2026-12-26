package online.goblin.reader

import android.content.Intent
import android.os.Bundle
import android.graphics.BitmapFactory
import androidx.compose.foundation.Image
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.clickable
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.Alignment
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.style.TextOverflow
import java.util.zip.ZipFile
import java.io.ByteArrayOutputStream
import org.json.JSONObject
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import java.io.File
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.ensureActive

private data class LocalRestorePrompt(val message: String, val approval: kotlinx.coroutines.CompletableDeferred<Boolean>)

class MainActivity : ComponentActivity() {
    private val directory get() = File(filesDir, "books")
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContent {
            var library by remember { mutableStateOf<List<Publication>>(emptyList()) }
            var libraryReady by remember { mutableStateOf(false) }
            var addedTimes by remember { mutableStateOf<Map<String, Long>>(emptyMap()) }
            var removeBook by remember { mutableStateOf<Publication?>(null) }
            var comicId by rememberSaveable { mutableStateOf<String?>(null) }
            var error by remember { mutableStateOf("") }
            var busy by remember { mutableStateOf(false) }
            var fullBackup by rememberSaveable { mutableStateOf(true) }
            var restorePrompt by remember { mutableStateOf<LocalRestorePrompt?>(null) }
            val scope = rememberCoroutineScope()
            val prefs = getSharedPreferences("reader", MODE_PRIVATE)
            var tab by rememberSaveable { mutableIntStateOf(0) }
            var query by rememberSaveable { mutableStateOf("") }
            var revision by remember { mutableIntStateOf(0) }
            DisposableEffect(Unit) {
                val listener = android.content.SharedPreferences.OnSharedPreferenceChangeListener { _, _ -> revision++ }
                prefs.registerOnSharedPreferenceChangeListener(listener)
                onDispose { prefs.unregisterOnSharedPreferenceChangeListener(listener) }
            }
            val organisationStore = remember { LibraryOrganisationStore(prefs) }
            var organisation by remember { mutableStateOf(LibraryOrganisation()) }
            suspend fun refresh() {
                val result = withContext(Dispatchers.IO) {
                    directory.listFiles().orEmpty().filter { it.name.matches(Regex("[a-f0-9]{64}\\.(epub|cbz)")) }
                        .mapNotNull { runCatching { Books.inspect(it, it.nameWithoutExtension).let { book -> if (book.comic) book.copy(title = prefs.getString("comicTitle:${book.id}", book.title) ?: book.title) else book } }.getOrNull() }
                        .sortedBy { it.title.lowercase() }.let { books ->
                            val times = books.associate { book -> book.id to File(directory, book.id + if (book.comic) ".cbz" else ".epub").lastModified().coerceAtLeast(0L) }
                            val edit = prefs.edit()
                            val added = times.mapValues { (id, time) ->
                                val key = "libraryAdded:$id"
                                if (prefs.contains(key)) prefs.getLong(key, time) else time.also { edit.putLong(key, it) }
                            }
                            val sessionPrefs = getSharedPreferences("reading_sessions", MODE_PRIVATE)
                            for (book in books) {
                                val key = "libraryRead:${book.id}"
                                if (!prefs.contains(key)) {
                                    val previous = runCatching {
                                        val sessions = org.json.JSONArray(sessionPrefs.getString(book.id, "[]") ?: "[]")
                                        (0 until sessions.length()).maxOfOrNull { sessions.getJSONObject(it).getLong("started") } ?: 0L
                                    }.getOrDefault(0L)
                                    if (previous > 0) edit.putLong(key, previous)
                                }
                            }
                            edit.apply()
                            Triple(books, added, organisationStore.load())
                        }
                }
                library = result.first; addedTimes = result.second; organisation = result.third; libraryReady = true
                if (comicId != null && library.none { it.comic && it.id == comicId }) comicId = null
            }
            fun changeOrganisation(action: (LibraryOrganisation) -> LibraryOrganisation) {
                if (busy) return
                busy = true
                scope.launch {
                    try { organisation = withContext(Dispatchers.IO) { organisationStore.change(action) }; error = "" }
                    catch (e: kotlinx.coroutines.CancellationException) { throw e }
                    catch (e: Exception) { error = e.message ?: "Unable to update library" }
                    finally { busy = false }
                }
            }
            fun open(book: Publication) {
                if (busy) return
                prefs.edit().putString("last", book.id).putLong("libraryRead:${book.id}", System.currentTimeMillis()).apply()
                if (book.comic) comicId = book.id else startActivity(Intent(this@MainActivity, ReaderActivity::class.java).putExtra("book_id", book.id))
            }
            var update by remember { mutableStateOf<JSONObject?>(null) }
            var updateStatus by remember { mutableStateOf("Checking for updates…") }
            suspend fun checkUpdate() {
                update = null
                updateStatus = "Checking for updates…"
                try {
                    val installed = packageManager.getPackageInfo(packageName, 0).versionName.orEmpty()
                    val release = withContext(Dispatchers.IO) {
                        val connection = java.net.URL("https://api.github.com/repos/RobinV87/GoblinReader/releases?per_page=30").openConnection() as java.net.HttpURLConnection
                        connection.instanceFollowRedirects = false
                        connection.connectTimeout = 8000
                        connection.readTimeout = 8000
                        try {
                            check(connection.responseCode == 200) { "GitHub unavailable" }
                            val bytes = connection.inputStream.use { input ->
                                val out = java.io.ByteArrayOutputStream()
                                val buffer = ByteArray(8192)
                                while (true) {
                                    val n = input.read(buffer)
                                    if (n < 0) break
                                    check(out.size() + n <= 4 * 1024 * 1024) { "Release response too large" }
                                    out.write(buffer, 0, n)
                                }
                                out.toString("UTF-8")
                            }
                            ReleaseVersion.selectNewer(installed, org.json.JSONArray(bytes))
                        } finally { connection.disconnect() }
                    }
                    update = release
                    updateStatus = if (release != null) "Update available" else "Up to date"
                } catch (e: kotlinx.coroutines.CancellationException) { throw e }
                catch (e: Exception) { updateStatus = "Could not check for updates" }
            }
            LaunchedEffect(Unit) {
                refresh()
                withContext(Dispatchers.IO) { queueReaderSync(applicationContext) }
                checkUpdate()

            }
            fun backupManifest(): JSONObject = synchronized(ReadingSessions::class.java) {
                JSONObject().apply {
                    put("preferences", BackupPreferences.export(prefs.all))
                    put("readingSessions", SessionBackup.export(this@MainActivity))
                    BookBrainStore(this@MainActivity).use { store -> put("codexOverrides", store.exportUserOverrides()) }
                }.also {
                    BackupPreferences.plan(emptyMap<String, Any>(), it.getJSONObject("preferences"))
                    SessionBackup.validate(it.getJSONObject("readingSessions"))
                    OverrideBackup.validate(it.getJSONObject("codexOverrides"))
                }
            }
            val backupPicker = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/zip")) { uri ->
                if (uri != null && !busy) {
                    val includeFiles = fullBackup
                    busy = true
                    scope.launch {
                        try {
                            withContext(Dispatchers.IO) {
                                val job = kotlinx.coroutines.currentCoroutineContext()
                                val staged = File.createTempFile("goblin-backup-", ".zip", cacheDir)
                                try {
                                    val manifest = backupManifest()
                                    val files = if (includeFiles) directory.listFiles().orEmpty().filter { BackupArchive.bookName.matches(it.name) } else emptyList()
                                    staged.outputStream().use { BackupArchive.write(it, manifest, files) { job.ensureActive() } }
                                    // Do not open/truncate the destination until a complete local
                                    // backup has passed all size and checksum checks.
                                    check(staged.length() <= BackupArchive.MAX_ARCHIVE) { "Backup archive too large" }
                                    val fingerprint = staged.inputStream().use { BackupArchive.fingerprint(it) { job.ensureActive() } }
                                    val output = contentResolver.openOutputStream(uri, "wt") ?: error("Cannot open backup")
                                    output.use { out -> staged.inputStream().use { BackupArchive.copy(it, out, BackupArchive.MAX_ARCHIVE) { job.ensureActive() } } }
                                    requireNotNull(contentResolver.openInputStream(uri)) { "Cannot read back saved archive" }.use {
                                        BackupArchive.requireReadBack(fingerprint, it) { job.ensureActive() }
                                    }
                                } finally { staged.delete() }
                            }
                            error = if (includeFiles) "Full library ZIP exported and read-back verified" else "Metadata ZIP exported and read-back verified"
                        } catch (e: kotlinx.coroutines.CancellationException) { throw e }
                        catch (e: Exception) { error = e.message ?: "Backup failed; check the destination before using it" }
                        finally { busy = false }
                    }
                }
            }
            val restorePicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
                if (uri != null && !busy) {
                    busy = true
                    scope.launch {
                        try {
                            val restored = withContext(Dispatchers.IO) {
                                val job = kotlinx.coroutines.currentCoroutineContext()
                                val archive = File.createTempFile("goblin-restore-", ".zip", cacheDir)
                                val staging = java.nio.file.Files.createTempDirectory(cacheDir.toPath(), "restore-").toFile()
                                try {
                                    val input = contentResolver.openInputStream(uri) ?: error("Cannot open backup")
                                    input.use { source -> archive.outputStream().use { out ->
                                        BackupArchive.copy(source, out, BackupArchive.MAX_ARCHIVE) { job.ensureActive() }
                                    } }
                                    val staged = BackupArchive.stage(archive, staging, { file ->
                                        Books.inspect(file, file.nameWithoutExtension)
                                    }) { job.ensureActive() }
                                    archive.delete()
                                    val manifest = staged.manifest
                                    val incoming = manifest.getJSONObject("preferences")
                                    fun optionalObject(key: String): JSONObject? =
                                        if (manifest.has(key)) manifest.getJSONObject(key) else null
                                    val sessionRows = SessionBackup.validate(optionalObject("readingSessions"))
                                    val overrides = OverrideBackup.validate(optionalObject("codexOverrides"))
                                    val sessionPrefs = getSharedPreferences("reading_sessions", MODE_PRIVATE)
                                    fun checkOverrides(store: BookBrainStore) {
                                        val local = OverrideBackup.validate(store.exportUserOverrides())
                                        require(overrides.all { (key, rows) -> local[key] == null || local[key] == rows }) {
                                            "Conflicting Codex corrections. Keep both backups and reconcile before restoring."
                                        }
                                    }
                                    val changes = BackupPreferences.plan(prefs.all, incoming)
                                    SessionBackup.plan(sessionPrefs.all, sessionRows)
                                    BookBrainStore(this@MainActivity).use { checkOverrides(it) }
                                    val audit = incoming.keys().asSequence().filter { PersonalCodexRules.isKey(it) }
                                        .map { PersonalCodexRules.auditBackup(PersonalCodexRules.decode(incoming.getString(it))) }.toList()
                                    val mergedAudit = changes.filterKeys { PersonalCodexRules.isKey(it) }.values
                                        .map { PersonalCodexRules.auditBackup(PersonalCodexRules.decode(it as String)) }
                                    val prompt = LocalRestorePrompt(buildString {
                                        append("${staged.files.size} publication files in this archive\n")
                                        append("${audit.sumOf { it.entities }} permanent Codex entries\n")
                                        append("${audit.sumOf { it.notes }} personal Codex records\n")
                                        append("${audit.sumOf { it.links }} relationships\n")
                                        append("${sessionRows.values.sumOf { it.size }} reading sessions\n\n")
                                        val dangling = mergedAudit.sumOf { it.danglingLinks }
                                        val duplicates = mergedAudit.sumOf { it.duplicateOrigins }
                                        if (dangling > 0) append("$dangling incomplete links will remain stored but hidden.\n")
                                        if (duplicates > 0) append("$duplicates shared suggestion identities need reconciliation.\n")
                                        append("Counts describe the archive, not new additions. Existing local positions and appearance win; user records merge. Existing publications are never overwritten. A local safety metadata ZIP is created before applying changes.")
                                    }, kotlinx.coroutines.CompletableDeferred<Boolean>())
                                    val approved = withContext(Dispatchers.Main) {
                                        restorePrompt = prompt
                                        try { prompt.approval.await() } finally { restorePrompt = null }
                                    }
                                    if (!approved) return@withContext false
                                    job.ensureActive()
                                    // Revalidate against current local state immediately before writing.
                                    synchronized(ReadingSessions::class.java) {
                                        val finalChanges = BackupPreferences.plan(prefs.all, incoming)
                                        val sessions = SessionBackup.plan(sessionPrefs.all, sessionRows)
                                        BookBrainStore(this@MainActivity).use { store ->
                                            checkOverrides(store)
                                            val folder = File(noBackupFilesDir, "local-restore-safety").apply { check(isDirectory || mkdirs()) }
                                            val safety = File.createTempFile("reader-", ".zip", folder)
                                            try {
                                                safety.outputStream().use { BackupArchive.write(it, backupManifest(), emptyList()) }
                                                java.io.RandomAccessFile(safety, "rw").use { it.fd.sync() }
                                                val checkDir = java.nio.file.Files.createTempDirectory(cacheDir.toPath(), "local-check-").toFile()
                                                try { BackupArchive.stage(safety, checkDir, {}) }
                                                finally { checkDir.deleteRecursively() }
                                            } catch (e: Exception) { safety.delete(); throw e }
                                            RestoreCommit.apply(directory, staged.files, prefs, finalChanges, sessionPrefs, sessions) {
                                                store.restoreUserOverrides(overrides)
                                            }
                                            folder.listFiles().orEmpty().filter { it.name.startsWith("reader-") && it.extension == "zip" }
                                                .sortedByDescending { it.lastModified() }.drop(3).forEach { it.delete() }
                                        }
                                    }
                                    true
                                } finally { archive.delete(); staging.deleteRecursively() }
                            }
                            if (restored) {
                                refresh()
                                error = "Backup restored. Local reading positions and settings kept; user records merged."
                            } else error = "Restore cancelled; no library changes applied."
                        } catch (e: kotlinx.coroutines.CancellationException) { throw e }
                        catch (e: Exception) { error = e.message ?: "Restore failed" }
                        finally { busy = false }
                    }
                }
            }
            val picker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
                if (uri != null && !busy) {
                    busy = true
                    scope.launch {
                        try {
                            val book = withContext(Dispatchers.IO) {
                                Books.import(contentResolver.openInputStream(uri) ?: error("Cannot open file"), directory, allowComic = true).let { imported ->
                                    if (!imported.comic) imported else {
                                        val name = contentResolver.query(uri, arrayOf(android.provider.OpenableColumns.DISPLAY_NAME), null, null, null)?.use { c -> if (c.moveToFirst()) c.getString(0) else null }?.substringBeforeLast('.') ?: imported.title
                                        prefs.edit().putString("comicTitle:${imported.id}", name).apply()
                                        imported.copy(title = name)
                                    }
                                }
                            }
                            refresh(); error = ""; busy = false; open(book)
                        } catch (e: Exception) { error = e.message ?: "Invalid book or comic" }
                        finally { busy = false }
                    }
                }
            }
            fun progress(book: Publication): Float? {
                if (book.comic) {
                    if (!prefs.contains("comicPage:${book.id}") || book.spine.isEmpty()) return null
                    return ((prefs.getInt("comicPage:${book.id}", 0) + 1).toFloat() / book.spine.size).coerceIn(0f, 1f)
                }
                return runCatching {
                    val locations = JSONObject(prefs.getString("locator:${book.id}", null) ?: return null).getJSONObject("locations")
                    locations.getDouble("totalProgression").toFloat().coerceIn(0f, 1f)
                }.getOrNull()
            }
            val libraryItems = remember(revision, library, organisation, addedTimes) {
                val data = organisation.books.associateBy { it.id }
                library.map { book -> LibraryItem(book, data[book.id], progress(book), addedTimes[book.id] ?: 0L, prefs.getLong("libraryRead:${book.id}", 0L)) }
            }
            val displayBooks = libraryItems.map { it.book.copy(title = it.title, author = it.author) }
            val last = remember(revision, displayBooks) { displayBooks.firstOrNull { it.id == prefs.getString("last", null) } }
            val recent = libraryItems.filter { it.status == "reading" && it.book.id != last?.id }.sortedByDescending { it.recent }.take(12)
            val additions = libraryItems.sortedByDescending { it.added }.filter { it.book.id != last?.id && recent.none { row -> row.book.id == it.book.id } }.take(12)
            var appearance by remember { mutableStateOf(prefs.getString("roomAppearance", "night") ?: "night") }
            ReadingRoomTheme(appearance) {
                restorePrompt?.let { prompt ->
                    AlertDialog(onDismissRequest = { prompt.approval.complete(false) }, title = { Text("Review local recovery") },
                        text = { Column(Modifier.verticalScroll(rememberScrollState())) { Text(prompt.message) } },
                        confirmButton = { TextButton(onClick = { prompt.approval.complete(true) }) { Text("Restore") } },
                        dismissButton = { TextButton(onClick = { prompt.approval.complete(false) }) { Text("Cancel") } })
                }
                removeBook?.let { book -> AlertDialog(onDismissRequest = { removeBook = null }, title = { Text("Remove publication?") }, text = { Text("Remove " + book.title + " from this device? Server and original files are untouched. Reading progress is retained.") }, confirmButton = { TextButton(onClick = { removeBook = null; scope.launch { try { withContext(Dispatchers.IO) { val file = File(directory, book.id + if (book.comic) ".cbz" else ".epub"); check(!file.exists() || file.delete()) { "Cannot remove publication" }; File(cacheDir, "epub-covers-v1/" + book.id + ".png").delete() }; refresh() } catch (e: Exception) { error = e.message ?: "Removal failed" } } }) { Text("Remove") } }, dismissButton = { TextButton(onClick = { removeBook = null }) { Text("Cancel") } }) }
                val activeComic = displayBooks.firstOrNull { it.comic && it.id == comicId }
                if (activeComic != null) key(activeComic.id) {
                    ReadingRoomTheme("night") {
                        ComicReader(File(directory, "${activeComic.id}.cbz"), activeComic, prefs.getInt("comicPage:${activeComic.id}", 0), { prefs.edit().putInt("comicPage:${activeComic.id}", it).apply() }, { comicId = null })
                    }
                } else if (comicId != null) Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) { CircularProgressIndicator() }
                else BoxWithConstraints(Modifier.fillMaxSize()) {
                    val wide = maxWidth >= 720.dp
                    Scaffold(bottomBar = {
                        if (!wide) RoomNavigation(tab, !busy, false) { tab = it }
                    }) { padding ->
                    Row(Modifier.fillMaxSize().padding(padding)) {
                    if (wide) RoomNavigation(tab, !busy, true) { tab = it }
                    Column(Modifier.weight(1f).fillMaxHeight().padding(horizontal = if (wide) 28.dp else 16.dp, vertical = 12.dp)) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            RoomHeading(roomTabTitle(tab), if (tab == 0) "GOBLINREADER · YOUR BOOKS, YOUR SPACE" else null, Modifier.weight(1f))
                            if (tab == 0 || tab == 1) TextButton(enabled = !busy, onClick = { picker.launch(arrayOf("*/*")) }) { Text("+ Import") }
                        }
                        if (update != null && tab != 2) TextButton(enabled = !busy, onClick = { tab = 2 }) { Text("Update available") }
                        if (busy) LinearProgressIndicator(Modifier.fillMaxWidth())
                        if (error.isNotEmpty()) Surface(color = MaterialTheme.colorScheme.surfaceVariant, shape = MaterialTheme.shapes.medium) {
                            Row(Modifier.fillMaxWidth().padding(12.dp), verticalAlignment = Alignment.CenterVertically) {
                                Text(error, Modifier.weight(1f), style = MaterialTheme.typography.bodySmall)
                                TextButton(onClick = { error = "" }) { Text("Dismiss") }
                            }
                        }
                        if (tab == 1) OutlinedTextField(query, { query = it }, modifier = Modifier.fillMaxWidth().padding(vertical = 10.dp), singleLine = true,
                            label = { Text("Search library") }, placeholder = { Text("Title, author, genre or series") },
                            trailingIcon = { if (query.isNotBlank()) TextButton(onClick = { query = "" }) { Text("Clear") } })
                        when (tab) {
                            0 -> LazyColumn(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(22.dp), contentPadding = PaddingValues(top = 18.dp, bottom = 24.dp)) {
                                if (!libraryReady) item { Text("Opening your library…", color = MaterialTheme.colorScheme.onSurfaceVariant) }
                                if (last != null) item {
                                    RoomSection("Continue reading")
                                    val lastItem = libraryItems.firstOrNull { it.book.id == last.id }
                                    Surface(Modifier.fillMaxWidth().padding(top = 10.dp), shape = MaterialTheme.shapes.large,
                                        color = MaterialTheme.colorScheme.surfaceContainerHigh) {
                                        Row(Modifier.padding(16.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(16.dp)) {
                                            Cover(last, Modifier.width(if (wide) 136.dp else 96.dp))
                                            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(7.dp)) {
                                                Text(if (last.comic) "COMIC" else "EBOOK", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.primary)
                                                Text(last.title, style = MaterialTheme.typography.titleLarge.copy(fontFamily = androidx.compose.ui.text.font.FontFamily.Serif), maxLines = 3, overflow = TextOverflow.Ellipsis)
                                                if (last.author.isNotBlank()) Text(last.author, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 2, overflow = TextOverflow.Ellipsis)
                                                lastItem?.progress?.let { RoomProgress(it); Text("${(it * 100).toInt()}% read", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant) }
                                                Button(onClick = { open(last) }, enabled = !busy) { Text("Resume") }
                                            }
                                        }
                                    }
                                }
                                if (libraryReady && libraryItems.isEmpty()) item {
                                    Surface(shape = MaterialTheme.shapes.large, color = MaterialTheme.colorScheme.surfaceContainer) {
                                        Column(Modifier.fillMaxWidth().padding(24.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                                            RoomHeading("Every library starts somewhere.", "Bring your own EPUB, CBZ or CBR. Your books stay yours.")
                                            Button(enabled = !busy, onClick = { picker.launch(arrayOf("*/*")) }) { Text("Import a book") }
                                            OutlinedButton(enabled = !busy, onClick = { tab = 3 }) { Text("Browse sources") }
                                        }
                                    }
                                }
                                if (recent.isNotEmpty()) item {
                                    RoomSection("In progress", "Library") { query = ""; tab = 1 }
                                    LazyRow(horizontalArrangement = Arrangement.spacedBy(16.dp), contentPadding = PaddingValues(top = 10.dp)) {
                                        items(recent, key = { it.book.id }) { row ->
                                            BookTile(row.book.copy(title = row.title, author = row.author), row.progress, Modifier.width(if (wide) 148.dp else 112.dp)) { open(row.book) }
                                        }
                                    }
                                }
                                if (additions.isNotEmpty()) item {
                                    RoomSection("More from your shelves", "View all") { query = ""; tab = 1 }
                                    LazyRow(horizontalArrangement = Arrangement.spacedBy(16.dp), contentPadding = PaddingValues(top = 10.dp)) {
                                        items(additions, key = { it.book.id }) { row ->
                                            BookTile(row.book.copy(title = row.title, author = row.author), row.progress, Modifier.width(if (wide) 148.dp else 112.dp)) { open(row.book) }
                                        }
                                    }
                                }
                                if (libraryItems.isNotEmpty()) item {
                                    OutlinedButton(onClick = { query = ""; tab = 1 }, modifier = Modifier.fillMaxWidth()) { Text("Explore your library · ${libraryItems.size} publications") }
                                }
                                item {
                                    HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                                    RoomSection("Reading tools")
                                    TextButton(onClick = { startActivity(Intent(this@MainActivity, VocabularyActivity::class.java)) }) { Text("My vocabulary") }
                                }
                            }
                            1 -> LibraryBrowser(libraryItems, organisation, prefs, query, busy, ::changeOrganisation,
                                cover = { book, modifier -> Cover(book, modifier) }, open = { open(it) }, remove = { removeBook = it },
                                modifier = Modifier.weight(1f))
                            3 -> ServerLibrary(this@MainActivity, directory, { refresh() }, { open(it) })
                            else -> Column(Modifier.weight(1f).verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                                RoomSection("Appearance")
                                Text("Library appearance is independent of book paper and Midnight mode.", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                    listOf("night" to "Night", "paper" to "Paper", "system" to "System").forEach { (value, label) ->
                                        FilterChip(selected = appearance == value, onClick = { appearance = value; prefs.edit().putString("roomAppearance", value).apply() }, label = { Text(label) })
                                    }
                                }
                                RoomSection("Your library")
                                Text("Local library · ${library.size} publications")
                                HorizontalDivider()
                                RoomSection("GoblinSync")
                                if (readerSyncAvailable()) {
                                    Text("Choose local folders, SMB or HTTPS WebDAV NAS, Google Drive or a self-hosted vault for metadata backups. Local, NAS and standard Drive backups need no recovery code. Book and comic files use the portable ZIP option below.")
                                    Button(modifier = Modifier.testTag("open-goblinsync"), enabled = !busy, onClick = { openReaderSync(this@MainActivity) }) {
                                        Text("Open GoblinSync vault")
                                    }
                                } else {
                                    Text("Scheduled folder backups and vaults require the engine-enabled release. Portable local ZIP backups below work without GoblinSync.")
                                }
                                HorizontalDivider()
                                OutlinedButton(enabled = !busy, onClick = { startActivity(Intent(this@MainActivity, VocabularyActivity::class.java)) }) { Text("My vocabulary") }
                                OutlinedButton(enabled = !busy, onClick = { startActivity(Intent(this@MainActivity, CustomDictionaryActivity::class.java)) }) { Text("Custom dictionaries") }
                                RoomSection("Portable local backup")
                                Text("No account required. Save a verified ZIP to your own storage. Archives are not encrypted; keep a copy off-device.")
                                Button(enabled = !busy, onClick = {
                                    fullBackup = false
                                    backupPicker.launch("GoblinReader-metadata-${System.currentTimeMillis()}.zip")
                                }) { Text("Export metadata backup") }
                                Button(enabled = !busy, onClick = {
                                    fullBackup = true
                                    backupPicker.launch("GoblinReader-library-${System.currentTimeMillis()}.zip")
                                }) { Text("Export full library backup") }
                                OutlinedButton(enabled = !busy, onClick = { restorePicker.launch(arrayOf("application/zip", "application/octet-stream")) }) { Text("Restore ZIP backup") }
                                HorizontalDivider()
                                RoomSection("About & updates")
                                Text("Installed version: " + packageManager.getPackageInfo(packageName, 0).versionName.orEmpty())
                                Text(updateStatus)
                                TextButton(onClick = { scope.launch { checkUpdate() } }) { Text("Check for updates") }
                                update?.let { release ->
                                    Text(release.optString("tag_name"), style = MaterialTheme.typography.titleMedium)
                                    Button(enabled = !busy, onClick = {
                                        if (!packageManager.canRequestPackageInstalls()) {
                                            startActivity(Intent(android.provider.Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES, android.net.Uri.parse("package:" + packageName)))
                                            updateStatus = "Allow installation, then tap Download update again"
                                        } else {
                                            busy = true
                                            scope.launch {
                                                try {
                                                    val intent = withContext(Dispatchers.IO) {
                                                        UpdateInstaller.prepare(this@MainActivity, release) { received, total ->
                                                            runOnUiThread { updateStatus = if (total > 0) "Downloading: " + (received * 100 / total) + "%" else "Downloading: " + (received / 1024) + " KB" }
                                                        }
                                                    }
                                                    updateStatus = "Verified APK; confirm installation"
                                                    startActivity(intent)
                                                } catch (e: Exception) { updateStatus = e.message ?: "Update failed" }
                                                finally { busy = false }
                                            }
                                        }
                                    }) { Text("Download update") }
                                    Text(release.optString("body").take(4000), maxLines = 12)
                                    TextButton(onClick = { startActivity(Intent(Intent.ACTION_VIEW, android.net.Uri.parse("https://github.com/RobinV87/GoblinReader/releases/latest"))) }) { Text("Open release page") }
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

    @Composable
    private fun Cover(book: Publication, modifier: Modifier = Modifier) {
        val bitmap by produceState<android.graphics.Bitmap?>(null, book.id, book.coverPath) {
            value = withContext(Dispatchers.IO) {
                runCatching {
                    val path = book.coverPath ?: return@withContext null
                    val cache = File(cacheDir, "epub-covers-v1").apply { mkdirs() }
                    val target = File(cache, "${book.id}.png")
                    if (target.isFile) {
                        BitmapFactory.decodeFile(target.absolutePath)?.let { return@withContext it }
                        target.delete()
                    }
                    ZipFile(File(directory, book.id + if (book.comic) ".cbz" else ".epub")).use { zip ->
                        val entry = zip.getEntry(path) ?: return@use null
                        val bytes = ByteArrayOutputStream()
                        zip.getInputStream(entry).use { Books.copyBounded(it, bytes, 8L * 1024 * 1024) }
                        val data = bytes.toByteArray()
                        val options = BitmapFactory.Options().apply { inJustDecodeBounds = true }
                        BitmapFactory.decodeByteArray(data, 0, data.size, options)
                        if (options.outWidth <= 0 || options.outHeight <= 0) return@use null
                        var sample = 1
                        while (maxOf(options.outWidth, options.outHeight) / sample > 512) sample *= 2
                        options.inJustDecodeBounds = false
                        options.inSampleSize = sample
                        BitmapFactory.decodeByteArray(data, 0, data.size, options)?.also { bitmap ->
                            runCatching {
                                val tmp = File.createTempFile("cover-", ".tmp", cache)
                                try {
                                    tmp.outputStream().use { check(bitmap.compress(android.graphics.Bitmap.CompressFormat.PNG, 100, it)) }
                                    tmp.renameTo(target)
                                } finally { tmp.delete() }
                            }
                        }
                    }
                }.getOrNull()
            }
        }
        Surface(modifier.aspectRatio(0.66f), shape = MaterialTheme.shapes.small, color = MaterialTheme.colorScheme.surfaceVariant) {
            val image = bitmap
            if (image != null) Image(image.asImageBitmap(), book.title, contentScale = ContentScale.Fit, modifier = Modifier.fillMaxSize())
            else Box(Modifier.fillMaxSize().padding(10.dp), contentAlignment = Alignment.Center) {
                Text(book.title, maxLines = 5, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.titleSmall.copy(fontFamily = androidx.compose.ui.text.font.FontFamily.Serif), textAlign = androidx.compose.ui.text.style.TextAlign.Center)
            }
        }
    }
    @Composable
    private fun BookTile(book: Publication, progress: Float?, modifier: Modifier, remove: (() -> Unit)? = null, open: () -> Unit) {
        Column(modifier.clickable(onClick = open), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Cover(book, Modifier.fillMaxWidth())
            Text(book.title, maxLines = 2, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.bodyMedium)
            if (book.author.isNotBlank()) Text(book.author, maxLines = 1, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.bodySmall)
            if (remove != null) TextButton(onClick = remove) { Text("Remove") }
            if (progress != null) { RoomProgress(progress); Text("${(progress * 100).toInt()}% read", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant) }
        }
    }
}
