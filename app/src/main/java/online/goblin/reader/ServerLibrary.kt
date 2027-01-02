package online.goblin.reader

import android.content.Context
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.clickable
import androidx.compose.foundation.Canvas
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.activity.compose.BackHandler
import androidx.compose.ui.Alignment
import androidx.compose.ui.text.style.TextOverflow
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
    private fun <T> request(path: String, body: JSONObject? = null,
                            pagination: ((String?) -> Unit)? = null, read: (java.io.InputStream) -> T): T {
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
            pagination?.invoke(c.getHeaderField("Pagination"))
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
        val progress = JSONObject(json("Reader/get-progress?chapterId=" + chapter.id + "&libraryId=" + chapter.libraryId))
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

    /** Metadata-only paged catalogue endpoint. Do not silently assume a
     * default-sized response is the full collection. */
    fun catalogueSeriesPage(page: Int, size: Int): Pair<JSONArray, String> {
        require(canStream && page > 0 && size in 1..200)
        var header: String? = null
        val rows = request("Series/v2?PageNumber=$page&PageSize=$size",
            JSONObject().put("statements", JSONArray()), pagination = { header = it }) {
            val out = java.io.ByteArrayOutputStream()
            Books.copyBounded(it, out, 16L * 1024 * 1024)
            JSONArray(ReaderParserGuard.server(out.toByteArray()))
        }
        return rows to requireNotNull(header) { "Kavita catalogue pagination header missing" }
    }
    fun libraries() = JSONArray(json("Library/libraries"))
    fun series(id: Int) = JSONArray(json("Series?libraryId=" + id, JSONObject()))
    fun volumes(id: Int) = JSONArray(json("Series/volumes?seriesId=" + id))
    fun download(id: Int, directory: File) = request("Download/chapter?chapterId=" + id) { Books.import(it, directory, allowComic = true) }
}


@Composable
internal fun ServerLibrary(context: Context, directory: File, imported: suspend () -> Unit, open: (Publication) -> Unit,
                           openStream: (KavitaStream) -> Unit, kavitaSession: KavitaBrowserSession) {
    val sourcePrefs = remember { context.getSharedPreferences("source_display", Context.MODE_PRIVATE) }
    var mode by androidx.compose.runtime.saveable.rememberSaveable { mutableStateOf(sourcePrefs.getString("last_source", "Kavita")?.takeIf { it == "Kavita" || it == "SMB" } ?: "Kavita") }
    Column(Modifier.fillMaxSize(), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Text("Connect to a library", style = MaterialTheme.typography.titleMedium)
        Text("Stream comics from Kavita or read EPUBs from a network share.", color = MaterialTheme.colorScheme.onSurfaceVariant, style = MaterialTheme.typography.bodySmall)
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
            if (mode == "SMB") NetworkLibrary(context, directory, imported, open)
            else KavitaLibrary(context, directory, imported, open, openStream, kavitaSession)
        }
    }
}

@Composable
private fun KavitaLibrary(context: Context, directory: File, imported: suspend () -> Unit, open: (Publication) -> Unit,
                          openStream: (KavitaStream) -> Unit, session: KavitaBrowserSession) {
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
    var client by session.client
    var folder by session.folder
    var history by session.history
    var query by session.query
    var busy by remember { mutableStateOf(false) }
    var status by session.status
    val listState = session.listState
    var showAtlas by remember { mutableStateOf(false) }
    if (showAtlas) KavitaAtlasScreen(context, client, onClose = { showAtlas = false })
    fun resetBrowser() {
        session.reset()
    }
    fun up() {
        val parent = history.lastOrNull() ?: return
        folder = parent
        history = history.dropLast(1)
        query = parent.query
        listState.requestScrollToItem(parent.scrollIndex, parent.scrollOffset)
        status = "${folder.title} · ${folder.rows.size} items"
    }
    BackHandler(enabled = client != null && history.isNotEmpty() && !busy) { up() }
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
            api to KavitaFolders.rows(api.libraries(), KavitaKind.LIBRARY)
        }
        client = connected; folder = KavitaFolder("Libraries", result); history = emptyList(); password = ""; key = ""; query = ""
        listState.scrollToItem(0)
        prefs.edit().putString("url", profile.endpoint).putString("user", profile.user).apply()
        status = "Connected · " + folder.rows.size + " libraries"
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
        if (client != null) {
            val profile = withContext(Dispatchers.IO) { runCatching { credentials.read(SourceKind.KAVITA) }.getOrNull() }
            savedLogin = withContext(Dispatchers.IO) { credentials.exists(SourceKind.KAVITA) }
            rememberLogin = savedLogin
            if (profile != null) {
                url = profile.endpoint; user = profile.user; useKey = profile.useKey
                cleartextApproval = profile.cleartextApproval?.takeIf { it == KavitaSecurity.privateHttpOrigin(profile.endpoint) }
            }
            return@LaunchedEffect
        }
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
    fun openRow(row: KavitaRow, offline: Boolean = false) = run {
        val api = client ?: error("Not connected")
        if (row.kind == KavitaKind.CHAPTER) {
            if (!offline && row.streamable) {
                check(api.canStream) { "Reconnect with a Kavita auth key to stream comics" }
                status = "Opening " + row.title
                val stream = withContext(Dispatchers.IO) { KavitaStream.open(context, api, row.id, row.title) }
                status = "${folder.title} · ${folder.rows.size} items"
                openStream(stream)
            } else {
                status = "Downloading " + row.title
                val book = withContext(Dispatchers.IO) { api.download(row.id, directory) }
                if (book.comic) context.getSharedPreferences("reader", Context.MODE_PRIVATE).edit().putString("comicTitle:" + book.id, row.title).apply()
                imported()
                status = "Available offline"
                open(if (book.comic) book.copy(title = row.title) else book)
            }
        } else {
            val next = withContext(Dispatchers.IO) {
                when (row.kind) {
                    KavitaKind.LIBRARY -> KavitaFolders.rows(api.series(row.id), KavitaKind.SERIES)
                    KavitaKind.SERIES -> KavitaFolders.volumes(api.volumes(row.id), row.format)
                    KavitaKind.VOLUME -> row.children
                    KavitaKind.CHAPTER -> error("Not a folder")
                }
            }
            history = history + folder.copy(query = query, scrollIndex = listState.firstVisibleItemIndex,
                scrollOffset = listState.firstVisibleItemScrollOffset)
            folder = KavitaFolder(row.title, next)
            query = ""
            status = "${row.title} · ${next.size} items"
            listState.scrollToItem(0)
        }
    }
    LazyColumn(state = listState, verticalArrangement = Arrangement.spacedBy(8.dp)) {
        item {
            if (client == null) {
                OutlinedTextField(url, { newUrl ->
                    if (KavitaSecurity.privateHttpOrigin(newUrl) != KavitaSecurity.privateHttpOrigin(url)) cleartextApproval = null
                    url = newUrl
                }, enabled = !busy, label = { Text("Server URL") }, placeholder = { Text("https://kavita.example.com") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                Row { TextButton(enabled = !busy, onClick = { useKey = true }) { Text(if (useKey) "• Auth key" else "Auth key") }; TextButton(enabled = !busy, onClick = { useKey = false }) { Text(if (!useKey) "• Password" else "Password") } }
                Text("Use an auth key for online comic reading.", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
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
                    TextButton(enabled = !busy && history.isNotEmpty(), onClick = { up() }) { Text("Up a folder") }
                    TextButton(enabled = !busy, onClick = { resetBrowser(); status = "Disconnected" }) { Text("Disconnect") }
                }
                Text((history.map { it.title } + folder.title).joinToString(" / "),
                    style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                Text(folder.title, style = MaterialTheme.typography.headlineSmall)
                Text(if (client?.canStream == true) "Tap a comic to read online. Download only for offline reading."
                    else "Browsing is available. Reconnect with an auth key to stream comics.",
                    style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                OutlinedTextField(query, { query = it }, label = { Text("Search this folder") }, singleLine = true, modifier = Modifier.fillMaxWidth())
            }
            if (savedLogin) TextButton(enabled = !busy, onClick = { run {
                withContext(Dispatchers.IO) {
                    credentials.forget(SourceKind.KAVITA)
                    KavitaAtlasCache(context).clear()
                }
                savedLogin = false; rememberLogin = false; resetBrowser(); password = ""; key = ""; cleartextApproval = null
                status = "Saved login removed"
            } }) { Text("Forget saved login") }
            OutlinedButton(onClick = { showAtlas = true }, enabled = !busy, modifier = Modifier.fillMaxWidth()) {
                Text("GoblinAtlas · Cached catalogue")
            }
            Text(status, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(vertical = 8.dp))
            if (busy) LinearProgressIndicator(Modifier.fillMaxWidth())
        }
        val visible = folder.rows.filter { it.title.contains(query, true) }
        if (client != null && visible.isEmpty() && !busy) item {
            Text(if (query.isBlank()) "This folder is empty." else "No matching items.",
                modifier = Modifier.padding(16.dp), color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        items(visible, key = { "${it.kind}:${it.id}" }) { row ->
            val isComic = row.kind == KavitaKind.CHAPTER
            val stream = isComic && row.streamable && client?.canStream == true
            val canOpen = !isComic || stream || !row.streamable
            Surface(shape = MaterialTheme.shapes.medium, color = MaterialTheme.colorScheme.surfaceContainerLow,
                modifier = Modifier.fillMaxWidth()) {
                Row(Modifier.fillMaxWidth().padding(4.dp), verticalAlignment = Alignment.CenterVertically) {
                    Row(Modifier.weight(1f).clickable(enabled = !busy && canOpen) { openRow(row) }.padding(12.dp),
                        horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) {
                        KavitaItemIcon(folder = !isComic)
                        Column(Modifier.weight(1f)) {
                            Text(row.title, style = MaterialTheme.typography.titleMedium, maxLines = 2, overflow = TextOverflow.Ellipsis)
                            Text(row.subtitle(stream), style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                        if (!isComic) Text("›", style = MaterialTheme.typography.titleLarge)
                    }
                    if (isComic) TextButton(enabled = !busy, onClick = { openRow(row, offline = true) }) { Text("Download") }
                }
            }
        }
    }
}

@Composable
private fun KavitaItemIcon(folder: Boolean) {
    val tint = MaterialTheme.colorScheme.primary
    Canvas(Modifier.size(36.dp)) {
        val w = size.width
        val h = size.height
        if (folder) {
            drawRoundRect(tint.copy(alpha = 0.65f), Offset(w * .06f, h * .19f),
                Size(w * .46f, h * .32f), CornerRadius(w * .08f))
            drawRoundRect(tint, Offset(w * .06f, h * .32f),
                Size(w * .88f, h * .49f), CornerRadius(w * .08f))
        } else {
            drawRoundRect(tint.copy(alpha = .18f), Offset(w * .16f, h * .08f),
                Size(w * .68f, h * .84f), CornerRadius(w * .07f))
            drawRoundRect(tint, Offset(w * .16f, h * .08f),
                Size(w * .1f, h * .84f), CornerRadius(w * .04f))
            drawRoundRect(tint.copy(alpha = .8f), Offset(w * .34f, h * .22f),
                Size(w * .36f, h * .27f), CornerRadius(w * .04f))
            drawLine(tint, Offset(w * .34f, h * .62f), Offset(w * .7f, h * .62f), strokeWidth = w * .045f)
            drawLine(tint, Offset(w * .34f, h * .74f), Offset(w * .62f, h * .74f), strokeWidth = w * .045f)
        }
    }
}
