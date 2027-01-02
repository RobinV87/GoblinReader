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
import androidx.activity.compose.BackHandler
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
    private var senseUiRevision by mutableIntStateOf(0)
    override fun onResume() {
        super.onResume()
        senseUiRevision++
    }
    override fun onPause() {
        super.onPause()
        ReadingWidget.refresh(this)
    }
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContent {
            var library by remember { mutableStateOf<List<Publication>>(emptyList()) }
            var libraryReady by remember { mutableStateOf(false) }
            var addedTimes by remember { mutableStateOf<Map<String, Long>>(emptyMap()) }
            var removeBook by remember { mutableStateOf<Publication?>(null) }
            var comicId by rememberSaveable { mutableStateOf<String?>(intent.getStringExtra(ReadingWidget.COMIC_EXTRA)?.takeIf { WidgetRules.validId(it) }) }
            // Live credentials and streaming sessions are never saved in instance state.
            var streamedComic by remember { mutableStateOf<KavitaStream?>(null) }
            // Keep the connected virtual folder browser alive while its reader is on screen.
            // Never serialize the client, token, or remote catalogue into saved state.
            val kavitaSession = remember { KavitaBrowserSession() }
            var error by remember { mutableStateOf("") }
            var busy by remember { mutableStateOf(false) }
            var fullBackup by rememberSaveable { mutableStateOf(true) }
            var restorePrompt by remember { mutableStateOf<LocalRestorePrompt?>(null) }
            val scope = rememberCoroutineScope()
            val prefs = getSharedPreferences("reader", MODE_PRIVATE)
            val sense by remember { lazy { GoblinSense(this@MainActivity) } }
            val senseDiscovery = remember { SenseDiscovery(this@MainActivity) }
            var showSenseDialog by rememberSaveable { mutableStateOf(false) }
            var showComicStats by rememberSaveable { mutableStateOf(false) }
            var showComicHistory by rememberSaveable { mutableStateOf(false) }
            var showComicRuns by rememberSaveable { mutableStateOf(false) }
            var comicHome by rememberSaveable { mutableStateOf(prefs.getBoolean("comicHome", false)) }
            var denRefresh by remember { mutableIntStateOf(0) }
            fun selectHome(comics: Boolean) {
                comicHome = comics
                prefs.edit().putBoolean("comicHome", comics).apply()
            }
            var returnRunId by rememberSaveable { mutableStateOf<String?>(null) }
            var activeRunId by rememberSaveable { mutableStateOf<String?>(null) }
            var activeRunSlotId by rememberSaveable { mutableStateOf<String?>(null) }
            var runCursor by remember { mutableStateOf<ComicRunCursor?>(null) }
            fun setRun(cursor: ComicRunCursor?) {
                runCursor = cursor
                activeRunId = cursor?.run?.id
                activeRunSlotId = cursor?.slotId
            }
            val showSenseHome = remember(senseUiRevision) { senseDiscovery.homeShortcut }
            val senseHomeStatus = remember(senseUiRevision) { if (showSenseHome) senseStatus(sense) else "" }
            var tab by rememberSaveable { mutableIntStateOf(0) }
            var settingsPage by rememberSaveable { mutableStateOf(SettingsPage.HOME) }
            fun openUpdates() { settingsPage = SettingsPage.UPDATES; tab = 2 }
            BackHandler(enabled = tab == 2 && settingsPage != SettingsPage.HOME && comicId == null && streamedComic == null && !busy) { settingsPage = SettingsPage.HOME }
            var sanctuaryBypass by rememberSaveable { mutableStateOf(false) }
            fun returnToRun() {
                val id = activeRunId
                comicId = null
                streamedComic = null
                setRun(null)
                if (id != null) {
                    returnRunId = id
                    selectHome(true)
                    showComicRuns = true
                    denRefresh++
                    sanctuaryBypass = true
                    tab = 0
                }
            }
            // Only UUIDs survive recreation. Reload the selected order; never
            // serialize a connected client or silently use a different run.
            LaunchedEffect(activeRunId, activeRunSlotId, libraryReady) {
                val id = activeRunId ?: return@LaunchedEffect
                val slot = activeRunSlotId ?: return@LaunchedEffect
                if (runCursor != null) return@LaunchedEffect
                if (!libraryReady) return@LaunchedEffect
                val restored = try {
                    withContext(Dispatchers.IO) {
                        ComicRunRules.active(ComicRunStore(this@MainActivity).read())
                            .firstOrNull { it.id == id }?.let { ComicRunCursor(it, slot) }
                    }
                } catch (e: kotlinx.coroutines.CancellationException) { throw e }
                catch (_: Exception) { null }
                if (activeRunId == id && activeRunSlotId == slot) {
                    if (restored != null && restored.slot.localId != null && restored.slot.localId == comicId) {
                        runCursor = restored
                    } else {
                        // Online sessions cannot survive recreation. Reconnect
                        // explicitly rather than opening a chapter under another login.
                        returnToRun()
                    }
                }
            }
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
                ReadingWidget.refresh(this@MainActivity)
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
            fun open(book: Publication, openSense: Boolean = false, cursor: ComicRunCursor? = null) {
                if (busy) return
                setRun(cursor)
                streamedComic = null
                prefs.edit().putString("last", book.id).putLong("libraryRead:${book.id}", System.currentTimeMillis()).apply()
                ReadingWidget.refresh(this@MainActivity)
                if (book.comic) comicId = book.id else startActivity(Intent(this@MainActivity, ReaderActivity::class.java).putExtra("book_id", book.id).putExtra("open_sense", openSense))
            }
            var update by remember { mutableStateOf<JSONObject?>(null) }
            var updateStatus by remember { mutableStateOf("Checking for updates…") }
            var checkingUpdate by remember { mutableStateOf(false) }
            var lastUpdateCheck by remember { mutableLongStateOf(-1L) }
            suspend fun checkUpdate() {
                if (checkingUpdate) return
                checkingUpdate = true
                lastUpdateCheck = android.os.SystemClock.elapsedRealtime()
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
                } catch (e: kotlinx.coroutines.CancellationException) { lastUpdateCheck = -1L; throw e }
                catch (e: Exception) { updateStatus = "Could not check for updates" }
                finally { checkingUpdate = false }
            }
            LaunchedEffect(Unit) {
                refresh()
                withContext(Dispatchers.IO) { queueReaderSync(applicationContext) }
            }
            LaunchedEffect(senseUiRevision) {
                if (!busy && (lastUpdateCheck < 0 || android.os.SystemClock.elapsedRealtime() - lastUpdateCheck >= 15 * 60 * 1000L)) {
                    checkUpdate()
                }
            }
            fun backupManifest(): JSONObject = synchronized(ReadingSessions::class.java) {
                JSONObject().apply {
                    put("preferences", BackupPreferences.export(prefs.all))
                    put("readingSessions", SessionBackup.export(this@MainActivity))
                    put(ComicHistoryRecovery.KEY, ComicHistoryRecovery.export(this@MainActivity))
                    put(ComicRunRecovery.KEY, ComicRunRecovery.export(this@MainActivity))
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
                                        Books.inspectStaged(file, file.nameWithoutExtension)
                                    }) { job.ensureActive() }
                                    archive.delete()
                                    val manifest = staged.manifest
                                    val incoming = manifest.getJSONObject("preferences")
                                    fun optionalObject(key: String): JSONObject? =
                                        if (manifest.has(key)) manifest.getJSONObject(key) else null
                                    val sessionRows = SessionBackup.validate(optionalObject("readingSessions"))
                                    val overrides = OverrideBackup.validate(optionalObject("codexOverrides"))
                                    val comicHistory = ComicHistoryRecovery.decode(manifest)
                                    ComicHistoryRecovery.preflight(this@MainActivity, comicHistory)
                                    val comicRuns = ComicRunRecovery.decode(manifest)
                                    val runPlan = ComicRunRecovery.prepare(this@MainActivity, comicRuns)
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
                                        append("${sessionRows.values.sumOf { it.size }} book reading sessions\n")
                                        append(ComicHistoryRecovery.description(comicHistory) + "\n")
                                        append(ComicRunRecovery.description(runPlan) + "\n\n")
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
                                            ComicHistoryRecovery.preflight(this@MainActivity, comicHistory)
                                            // Do not change the reviewed run plan if edits occurred
                                            // while the user was reviewing the recovery.
                                            val finalRunPlan = ComicRunRecovery.prepare(this@MainActivity, comicRuns)
                                            check(finalRunPlan == runPlan) { "Reading orders changed; review the backup again" }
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
                                                ComicRunRecovery.apply(this@MainActivity, finalRunPlan) {
                                                    ComicHistoryRecovery.apply(this@MainActivity, comicHistory) {
                                                        store.restoreUserOverrides(overrides)
                                                    }
                                                }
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
                                denRefresh++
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
            val sparkEnabled = remember(revision) { prefs.getBoolean(StorySparkRules.PREFERENCE, false) }
            val moodEnabled = remember(revision) { prefs.getBoolean(StoryMoodRules.PREFERENCE, false) }
            val sanctuaryEnabled = remember(revision) { prefs.getBoolean(SanctuaryRules.PREFERENCE, false) }
            val sanctuaryBook = remember(libraryItems, last?.id) { SanctuaryRules.select(libraryItems, last?.id) }
            val bookItems = remember(libraryItems) { libraryItems.filterNot { it.book.comic } }
            val sparkAnchor = remember(revision, bookItems, last?.id, sparkEnabled) {
                val featured = denShelves(bookItems, last?.id).featured
                if (sparkEnabled && featured != null && !featured.book.comic && featured.status != "finished") {
                    prefs.getString("locator:${featured.book.id}", null)?.let { StorySparkAnchor(featured.book.id, it) }
                } else null
            }
            var appearance by remember { mutableStateOf(prefs.getString("roomAppearance", "night") ?: "night") }
            val runNext = runCursor?.let { cursor ->
                ComicRunNavigation.next(cursor,
                    localAvailable = { id -> displayBooks.any { it.comic && it.id == id } && File(directory, "$id.cbz").isFile },
                    remoteAvailable = { ComicRunKavita.matches(kavitaSession.client.value, it) })
            }
            fun advanceRun() {
                val cursor = runCursor ?: return
                if (busy) return
                // Recheck the immediate slot at click time. Never skip it.
                val next = ComicRunNavigation.next(cursor,
                    localAvailable = { id -> displayBooks.any { it.comic && it.id == id } && File(directory, "$id.cbz").isFile },
                    remoteAvailable = { ComicRunKavita.matches(kavitaSession.client.value, it) })
                when (next.kind) {
                    RunNextKind.END, RunNextKind.BLOCKED -> returnToRun()
                    RunNextKind.LOCAL -> {
                        val slot = requireNotNull(next.slot)
                        val book = displayBooks.firstOrNull { it.comic && it.id == slot.localId }
                        if (book == null || !File(directory, "${book.id}.cbz").isFile) returnToRun()
                        else open(book, cursor = ComicRunCursor(cursor.run, slot.id))
                    }
                    RunNextKind.ONLINE -> {
                        val slot = requireNotNull(next.slot)
                        val remote = requireNotNull(slot.remote)
                        val api = kavitaSession.client.value
                        if (api == null) {
                            returnToRun()
                            return
                        }
                        busy = true
                        scope.launch {
                            try {
                                val stream = withContext(Dispatchers.IO) {
                                    ComicRunKavita.open(this@MainActivity, api, remote, slot.label)
                                }
                                if (runCursor == cursor && kavitaSession.client.value === api) {
                                    setRun(ComicRunCursor(cursor.run, slot.id))
                                    comicId = null
                                    streamedComic = stream
                                } else stream.source.close()
                            } catch (e: kotlinx.coroutines.CancellationException) { throw e }
                            catch (_: Exception) {
                                android.widget.Toast.makeText(this@MainActivity,
                                    "Next issue unavailable. Your current position is retained.", android.widget.Toast.LENGTH_LONG).show()
                            } finally { busy = false }
                        }
                    }
                }
            }
            fun continueFromDen(cursor: ComicRunCursor) {
                if (busy) return
                val slot = cursor.slot
                val local = displayBooks.firstOrNull { it.comic && it.id == slot.localId }
                if (local != null && File(directory, "${local.id}.cbz").isFile) {
                    open(local, cursor = cursor)
                    return
                }
                val remote = slot.remote
                val api = kavitaSession.client.value
                if (remote == null || api == null || !ComicRunKavita.matches(api, remote)) {
                    returnRunId = cursor.run.id
                    showComicRuns = true
                    return
                }
                busy = true
                error = ""
                scope.launch {
                    try {
                        val stream = withContext(Dispatchers.IO) { ComicRunKavita.open(this@MainActivity, api, remote, slot.label) }
                        if (tab == 0 && comicHome && kavitaSession.client.value === api && comicId == null && streamedComic == null) {
                            setRun(cursor)
                            streamedComic = stream
                        } else stream.source.close()
                    } catch (e: kotlinx.coroutines.CancellationException) { throw e }
                    catch (_: Exception) { error = "Could not stream the next issue. Reconnect in Sources or assign a local copy." }
                    finally { busy = false }
                }
            }
            ReadingRoomTheme(appearance) {
                if (showComicStats) ComicStatisticsScreen { showComicStats = false }
                if (showComicHistory) ComicReadingHistory(libraryItems,
                    onOpen = { book -> if (!busy) { showComicHistory = false; open(book) } },
                    onRun = { id -> if (!busy) { showComicHistory = false; returnRunId = id; showComicRuns = true } },
                    onSources = { showComicHistory = false; tab = 3 },
                    onClose = { showComicHistory = false })
                if (showComicRuns) ComicRunBuilder(libraryItems, onOpen = { book, cursor ->
                    if (!busy) { showComicRuns = false; open(book, cursor = cursor) }
                }, onClose = { showComicRuns = false; returnRunId = null; denRefresh++ }, kavita = kavitaSession.client.value,
                    initialRunId = returnRunId, onDownloaded = { refresh(); denRefresh++ },
                    onOpenStream = { stream, cursor ->
                        if (!busy) {
                            showComicRuns = false
                            setRun(cursor)
                            comicId = null
                            streamedComic = stream
                        } else stream.source.close()
                    })
                if (showSenseDialog) {
                    val epub = last?.takeUnless { it.comic } ?: libraryItems.filterNot { it.book.comic }
                        .maxByOrNull { it.recent }?.book
                    SenseDiscoveryDialog(sense, senseDiscovery, senseUiRevision, epub,
                        onChange = { senseUiRevision++ }, onDismiss = { showSenseDialog = false },
                        onOpenReader = { if (!busy && epub != null) { showSenseDialog = false; open(epub, openSense = true) } })
                }
                restorePrompt?.let { prompt ->
                    AlertDialog(onDismissRequest = { prompt.approval.complete(false) }, title = { Text("Review local recovery") },
                        text = { Column(Modifier.verticalScroll(rememberScrollState())) { Text(prompt.message) } },
                        confirmButton = { TextButton(onClick = { prompt.approval.complete(true) }) { Text("Restore") } },
                        dismissButton = { TextButton(onClick = { prompt.approval.complete(false) }) { Text("Cancel") } })
                }
                removeBook?.let { book -> AlertDialog(onDismissRequest = { removeBook = null }, title = { Text("Remove publication?") }, text = { Text("Remove " + book.title + " from this device? Server and original files are untouched. Reading progress is retained.") }, confirmButton = { TextButton(onClick = { removeBook = null; scope.launch { try { withContext(Dispatchers.IO) { val file = File(directory, book.id + if (book.comic) ".cbz" else ".epub"); check(!file.exists() || file.delete()) { "Cannot remove publication" }; File(cacheDir, "epub-covers-v1/" + book.id + ".png").delete() }; refresh() } catch (e: Exception) { error = e.message ?: "Removal failed" } } }) { Text("Remove") } }, dismissButton = { TextButton(onClick = { removeBook = null }) { Text("Cancel") } }) }
                val activeComic = displayBooks.firstOrNull { it.comic && it.id == comicId }
                val stream = streamedComic
                if (stream != null) key(stream.book.id) {
                    var syncing by remember(stream) { mutableStateOf(false) }
                    val syncScope = rememberCoroutineScope()
                    ReadingRoomTheme("night") {
                        ComicReader(null, stream.book, stream.initialPage, stream::saveLocal,
                            { if (activeRunId != null) returnToRun() else streamedComic = null },
                            nextIssueTitle = runNext?.title,
                            onNextIssue = if (runNext != null && !busy) { { advanceRun() } } else null,
                            nextIssuePrefix = runNext?.prefix ?: "Next available issue",
                            runLabel = runCursor?.label,
                            remoteSource = stream.source, syncing = syncing,
                            localComics = displayBooks.filter { it.comic },
                            onSyncProgress = { page ->
                                if (!syncing) {
                                    syncing = true
                                    syncScope.launch {
                                        try {
                                            withContext(Dispatchers.IO) { stream.sync(page) }
                                            android.widget.Toast.makeText(this@MainActivity, "Kavita position synced", android.widget.Toast.LENGTH_SHORT).show()
                                        } catch (e: kotlinx.coroutines.CancellationException) { throw e }
                                        catch (_: Exception) {
                                            android.widget.Toast.makeText(this@MainActivity, "Sync failed. Local position retained.", android.widget.Toast.LENGTH_LONG).show()
                                        } finally { syncing = false }
                                    }
                                }
                            })
                    }
                } else if (activeComic != null) key(activeComic.id) {
                    ReadingRoomTheme("night") {
                        val nextIssue = remember(libraryItems, activeComic.id) { ComicShelfRules.next(libraryItems, activeComic.id) }
                        ComicReader(File(directory, "${activeComic.id}.cbz"), activeComic, prefs.getInt("comicPage:${activeComic.id}", 0),
                            { prefs.edit().putInt("comicPage:${activeComic.id}", it).apply() },
                            { if (activeRunId != null) returnToRun() else comicId = null },
                            nextIssueTitle = if (activeRunId != null) runNext?.title else nextIssue?.title,
                            nextIssuePrefix = runNext?.prefix ?: "Next available issue",
                            runLabel = runCursor?.label,
                            onNextIssue = when {
                                busy -> null
                                activeRunId != null -> if (runNext != null) { { advanceRun() } } else null
                                nextIssue != null -> { { open(nextIssue.book.copy(title = nextIssue.title, author = nextIssue.author)) } }
                                else -> null
                            })
                    }
                } else if (comicId != null) Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) { CircularProgressIndicator() }
                else if (tab == 0 && !comicHome && sanctuaryEnabled && !sanctuaryBypass && !busy && error.isEmpty()) {
                    BackHandler { sanctuaryBypass = true }
                    ReadingSanctuary(sanctuaryBook, libraryReady, busy,
                        cover = { book, modifier -> Cover(book, modifier) }, open = { open(it) },
                        library = { query = ""; tab = 1 }, den = { sanctuaryBypass = true },
                        importBook = { picker.launch(arrayOf("*/*")) },
                        updateTag = update?.optString("tag_name"), onUpdate = { openUpdates() })
                } else BoxWithConstraints(Modifier.fillMaxSize()) {
                    val wide = maxWidth >= 720.dp
                    Scaffold(bottomBar = {
                        if (!wide) RoomNavigation(tab, !busy, false, update != null) { if (it == 0) sanctuaryBypass = false; if (it == 2) settingsPage = SettingsPage.HOME; tab = it }
                    }) { padding ->
                    Row(Modifier.fillMaxSize().padding(padding)) {
                    if (wide) RoomNavigation(tab, !busy, true, update != null) { if (it == 0) sanctuaryBypass = false; if (it == 2) settingsPage = SettingsPage.HOME; tab = it }
                    Column(Modifier.weight(1f).fillMaxHeight().padding(horizontal = if (wide) 28.dp else 16.dp, vertical = 12.dp)) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            if (tab == 2 && settingsPage != SettingsPage.HOME) {
                                TextButton(enabled = !busy, onClick = { settingsPage = SettingsPage.HOME }, modifier = Modifier.testTag("settings-back")) { Text("‹ Back") }
                            }
                            RoomHeading(if (tab == 2) settingsPage.title else roomTabTitle(tab), modifier = Modifier.weight(1f))
                            if (tab == 0 && !comicHome && sanctuaryEnabled) TextButton(enabled = !busy, onClick = { sanctuaryBypass = false }) { Text("Sanctuary") }
                            if (tab == 0 || tab == 1) TextButton(enabled = !busy, onClick = { picker.launch(arrayOf("*/*")) }) { Text("+ Import") }
                        }
                        if (update != null && tab != 2) RoomUpdateNotice(update!!.optString("tag_name"), !busy) { openUpdates() }
                        if (busy) LinearProgressIndicator(Modifier.fillMaxWidth())
                        if (error.isNotEmpty()) Surface(color = MaterialTheme.colorScheme.surfaceVariant, shape = MaterialTheme.shapes.medium) {
                            Row(Modifier.fillMaxWidth().padding(12.dp), verticalAlignment = Alignment.CenterVertically) {
                                Text(error, Modifier.weight(1f), style = MaterialTheme.typography.bodySmall)
                                TextButton(onClick = { error = "" }) { Text("Dismiss") }
                            }
                        }
                        if (tab == 1) OutlinedTextField(query, { query = it }, modifier = Modifier.fillMaxWidth().padding(vertical = 6.dp), singleLine = true,
                            shape = MaterialTheme.shapes.medium, label = { Text("Search library") }, placeholder = { Text("Title, author, genre or series") },
                            trailingIcon = { if (query.isNotBlank()) TextButton(onClick = { query = "" }) { Text("Clear") } })
                        if (tab == 0) Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            FilterChip(selected = !comicHome, onClick = { selectHome(false) }, enabled = !busy,
                                label = { Text("Books") }, modifier = Modifier.weight(1f).testTag("den-mode-books"))
                            FilterChip(selected = comicHome, onClick = { selectHome(true) }, enabled = !busy,
                                label = { Text("Comics") }, modifier = Modifier.weight(1f).testTag("den-mode-comics"))
                        }
                        when (tab) {
                            0 -> if (comicHome) ComicDen(libraryItems, libraryReady, busy, denRefresh,
                                kavita = kavitaSession.client.value, cover = { book, modifier -> Cover(book, modifier) },
                                onOpen = { open(it) }, onContinue = { continueFromDen(it) },
                                onRuns = { id -> returnRunId = id; showComicRuns = true },
                                onStats = { showComicStats = true }, onHistory = { showComicHistory = true }, onSources = { tab = 3 },
                                onImport = { picker.launch(arrayOf("*/*")) })
                            else ReadingDen(bookItems, last?.takeUnless { it.comic }?.id, libraryReady, busy,
                                cover = { book, modifier -> Cover(book, modifier) }, open = { open(it) },
                                library = { query = ""; tab = 1 }, importBook = { picker.launch(arrayOf("*/*")) },
                                sources = { tab = 3 }, vocabulary = { startActivity(Intent(this@MainActivity, VocabularyActivity::class.java)) },
                                 showSenseShortcut = showSenseHome, senseStatus = senseHomeStatus, onSense = { showSenseDialog = true },
                                 onSupport = { openReaderSupport(this@MainActivity) }, sparkAnchor = sparkAnchor,
                                 showMoodDiscovery = moodEnabled)
                            1 -> LibraryBrowser(libraryItems, organisation, prefs, query, busy, ::changeOrganisation,
                                cover = { book, modifier -> Cover(book, modifier) }, open = { open(it) }, remove = { removeBook = it },
                                modifier = Modifier.weight(1f))
                            3 -> ServerLibrary(this@MainActivity, directory, { refresh() }, { open(it) }, { setRun(null); comicId = null; streamedComic = it }, kavitaSession)
                            else -> key(settingsPage) { RoomSettingsPage(Modifier.weight(1f)) {
                                when (settingsPage) {
                                SettingsPage.HOME -> SettingsIndex(appearance, packageManager.getPackageInfo(packageName, 0).versionName.orEmpty(),
                                    update?.optString("tag_name"), !busy) { settingsPage = it }
                                SettingsPage.APPEARANCE -> SettingsGroup("App theme") {
                                    SettingsAppearance(appearance, !busy) { value ->
                                        appearance = value
                                        prefs.edit().putString("roomAppearance", value).apply()
                                    }
                                }
                                SettingsPage.READING -> SettingsGroup("Reading preferences") {
                                    SettingsToggle("Reading Sanctuary", "Open Home to your current book", sanctuaryEnabled,
                                        modifier = Modifier.testTag("sanctuary-toggle"), enabled = !busy) { enabled ->
                                        prefs.edit().putBoolean(SanctuaryRules.PREFERENCE, enabled).apply()
                                        sanctuaryBypass = false
                                    }
                                    SettingsRule()
                                    SettingsToggle("Story reminders", "Passages before your saved position", sparkEnabled,
                                        modifier = Modifier.testTag("spark-toggle"), enabled = !busy) { enabled ->
                                        prefs.edit().putBoolean(StorySparkRules.PREFERENCE, enabled).apply()
                                    }
                                    SettingsRule()
                                    SettingsToggle("Mood discovery", "Choose a story by mood", moodEnabled,
                                        modifier = Modifier.testTag("spark-mood-toggle"), enabled = !busy) { enabled ->
                                        prefs.edit().putBoolean(StoryMoodRules.PREFERENCE, enabled).apply()
                                    }
                                    SettingsRule()
                                    SettingsAction("GoblinSense", "Reading preferences and shortcuts",
                                        modifier = Modifier.testTag("open-sense-settings"), enabled = !busy) { showSenseDialog = true }
                                }
                                SettingsPage.WIDGET -> SettingsGroup("Widget & privacy") {
                                    if (ReadingWidget.canPin(this@MainActivity)) {
                                        SettingsAction("Add reading widget", "Resume from your home screen", enabled = !busy) {
                                            ReadingWidget.pin(this@MainActivity)
                                        }
                                        SettingsRule()
                                    }
                                    val privateWidget = remember(revision) { prefs.getBoolean(ReadingWidget.PRIVATE_KEY, false) }
                                    SettingsToggle("Private widget", "Hide title, cover and progress", privateWidget, enabled = !busy) { enabled ->
                                        prefs.edit().putBoolean(ReadingWidget.PRIVATE_KEY, enabled).apply()
                                        ReadingWidget.refresh(this@MainActivity)
                                    }
                                    SettingsRule()
                                    var shareComicStats by remember { mutableStateOf(ComicHistoryBridge.allowed(this@MainActivity)) }
                                    SettingsToggle("Share comic statistics", "Allow signed BookGoblin to read aggregate counts on this device. No titles or reading history are shared.", shareComicStats, enabled = !busy) { enabled ->
                                        if (ComicHistoryBridge.setAllowed(this@MainActivity, enabled)) shareComicStats = enabled
                                        else error = "Could not save comic sharing preference"
                                    }
                                }
                                SettingsPage.LANGUAGE -> SettingsGroup("Words & dictionaries") {
                                    SettingsAction("My vocabulary", "Your saved words", enabled = !busy) {
                                        startActivity(Intent(this@MainActivity, VocabularyActivity::class.java))
                                    }
                                    SettingsRule()
                                    SettingsAction("Custom dictionaries", "Manage dictionaries on this device", enabled = !busy) {
                                        startActivity(Intent(this@MainActivity, CustomDictionaryActivity::class.java))
                                    }
                                }
                                SettingsPage.STORAGE -> SettingsGroup("Storage & backup") {
                                    SettingsNote("Local library · ${library.size} publications")
                                    SettingsRule()
                                    if (readerSyncAvailable()) {
                                        SettingsAction("GoblinSync", "Local folders, NAS, Google Drive or self-hosted metadata backup",
                                            modifier = Modifier.testTag("open-goblinsync"), enabled = !busy) { openReaderSync(this@MainActivity) }
                                        SettingsNote("Local, NAS and standard Drive backups need no recovery code. Use portable ZIP below for book and comic files.")
                                    } else {
                                        SettingsNote("Scheduled folder backups and vaults require the engine-enabled release. Portable local ZIP backups below work without GoblinSync.")
                                    }
                                    SettingsRule()
                                    SettingsAction("Export metadata backup", "Reading information and personal records", enabled = !busy) {
                                        fullBackup = false
                                        backupPicker.launch("GoblinReader-metadata-${System.currentTimeMillis()}.zip")
                                    }
                                    SettingsRule()
                                    SettingsAction("Export full library backup", "Include book and comic files", enabled = !busy) {
                                        fullBackup = true
                                        backupPicker.launch("GoblinReader-library-${System.currentTimeMillis()}.zip")
                                    }
                                    SettingsRule()
                                    SettingsAction("Restore ZIP backup", "Review the archive before recovery", enabled = !busy) {
                                        restorePicker.launch(arrayOf("application/zip", "application/octet-stream"))
                                    }
                                    SettingsNote("Portable ZIP archives are not encrypted. No account is required; keep an independent copy off-device.")
                                    SettingsRule()
                                    ComicHistoryBackupActions(enabled = !busy)
                                    SettingsRule()
                                    ComicRunBackupActions(enabled = !busy, onRestored = { denRefresh++ })
                                }
                                SettingsPage.UPDATES -> SettingsGroup("Software updates") {
                                    SettingsNote("Installed version: " + packageManager.getPackageInfo(packageName, 0).versionName.orEmpty() + "\n" + updateStatus)
                                    SettingsRule()
                                    SettingsAction("Check for updates", enabled = !busy && !checkingUpdate) { scope.launch { checkUpdate() } }
                                    update?.let { release ->
                                        SettingsRule()
                                        SettingsNote(release.optString("tag_name"))
                                        SettingsAction("Download update", "Verified APK · Android installation confirmation", enabled = !busy) {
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
                                        }
                                        var releaseNotesExpanded by rememberSaveable(release.optString("tag_name")) { mutableStateOf(false) }
                                        SettingsAction(if (releaseNotesExpanded) "Hide release notes" else "Show release notes", enabled = !busy) { releaseNotesExpanded = !releaseNotesExpanded }
                                        if (releaseNotesExpanded) SettingsNote(release.optString("body").take(4000))
                                        SettingsRule()
                                        SettingsAction("Open release page", enabled = !busy) {
                                            startActivity(Intent(Intent.ACTION_VIEW, android.net.Uri.parse("https://github.com/RobinV87/GoblinReader/releases/latest")))
                                        }
                                    }
                                }
                                }
                            } }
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
