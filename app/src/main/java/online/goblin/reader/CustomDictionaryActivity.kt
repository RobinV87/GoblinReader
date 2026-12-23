package online.goblin.reader

import android.os.Bundle
import android.net.Uri
import android.provider.OpenableColumns
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File

class CustomDictionaryActivity : ComponentActivity() {
    private val store by lazy { CustomDictionaries(File(filesDir, "lexicon/custom")) }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContent {
            MaterialTheme(colorScheme = darkColorScheme(primary = Color(0xFFA8D6A0), background = Color(0xFF141715), surface = Color(0xFF202620))) {
                val scope = rememberCoroutineScope()
                var packs by remember { mutableStateOf<List<CustomDictionary>>(emptyList()) }
                var busy by remember { mutableStateOf(false) }
                var message by remember { mutableStateOf("") }
                var uri by remember { mutableStateOf<Uri?>(null) }
                var name by remember { mutableStateOf("") }
                var language by remember { mutableStateOf("en") }
                var attribution by remember { mutableStateOf("") }
                var format by remember { mutableStateOf("tsv") }
                var glossary by remember { mutableStateOf("") }
                var create by remember { mutableStateOf(false) }
                var edit by remember { mutableStateOf<CustomDictionary?>(null) }
                var remove by remember { mutableStateOf<CustomDictionary?>(null) }
                var exportId by remember { mutableStateOf<String?>(null) }
                var importError by remember { mutableStateOf("") }
                fun refresh() { scope.launch { packs = withContext(Dispatchers.IO) { store.list() } } }
                LaunchedEffect(Unit) { packs = withContext(Dispatchers.IO) { store.list() } }
                fun reset() { name = ""; language = "en"; attribution = ""; glossary = ""; importError = ""; uri = null; create = false }
                val picker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { selected ->
                    if (selected != null) {
                        reset()
                        val filename = runCatching { contentResolver.query(selected, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)
                            ?.use { cursor -> if (cursor.moveToFirst()) cursor.getString(0) else null } }.getOrNull().orEmpty()
                        name = filename.substringBeforeLast('.').take(100)
                        format = when (filename.substringAfterLast('.').lowercase()) { "json" -> "json"; "zip" -> "zip"; else -> "tsv" }
                        uri = selected
                    }
                }
                val exporter = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/json")) { destination ->
                    val id = exportId
                    exportId = null
                    if (id != null && destination != null && !busy) {
                        busy = true
                        scope.launch {
                            try {
                                withContext(Dispatchers.IO) {
                                    store.export(id, contentResolver.openOutputStream(destination, "wt") ?: error("Unable to open export"))
                                }
                                message = "Dictionary exported"
                            } catch (e: CancellationException) { throw e }
                            catch (e: Exception) { message = e.message ?: "Export failed" }
                            finally { busy = false }
                        }
                    }
                }
                Scaffold { padding ->
                    Box(Modifier.fillMaxSize().padding(padding), contentAlignment = Alignment.TopCenter) {
                        Column(Modifier.widthIn(max = 760.dp).fillMaxWidth().fillMaxHeight().padding(16.dp)) {
                            TextButton(onClick = { finish() }) { Text("Back") }
                            Text("Custom dictionaries", style = MaterialTheme.typography.headlineMedium)
                            Text("Your own glossaries and dictionaries. All lookups stay on this device.", color = MaterialTheme.colorScheme.onSurfaceVariant)
                            Button(enabled = !busy, onClick = { picker.launch(arrayOf("*/*")) }, modifier = Modifier.fillMaxWidth().padding(top = 12.dp)) { Text("Import dictionary") }
                            OutlinedButton(enabled = !busy, onClick = { reset(); format = "tsv"; create = true }, modifier = Modifier.fillMaxWidth()) { Text("Create personal glossary") }
                            Text("TSV · JSON · StarDict ZIP (plain text)", style = MaterialTheme.typography.labelSmall)
                            if (busy) LinearProgressIndicator(Modifier.fillMaxWidth().padding(vertical = 8.dp))
                            if (message.isNotBlank()) Text(message, modifier = Modifier.padding(vertical = 8.dp))
                            if (packs.isEmpty()) Text("No custom dictionaries installed.", modifier = Modifier.padding(vertical = 16.dp))
                            LazyColumn(Modifier.weight(1f).padding(top = 10.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                                items(packs, key = { it.id }) { pack ->
                                    Card(Modifier.fillMaxWidth()) {
                                        Column(Modifier.padding(14.dp)) {
                                            Text(pack.name, style = MaterialTheme.typography.titleLarge)
                                            Text("${DictionaryCatalog.languages[pack.language] ?: pack.language} · ${pack.count} entries · Priority ${pack.priority}",
                                                style = MaterialTheme.typography.labelMedium)
                                            if (pack.attribution.isNotBlank()) Text(pack.attribution, style = MaterialTheme.typography.bodySmall)
                                            Row(verticalAlignment = Alignment.CenterVertically) {
                                                Text("Enabled", Modifier.weight(1f))
                                                Switch(checked = pack.enabled, enabled = !busy, onCheckedChange = { enabled ->
                                                    scope.launch {
                                                        try { withContext(Dispatchers.IO) { store.configure(pack.id, enabled, pack.priority) }; refresh() }
                                                        catch (e: Exception) { message = e.message ?: "Unable to update dictionary" }
                                                    }
                                                })
                                            }
                                            Row(horizontalArrangement = Arrangement.End, modifier = Modifier.fillMaxWidth()) {
                                                TextButton(enabled = !busy, onClick = { edit = pack }) { Text("Priority") }
                                                TextButton(enabled = !busy, onClick = { exportId = pack.id; exporter.launch("GoblinDictionary.json") }) { Text("Export") }
                                                TextButton(enabled = !busy, onClick = { remove = pack }) { Text("Remove") }
                                            }
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
                if (uri != null || create) {
                    AlertDialog(onDismissRequest = { if (!busy) reset() }, title = { Text(if (create) "Create glossary" else "Import dictionary") },
                        text = {
                            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                if (importError.isNotBlank()) Text(importError, color = MaterialTheme.colorScheme.error)
                                OutlinedTextField(name, { if (it.length <= 100) name = it }, label = { Text("Dictionary name") }, enabled = !busy)
                                DictionaryChoice("Language", language, DictionaryCatalog.languages, !busy) { language = it }
                                if (!create) DictionaryChoice("Format", format, linkedMapOf("tsv" to "TSV", "json" to "JSON", "zip" to "StarDict ZIP"), !busy) { format = it }
                                OutlinedTextField(attribution, { if (it.length <= 500) attribution = it }, label = { Text("Source / author / license (optional)") }, enabled = !busy)
                                if (create) {
                                    Text("One entry per line: word, tab, definition. Optional third tab-separated part of speech.")
                                    OutlinedTextField(glossary, { if (it.length <= 200_000) glossary = it }, label = { Text("Paste tab-separated terms") }, minLines = 5, enabled = !busy)
                                } else Text("Choose the headword language. Definitions may be in another language. Import only dictionaries you are entitled to use.")
                                if (busy) LinearProgressIndicator(Modifier.fillMaxWidth())
                            }
                        }, confirmButton = {
                            TextButton(enabled = !busy && name.isNotBlank() && (!create || glossary.isNotBlank()), onClick = {
                                val selected = uri
                                val personal = create
                                val title = name
                                val lang = language
                                val credit = attribution
                                val type = format
                                val entries = glossary
                                busy = true; importError = ""
                                scope.launch {
                                    try {
                                        val pack = withContext(Dispatchers.IO) {
                                            val stream = if (personal) entries.byteInputStream(Charsets.UTF_8)
                                                else contentResolver.openInputStream(selected ?: error("No file selected")) ?: error("Unable to read dictionary")
                                            stream.use { store.importPack(title, lang, credit, if (personal) "tsv" else type, it) }
                                        }
                                        reset(); refresh(); message = "Imported ${pack.name} · ${pack.count} entries"
                                    } catch (e: CancellationException) { throw e }
                                    catch (e: Exception) { importError = e.message ?: "Invalid dictionary" }
                                    finally { busy = false }
                                }
                            }) { Text(if (create) "Create" else "Import") }
                        }, dismissButton = { TextButton(enabled = !busy, onClick = { reset() }) { Text("Cancel") } })
                }
                edit?.let { pack ->
                    var priority by remember(pack.id) { mutableStateOf(pack.priority.toFloat()) }
                    AlertDialog(onDismissRequest = { edit = null }, title = { Text("Lookup priority") },
                        text = { Column { Text("Higher priority dictionaries appear first. Current: ${priority.toInt()}"); Slider(priority, { priority = it }, valueRange = 0f..100f, steps = 19) } },
                        confirmButton = { TextButton(onClick = {
                            edit = null
                            scope.launch {
                                try { withContext(Dispatchers.IO) { store.configure(pack.id, pack.enabled, priority.toInt()) }; refresh() }
                                catch (e: Exception) { message = e.message ?: "Unable to update priority" }
                            }
                        }) { Text("Save") } }, dismissButton = { TextButton(onClick = { edit = null }) { Text("Cancel") } })
                }
                remove?.let { pack ->
                    AlertDialog(onDismissRequest = { remove = null }, title = { Text("Remove dictionary?") },
                        text = { Text("${pack.name} will be removed. Saved vocabulary and the original source file are retained.") },
                        confirmButton = { TextButton(onClick = {
                            remove = null
                            scope.launch {
                                try { withContext(Dispatchers.IO) { store.remove(pack.id) }; refresh() }
                                catch (e: Exception) { message = e.message ?: "Unable to remove dictionary" }
                            }
                        }) { Text("Remove") } }, dismissButton = { TextButton(onClick = { remove = null }) { Text("Cancel") } })
                }
            }
        }
    }
}

@Composable
private fun DictionaryChoice(label: String, current: String, options: Map<String, String>, enabled: Boolean, select: (String) -> Unit) {
    var expanded by remember { mutableStateOf(false) }
    Box {
        OutlinedButton(enabled = enabled, onClick = { expanded = true }, modifier = Modifier.fillMaxWidth()) {
            Text("$label: ${options[current] ?: current}")
        }
        DropdownMenu(expanded, { expanded = false }) {
            options.forEach { (key, name) ->
                DropdownMenuItem(text = { Text(name) }, onClick = { select(key); expanded = false })
            }
        }
    }
}
