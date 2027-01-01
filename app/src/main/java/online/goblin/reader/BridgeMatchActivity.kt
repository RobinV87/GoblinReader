package online.goblin.reader

import android.app.Activity
import android.app.AlertDialog
import android.content.Intent
import android.os.Bundle
import com.goblinengine.security.AndroidPeerGuard
import java.io.File
import java.text.Normalizer
import java.util.Locale
import java.util.concurrent.Executors

internal object BridgeMatching {
    fun normalized(value: String): String = Normalizer.normalize(value, Normalizer.Form.NFKD)
        .lowercase(Locale.ROOT).replace(Regex("\\p{M}+"), "").replace(Regex("[^\\p{L}\\p{N}]+"), " ").trim()
    fun isbn(value: String): String? {
        val clean = value.trim().replace(Regex("(?i)^urn:isbn:|^isbn:?"), "").replace(Regex("[\\s-]"), "").uppercase(Locale.ROOT)
        if (clean.matches(Regex("[0-9]{13}")) && clean.startsWith("97") &&
            clean.mapIndexed { i, c -> c.digitToInt() * if (i % 2 == 0) 1 else 3 }.sum() % 10 == 0) return clean
        if (!clean.matches(Regex("[0-9]{9}[0-9X]"))) return null
        if (clean.mapIndexed { i, c -> (if (c == 'X') 10 else c.digitToInt()) * (10-i) }.sum() % 11 != 0) return null
        val base = "978" + clean.take(9)
        return base + ((10 - base.mapIndexed { i,c -> c.digitToInt() * if(i%2==0) 1 else 3 }.sum()%10)%10)
    }
    fun rank(book: Publication, title: String, author: String, identifier: String): Int {
        val target = isbn(identifier)
        if (target != null && book.identifiers.any { isbn(it) == target }) return 2
        return if (normalized(title).isNotBlank() && normalized(author).isNotBlank() &&
            normalized(title) == normalized(book.title) && normalized(author) == normalized(book.author)) 1 else 0
    }
}

/** Only returns one user-approved local file identifier, never EPUB bytes or a library dump. */
class BridgeMatchActivity : Activity() {
    private val worker = Executors.newSingleThreadExecutor()
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        if (!AndroidPeerGuard.isActivityCaller(this, callingPackage, "com.bookgoblin",
                getString(R.string.bookgoblin_peer_pin))) { finish(); return }
        val title = intent.getStringExtra("title").orEmpty().take(512)
        val author = intent.getStringExtra("author").orEmpty().take(512)
        val isbn = intent.getStringExtra("isbn").orEmpty().take(128)
        if (intent.action != "com.goblinengine.bridge.MATCH_BOOK" || intent.getIntExtra("com.goblinengine.bridge.VERSION", -1) != 1) { finish(); return }
        AlertDialog.Builder(this).setTitle("Find a linked book?")
            .setMessage("BookGoblin requests a local match for $title. Only the book you approve will be linked.")
            .setPositiveButton("Find") { _, _ -> find(title, author, isbn) }
            .setNegativeButton("Cancel") { _, _ -> finish() }.setOnCancelListener { finish() }.show()
    }
    private fun find(title: String, author: String, isbn: String) {
        worker.execute {
            val matches = File(filesDir, "books").listFiles().orEmpty().asSequence()
                .filter { it.isFile && it.name.matches(Regex("[a-f0-9]{64}\\.epub")) }
                .take(5000).mapNotNull { runCatching { Books.inspect(it, it.nameWithoutExtension) }.getOrNull() }
                .map { it to BridgeMatching.rank(it, title, author, isbn) }.filter { it.second > 0 }
                .sortedByDescending { it.second }.take(50).toList()
            runOnUiThread {
                if (isFinishing || isDestroyed) return@runOnUiThread
                if (matches.isEmpty()) AlertDialog.Builder(this).setTitle("No matching EPUB")
                    .setMessage("Import the book into GoblinReader or use manual linking in BookGoblin.")
                    .setPositiveButton("OK") { _, _ -> finish() }.setOnCancelListener { finish() }.show()
                else AlertDialog.Builder(this).setTitle("Choose the matching EPUB")
                    .setItems(matches.map { (book, rank) -> book.title.take(150) + " / " + book.author.take(100) + " (" + (if(rank==2) "ISBN" else "title and author") + ") " + book.id.take(8) }.toTypedArray()) { _, index ->
                        if (!AndroidPeerGuard.isActivityCaller(this, callingPackage, "com.bookgoblin",
                                getString(R.string.bookgoblin_peer_pin))) { finish(); return@setItems }
                        setResult(RESULT_OK, Intent().putExtra("com.goblinengine.bridge.FILE_ID", matches[index].first.id))
                        finish()
                    }.setNegativeButton("Cancel") { _, _ -> finish() }.setOnCancelListener { finish() }.show()
            }
        }
    }
    override fun onDestroy() { worker.shutdownNow(); super.onDestroy() }
}
