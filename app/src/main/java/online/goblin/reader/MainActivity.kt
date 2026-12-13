package online.goblin.reader

import android.content.Intent
import android.os.Bundle
import android.graphics.BitmapFactory
import androidx.compose.foundation.Image
import androidx.compose.foundation.clickable
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items as gridItems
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
            var error by remember { mutableStateOf("") }
            var busy by remember { mutableStateOf(false) }
            val scope = rememberCoroutineScope()
            val prefs = getSharedPreferences("reader", MODE_PRIVATE)
            var tab by remember { mutableIntStateOf(0) }
            var query by remember { mutableStateOf("") }
            var revision by remember { mutableIntStateOf(0) }
            DisposableEffect(Unit) {
                val listener = android.content.SharedPreferences.OnSharedPreferenceChangeListener { _, _ -> revision++ }
                prefs.registerOnSharedPreferenceChangeListener(listener)
                onDispose { prefs.unregisterOnSharedPreferenceChangeListener(listener) }
            }
            suspend fun refresh() {
                library = withContext(Dispatchers.IO) {
                    directory.listFiles().orEmpty().filter { it.name.matches(Regex("[a-f0-9]{64}\\.epub")) }
                        .mapNotNull { runCatching { Books.inspect(it, it.nameWithoutExtension) }.getOrNull() }
                        .sortedBy { it.title.lowercase() }
                }
            }
            fun open(book: Publication) {
                getSharedPreferences("reader", MODE_PRIVATE).edit().putString("last", book.id).apply()
                startActivity(Intent(this@MainActivity, ReaderActivity::class.java).putExtra("book_id", book.id))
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
            val picker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
                if (uri != null && !busy) {
                    busy = true
                    scope.launch {
                        try {
                            val book = withContext(Dispatchers.IO) {
                                Books.import(contentResolver.openInputStream(uri) ?: error("Cannot open file"), directory)
                            }
                            refresh(); error = ""; open(book)
                        } catch (e: Exception) { error = e.message ?: "Invalid EPUB" }
                        finally { busy = false }
                    }
                }
            }
            val last = remember(revision, library) { library.firstOrNull { it.id == prefs.getString("last", null) } }
            val filtered = library.filter { it.title.contains(query, true) || it.author.contains(query, true) }
            fun progress(book: Publication): Float? {
                return runCatching {
                    val locations = JSONObject(prefs.getString("locator:${book.id}", null) ?: return null).getJSONObject("locations")
                    locations.getDouble("totalProgression").toFloat().coerceIn(0f, 1f)
                }.getOrNull()
            }
            MaterialTheme(colorScheme = darkColorScheme(primary = Color(0xFFA8C88C), background = Color(0xFF141715), surface = Color(0xFF202620))) {
                Scaffold(bottomBar = {
                    NavigationBar {
                        listOf("Home", "Library", "Settings").forEachIndexed { index, label ->
                            NavigationBarItem(selected = tab == index, onClick = { tab = index }, icon = { Text(listOf("⌂", "▥", "⚙")[index]) }, label = { Text(label) })
                        }
                    }
                }) { padding ->
                    Column(Modifier.fillMaxSize().padding(padding).padding(16.dp)) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text(listOf("Home", "Library", "Settings")[tab], style = MaterialTheme.typography.headlineMedium, modifier = Modifier.weight(1f))
                            TextButton(enabled = !busy, onClick = { picker.launch(arrayOf("application/epub+zip", "application/octet-stream")) }) { Text("Import EPUB") }
                        }
                        if (update != null) TextButton(onClick = { tab = 2 }) { Text("GoblinReader update available") }
                        if (busy) LinearProgressIndicator(Modifier.fillMaxWidth())
                        if (error.isNotEmpty()) Text(error, color = MaterialTheme.colorScheme.error)
                        if (tab != 2) OutlinedTextField(query, { query = it }, modifier = Modifier.fillMaxWidth().padding(vertical = 12.dp), singleLine = true, placeholder = { Text("Search titles or authors") })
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
                                }
                                if (query.isBlank()) item {
                                    Text("Recently added", style = MaterialTheme.typography.titleLarge)
                                    LazyRow(horizontalArrangement = Arrangement.spacedBy(12.dp), contentPadding = PaddingValues(vertical = 8.dp)) {
                                        items(library.sortedByDescending { File(directory, "${it.id}.epub").lastModified() }.take(12), key = { it.id }) { book -> BookTile(book, progress(book), Modifier.width(116.dp)) { open(book) } }
                                    }
                                }
                                if (filtered.isEmpty()) item { Text("No books found. Import an EPUB to begin.") }
                            }
                            1 -> LazyVerticalGrid(columns = GridCells.Adaptive(116.dp), horizontalArrangement = Arrangement.spacedBy(12.dp), verticalArrangement = Arrangement.spacedBy(16.dp)) {
                                gridItems(filtered, key = { it.id }) { book -> BookTile(book, progress(book), Modifier.fillMaxWidth()) { open(book) } }
                            }
                            else -> Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                                Text("GoblinReader", style = MaterialTheme.typography.titleLarge)
                                Text("Local library · ${library.size} books")
                                Text("Reading preferences are available inside each book.")
                                Text(updateStatus)
                                TextButton(onClick = { scope.launch { checkUpdate() } }) { Text("Check for updates") }
                                update?.let { release ->
                                    Text(release.optString("tag_name"), style = MaterialTheme.typography.titleMedium)
                                    Text(release.optString("body").take(4000), maxLines = 12)
                                    Button(onClick = { startActivity(Intent(Intent.ACTION_VIEW, android.net.Uri.parse("https://github.com/RobinV87/GoblinReader/releases/latest"))) }) { Text("Download update") }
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
                    ZipFile(File(directory, "${book.id}.epub")).use { zip ->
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
    private fun BookTile(book: Publication, progress: Float?, modifier: Modifier, open: () -> Unit) {
        Column(modifier.clickable(onClick = open)) {
            Cover(book, Modifier.fillMaxWidth())
            Text(book.title, maxLines = 2, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.bodyMedium)
            if (book.author.isNotBlank()) Text(book.author, maxLines = 1, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.bodySmall)
            if (progress != null) Text("${(progress * 100).toInt()}% read", style = MaterialTheme.typography.labelSmall)
        }
    }
}
