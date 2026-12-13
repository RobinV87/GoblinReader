package online.goblin.reader

import android.content.Context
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
import kotlinx.coroutines.withContext

@Composable
fun NetworkLibrary(context: Context, directory: File, onImported: suspend () -> Unit) {
    val prefs = remember { context.getSharedPreferences("network_library", Context.MODE_PRIVATE) }
    var host by remember { mutableStateOf(prefs.getString("host", "").orEmpty()) }
    var path by remember { mutableStateOf(prefs.getString("path", "").orEmpty()) }
    var user by remember { mutableStateOf(prefs.getString("user", "").orEmpty()) }
    var domain by remember { mutableStateOf(prefs.getString("domain", "WORKGROUP").orEmpty()) }
    var connectedDomain by remember { mutableStateOf("WORKGROUP") }
    var revealPassword by remember { mutableStateOf(false) }
    var password by remember { mutableStateOf("") }
    var entries by remember { mutableStateOf(emptyList<RemoteEntry>()) }
    var stack by remember { mutableStateOf(emptyList<String>()) }
    var status by remember { mutableStateOf("Enter your SMB server and share path") }
    var busy by remember { mutableStateOf(false) }
    var query by remember { mutableStateOf("") }
    var connectedUser by remember { mutableStateOf("") }
    var connectedPassword by remember { mutableStateOf("") }
    var downloaded by remember { mutableStateOf(prefs.all.filterKeys { it.startsWith("offline:") }.mapNotNull { (k, v) -> (v as? String)?.let { k.removePrefix("offline:") to it } }.toMap()) }
    var showConnection by remember { mutableStateOf(true) }
    var ascending by remember { mutableStateOf(true) }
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
    fun browse(url: String, nextStack: List<String>, username: String, secret: String, workgroup: String) {
        busy = true
        scope.launch {
            try {
                val result = withContext(Dispatchers.IO) {
                    SmbBackend.list(url, workgroup, username, secret)
                }
                entries = result
                stack = nextStack
                query = ""
                showConnection = false
                connectedDomain = workgroup
                connectedUser = username
                connectedPassword = secret
                status = "${result.size} items"
            } catch (e: kotlinx.coroutines.CancellationException) { throw e }
            catch (e: Exception) { status = "Connection failed: " + SmbBackend.diagnostic(e) }
            finally { busy = false }
        }
    }
    LazyColumn(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        item {
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                Text(if (stack.isEmpty()) "Network library" else "Connected to " + stack.first().substringBefore("/"), style = MaterialTheme.typography.titleMedium, modifier = Modifier.weight(1f))
                TextButton(onClick = { showConnection = !showConnection }, enabled = !busy) { Text(if (showConnection) "Hide settings" else "Settings") }
            }
            if (showConnection) {
            OutlinedTextField(host, { host = it }, label = { Text("Server IP or hostname") }, singleLine = true, enabled = !busy, modifier = Modifier.fillMaxWidth())
            OutlinedTextField(path, { path = it }, label = { Text("Share/folder path") }, placeholder = { Text("Books/EPUB") }, singleLine = true, enabled = !busy, modifier = Modifier.fillMaxWidth())
            OutlinedTextField(domain, { domain = it }, label = { Text("Domain / Workgroup") }, singleLine = true, enabled = !busy, modifier = Modifier.fillMaxWidth())
            OutlinedTextField(user, { user = it }, label = { Text("Username (optional)") }, singleLine = true, enabled = !busy, modifier = Modifier.fillMaxWidth())
            OutlinedTextField(password, { password = it }, label = { Text("Password (not saved)") }, visualTransformation = if (revealPassword) VisualTransformation.None else PasswordVisualTransformation(), keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password, capitalization = KeyboardCapitalization.None, autoCorrectEnabled = false), trailingIcon = { TextButton(onClick = { revealPassword = !revealPassword }) { Text(if (revealPassword) "Hide" else "Show") } }, singleLine = true, enabled = !busy, modifier = Modifier.fillMaxWidth())
            Button(enabled = !busy, onClick = {
                try {
                    val url = SmbBackend.root(host.trim(), path)
                    prefs.edit().putString("host", host.trim()).putString("path", path).putString("user", user).putString("domain", domain.trim()).apply()
                    require(password.isNotEmpty()) { "Enter your SMB password" }
                    browse(url, listOf(url), user.trim(), password, domain.trim())
                } catch (e: Exception) { status = e.message ?: "Invalid server path" }
            }) { Text("Connect") }
            OutlinedButton(enabled = !busy, onClick = { systemPicker.launch(arrayOf("application/epub+zip", "application/octet-stream")) }) { Text("Import via Android storage") }
            }
            Text(status, style = MaterialTheme.typography.bodyMedium)
            if (busy) LinearProgressIndicator(Modifier.fillMaxWidth())
            if (stack.isNotEmpty()) Row(Modifier.horizontalScroll(rememberScrollState()), verticalAlignment = androidx.compose.ui.Alignment.CenterVertically) {
                stack.forEachIndexed { index, target ->
                    if (index > 0) Text("/")
                    TextButton(enabled = !busy && index != stack.lastIndex, onClick = { browse(target, stack.take(index + 1), connectedUser, connectedPassword, connectedDomain) }) { Text(if (index == 0) target.substringAfter("/") else target.substringAfterLast("/")) }
                }
            }
            if (stack.size > 1) TextButton(enabled = !busy, onClick = { browse(stack[stack.lastIndex - 1], stack.dropLast(1), connectedUser, connectedPassword, connectedDomain) }) { Text("Up one folder") }
            if (stack.isNotEmpty()) Row { TextButton(enabled = !busy, onClick = { browse(stack.last(), stack, connectedUser, connectedPassword, connectedDomain) }) { Text("Refresh") }; TextButton(onClick = { ascending = !ascending }) { Text(if (ascending) "Sort A–Z" else "Sort Z–A") } }
            OutlinedTextField(query, { query = it }, label = { Text("Filter current folder") }, singleLine = true, modifier = Modifier.fillMaxWidth())
        }
        items(entries.filter { it.name.contains(query, true) }.sortedWith(compareBy<RemoteEntry> { !it.folder }.thenComparator { a, b -> if (ascending) a.name.compareTo(b.name, true) else b.name.compareTo(a.name, true) }), key = { it.url }) { entry ->
            Card(Modifier.fillMaxWidth().then(if (entry.folder && !busy) Modifier.clickable { browse(entry.url, stack + entry.url, connectedUser, connectedPassword, connectedDomain) } else Modifier)) {
            Row(Modifier.fillMaxWidth().padding(12.dp), horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = androidx.compose.ui.Alignment.CenterVertically) {
                Text(if (entry.folder) "📁" else "📖", style = MaterialTheme.typography.titleLarge)
                Column(Modifier.weight(1f)) {
                    Text(if (entry.folder) entry.name else entry.name.substringBeforeLast(".").replace(Regex("""\s*\((?:z-library|1lib|z-lib)[^)]*\)""", RegexOption.IGNORE_CASE), "").trim(), maxLines = 3, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.bodyLarge)
                    Text(if (entry.folder) "Folder" else if (downloaded[entry.url]?.let { File(directory, "$it.epub").isFile } == true) "Available offline" else "EPUB", style = MaterialTheme.typography.labelSmall)
                }
                if (entry.folder) TextButton(enabled = !busy, onClick = { browse(entry.url, stack + entry.url, connectedUser, connectedPassword, connectedDomain) }) { Text("Open") }
                else Button(enabled = !busy && downloaded[entry.url]?.let { File(directory, "$it.epub").isFile } != true, onClick = {
                    busy = true
                    status = "Downloading " + entry.name
                    scope.launch {
                        try {
                            val book = withContext(Dispatchers.IO) {
                                SmbBackend.download(entry.url, connectedDomain, connectedUser, connectedPassword) { Books.import(it, directory) }
                            }
                            downloaded = downloaded + (entry.url to book.id)
                            prefs.edit().putString("offline:" + entry.url, book.id).apply()
                            onImported()
                            status = "Available offline: " + book.title
                        } catch (e: kotlinx.coroutines.CancellationException) { throw e }
                        catch (e: Exception) { status = "Download failed: " + SmbBackend.diagnostic(e) }
                        finally { busy = false }
                    }
                }) { Text(if (downloaded[entry.url]?.let { File(directory, "$it.epub").isFile } == true) "Downloaded" else "Download") }
            }
            }
        }
    }
}
