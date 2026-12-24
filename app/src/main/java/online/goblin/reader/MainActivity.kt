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
import androidx.compose.ui.unit.dp
import java.io.File
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

class MainActivity : ComponentActivity() {
    private val directory get() = File(filesDir, "books")
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContent {
            var library by remember { mutableStateOf<List<Publication>>(emptyList()) }
            var addedTimes by remember { mutableStateOf<Map<String, Long>>(emptyMap()) }
            var removeBook by remember { mutableStateOf<Publication?>(null) }
            var comicId by rememberSaveable { mutableStateOf<String?>(null) }
            var error by remember { mutableStateOf("") }
            var busy by remember { mutableStateOf(false) }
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
                library = result.first; addedTimes = result.second; organisation = result.third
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
                prefs.edit().putString("last", book.id).putLong("libraryRead:${book.id}", System.currentTimeMillis()).apply()
                if (book.comic) comicId = book.id else startActivity(Intent(this@MainActivity, ReaderActivity::class.java).putExtra("book_id", book.id))
            }
            var update by remember { mutableStateOf<JSONObject?>(null) }
            var updateStatus by remember { mutableStateOf("Checking for updates…") }
            suspend fun checkUpdate() {
                updateStatus = "Checking for updates…"
                try {
                    val release = withContext(Dispatchers.IO) {
                        val connection = java.net.URL("https://api.github.com/repos/RobinV87/GoblinReader/releases/latest").openConnection() as java.net.HttpURLConnection
                        connection.connectTimeout = 8000
                        connection.readTimeout = 8000
                        try {
                            if (connection.responseCode == 404) null
                            else {
                                check(connection.responseCode == 200) { "GitHub unavailable" }
                                JSONObject(connection.inputStream.bufferedReader().use { it.readText() })
                            }
                        } finally { connection.disconnect() }
                    }
                    val installed = packageManager.getPackageInfo(packageName, 0).versionName.orEmpty()
                    fun parts(v: String) = Regex("[0-9]+").findAll(v).map { it.value.toIntOrNull() ?: 0 }.toList()
                    val a = parts(release?.optString("tag_name").orEmpty())
                    val b = parts(installed)
                    val diff = (0 until maxOf(a.size, b.size)).map { a.getOrElse(it) { 0 }.compareTo(b.getOrElse(it) { 0 }) }.firstOrNull { it != 0 } ?: 0
                    update = release?.takeIf { diff > 0 }
                    updateStatus = if (release == null) "No published release yet" else if (update != null) "Update available" else "Up to date"
                } catch (e: kotlinx.coroutines.CancellationException) { throw e }
                catch (e: Exception) { updateStatus = "Could not check for updates" }
            }
            LaunchedEffect(Unit) {
                refresh()
                checkUpdate()

            }
            val backupPicker = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/zip")) { uri ->
                if (uri != null && !busy) {
                    busy = true
                    scope.launch {
                        try {
                            withContext(Dispatchers.IO) {
                                val manifestBytes = JSONObject().apply {
                                    put("version", 1)
                                    val preferences = JSONObject()
                                    prefs.all.forEach { (key, value) ->
                                        preferences.put(key, if (value is Set<*>) org.json.JSONArray(value.toList()) else value)
                                    }
                                    put("preferences", preferences)
                                    put("readingSessions", SessionBackup.export(this@MainActivity))
                                }.toString().toByteArray(Charsets.UTF_8)
                                check(manifestBytes.size <= 16 * 1024 * 1024) { "Backup metadata exceeds the supported size; no backup was written" }
                                val output = contentResolver.openOutputStream(uri, "wt") ?: error("Cannot open backup")
                                java.util.zip.ZipOutputStream(output).use { zip ->
                                    zip.putNextEntry(java.util.zip.ZipEntry("reader.json"))
                                    zip.write(manifestBytes)
                                    zip.closeEntry()
                                    directory.listFiles().orEmpty().filter { it.name.matches(Regex("[a-f0-9]{64}\\.(epub|cbz)")) }.forEach { file ->
                                        zip.putNextEntry(java.util.zip.ZipEntry("books/" + file.name))
                                        file.inputStream().use { it.copyTo(zip) }
                                        zip.closeEntry()
                                    }
                                }
                            }
                            error = "Backup exported successfully"
                        } catch (e: Exception) { error = e.message ?: "Backup failed" }
                        finally { busy = false }
                    }
                }
            }
            val restorePicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
                if (uri != null && !busy) {
                    busy = true
                    scope.launch {
                        try {
                            withContext(Dispatchers.IO) {
                                val staging = java.nio.file.Files.createTempDirectory(cacheDir.toPath(), "restore-").toFile()
                                try {
                                    var metadata: JSONObject? = null
                                    val seen = mutableSetOf<String>()
                                    var total = 0L
                                    java.util.zip.ZipInputStream(contentResolver.openInputStream(uri) ?: error("Cannot open backup")).use { zip ->
                                        while (true) {
                                            val entry = zip.nextEntry ?: break
                                            check(seen.add(entry.name) && seen.size <= 10001) { "Invalid backup entries" }
                                            if (entry.name == "reader.json") {
                                                val bytes = ByteArrayOutputStream()
                                                Books.copyBounded(zip, bytes, 16L * 1024 * 1024)
                                                metadata = JSONObject(bytes.toString("UTF-8"))
                                            } else {
                                                check(entry.name.matches(Regex("books/[a-f0-9]{64}\\.(epub|cbz)"))) { "Unexpected backup entry" }
                                                val file = File(staging, entry.name.substringAfter('/'))
                                                file.outputStream().use { Books.copyBounded(zip, it, minOf(512L * 1024 * 1024, 8L * 1024 * 1024 * 1024 - total)) }
                                                total += file.length()
                                                val digest = java.security.MessageDigest.getInstance("SHA-256")
                                                file.inputStream().use { input ->
                                                    val buffer = ByteArray(65536)
                                                    while (true) { val n = input.read(buffer); if (n < 0) break; digest.update(buffer, 0, n) }
                                                }
                                                check(digest.digest().joinToString("") { "%02x".format(it.toInt() and 255) } == file.nameWithoutExtension) { "Book checksum mismatch" }
                                                Books.inspect(file, file.nameWithoutExtension)
                                            }
                                            zip.closeEntry()
                                        }
                                    }
                                    val manifest = metadata ?: error("Missing backup metadata")
                                    check(manifest.getInt("version") == 1) { "Unsupported backup version" }
                                    val values = manifest.getJSONObject("preferences")
                                    val editor = prefs.edit()
                                    for (key in values.keys()) {
                                        val value = values.get(key)
                                        if (key == LibraryRules.KEY) {
                                            require(value is String) { "Invalid library organisation in backup" }
                                            editor.putString(key, LibraryRules.mergeBackup(prefs.getString(key, LibraryOrganisationStore.EMPTY) ?: LibraryOrganisationStore.EMPTY, value))
                                            continue
                                        }
                                        if (key.matches(Regex("library(Added|Read):[a-f0-9]{64}")) && value is Number) {
                                            val time = value.toLong()
                                            require(time >= 0 && value.toDouble().isFinite() && value.toDouble() == time.toDouble())
                                            val local = prefs.getLong(key, 0L)
                                            val merged = if (key.startsWith("libraryRead:")) maxOf(time, local) else if (!prefs.contains(key)) time else minOf(time, local)
                                            editor.putLong(key, merged)
                                            continue
                                        }
                                        if (key == VocabularyRules.KEY) {
                                            require(value is String) { "Invalid vocabulary in backup" }
                                            editor.putString(key, VocabularyRules.mergeBackup(prefs.getString(key, "[]") ?: "[]", value))
                                            continue
                                        }
                                        if (PersonalCodexRules.isKey(key)) {
                                            require(value is String) { "Invalid personal Codex notes in backup" }
                                            editor.putString(key, PersonalCodexRules.mergeBackup(prefs.getString(key, "[]") ?: "[]", value))
                                            continue
                                        }
                                        if (ReaderMarks.isKey(key)) {
                                            require(value is String) { "Invalid notes in backup" }
                                            val merged = ReaderMarks.mergedBackup(prefs.getString(key, "[]") ?: "[]", value)
                                            editor.putString(key, merged)
                                            continue
                                        }
                                        if (prefs.contains(key)) continue
                                        when {
                                            key.matches(Regex("locator:[a-f0-9]{64}")) && value is String -> { JSONObject(value); editor.putString(key, value) }
                                            key.matches(Regex("comicTitle:[a-f0-9]{64}")) && value is String -> editor.putString(key, value)
                                            key.matches(Regex("comicPage:[a-f0-9]{64}")) && value is Int && value >= 0 -> editor.putInt(key, value)
                                            key.matches(Regex("comicOptions:[a-f0-9]{64}:(rtl|width|cover|taps|swipes)")) && value is Boolean -> editor.putBoolean(key, value)
                                            key.matches(Regex("comicOptions:[a-f0-9]{64}:layout")) && value is String && value in ComicReadingRules.layouts -> editor.putString(key, value)
                                            key.matches(Regex("comicOptions:[a-f0-9]{64}:paper")) && value is String && value in ComicReadingRules.papers -> editor.putString(key, value)
                                            key.matches(Regex("comicOptions:[a-f0-9]{64}:contrast")) && value is Number && value.toDouble().isFinite() && value.toFloat() in 0.7f..1.4f -> editor.putFloat(key, value.toFloat())
                                            key.matches(Regex("comicOptions:[a-f0-9]{64}:brightness")) && value is Number && value.toDouble().isFinite() && (value.toFloat() == -1f || value.toFloat() in 0.05f..1f) -> editor.putFloat(key, value.toFloat())
                                            key.matches(Regex("comicOptions:[a-f0-9]{64}:marks")) && value is org.json.JSONArray && value.length() <= 10000 -> {
                                                val marks = (0 until value.length()).mapNotNull { i -> value.optString(i).toIntOrNull()?.takeIf { it in 0..9999 }?.toString() }.toSet()
                                                editor.putStringSet(key, marks)
                                            }
                                            key == "last" && value is String && value.matches(Regex("[a-f0-9]{64}")) -> editor.putString(key, value)
                                            key == "two_pages" && value is Boolean -> editor.putBoolean(key, value)
                                            key == "readerProgressMode" && value is Int && value in 0..2 -> editor.putInt(key, value)
                                            key == "readerProgressFields" && value is Int && value in 0..7 -> editor.putInt(key, value)
                                            key == "readerProgressRemaining" && value is Boolean -> editor.putBoolean(key, value)
                                            key == "midnightPolicy" && value is String && MidnightPolicy.entries.any { it.name == value } -> editor.putString(key, value)
                                            key in setOf("midnightStart", "midnightEnd") && value is Int && value in 0..1439 -> editor.putInt(key, value)
                                            key == "midnightBrightness" && value is Int && value in MidnightMode.MIN_BRIGHTNESS..100 -> editor.putInt(key, value)
                                            key == "midnightInkColor" && value is Int && value in MidnightMode.inks.indices -> editor.putInt(key, value)
                                            key == "midnightInk" && value is Int && value in 45..100 -> editor.putInt(key, value)
                                            key == "midnightDim" && value is Int && value in 0..MidnightMode.MAX_DIM -> editor.putInt(key, value)
                                            key == "libraryAscending" && value is Boolean -> editor.putBoolean(key, value)
                                            key == "librarySort" && value is String && LibrarySort.entries.any { it.name == value } -> editor.putString(key, value)
                                            key == "libraryGroup" && value is String && LibraryGroup.entries.any { it.name == value } -> editor.putString(key, value)
                                            key == "libraryView" && value is String && LibraryView.entries.any { it.name == value } -> editor.putString(key, value)
                                            key == "libraryFilter" && value is String && LibraryFilter.entries.any { it.name == value } -> editor.putString(key, value)
                                            key == "libraryFormat" && value is String && LibraryFormat.entries.any { it.name == value } -> editor.putString(key, value)
                                            key.matches(Regex("dictionarySearchAll:[a-f0-9]{64}")) && value is Boolean -> editor.putBoolean(key, value)
                                            key.matches(Regex("dictionaryLanguage:[a-f0-9]{64}")) && value is String && value in DictionaryCatalog.languages -> editor.putString(key, value)
                                            key.matches(Regex("editionPages:[a-f0-9]{64}")) && value is Int && ReaderPageProgress.validEditionCount(value) -> editor.putInt(key, value)
                                            (key in listOf("theme", "font", "zoom", "spacing", "margin") || key.matches(Regex("[a-f0-9]{64}"))) && value is Int -> editor.putInt(key, value)
                                        }
                                    }
                                    val sessionRows = SessionBackup.validate(manifest.optJSONObject("readingSessions"))
                                    directory.mkdirs()
                                    staging.listFiles().orEmpty().forEach { file ->
                                        val target = File(directory, file.name)
                                        if (!target.exists()) {
                                            val temp = File.createTempFile("restore-", ".tmp", directory)
                                            try { file.copyTo(temp, overwrite = true); check(temp.renameTo(target)) { "Cannot restore book" } }
                                            finally { temp.delete() }
                                        }
                                    }
                                    check(editor.commit()) { "Cannot save reading preferences" }
                                    SessionBackup.merge(this@MainActivity, sessionRows)
                                } finally { staging.deleteRecursively() }
                            }
                            refresh()
                            error = "Backup restored; existing books and preferences kept"
                        } catch (e: Exception) { error = e.message ?: "Restore failed" }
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
                            refresh(); error = ""; open(book)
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
            val filtered = LibraryRules.filter(libraryItems, query, LibraryFilter.ALL, LibraryFormat.ALL).map { it.book.copy(title = it.title, author = it.author) }
            MaterialTheme(colorScheme = darkColorScheme(primary = Color(0xFFA8C88C), background = Color(0xFF141715), surface = Color(0xFF202620))) {
                removeBook?.let { book -> AlertDialog(onDismissRequest = { removeBook = null }, title = { Text("Remove publication?") }, text = { Text("Remove " + book.title + " from this device? Server and original files are untouched. Reading progress is retained.") }, confirmButton = { TextButton(onClick = { removeBook = null; scope.launch { try { withContext(Dispatchers.IO) { val file = File(directory, book.id + if (book.comic) ".cbz" else ".epub"); check(!file.exists() || file.delete()) { "Cannot remove publication" }; File(cacheDir, "epub-covers-v1/" + book.id + ".png").delete() }; refresh() } catch (e: Exception) { error = e.message ?: "Removal failed" } } }) { Text("Remove") } }, dismissButton = { TextButton(onClick = { removeBook = null }) { Text("Cancel") } }) }
                val activeComic = displayBooks.firstOrNull { it.comic && it.id == comicId }
                if (activeComic != null) key(activeComic.id) {
                    ComicReader(File(directory, "${activeComic.id}.cbz"), activeComic, prefs.getInt("comicPage:${activeComic.id}", 0), { prefs.edit().putInt("comicPage:${activeComic.id}", it).apply() }, { comicId = null })
                } else if (comicId != null) Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) { CircularProgressIndicator() }
                else Scaffold(bottomBar = {
                    NavigationBar {
                        listOf("Home", "Library", "Settings", "Network").forEachIndexed { index, label ->
                            NavigationBarItem(selected = tab == index, onClick = { tab = index }, icon = { Text(listOf("⌂", "▥", "⚙", "⇄")[index]) }, label = { Text(label) })
                        }
                    }
                }) { padding ->
                    Column(Modifier.fillMaxSize().padding(padding).padding(16.dp)) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text(listOf("Home", "Library", "Settings", "Network")[tab], style = MaterialTheme.typography.headlineMedium, modifier = Modifier.weight(1f))
                            TextButton(enabled = !busy, onClick = { picker.launch(arrayOf("*/*")) }) { Text("Import book / comic") }
                        }
                        if (update != null) TextButton(onClick = { tab = 2 }) { Text("GoblinReader update available") }
                        if (busy) LinearProgressIndicator(Modifier.fillMaxWidth())
                        if (error.isNotEmpty()) Text(error, color = MaterialTheme.colorScheme.error)
                        if (tab < 2) OutlinedTextField(query, { query = it }, modifier = Modifier.fillMaxWidth().padding(vertical = 12.dp), singleLine = true, placeholder = { Text("Search titles, authors, genres or series") })
                        when (tab) {
                            0 -> LazyColumn(verticalArrangement = Arrangement.spacedBy(16.dp)) {
                                if (query.isBlank() && last != null) item {
                                    Text("Continue reading", style = MaterialTheme.typography.titleLarge)
                                    Card(onClick = { open(last) }, modifier = Modifier.fillMaxWidth().padding(top = 8.dp)) {
                                        Row(Modifier.padding(12.dp), verticalAlignment = Alignment.CenterVertically) {
                                            Cover(last, Modifier.width(80.dp))
                                            Column(Modifier.weight(1f).padding(start = 16.dp)) {
                                                Text(last.title, style = MaterialTheme.typography.titleMedium)
                                                Text(last.author)
                                                progress(last)?.let { LinearProgressIndicator(progress = { it }, modifier = Modifier.fillMaxWidth().padding(vertical = 8.dp)); Text("${(it * 100).toInt()}% read") }
                                                Text("Resume reading", color = MaterialTheme.colorScheme.primary)
                                            }
                                        }
                                    }
                                }
                                item {
                                    Text("From your library", style = MaterialTheme.typography.titleLarge)
                                    LazyRow(horizontalArrangement = Arrangement.spacedBy(12.dp), contentPadding = PaddingValues(vertical = 8.dp)) {
                                        items(filtered, key = { it.id }) { book -> BookTile(book, progress(book), Modifier.width(116.dp)) { open(book) } }
                                    }
                                    TextButton(onClick = { tab = 1 }) { Text("See all books") }
                                    TextButton(onClick = { startActivity(Intent(this@MainActivity, VocabularyActivity::class.java)) }) { Text("My vocabulary") }
                                }
                                if (query.isBlank()) item {
                                    Text("Recently added", style = MaterialTheme.typography.titleLarge)
                                    LazyRow(horizontalArrangement = Arrangement.spacedBy(12.dp), contentPadding = PaddingValues(vertical = 8.dp)) {
                                        items(displayBooks.sortedByDescending { addedTimes[it.id] ?: 0L }.take(12), key = { it.id }) { book -> BookTile(book, progress(book), Modifier.width(116.dp)) { open(book) } }
                                    }
                                }
                                if (filtered.isEmpty()) item { Text("No books found. Import an EPUB to begin.") }
                            }
                            1 -> LibraryBrowser(libraryItems, organisation, prefs, query, busy, ::changeOrganisation,
                                cover = { book, modifier -> Cover(book, modifier) }, open = { open(it) }, remove = { removeBook = it },
                                modifier = Modifier.weight(1f))
                            3 -> ServerLibrary(this@MainActivity, directory, { refresh() }, { open(it) })
                            else -> Column(Modifier.weight(1f).verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                                Text("GoblinReader", style = MaterialTheme.typography.titleLarge)
                                Text("Local library · ${library.size} books")
                                Text("Reading preferences are available inside each book.")
                                OutlinedButton(onClick = { startActivity(Intent(this@MainActivity, VocabularyActivity::class.java)) }) { Text("My vocabulary") }
                                OutlinedButton(onClick = { startActivity(Intent(this@MainActivity, CustomDictionaryActivity::class.java)) }) { Text("Custom dictionaries") }
                                Button(enabled = !busy, onClick = { backupPicker.launch("GoblinReader-backup.zip") }) { Text("Export library backup") }
                                OutlinedButton(enabled = !busy, onClick = { restorePicker.launch(arrayOf("application/zip", "application/octet-stream")) }) { Text("Restore library backup") }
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
            else Box(Modifier.fillMaxSize().padding(8.dp), contentAlignment = Alignment.Center) { Text(book.title, maxLines = 5, overflow = TextOverflow.Ellipsis) }
        }
    }
    @Composable
    private fun BookTile(book: Publication, progress: Float?, modifier: Modifier, remove: (() -> Unit)? = null, open: () -> Unit) {
        Column(modifier.clickable(onClick = open)) {
            Cover(book, Modifier.fillMaxWidth())
            Text(book.title, maxLines = 2, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.bodyMedium)
            if (book.author.isNotBlank()) Text(book.author, maxLines = 1, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.bodySmall)
            if (remove != null) TextButton(onClick = remove) { Text("Remove") }
            if (progress != null) Text("${(progress * 100).toInt()}% read", style = MaterialTheme.typography.labelSmall)
        }
    }
}
