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
import jcifs.config.PropertyConfiguration
import jcifs.context.BaseContext
import jcifs.smb.NtlmPasswordAuthenticator
import jcifs.smb.SmbFile
import java.io.File
import java.util.Properties
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

private data class RemoteEntry(val name: String, val url: String, val folder: Boolean)

private fun smbContext(domain: String, user: String, password: String): jcifs.CIFSContext {
    val config = Properties().apply {
        setProperty("jcifs.smb.lmCompatibility", "3")
        setProperty("jcifs.smb.client.minVersion", "SMB202")
        setProperty("jcifs.smb.client.maxVersion", "SMB311")
        setProperty("jcifs.smb.client.connTimeout", "8000")
        setProperty("jcifs.smb.client.responseTimeout", "15000")
        setProperty("jcifs.smb.client.soTimeout", "15000")
        setProperty("jcifs.smb.client.signingEnforced", "true")
    }
    return BaseContext(PropertyConfiguration(config)).withCredentials(NtlmPasswordAuthenticator(domain, user, password))
}

private fun rootUrl(host: String, path: String): String {
    require(host.matches(Regex("[A-Za-z0-9.-]+"))) { "Enter an IP address or hostname without a protocol" }
    val parts = path.trim().trim('/').split('/')
    require(parts.all { it.isNotBlank() && it != "." && it != ".." && !it.contains('\\') }) { "Enter share/folder" }
    return "smb://" + host + "/" + parts.joinToString("/") { android.net.Uri.encode(it) } + "/"
}

private fun smbDiagnostic(e: Exception): String {
    val smb = generateSequence<Throwable>(e) { it.cause }.take(8).filterIsInstance<jcifs.smb.SmbException>().firstOrNull()
    return if (smb != null) "NT status 0x" + Integer.toHexString(smb.ntStatus) + " (" + smb.javaClass.simpleName + ")" else e.javaClass.simpleName
}

@Composable
fun NetworkLibrary(context: Context, directory: File, onImported: suspend () -> Unit) {
    val prefs = remember { context.getSharedPreferences("network_library", Context.MODE_PRIVATE) }
    var host by remember { mutableStateOf(prefs.getString("host", "").orEmpty()) }
    var path by remember { mutableStateOf(prefs.getString("path", "").orEmpty()) }
    var user by remember { mutableStateOf(prefs.getString("user", "").orEmpty()) }
    var domain by remember { mutableStateOf(prefs.getString("domain", "WORKGROUP").orEmpty()) }
    var connectedDomain by remember { mutableStateOf("WORKGROUP") }
    var password by remember { mutableStateOf("") }
    var entries by remember { mutableStateOf(emptyList<RemoteEntry>()) }
    var stack by remember { mutableStateOf(emptyList<String>()) }
    var status by remember { mutableStateOf("Enter your SMB server and share path") }
    var busy by remember { mutableStateOf(false) }
    var query by remember { mutableStateOf("") }
    var connectedUser by remember { mutableStateOf("") }
    var connectedPassword by remember { mutableStateOf("") }
    var downloaded by remember { mutableStateOf(emptyMap<String, String>()) }
    val scope = rememberCoroutineScope()
    fun browse(url: String, nextStack: List<String>, username: String, secret: String, workgroup: String) {
        busy = true
        scope.launch {
            try {
                val result = withContext(Dispatchers.IO) {
                    val client = smbContext(workgroup, username, secret)
                    try {
                        SmbFile(url, client).use { folder ->
                            folder.listFiles().mapNotNull { item ->
                                item.use {
                                    val isDir = it.isDirectory
                                    if (isDir || it.name.endsWith(".epub", true)) RemoteEntry(it.name.trimEnd('/'), it.path, isDir) else null
                                }
                            }.sortedWith(compareBy<RemoteEntry> { !it.folder }.thenBy { it.name.lowercase() })
                        }
                    } finally { client.close() }
                }
                entries = result
                stack = nextStack
                connectedDomain = workgroup
                connectedUser = username
                connectedPassword = secret
                status = "${result.size} items"
            } catch (e: kotlinx.coroutines.CancellationException) { throw e }
            catch (e: Exception) { status = "Connection failed: " + smbDiagnostic(e) }
            finally { busy = false }
        }
    }
    LazyColumn(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        item {
            OutlinedTextField(host, { host = it }, label = { Text("Server IP or hostname") }, singleLine = true, enabled = !busy, modifier = Modifier.fillMaxWidth())
            OutlinedTextField(path, { path = it }, label = { Text("Share/folder path") }, placeholder = { Text("Books/EPUB") }, singleLine = true, enabled = !busy, modifier = Modifier.fillMaxWidth())
            OutlinedTextField(domain, { domain = it }, label = { Text("Domain / Workgroup") }, singleLine = true, enabled = !busy, modifier = Modifier.fillMaxWidth())
            OutlinedTextField(user, { user = it }, label = { Text("Username (optional)") }, singleLine = true, enabled = !busy, modifier = Modifier.fillMaxWidth())
            OutlinedTextField(password, { password = it }, label = { Text("Password (not saved)") }, visualTransformation = PasswordVisualTransformation(), singleLine = true, enabled = !busy, modifier = Modifier.fillMaxWidth())
            Button(enabled = !busy, onClick = {
                try {
                    val url = rootUrl(host.trim(), path)
                    prefs.edit().putString("host", host.trim()).putString("path", path).putString("user", user).putString("domain", domain.trim()).apply()
                    browse(url, listOf(url), user.trim(), password, domain.trim())
                } catch (e: Exception) { status = e.message ?: "Invalid server path" }
            }) { Text("Connect") }
            Text(status)
            if (busy) LinearProgressIndicator(Modifier.fillMaxWidth())
            if (stack.size > 1) TextButton(enabled = !busy, onClick = { browse(stack[stack.lastIndex - 1], stack.dropLast(1), connectedUser, connectedPassword, connectedDomain) }) { Text("Up one folder") }
            OutlinedTextField(query, { query = it }, label = { Text("Filter current folder") }, singleLine = true, modifier = Modifier.fillMaxWidth())
        }
        items(entries.filter { it.name.contains(query, true) }, key = { it.url }) { entry ->
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = androidx.compose.ui.Alignment.CenterVertically) {
                Text(entry.name, Modifier.weight(1f))
                if (entry.folder) TextButton(enabled = !busy, onClick = { browse(entry.url, stack + entry.url, connectedUser, connectedPassword, connectedDomain) }) { Text("Open") }
                else Button(enabled = !busy && downloaded[entry.url]?.let { File(directory, "$it.epub").isFile } != true, onClick = {
                    busy = true
                    status = "Downloading " + entry.name
                    scope.launch {
                        try {
                            val book = withContext(Dispatchers.IO) {
                                val client = smbContext(connectedDomain, connectedUser, connectedPassword)
                                try { SmbFile(entry.url, client).use { file -> file.inputStream.use { Books.import(it, directory) } } }
                                finally { client.close() }
                            }
                            downloaded = downloaded + (entry.url to book.id)
                            onImported()
                            status = "Available offline: " + book.title
                        } catch (e: kotlinx.coroutines.CancellationException) { throw e }
                        catch (e: Exception) { status = "Download failed: " + e.javaClass.simpleName }
                        finally { busy = false }
                    }
                }) { Text(if (downloaded[entry.url]?.let { File(directory, "$it.epub").isFile } == true) "Downloaded" else "Download") }
            }
        }
    }
}
