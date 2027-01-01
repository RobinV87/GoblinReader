package online.goblin.reader

import android.content.Context
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.KeyboardCapitalization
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
import com.goblinengine.security.EndpointPolicy

internal fun isPrivateIpv4(host: String): Boolean {
    val parts = host.split('.')
    if (parts.size != 4 || parts.any { it.isEmpty() || it.length > 3 || it.any { c -> c !in '0'..'9' } || (it.length > 1 && it.startsWith("0")) }) return false
    val octets = parts.map { it.toIntOrNull() ?: return false }
    if (octets.any { it !in 0..255 }) return false
    return octets[0] == 10 || (octets[0] == 172 && octets[1] in 16..31) || (octets[0] == 192 && octets[1] == 168)
}

internal object KavitaSecurity {
    fun base(raw: String): String = raw.trim().trimEnd('/')

    fun privateHttpOrigin(raw: String): String? {
        val origin = EndpointPolicy.approvedCleartextOrigin(base(raw)) ?: return null
        return if (isPrivateIpv4(origin.host)) "http://${origin.host}:${origin.port}" else null
    }

    fun approvedOrigin(raw: String, approval: String?): EndpointPolicy.Origin? =
        privateHttpOrigin(raw)?.takeIf { it == approval }
            ?.let { EndpointPolicy.approvedCleartextOrigin(it) }

    fun validate(raw: String, approval: String?): String {
        val base = base(raw)
        val origin = EndpointPolicy.origin(base) ?: throw IllegalArgumentException("Invalid HTTP or HTTPS server URL")
        val uri = java.net.URI(base)
        require(uri.rawQuery == null) { "Invalid server URL" }
        if (origin.scheme == "http") {
            require(privateHttpOrigin(base) != null) { "HTTP requires a private IPv4 address; use HTTPS for other servers" }
            require(approvedOrigin(base, approval) != null) { "Approve unencrypted local HTTP before connecting" }
        }
        require(EndpointPolicy.allows(base, approvedOrigin(base, approval))) { "Server connection is not approved" }
        return base
    }
}

internal class KavitaClient(raw: String, cleartextApproval: String? = null) {
    private val base = KavitaSecurity.validate(raw, cleartextApproval)
    private val approvedOrigin = KavitaSecurity.approvedOrigin(base, cleartextApproval)
    private var token = ""
    private var authKey = ""
    private fun <T> request(path: String, body: JSONObject? = null, read: (java.io.InputStream) -> T): T {
        val target = base + "/api/" + path
        check(EndpointPolicy.allowsRedirect(base, target, approvedOrigin)) { "Unapproved server destination" }
        val c = URL(target).openConnection() as HttpURLConnection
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
        } catch (_: java.io.IOException) {
            // Some Kavita APIs require a key in the query. Never surface the full URL.
            throw java.io.IOException("Kavita network request failed")
        } finally { c.disconnect() }
    }
    private fun json(path: String, body: JSONObject? = null): String = request(path, body) {
        val out = java.io.ByteArrayOutputStream()
        Books.copyBounded(it, out, 16L * 1024 * 1024)
        ReaderParserGuard.server(out.toByteArray())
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
    val sourcePrefs = remember { context.getSharedPreferences("source_display", Context.MODE_PRIVATE) }
    var mode by androidx.compose.runtime.saveable.rememberSaveable { mutableStateOf(sourcePrefs.getString("last_source", "Kavita")?.takeIf { it == "Kavita" || it == "SMB" } ?: "Kavita") }
    Column(Modifier.fillMaxSize(), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Text("Connect to a library", style = MaterialTheme.typography.titleMedium)
        Text("Stream from Kavita or import from a network share.", color = MaterialTheme.colorScheme.onSurfaceVariant, style = MaterialTheme.typography.bodySmall)
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            listOf("Kavita" to "Media server", "SMB" to "Network share").forEach { (label, detail) ->
                FilterChip(selected = mode == label, onClick = { mode = label; sourcePrefs.edit().putString("last_source", label).apply() }, modifier = Modifier.weight(1f),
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
    var cleartextApproval by remember { mutableStateOf<String?>(null) }
    val currentHttpOrigin = KavitaSecurity.privateHttpOrigin(url)
    var user by remember { mutableStateOf(prefs.getString("user", "").orEmpty()) }
    var password by remember { mutableStateOf("") }
    var useKey by remember { mutableStateOf(true) }
    val credentials = remember { SourceCredentialStore(context) }
    var rememberLogin by remember { mutableStateOf(false) }
    var savedLogin by remember { mutableStateOf(false) }
    var key by remember { mutableStateOf("") }
    var client by remember { mutableStateOf<KavitaClient?>(null) }
    var rows by remember { mutableStateOf(emptyList<KavitaRow>()) }
    var history by remember { mutableStateOf(emptyList<List<KavitaRow>>()) }
    var query by remember { mutableStateOf("") }
    var busy by remember { mutableStateOf(false) }
    var status by remember { mutableStateOf("Connect to your Kavita server") }
    val scope = rememberCoroutineScope()
    fun run(block: suspend () -> Unit) {
        if (busy) return
        busy = true
        scope.launch {
            try { block() }
            catch (e: CancellationException) { throw e }
            catch (e: Exception) { status = e.message ?: "Kavita request failed" }
            finally { busy = false }
        }
    }
    suspend fun connect(profile: SourceLogin, persist: Boolean?) {
        val (connected, result) = withContext(Dispatchers.IO) {
            val api = KavitaClient(profile.endpoint, profile.cleartextApproval).also {
                if (profile.useKey) it.loginKey(profile.secret) else it.login(profile.user, profile.secret)
            }
            api to api.libraries().rows("Library")
        }
        client = connected; rows = result; history = emptyList(); password = ""; key = ""; query = ""
        prefs.edit().putString("url", profile.endpoint).putString("user", profile.user).apply()
        status = "Connected · " + rows.size + " libraries"
        if (persist != null) {
            try {
                withContext(Dispatchers.IO) {
                    if (persist) credentials.save(SourceKind.KAVITA, profile)
                    else credentials.forget(SourceKind.KAVITA)
                }
                savedLogin = persist
            } catch (e: CancellationException) { throw e }
            catch (_: Exception) { status += " · Could not change saved login" }
        }
    }
    LaunchedEffect(Unit) {
        busy = true
        try {
            val profile = withContext(Dispatchers.IO) {
                credentials.read(SourceKind.KAVITA)
            }
            if (profile != null) {
                savedLogin = true; rememberLogin = true
                url = profile.endpoint; user = profile.user; useKey = profile.useKey
                cleartextApproval = profile.cleartextApproval?.takeIf { it == KavitaSecurity.privateHttpOrigin(profile.endpoint) }
                if (KavitaSecurity.privateHttpOrigin(profile.endpoint) != null && cleartextApproval == null) {
                    status = "Saved local HTTP login needs approval. Enable the HTTP option and reconnect; no credentials have been sent."
                } else {
                    status = "Connecting to saved server…"
                    connect(profile, null)
                }
            }
        } catch (e: CancellationException) { throw e }
        catch (_: Exception) {
            savedLogin = withContext(Dispatchers.IO) { credentials.exists(SourceKind.KAVITA) }
            status = "Saved login unavailable. Enter credentials again or forget saved login."
        } finally { busy = false }
    }
    LazyColumn(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        item {
            if (client == null) {
                OutlinedTextField(url, { newUrl ->
                    if (KavitaSecurity.privateHttpOrigin(newUrl) != KavitaSecurity.privateHttpOrigin(url)) cleartextApproval = null
                    url = newUrl
                }, enabled = !busy, label = { Text("Server URL") }, placeholder = { Text("https://kavita.example.com") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                Row { TextButton(enabled = !busy, onClick = { useKey = true }) { Text(if (useKey) "• Auth key" else "Auth key") }; TextButton(enabled = !busy, onClick = { useKey = false }) { Text(if (!useKey) "• Password" else "Password") } }
                if (useKey) OutlinedTextField(key, { key = it }, enabled = !busy, label = { Text("Kavita auth key") }, visualTransformation = PasswordVisualTransformation(), keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password, capitalization = KeyboardCapitalization.None, autoCorrectEnabled = false), singleLine = true, modifier = Modifier.fillMaxWidth())
                else {
                OutlinedTextField(user, { user = it }, enabled = !busy, label = { Text("Username") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                OutlinedTextField(password, { password = it }, enabled = !busy, label = { Text("Password") }, visualTransformation = PasswordVisualTransformation(), keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password, capitalization = KeyboardCapitalization.None, autoCorrectEnabled = false), singleLine = true, modifier = Modifier.fillMaxWidth())
                }
                Text("HTTPS is recommended. HTTP is only available for explicitly approved private IPv4 servers.", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(vertical = 8.dp))
                if (currentHttpOrigin != null) {
                    SettingsToggle("Allow unencrypted HTTP", "Credentials and reading data can be intercepted. Only approve on a trusted LAN or VPN.", cleartextApproval == currentHttpOrigin, enabled = !busy) {
                        cleartextApproval = if (it) currentHttpOrigin else null
                        if (!it && savedLogin) run {
                            withContext(Dispatchers.IO) {
                                val saved = credentials.read(SourceKind.KAVITA)
                                if (saved != null && saved.cleartextApproval == currentHttpOrigin) {
                                    credentials.save(SourceKind.KAVITA, SourceLogin(saved.endpoint, saved.path,
                                        saved.user, saved.domain, saved.useKey, saved.secret, null))
                                }
                            }
                            status = "Local HTTP approval revoked"
                        }
                    }
                }
                SettingsToggle("Remember login", "Encrypted on this device · reconnect when opening Sources", rememberLogin, enabled = !busy) { rememberLogin = it }
                Button(enabled = !busy, modifier = Modifier.fillMaxWidth(), shape = MaterialTheme.shapes.medium, onClick = {
                    val profile = SourceLogin(url.trim().trimEnd('/'), "", user.trim(), "", useKey, if (useKey) key.trim() else password,
                        cleartextApproval?.takeIf { it == currentHttpOrigin })
                    val persist = rememberLogin
                    run { connect(profile, persist) }
                }) { Text("Connect") }
                if (savedLogin) TextButton(enabled = !busy, onClick = { run {
                    val profile = withContext(Dispatchers.IO) { credentials.read(SourceKind.KAVITA) } ?: error("No saved login")
                    val approval = cleartextApproval?.takeIf { it == KavitaSecurity.privateHttpOrigin(profile.endpoint) }
                    url = profile.endpoint; user = profile.user; useKey = profile.useKey
                    cleartextApproval = approval
                    // Use the current explicit choice, not a stale saved approval.
                    val confirmed = SourceLogin(profile.endpoint, profile.path, profile.user, profile.domain,
                        profile.useKey, profile.secret, approval)
                    connect(confirmed, true)
                } }) { Text("Reconnect to saved server") }
            } else {
                Row {
                    TextButton(enabled = !busy, onClick = { client = null; rows = emptyList(); history = emptyList(); status = "Disconnected" }) { Text("Disconnect") }
                    TextButton(enabled = !busy && history.isNotEmpty(), onClick = { rows = history.last(); history = history.dropLast(1); query = "" }) { Text("Back") }
                }
                OutlinedTextField(query, { query = it }, label = { Text("Filter current list") }, modifier = Modifier.fillMaxWidth())
            }
            if (savedLogin) TextButton(enabled = !busy, onClick = { run {
                withContext(Dispatchers.IO) { credentials.forget(SourceKind.KAVITA) }
                savedLogin = false; rememberLogin = false; client = null; rows = emptyList(); history = emptyList(); password = ""; key = ""; cleartextApproval = null
                status = "Saved login removed"
            } }) { Text("Forget saved login") }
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
