package online.goblin.reader

import android.content.Intent
import android.os.Bundle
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
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.CancellationException
import org.json.JSONObject
import java.io.File
import java.util.Locale

class VocabularyActivity : ComponentActivity() {
    private val store by lazy { VocabularyStore(getSharedPreferences("reader", MODE_PRIVATE)) }
    private fun language(code: String): String =
        Locale.forLanguageTag(code).getDisplayLanguage(Locale.getDefault()).ifBlank { code }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContent {
            MaterialTheme(colorScheme = darkColorScheme(primary = Color(0xFFA8D6A0), background = Color(0xFF141715), surface = Color(0xFF202620))) {
                val scope = rememberCoroutineScope()
                var rows by remember { mutableStateOf<List<VocabularyEntry>>(emptyList()) }
                var query by remember { mutableStateOf("") }
                var source by remember { mutableStateOf<String?>(null) }
                var book by remember { mutableStateOf<String?>(null) }
                var edit by remember { mutableStateOf<VocabularyEntry?>(null) }
                var delete by remember { mutableStateOf<VocabularyEntry?>(null) }
                var message by remember { mutableStateOf("") }
                var busy by remember { mutableStateOf(false) }
                var editError by remember { mutableStateOf("") }
                var loaded by remember { mutableStateOf(false) }
                suspend fun refresh() {
                    try {
                        rows = withContext(Dispatchers.IO) { store.list() }.filterNot { it.deleted }
                        loaded = true
                    } catch (e: CancellationException) { throw e }
                    catch (e: Exception) { message = e.message ?: "Unable to load vocabulary"; loaded = true }
                }
                LaunchedEffect(Unit) { refresh() }
                val results = remember(rows, query, source, book) { VocabularyRules.search(rows, query, source, book) }
                val export = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("text/csv")) { uri ->
                    if (uri != null && !busy) {
                        busy = true
                        scope.launch {
                            try {
                                withContext(Dispatchers.IO) {
                                    val csv = VocabularyRules.csv(store.list())
                                    (contentResolver.openOutputStream(uri, "wt") ?: error("Unable to open export")).use {
                                        it.write(csv.toByteArray(Charsets.UTF_8))
                                    }
                                }
                                message = "Vocabulary exported"
                            } catch (e: CancellationException) { throw e }
                            catch (e: Exception) { message = e.message ?: "Export failed" }
                            finally { busy = false }
                        }
                    }
                }
                fun open(row: VocabularyEntry) {
                    if (!File(filesDir, "books/${row.bookId}.epub").isFile) {
                        message = "Original book is not installed. Reimport the same EPUB to open this passage."
                        return
                    }
                    startActivity(Intent(this@VocabularyActivity, ReaderActivity::class.java)
                        .putExtra("book_id", row.bookId).putExtra("vocabulary_locator", row.locator))
                }
                Scaffold { padding ->
                    Box(Modifier.fillMaxSize().padding(padding), contentAlignment = Alignment.TopCenter) {
                    Column(Modifier.widthIn(max = 760.dp).fillMaxWidth().fillMaxHeight().padding(horizontal = 16.dp, vertical = 10.dp)) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            TextButton(onClick = { finish() }) { Text("Back") }
                            Spacer(Modifier.weight(1f))
                            TextButton(enabled = !busy && rows.isNotEmpty(), onClick = { export.launch("GoblinVocabulary.csv") }) { Text("Export CSV") }
                        }
                        Text("My vocabulary", style = MaterialTheme.typography.headlineMedium)
                        Text("Words and passages from all your books", color = MaterialTheme.colorScheme.onSurfaceVariant)
                        OutlinedTextField(query, { query = it }, Modifier.fillMaxWidth().padding(vertical = 10.dp),
                            singleLine = true, placeholder = { Text("Search words, meanings or books") })
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            VocabularyFilter("Language", source?.let { language(it) }, rows.map { it.source }.distinct().sorted().map { it to language(it) }, { source = it }, Modifier.weight(1f))
                            VocabularyFilter("Book", rows.firstOrNull { it.bookId == book }?.bookTitle,
                                rows.distinctBy { it.bookId }.sortedBy { it.bookTitle.lowercase() }.map { it.bookId to it.bookTitle }, { book = it }, Modifier.weight(1f))
                        }
                        Text("${results.size} saved entries", style = MaterialTheme.typography.labelMedium, modifier = Modifier.padding(vertical = 8.dp))
                        if (busy || !loaded) LinearProgressIndicator(Modifier.fillMaxWidth())
                        if (message.isNotBlank()) Text(message, color = MaterialTheme.colorScheme.primary, modifier = Modifier.padding(bottom = 8.dp))
                        if (loaded && results.isEmpty()) Text(if (rows.isEmpty()) "Save a definition or translation while reading to start your collection." else "No matching entries.", modifier = Modifier.padding(vertical = 24.dp))
                        LazyColumn(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                            items(results, key = { it.id }) { row ->
                                Card(Modifier.fillMaxWidth()) {
                                    Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                                        Text(row.term, style = MaterialTheme.typography.titleLarge)
                                        Text(language(row.source) + if (row.target.isNotBlank()) " → " + language(row.target) else "", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                        if (row.translation.isNotBlank()) Text(row.translation, color = MaterialTheme.colorScheme.primary, style = MaterialTheme.typography.titleMedium)
                                        if (row.definition.isNotBlank()) {
                                            Text(row.definition, maxLines = 5)
                                            Text(DictionaryCatalog.attribution(row.source) + " (saved/edited)", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                            Text(DictionaryCatalog.source(row.source), style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                        }
                                        if (row.note.isNotBlank()) Text(row.note, style = MaterialTheme.typography.bodyMedium)
                                        HorizontalDivider(Modifier.padding(vertical = 4.dp))
                                        val locator = remember(row.locator) { JSONObject(row.locator) }
                                        Text(row.bookTitle + locator.optString("title").takeIf { it.isNotBlank() }?.let { " · $it" }.orEmpty(), style = MaterialTheme.typography.labelMedium)
                                        val quote = locator.optJSONObject("text")?.optString("highlight").orEmpty()
                                        if (quote.isNotBlank() && quote != row.term) Text("“$quote”", maxLines = 3, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
                                            TextButton(enabled = !busy, onClick = { delete = row }) { Text("Delete") }
                                            TextButton(enabled = !busy, onClick = { editError = ""; edit = row }) { Text("Edit") }
                                            TextButton(enabled = !busy, onClick = { open(row) }) { Text("Open passage") }
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
                }
                edit?.let { row ->
                    VocabularyEditor(row, busy, editError, { edit = null }) { updated ->
                        busy = true
                        scope.launch {
                            try { withContext(Dispatchers.IO) { store.update(updated) }; edit = null; refresh(); message = "Saved" }
                            catch (e: CancellationException) { throw e }
                            catch (e: Exception) { editError = e.message ?: "Unable to save" }
                            finally { busy = false }
                        }
                    }
                }
                delete?.let { row ->
                    AlertDialog(onDismissRequest = { delete = null }, title = { Text("Delete vocabulary entry?") },
                        text = { Text(row.term) },
                        confirmButton = { TextButton(enabled = !busy, onClick = {
                            busy = true
                            scope.launch {
                                try { withContext(Dispatchers.IO) { store.remove(row.id) }; delete = null; refresh(); message = "Entry deleted" }
                                catch (e: CancellationException) { throw e }
                                catch (e: Exception) { message = e.message ?: "Delete failed" }
                                finally { busy = false }
                            }
                        }) { Text("Delete") } },
                        dismissButton = { TextButton(onClick = { delete = null }) { Text("Cancel") } })
                }
            }
        }
    }
}

@Composable
private fun VocabularyFilter(label: String, current: String?, options: List<Pair<String, String>>, onSelect: (String?) -> Unit, modifier: Modifier = Modifier) {
    var expanded by remember { mutableStateOf(false) }
    Box(modifier) {
        OutlinedButton(onClick = { expanded = true }, modifier = Modifier.fillMaxWidth()) {
            Text(current ?: if (label == "Language") "All languages" else "All books", maxLines = 1, overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis)
        }
        DropdownMenu(expanded, { expanded = false }) {
            DropdownMenuItem(text = { Text("All") }, onClick = { onSelect(null); expanded = false })
            options.forEach { (id, name) ->
                DropdownMenuItem(text = { Text(name, maxLines = 2) }, onClick = { onSelect(id); expanded = false })
            }
        }
    }
}

@Composable
private fun VocabularyEditor(row: VocabularyEntry, busy: Boolean, error: String, close: () -> Unit, save: (VocabularyEntry) -> Unit) {
    var term by remember(row.id) { mutableStateOf(row.term) }
    var definition by remember(row.id) { mutableStateOf(row.definition) }
    var translation by remember(row.id) { mutableStateOf(row.translation) }
    var note by remember(row.id) { mutableStateOf(row.note) }
    var discard by remember(row.id) { mutableStateOf(false) }
    val changed = term != row.term || definition != row.definition || translation != row.translation || note != row.note
    fun cancel() { if (!busy) { if (changed) discard = true else close() } }
    AlertDialog(onDismissRequest = { cancel() }, title = { Text("Edit vocabulary") },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                if (error.isNotBlank()) Text(error, color = MaterialTheme.colorScheme.error)
                OutlinedTextField(term, { if (it.length <= VocabularyRules.MAX_TEXT) term = it }, label = { Text("Word or phrase") })
                OutlinedTextField(definition, { if (it.length <= VocabularyRules.MAX_TEXT) definition = it }, label = { Text("Definition") }, minLines = 2)
                OutlinedTextField(translation, { if (it.length <= VocabularyRules.MAX_TEXT) translation = it }, label = { Text("Translation") }, minLines = 2)
                OutlinedTextField(note, { if (it.length <= VocabularyRules.MAX_TEXT) note = it }, label = { Text("Personal note") }, minLines = 2)
            }
        }, confirmButton = { TextButton(enabled = !busy && term.isNotBlank(), onClick = { save(row.copy(term = term.trim(), definition = definition, translation = translation, note = note)) }) { Text("Save") } },
        dismissButton = { TextButton(onClick = { cancel() }) { Text("Cancel") } })
    if (discard) AlertDialog(onDismissRequest = { discard = false }, title = { Text("Discard changes?") },
        confirmButton = { TextButton(onClick = close) { Text("Discard") } },
        dismissButton = { TextButton(onClick = { discard = false }) { Text("Keep editing") } })
}
