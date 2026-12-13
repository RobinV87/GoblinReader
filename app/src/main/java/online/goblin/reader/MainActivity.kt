package online.goblin.reader

import android.os.Bundle
import android.webkit.*
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.activity.compose.BackHandler
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import java.io.*
import java.util.zip.ZipFile
import kotlinx.coroutines.*

class MainActivity : ComponentActivity() {
    private val directory get() = File(filesDir, "books")
    private val prefs get() = getSharedPreferences("reader", MODE_PRIVATE)
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContent {
            var book by remember { mutableStateOf<Publication?>(null) }
            var chapter by remember { mutableIntStateOf(0) }
            var theme by remember { mutableIntStateOf(prefs.getInt("theme", 0)) }
            var zoom by remember { mutableIntStateOf(prefs.getInt("zoom", 100)) }
            var error by remember { mutableStateOf("") }
            var busy by remember { mutableStateOf(false) }
            var library by remember { mutableStateOf<List<Publication>>(emptyList()) }
            var immersive by remember { mutableStateOf(false) }
            var chapters by remember { mutableStateOf(false) }
            val scope = rememberCoroutineScope()
            suspend fun refreshLibrary() {
                library = withContext(Dispatchers.IO) {
                    directory.listFiles().orEmpty().filter { it.name.matches(Regex("[a-f0-9]{64}\\.epub")) }.mapNotNull { file ->
                        runCatching { Books.inspect(file, file.nameWithoutExtension) }.getOrNull()
                    }.sortedBy { it.title.lowercase() }
                }
            }
            BackHandler(book != null) { if (immersive) immersive = false else book = null }
            fun open(p: Publication) {
                chapter = prefs.getInt(p.id, 0).coerceIn(p.spine.indices)
                book = p
                prefs.edit().putString("last", p.id).apply()
            }
            LaunchedEffect(Unit) {
                refreshLibrary()
                val id = prefs.getString("last", null)
                if (id != null && id.matches(Regex("[a-f0-9]{64}"))) {
                    runCatching { withContext(Dispatchers.IO) { Books.inspect(File(directory, "$id.epub"), id) } }
                        .onSuccess { open(it) }.onFailure { error = "Could not restore book" }
                }
            }
            val picker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
                if (uri != null && !busy) {
                    busy = true
                    scope.launch {
                        try {
                            val p = withContext(Dispatchers.IO) {
                                Books.import(contentResolver.openInputStream(uri) ?: error("Cannot open file"), directory)
                            }
                            open(p); refreshLibrary(); error = ""
                        } catch (e: Exception) { error = e.message ?: "Invalid EPUB" }
                        finally { busy = false }
                    }
                }
            }
            MaterialTheme(colorScheme = if (theme == 1) darkColorScheme() else lightColorScheme()) {
                Scaffold { padding ->
                    Column(Modifier.fillMaxSize().padding(padding).padding(8.dp)) {
                        if (!immersive) {
                        Text(book?.title ?: "GoblinReader", style = MaterialTheme.typography.titleLarge)
                        Row {
                            TextButton(enabled = !busy, onClick = { picker.launch(arrayOf("application/epub+zip", "application/octet-stream")) }) { Text("Open EPUB") }
                            TextButton(onClick = { theme = (theme + 1) % 3; prefs.edit().putInt("theme", theme).apply() }) { Text(listOf("Light","Dark","Sepia")[theme]) }
                            TextButton(onClick = { zoom = (zoom - 10).coerceAtLeast(70); prefs.edit().putInt("zoom", zoom).apply() }) { Text("A−") }
                            TextButton(onClick = { zoom = (zoom + 10).coerceAtMost(220); prefs.edit().putInt("zoom", zoom).apply() }) { Text("A+") }
                        }
                        Row {
                            if (book != null) {
                                TextButton(onClick = { book = null }) { Text("Library") }
                                TextButton(onClick = { immersive = true }) { Text("Focus") }
                                TextButton(onClick = { chapters = true }) { Text("Chapters") }
                            }
                        }
                        }
                        if (busy) LinearProgressIndicator(Modifier.fillMaxWidth())
                        if (error.isNotEmpty()) Text(error, color = MaterialTheme.colorScheme.error)
                        val p = book
                        if (p != null) {
                            key(p.id, chapter, theme) {
                                AndroidView(modifier = Modifier.weight(1f).fillMaxWidth(), factory = {
                                    reader(p, chapter, theme, zoom)
                                }, update = { it.settings.textZoom = zoom }, onRelease = { it.destroy() })
                            }
                            if (immersive) TextButton(onClick = { immersive = false }) { Text("Show controls") }
                            if (!immersive) {
                            LinearProgressIndicator(progress = { (chapter + 1f) / p.spine.size }, modifier = Modifier.fillMaxWidth())
                            Row {
                                TextButton(enabled = chapter > 0, onClick = { chapter--; prefs.edit().putInt(p.id, chapter).apply() }) { Text("Previous") }
                                Text("Chapter ${chapter + 1}/${p.spine.size}", Modifier.padding(12.dp))
                                TextButton(enabled = chapter < p.spine.lastIndex, onClick = { chapter++; prefs.edit().putInt(p.id, chapter).apply() }) { Text("Next") }
                            }
                            }
                            if (chapters) AlertDialog(onDismissRequest = { chapters = false }, title = { Text("Reading sections") }, text = {
                                LazyColumn(Modifier.heightIn(max = 360.dp)) {
                                    items(p.spine.indices.toList()) { index ->
                                        TextButton(onClick = { chapter = index; prefs.edit().putInt(p.id, index).apply(); chapters = false }) {
                                            Text("Section ${index + 1}" + if (index == chapter) " (current)" else "")
                                        }
                                    }
                                }
                            }, confirmButton = { TextButton(onClick = { chapters = false }) { Text("Close") } })
                        } else {
                            Text("Your library", style = MaterialTheme.typography.headlineSmall)
                            if (library.isEmpty()) Text("Import an EPUB to begin.")
                            LazyColumn(Modifier.weight(1f)) {
                                items(library, key = { it.id }) { item ->
                                    val position = prefs.getInt(item.id, 0).coerceIn(item.spine.indices)
                                    TextButton(onClick = { open(item); error = "" }, modifier = Modifier.fillMaxWidth()) {
                                        Column(Modifier.fillMaxWidth().padding(8.dp)) {
                                            Text(item.title, style = MaterialTheme.typography.titleMedium)
                                            Text("Section ${position + 1} of ${item.spine.size}")
                                            LinearProgressIndicator(progress = { position.toFloat() / item.spine.size }, modifier = Modifier.fillMaxWidth())
                                        }
                                    }
                                    HorizontalDivider()
                                }
                            }
                        }
                    }
                }
            }
        }
    }
    private fun reader(book: Publication, chapter: Int, theme: Int, zoom: Int): WebView {
        val origin = "https://reader.invalid/"
        val file = File(directory, "${book.id}.epub")
        val path = book.spine[chapter]
        val scrollKey = "${book.id}:$path"
        val view = object : WebView(this) {
            override fun onScrollChanged(l: Int, t: Int, oldl: Int, oldt: Int) {
                super.onScrollChanged(l,t,oldl,oldt)
                prefs.edit().putInt(scrollKey,t).apply()
            }
        }
        val saved = prefs.getInt(scrollKey,0)
        view.settings.apply {
            javaScriptEnabled = false
            allowFileAccess = false
            allowContentAccess = false
            blockNetworkLoads = true
            domStorageEnabled = false
            textZoom = zoom
        }
        view.webViewClient = object : WebViewClient() {
            override fun shouldOverrideUrlLoading(v: WebView, request: WebResourceRequest) = true
            override fun onPageFinished(v: WebView, url: String) { v.post { v.scrollTo(0,saved) } }
            override fun shouldInterceptRequest(v: WebView, request: WebResourceRequest): WebResourceResponse {
                fun response(type: String, bytes: ByteArray) = WebResourceResponse(type, if (type.startsWith("text/") || type.contains("xml")) "UTF-8" else null, ByteArrayInputStream(bytes)).apply {
                    responseHeaders = mapOf("Content-Security-Policy" to "default-src 'none'; img-src https://reader.invalid data:; style-src https://reader.invalid 'unsafe-inline'; font-src https://reader.invalid; script-src 'none'; frame-src 'none'; form-action 'none'; base-uri 'none'")
                }
                if (request.url.scheme != "https" || request.url.host != "reader.invalid") return response("text/plain", byteArrayOf())
                val name = request.url.path?.removePrefix("/") ?: return response("text/plain", byteArrayOf())
                return runCatching {
                    ZipFile(file).use { zip ->
                        val entry = zip.getEntry(name) ?: error("Missing resource")
                        val out = ByteArrayOutputStream()
                        zip.getInputStream(entry).use { Books.copyBounded(it,out,16L*1024*1024) }
                        val type = when(name.substringAfterLast('.').lowercase()) {
                            "html","htm","xhtml" -> "text/html"
                            "css" -> "text/css"
                            "png" -> "image/png"
                            "jpg","jpeg" -> "image/jpeg"
                            "gif" -> "image/gif"
                            "webp" -> "image/webp"
                            "svg" -> "image/svg+xml"
                            "woff" -> "font/woff"
                            "woff2" -> "font/woff2"
                            "ttf" -> "font/ttf"
                            else -> "application/octet-stream"
                        }
                        val bytes = if (type == "text/html") {
                            val colors = listOf("#ffffff;color:#222222","#171717;color:#eeeeee","#f4ecd8;color:#403322")[theme]
                            val style = "<style>html,body{background:$colors!important;max-width:100%;overflow-wrap:break-word}body{margin:24px auto!important;padding:0 20px;max-width:48em!important}img,svg{max-width:100%;height:auto}</style>"
                            (out.toString("UTF-8") + style).toByteArray()
                        } else out.toByteArray()
                        response(type,bytes)
                    }
                }.getOrElse { response("text/plain", "Resource unavailable".toByteArray()) }
            }
        }
        view.loadUrl(origin + android.net.Uri.encode(path,"/"))
        return view
    }
}
