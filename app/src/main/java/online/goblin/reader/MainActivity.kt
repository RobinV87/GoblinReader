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
            LaunchedEffect(Unit) {
                refresh()
                val last = getSharedPreferences("reader", MODE_PRIVATE).getString("last", null)
                if (savedInstanceState == null) library.firstOrNull { it.id == last }?.let { open(it) }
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
            MaterialTheme {
                Scaffold { padding ->
                    Column(Modifier.fillMaxSize().padding(padding).padding(16.dp)) {
                        Text("GoblinReader", style = MaterialTheme.typography.headlineSmall)
                        TextButton(enabled = !busy, onClick = { picker.launch(arrayOf("application/epub+zip", "application/octet-stream")) }) { Text("Open EPUB") }
                        if (busy) LinearProgressIndicator(Modifier.fillMaxWidth())
                        if (error.isNotEmpty()) Text(error, color = MaterialTheme.colorScheme.error)
                        Text("Your library", style = MaterialTheme.typography.titleLarge)
                        if (library.isEmpty()) Text("Import an EPUB to begin.")
                        LazyColumn {
                            items(library, key = { it.id }) { book ->
                                TextButton(onClick = { open(book) }, modifier = Modifier.fillMaxWidth()) {
                                    Text(book.title, modifier = Modifier.fillMaxWidth())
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
