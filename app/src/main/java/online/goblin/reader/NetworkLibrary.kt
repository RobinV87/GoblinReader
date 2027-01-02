package online.goblin.reader

import android.content.Context
import android.content.Intent
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.rememberScrollState
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import java.io.File
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext

@Composable
fun NetworkLibrary(context: Context, directory: File, onImported: suspend () -> Unit, open: (Publication) -> Unit) {
    val prefs = remember { context.getSharedPreferences("network_library", Context.MODE_PRIVATE) }
    var host by remember { mutableStateOf(prefs.getString("host", "").orEmpty()) }
    var path by remember { mutableStateOf(prefs.getString("path", "").orEmpty()) }
    var user by remember { mutableStateOf(prefs.getString("user", "").orEmpty()) }
    var domain by remember { mutableStateOf(prefs.getString("domain", "WORKGROUP").orEmpty()) }
    var connectedDomain by remember { mutableStateOf("WORKGROUP") }
    var revealPassword by remember { mutableStateOf(false) }
    var password by remember { mutableStateOf("") }
    val credentials = remember { SourceCredentialStore(context) }
    var rememberLogin by remember { mutableStateOf(false) }
    var savedLogin by remember { mutableStateOf(false) }
    var entries by remember { mutableStateOf(emptyList<RemoteEntry>()) }
    var stack by remember { mutableStateOf(emptyList<String>()) }
    var status by remember { mutableStateOf("Enter your SMB server and share path") }
    var busy by remember { mutableStateOf(false) }
    var query by remember { mutableStateOf("") }
    var connectedUser by remember { mutableStateOf("") }
    var connectedPassword by remember { mutableStateOf("") }
    var downloaded by remember { mutableStateOf(prefs.all.filterKeys { it.startsWith("offline:") }.mapNotNull { (k, v) -> (v as? String)?.let { k.removePrefix("offline:") to it } }.toMap()) }
    var showConnection by remember { mutableStateOf(true) }
    var offlineMode by remember { mutableStateOf(false) }
    fun localFile(entry: RemoteEntry): File? = SmbEpubCache.offlineFile(directory, downloaded[entry.url])
    fun offlineEntries(): List<RemoteEntry> = downloaded.mapNotNull { (target, id) ->
        if (SmbEpubCache.offlineFile(directory, id) == null) null
        else RemoteEntry(target.substringAfterLast('/'), target, false)
    }
    var ascending by remember { mutableStateOf(true) }
    var recursive by remember { mutableStateOf(false) }
    var selected by remember { mutableStateOf(emptySet<String>()) }
    fun showOffline() {
        offlineMode = true
        showConnection = false
        query = ""
        selected = emptySet()
    }
    var completed by remember { mutableStateOf(0) }
    var total by remember { mutableStateOf(0) }
    val scope = rememberCoroutineScope()
    val systemPicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenMultipleDocuments()) { uris ->
        if (uris.isNotEmpty()) {
            busy = true
            scope.launch {
                try {
                    var count = 0
                    for (uri in uris) {
                        withContext(Dispatchers.IO) {
                            context.contentResolver.openInputStream(uri)?.use { Books.import(it, directory) }
                                ?: error("Cannot open selected file")
                        }
                        count++
                    }
                    status = "$count books imported for offline reading"
                } catch (e: kotlinx.coroutines.CancellationException) { throw e }
                catch (e: Exception) { status = "Import failed: " + e.javaClass.simpleName }
                finally { busy = false; onImported() }
            }
        }
    }
    suspend fun browseNow(url: String, nextStack: List<String>, username: String, secret: String, workgroup: String, profile: SourceLogin? = null, persist: Boolean? = null) {
                val result = withContext(Dispatchers.IO) {
                    SmbBackend.list(url, workgroup, username, secret)
                }
                entries = result
                recursive = false
                selected = emptySet()
                stack = nextStack
                query = ""
                showConnection = false
                offlineMode = false
                connectedDomain = workgroup
                connectedUser = username
                connectedPassword = secret
                status = "${result.size} items"
                if (profile != null) {
                    password = ""; revealPassword = false
                    prefs.edit().putString("host", profile.endpoint).putString("path", profile.path)
                        .putString("user", profile.user).putString("domain", profile.domain).apply()
                    if (persist != null) {
                        try {
                            withContext(Dispatchers.IO) {
                                if (persist) credentials.save(SourceKind.SMB, profile)
                                else credentials.forget(SourceKind.SMB)
                            }
                            savedLogin = persist
                        } catch (e: kotlinx.coroutines.CancellationException) { throw e }
                        catch (_: Exception) { status += " · Could not change saved login" }
                    }
                }
    }
    fun browse(url: String, nextStack: List<String>, username: String, secret: String, workgroup: String,
        profile: SourceLogin? = null, persist: Boolean? = null) {
        if (busy) return
        busy = true
        scope.launch {
            try { browseNow(url, nextStack, username, secret, workgroup, profile, persist) }
            catch (e: kotlinx.coroutines.CancellationException) { throw e }
            catch (e: Exception) {
                if (offlineEntries().isNotEmpty()) showOffline()
                status = "Share unavailable · " + SmbBackend.diagnostic(e)
            }
            finally { busy = false }
        }
    }
    suspend fun reconnectSaved() {
        val profile = withContext(Dispatchers.IO) { credentials.read(SourceKind.SMB) } ?: return
        savedLogin = true; rememberLogin = true
        host = profile.endpoint; path = profile.path; user = profile.user; domain = profile.domain
        val target = SmbBackend.root(profile.endpoint, profile.path)
        status = "Connecting to saved share…"
        browseNow(target, listOf(target), profile.user, profile.secret, profile.domain, profile)
    }
    LaunchedEffect(Unit) {
        busy = true
        try { reconnectSaved() }
        catch (e: kotlinx.coroutines.CancellationException) { throw e }
        catch (_: Exception) {
            savedLogin = withContext(Dispatchers.IO) { credentials.exists(SourceKind.SMB) }
            if (offlineEntries().isNotEmpty()) showOffline() else showConnection = true
            status = "Saved share unavailable. Downloaded books can still be read offline."
        } finally { busy = false }
    }
    fun openEntry(entry: RemoteEntry) {
        if (busy) return
        busy = true
        scope.launch {
            var cached: CachedSmbEpub? = null
            var launched = false
            try {
                val local = localFile(entry)
                if (local != null) {
                    val book = withContext(Dispatchers.IO) { Books.inspect(local, local.nameWithoutExtension) }
                    status = "Reading offline: " + book.title
                    open(book)
                } else {
                    check(!offlineMode && stack.isNotEmpty()) { "Connect to the share to read or download this EPUB" }
                    status = "Preparing " + entry.name + " for online reading…"
                    val session = withContext(Dispatchers.IO) {
                        SmbEpubCache.stage(context.cacheDir) { staging ->
                            SmbBackend.download(entry.url, connectedDomain, connectedUser, connectedPassword) {
                                Books.import(it, staging)
                            }
                        }.also { cached = it }
                    }
                    status = "Reading from SMB · not saved offline"
                    context.startActivity(Intent(context, ReaderActivity::class.java)
                        .putExtra("book_id", session.book.id)
                        .putExtra(SmbEpubCache.TICKET_EXTRA, session.ticket))
                    launched = true
                }
            } catch (e: kotlinx.coroutines.CancellationException) { throw e }
            catch (e: Exception) {
                if (localFile(entry) == null && offlineEntries().isNotEmpty() &&
                    generateSequence<Throwable>(e) { it.cause }.take(8).any { it is java.io.IOException ||
                        it is com.hierynomus.smbj.common.SMBRuntimeException }) showOffline()
                status = if (localFile(entry) != null) "Could not open downloaded EPUB"
                    else "Could not open network EPUB. Check your connection or use an offline copy. " + SmbBackend.diagnostic(e)
            } finally {
                if (!launched) cached?.let { SmbEpubCache.release(context.cacheDir, it.ticket) }
                busy = false
            }
        }
    }
    fun downloadBatch(batch: List<RemoteEntry>) {
        busy = true
        completed = 0
        total = batch.size
        scope.launch {
            var failures = 0
            try {
                for (entry in batch) {
                    status = "Downloading " + entry.name
                    try {
                        val book = withContext(Dispatchers.IO) {
                            SmbBackend.download(entry.url, connectedDomain, connectedUser, connectedPassword) { Books.import(it, directory) }
                        }
                        downloaded = downloaded + (entry.url to book.id)
                        prefs.edit().putString("offline:" + entry.url, book.id).putString("title:" + entry.url, book.title).putString("author:" + entry.url, book.author).apply()
                    } catch (e: kotlinx.coroutines.CancellationException) { throw e }
                    catch (e: Exception) { failures++ }
                    completed++
                }
                status = "${completed - failures} downloaded; $failures failed"
                selected = emptySet()
                onImported()
            } finally { busy = false; total = 0 }
        }
    }
    BackHandler(enabled = !busy && (offlineMode || stack.size > 1)) {
        if (offlineMode) { offlineMode = false; query = ""; showConnection = stack.isEmpty() }
        else browse(stack[stack.lastIndex - 1], stack.dropLast(1), connectedUser, connectedPassword, connectedDomain)
    }
    val visibleEntries = if (offlineMode) offlineEntries() else entries
    LazyColumn(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        item {
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                Text(if (offlineMode) "Offline books" else if (stack.isEmpty()) "Network library" else "Connected to " + stack.first().substringBefore("/"), style = MaterialTheme.typography.titleMedium, modifier = Modifier.weight(1f))
                TextButton(onClick = { offlineMode = false; showConnection = !showConnection }, enabled = !busy) { Text(if (showConnection) "Hide settings" else "Settings") }
            }
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                FilterChip(selected = !offlineMode, enabled = !busy, onClick = {
                    offlineMode = false; query = ""; selected = emptySet()
                    showConnection = stack.isEmpty()
                }, label = { Text("Network folders") })
                FilterChip(selected = offlineMode, enabled = !busy, onClick = {
                    showOffline(); selected = emptySet()
                }, label = { Text("Offline books") })
            }
            Text(if (offlineMode) "Downloaded copies work without a connection."
                else "Tap an EPUB to read. Download only when you want to keep it offline.",
                style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            if (showConnection && !offlineMode) {
            OutlinedTextField(host, { host = it }, label = { Text("Server IP or hostname") }, singleLine = true, enabled = !busy, modifier = Modifier.fillMaxWidth())
            OutlinedTextField(path, { path = it }, label = { Text("Share/folder path") }, placeholder = { Text("Books/EPUB") }, singleLine = true, enabled = !busy, modifier = Modifier.fillMaxWidth())
            OutlinedTextField(domain, { domain = it }, label = { Text("Domain / Workgroup") }, singleLine = true, enabled = !busy, modifier = Modifier.fillMaxWidth())
            OutlinedTextField(user, { user = it }, label = { Text("Username (optional)") }, singleLine = true, enabled = !busy, modifier = Modifier.fillMaxWidth())
            OutlinedTextField(password, { password = it }, label = { Text("Password") }, visualTransformation = if (revealPassword) VisualTransformation.None else PasswordVisualTransformation(), keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password, capitalization = KeyboardCapitalization.None, autoCorrectEnabled = false), trailingIcon = { TextButton(onClick = { revealPassword = !revealPassword }) { Text(if (revealPassword) "Hide" else "Show") } }, singleLine = true, enabled = !busy, modifier = Modifier.fillMaxWidth())
            Text("Use SMB only on a trusted network or VPN. Signing does not guarantee encrypted traffic.", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            SettingsToggle("Remember login", "Encrypted on this device · reconnect when opening Sources", rememberLogin, enabled = !busy) { rememberLogin = it }
            Button(enabled = !busy, onClick = {
                try {
                    val url = SmbBackend.root(host.trim(), path)
                    require(password.isNotEmpty()) { "Enter your SMB password" }
                    val profile = SourceLogin(host.trim(), path.trim(), user.trim(), domain.trim(), false, password)
                    browse(url, listOf(url), profile.user, profile.secret, profile.domain, profile, rememberLogin)
                } catch (e: Exception) { status = e.message ?: "Invalid server path" }
            }) { Text("Connect") }
            OutlinedButton(enabled = !busy, onClick = { systemPicker.launch(arrayOf("application/epub+zip", "application/octet-stream")) }) { Text("Import via Android storage") }
            }
            if (savedLogin && showConnection && !offlineMode) TextButton(enabled = !busy, onClick = {
                busy = true
                scope.launch {
                    try { reconnectSaved() }
                    catch (e: kotlinx.coroutines.CancellationException) { throw e }
                    catch (_: Exception) {
                        if (offlineEntries().isNotEmpty()) showOffline()
                        status = "Saved share unavailable"
                    }
                    finally { busy = false }
                }
            }) { Text("Reconnect to saved share") }
            if (savedLogin && !offlineMode) TextButton(enabled = !busy, onClick = {
                busy = true
                scope.launch {
                    try {
                        withContext(Dispatchers.IO) { credentials.forget(SourceKind.SMB) }
                        savedLogin = false; rememberLogin = false; connectedPassword = ""; connectedUser = ""
                        password = ""; revealPassword = false; entries = emptyList(); stack = emptyList(); selected = emptySet()
                        showConnection = true; status = "Saved login removed"
                    } catch (e: kotlinx.coroutines.CancellationException) { throw e }
                    catch (_: Exception) { status = "Could not remove saved login" }
                    finally { busy = false }
                }
            }) { Text("Forget saved login") }
            if (stack.isNotEmpty() && !offlineMode) TextButton(enabled = !busy, onClick = {
                connectedPassword = ""; connectedUser = ""; password = ""; revealPassword = false
                entries = emptyList(); stack = emptyList(); selected = emptySet(); showConnection = true
                status = "Disconnected"
            }) { Text("Disconnect") }
            Text(status, style = MaterialTheme.typography.bodyMedium)
            if (busy && total > 0) { LinearProgressIndicator(progress = { completed.toFloat() / total }, modifier = Modifier.fillMaxWidth()); Text("$completed / $total books") }
            else if (busy) LinearProgressIndicator(Modifier.fillMaxWidth())
            if (stack.isNotEmpty() && !offlineMode) Row(Modifier.horizontalScroll(rememberScrollState()), verticalAlignment = androidx.compose.ui.Alignment.CenterVertically) {
                stack.forEachIndexed { index, target ->
                    if (index > 0) Text("/")
                    TextButton(enabled = !busy && index != stack.lastIndex, onClick = { browse(target, stack.take(index + 1), connectedUser, connectedPassword, connectedDomain) }) { Text(if (index == 0) target.substringAfter("/") else target.substringAfterLast("/")) }
                }
            }
            if (stack.size > 1 && !offlineMode) TextButton(enabled = !busy, onClick = { browse(stack[stack.lastIndex - 1], stack.dropLast(1), connectedUser, connectedPassword, connectedDomain) }) { Text("Up one folder") }
            if (stack.isNotEmpty() && !offlineMode) Row { TextButton(enabled = !busy, onClick = { browse(stack.last(), stack, connectedUser, connectedPassword, connectedDomain) }) { Text("Refresh") }; TextButton(onClick = { ascending = !ascending }) { Text(if (ascending) "Sort A–Z" else "Sort Z–A") } }
            if (stack.isNotEmpty() && !offlineMode) {
                TextButton(enabled = !busy, onClick = {
                    if (recursive) browse(stack.last(), stack, connectedUser, connectedPassword, connectedDomain)
                    else {
                        busy = true
                        scope.launch {
                            try {
                                val found = withContext(Dispatchers.IO) {
                                    val queue = java.util.ArrayDeque<String>()
                                    val visited = mutableSetOf<String>()
                                    val books = mutableListOf<RemoteEntry>()
                                    queue.add(stack.last())
                                    while (queue.isNotEmpty() && visited.size < 256 && books.size < 5000) {
                                        kotlinx.coroutines.currentCoroutineContext().ensureActive()
                                        val target = queue.removeFirst()
                                        if (!visited.add(target)) continue
                                        for (entry in SmbBackend.list(target, connectedDomain, connectedUser, connectedPassword)) {
                                            if (entry.folder) { if (queue.size < 256 && entry.url.count { it == '/' } - stack.last().count { it == '/' } < 16) queue.add(entry.url) }
                                            else if (books.size < 5000) books.add(entry)
                                        }
                                    }
                                    books
                                }
                                entries = found
                                recursive = true
                                selected = emptySet()
                                status = "${found.size} books indexed (bounded scan)"
                            } catch (e: kotlinx.coroutines.CancellationException) { throw e }
                            catch (e: Exception) { status = "Scan failed: " + SmbBackend.diagnostic(e) }
                            finally { busy = false }
                        }
                    }
                }) { Text(if (recursive) "Current folder" else "Search subfolders") }
                if (selected.isNotEmpty()) Button(enabled = !busy, onClick = { downloadBatch(entries.filter { !it.folder && it.url in selected }) }) { Text("Download selected (${selected.size})") }
            }
            OutlinedTextField(query, { query = it }, label = { Text(if (offlineMode) "Search offline books" else "Filter current folder") }, singleLine = true, modifier = Modifier.fillMaxWidth())
            if (offlineMode && visibleEntries.isEmpty()) Text("No offline copies yet. Download books while connected to your share.")
        }
        items(visibleEntries.filter { (it.name + " " + prefs.getString("title:" + it.url, "") + " " + prefs.getString("author:" + it.url, "")).contains(query, true) }.sortedWith(compareBy<RemoteEntry> { !it.folder }.thenComparator { a, b -> if (ascending) a.name.compareTo(b.name, true) else b.name.compareTo(a.name, true) }), key = { it.url }) { entry ->
            val available = localFile(entry) != null
            Card(Modifier.fillMaxWidth().clickable(enabled = !busy) {
                if (entry.folder) browse(entry.url, stack + entry.url, connectedUser, connectedPassword, connectedDomain)
                else openEntry(entry)
            }) {
            Row(Modifier.fillMaxWidth().padding(12.dp), horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = androidx.compose.ui.Alignment.CenterVertically) {
                if (!entry.folder && !offlineMode) Checkbox(checked = entry.url in selected, enabled = !busy, onCheckedChange = { selected = if (it) selected + entry.url else selected - entry.url })
                Text(if (entry.folder) "📁" else "📖", style = MaterialTheme.typography.titleLarge)
                Column(Modifier.weight(1f)) {
                    Text(if (entry.folder) entry.name else prefs.getString("title:" + entry.url, null) ?: entry.name.substringBeforeLast(".").replace(Regex("""\s*\((?:z-library|1lib|z-lib)[^)]*\)""", RegexOption.IGNORE_CASE), "").trim(), maxLines = 3, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.bodyLarge)
                    if (!entry.folder) prefs.getString("author:" + entry.url, null)?.takeIf { it.isNotBlank() }?.let { Text(it, style = MaterialTheme.typography.bodySmall) }
                    Text(if (entry.folder) "Folder" else if (available) "Available offline · Tap to read" else "Read online", style = MaterialTheme.typography.labelSmall)
                }
                if (entry.folder) TextButton(enabled = !busy, onClick = { browse(entry.url, stack + entry.url, connectedUser, connectedPassword, connectedDomain) }) { Text("Open") }
                else if (!available && !offlineMode) TextButton(enabled = !busy, onClick = {
                    busy = true
                    status = "Downloading " + entry.name
                    scope.launch {
                        try {
                            val book = withContext(Dispatchers.IO) {
                                SmbBackend.download(entry.url, connectedDomain, connectedUser, connectedPassword) { Books.import(it, directory) }
                            }
                            downloaded = downloaded + (entry.url to book.id)
                            prefs.edit().putString("offline:" + entry.url, book.id).putString("title:" + entry.url, book.title).putString("author:" + entry.url, book.author).apply()
                            onImported()
                            status = "Available offline: " + book.title
                        } catch (e: kotlinx.coroutines.CancellationException) { throw e }
                        catch (e: Exception) { status = "Download failed: " + SmbBackend.diagnostic(e) }
                        finally { busy = false }
                    }
                }) { Text("Download") }
                else TextButton(enabled = !busy, onClick = { openEntry(entry) }) { Text("Read") }
            }
            }
        }
    }
}
