package online.goblin.reader

import android.content.Context
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.*
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.net.HttpURLConnection
import java.net.URL

internal fun isPrivateIpv4(host: String): Boolean {
    val parts = host.split('.')
    if (parts.size != 4 || parts.any { it.isEmpty() || it.length > 3 || it.any { c -> c !in '0'..'9' } || (it.length > 1 && it.startsWith("0")) }) return false
    val octets = parts.map { it.toIntOrNull() ?: return false }
    if (octets.any { it !in 0..255 }) return false
    return octets[0] == 10 || (octets[0] == 172 && octets[1] in 16..31) || (octets[0] == 192 && octets[1] == 168)
}

internal class KavitaClient(raw: String) {
    private val base = raw.trim().trimEnd('/')
    private var token = ""
    private var authKey = ""
    init {
        val uri = java.net.URI(base)
        require(uri.scheme == "https" || uri.scheme == "http") { "Use an HTTP or HTTPS server URL" }
        require(uri.host != null && uri.userInfo == null && uri.query == null && uri.fragment == null) { "Invalid server URL" }
        require(uri.scheme != "http" || isPrivateIpv4(uri.host)) { "HTTP requires a private IPv4 address; use HTTPS for other servers" }
    }
    private fun <T> request(path: String, body: JSONObject? = null, read: (java.io.InputStream) -> T): T {
        val c = URL(base + "/api/" + path).openConnection() as HttpURLConnection
        c.instanceFollowRedirects = false
        c.connectTimeout = 10000
        c.readTimeout = 30000
        if (token.isNotEmpty()) c.setRequestProperty("Authorization", "Bearer " + token)
        if (authKey.isNotEmpty()) c.setRequestProperty("x-api-key", authKey)
        try {
            if (body != null) {
                c.requestMethod = "POST"
                c.doOutput = true
                c.setRequestProperty("Content-Type", "application/json")
                c.outputStream.use { it.write(body.toString().toByteArray(Charsets.UTF_8)) }
            }
            check(c.responseCode in 200..299) { "Kavita " + path.substringBefore('?') + ": HTTP " + c.responseCode }
            return c.inputStream.use(read)
        } finally { c.disconnect() }
    }
    private fun json(path: String, body: JSONObject? = null): String = request(path, body) {
        val out = java.io.ByteArrayOutputStream()
        Books.copyBounded(it, out, 16L * 1024 * 1024)
        out.toString("UTF-8")
    }
    fun login(user: String, password: String) {
        token = JSONObject(json("Account/login", JSONObject().put("username", user).put("password", password))).getString("token")
    }
    fun loginKey(key: String) {
        require(key.isNotBlank()) { "Enter your Kavita auth key" }
        authKey = key.trim()
        val encoded = java.net.URLEncoder.encode(authKey, "UTF-8")
        token = JSONObject(json("Plugin/authenticate?apiKey=" + encoded + "&pluginName=GoblinReader", JSONObject())).getString("token")
        require(token.isNotBlank()) { "Kavita returned an empty token" }
    }
    val canStream get() = token.isNotBlank() && authKey.isNotBlank()

    fun streamInfo(id: Int): KavitaChapter {
        check(canStream) { "Connect with a Kavita auth key to stream comics" }
        require(id > 0)
        return KavitaChapter.parse(id, JSONObject(json("Reader/chapter-info?chapterId=$id")))
    }

    fun streamIdentity(id: Int): String {
        check(canStream)
        return KavitaStreamRules.identity(base, authKey, id)
    }

    fun image(id: Int, page: Int, target: File) {
        check(canStream)
        require(id > 0 && page >= 0)
        // The image API declares apiKey as a query parameter on some versions.
        // Authenticated headers are also supplied; never follow redirects.
        val encoded = java.net.URLEncoder.encode(authKey, "UTF-8")
        request("Reader/image?chapterId=$id&page=$page&apiKey=$encoded") { input ->
            target.outputStream().use { Books.copyBounded(input, it, KavitaStreamRules.MAX_PAGE_BYTES) }
        }
        require(target.length() > 0) { "Kavita returned an empty page" }
    }

    fun readPosition(chapter: KavitaChapter): Int {
        val progress = JSONObject(json("Reader/get-progress?chapterId=" + chapter.id))
        return progress.getInt("pageNum").coerceIn(0, chapter.pages - 1)
    }

    fun syncPosition(chapter: KavitaChapter, page: Int) {
        check(canStream)
        val payload = JSONObject().put("chapterId", chapter.id).put("volumeId", chapter.volumeId)
            .put("seriesId", chapter.seriesId).put("libraryId", chapter.libraryId)
            .put("pageNum", page.coerceIn(0, chapter.pages - 1))
            .put("lastModifiedUtc", java.time.Instant.now().toString())
        request("Reader/progress", payload) { Unit }
    }

    fun libraries() = JSONArray(json("Library/libraries"))
    fun series(id: Int) = JSONArray(json("Series?libraryId=" + id, JSONObject()))
    fun volumes(id: Int) = JSONArray(json("Series/volumes?seriesId=" + id))
    fun download(id: Int, directory: File) = request("Download/chapter?chapterId=" + id) { Books.import(it, directory, allowComic = true) }
}

private data class KavitaRow(val id: Int, val title: String, val kind: String)
private fun JSONArray.rows(kind: String): List<KavitaRow> = (0 until length()).mapNotNull { i ->
    val o = optJSONObject(i) ?: return@mapNotNull null
    val id = o.optInt("id", -1)
    if (id < 0) null else KavitaRow(id, o.optString("name").ifBlank { o.optString("title").ifBlank { o.optString("number").ifBlank { "Item " + id } } }, kind)
}

@Composable
internal fun ServerLibrary(context: Context, directory: File, imported: suspend () -> Unit, open: (Publication) -> Unit,
                           openStream: (KavitaStream) -> Unit) {
    var mode by androidx.compose.runtime.saveable.rememberSaveable { mutableStateOf("Kavita") }
    Column(Modifier.fillMaxSize(), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Text("Connect to a library", style = MaterialTheme.typography.titleMedium)
        Text("Stream from Kavita or import from a network share.", color = MaterialTheme.colorScheme.onSurfaceVariant, style = MaterialTheme.typography.bodySmall)
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            listOf("Kavita" to "Media server", "SMB" to "Network share").forEach { (label, detail) ->
                FilterChip(selected = mode == label, onClick = { mode = label }, modifier = Modifier.weight(1f),
                    label = { Column(Modifier.padding(vertical = 2.dp)) {
                        Text(label, style = MaterialTheme.typography.titleSmall)
                        Text(detail, style = MaterialTheme.typography.labelSmall)
                    } })
            }
        }
        HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
        Box(Modifier.weight(1f)) {
            if (mode == "SMB") NetworkLibrary(context, directory, imported)
            else KavitaLibrary(context, directory, imported, open, openStream)
        }
    }
}

@Composable
private fun KavitaLibrary(context: Context, directory: File, imported: suspend () -> Unit, open: (Publication) -> Unit,
                          openStream: (KavitaStream) -> Unit) {
    val prefs = remember { context.getSharedPreferences("kavita_connection", Context.MODE_PRIVATE) }
    var url by remember { mutableStateOf(prefs.getString("url", "").orEmpty()) }
    var user by remember { mutableStateOf(prefs.getString("user", "").orEmpty()) }
    var password by remember { mutableStateOf("") }
    var useKey by remember { mutableStateOf(true) }
    var key by remember { mutableStateOf("") }
    var client by remember { mutableStateOf<KavitaClient?>(null) }
    var rows by remember { mutableStateOf(emptyList<KavitaRow>()) }
    var history by remember { mutableStateOf(emptyList<List<KavitaRow>>()) }
    var query by remember { mutableStateOf("") }
    var busy by remember { mutableStateOf(false) }
    var status by remember { mutableStateOf("Connect to your Kavita server") }
    val scope = rememberCoroutineScope()
    fun run(block: suspend () -> Unit) {
        busy = true
        scope.launch {
            try { block() }
            catch (e: CancellationException) { throw e }
            catch (e: Exception) { status = e.message ?: "Kavita request failed" }
            finally { busy = false }
        }
    }
    LazyColumn(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        item {
            if (client == null) {
                OutlinedTextField(url, { url = it }, label = { Text("Server URL") }, placeholder = { Text("http://192.168.1.10:5000") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                Row { TextButton(onClick = { useKey = true }) { Text(if (useKey) "• Auth key" else "Auth key") }; TextButton(onClick = { useKey = false }) { Text(if (!useKey) "• Password" else "Password") } }
                if (useKey) OutlinedTextField(key, { key = it }, label = { Text("Kavita auth key (not saved)") }, visualTransformation = PasswordVisualTransformation(), singleLine = true, modifier = Modifier.fillMaxWidth())
                else {
                OutlinedTextField(user, { user = it }, label = { Text("Username") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                OutlinedTextField(password, { password = it }, label = { Text("Password (not saved)") }, visualTransformation = PasswordVisualTransformation(), singleLine = true, modifier = Modifier.fillMaxWidth())
                }
                Text("HTTP is allowed for private IPv4 servers only. Credentials travel unencrypted; use a trusted network or HTTPS.", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(vertical = 8.dp))
                Button(enabled = !busy, modifier = Modifier.fillMaxWidth(), shape = MaterialTheme.shapes.medium, onClick = { run {
                    val connected = withContext(Dispatchers.IO) { KavitaClient(url).also { if (useKey) it.loginKey(key) else it.login(user.trim(), password) } }
                    val result = withContext(Dispatchers.IO) { connected.libraries().rows("Library") }
                    client = connected; rows = result; history = emptyList(); password = ""; key = ""
                    prefs.edit().putString("url", url).putString("user", user).apply()
                    status = "Connected · " + rows.size + " libraries"
                } }) { Text("Connect") }
            } else {
                Row {
                    TextButton(enabled = !busy, onClick = { client = null; rows = emptyList(); history = emptyList(); status = "Disconnected" }) { Text("Disconnect") }
                    TextButton(enabled = !busy && history.isNotEmpty(), onClick = { rows = history.last(); history = history.dropLast(1); query = "" }) { Text("Back") }
                }
                OutlinedTextField(query, { query = it }, label = { Text("Filter current list") }, modifier = Modifier.fillMaxWidth())
            }
            Text(status, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(vertical = 8.dp))
            if (busy) LinearProgressIndicator(Modifier.fillMaxWidth())
        }
        items(rows.filter { it.title.contains(query, true) }) { row ->
            Card(Modifier.fillMaxWidth()) {
                Row(Modifier.padding(12.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Column(Modifier.weight(1f)) { Text(row.title); Text(row.kind, style = MaterialTheme.typography.labelSmall) }
                    Column(horizontalAlignment = androidx.compose.ui.Alignment.End) {
                    if (row.kind == "Chapter" && client?.canStream == true) FilledTonalButton(enabled = !busy, onClick = { run {
                        val api = client ?: error("Not connected")
                        status = "Opening " + row.title
                        val stream = withContext(Dispatchers.IO) { KavitaStream.open(context, api, row.id, row.title) }
                        openStream(stream)
                    } }) { Text("Stream comic") }
                    Button(enabled = !busy, onClick = { run {
                        val api = client ?: error("Not connected")
                        if (row.kind == "Chapter") {
                            status = "Downloading " + row.title
                            val book = withContext(Dispatchers.IO) { api.download(row.id, directory) }
                            if (book.comic) context.getSharedPreferences("reader", Context.MODE_PRIVATE).edit().putString("comicTitle:" + book.id, row.title).apply()
                            imported()
                            status = "Available offline"
                            open(if (book.comic) book.copy(title = row.title) else book)
                        } else {
                            val next = withContext(Dispatchers.IO) {
                                if (row.kind == "Library") api.series(row.id).rows("Series")
                                else {
                                    val volumes = api.volumes(row.id)
                                    (0 until volumes.length()).flatMap { i -> volumes.optJSONObject(i)?.optJSONArray("chapters")?.rows("Chapter").orEmpty() }
                                }
                            }
                            history = history + listOf(rows); rows = next; query = ""; status = row.title + " · " + rows.size + " items"
                        }
                    } }) { Text(if (row.kind == "Chapter") "Download & read" else "Browse") }
                    }
                }
            }
        }
    }
}
