package online.goblin.reader

import android.app.Activity
import android.app.AlertDialog
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.os.Bundle
import com.goblinengine.codex.CodexBridge
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.security.MessageDigest
import java.util.concurrent.Executors

/** Read-only, user-approved view of the canonical Reader cache. No raw book or graph leaves Reader. */
class BridgeCodexPreviewActivity : Activity() {
    private val worker = Executors.newSingleThreadExecutor()

    @Suppress("DEPRECATION")
    private fun trustedCaller(): Boolean = runCatching {
        if (callingPackage != "com.bookgoblin") return false
        val pin = getString(R.string.bookgoblin_peer_pin)
        if (!CodexBridge.validFileId(pin)) return false
        val signatures = if (Build.VERSION.SDK_INT >= 28) {
            packageManager.getPackageInfo("com.bookgoblin", PackageManager.GET_SIGNING_CERTIFICATES)
                .signingInfo?.apkContentsSigners.orEmpty()
        } else packageManager.getPackageInfo("com.bookgoblin", PackageManager.GET_SIGNATURES).signatures.orEmpty()
        signatures.size == 1 && MessageDigest.getInstance("SHA-256").digest(signatures.single().toByteArray())
            .joinToString("") { "%02x".format(it.toInt() and 255) } == pin
    }.getOrDefault(false)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val id = runCatching { intent.getStringExtra(CodexBridge.FILE_ID) }.getOrNull().orEmpty()
        val nonce = runCatching { intent.getStringExtra(CodexBridge.NONCE) }.getOrNull().orEmpty()
        if (!trustedCaller() || intent.action != CodexBridge.ACTION_PREVIEW ||
            intent.getIntExtra(CodexBridge.EXTRA_VERSION, -1) != CodexBridge.VERSION ||
            !CodexBridge.validFileId(id) || !CodexBridge.validNonce(nonce) ||
            !File(filesDir, "books/$id.epub").isFile) { finish(); return }
        val scope = CodexBridgeScope.read(this, id)
        if (scope == null) {
            message("Reading scope unavailable", "Open the linked book's Living Codex in GoblinReader once at your current reading position, then try again. No future content was shared.")
            return
        }
        AlertDialog.Builder(this).setTitle("Share your visible Codex?")
            .setMessage("BookGoblin requests a read-only preview through ${scope.cutoff.label}. Only previously revealed knowledge and personal journal content in that scope will be returned. No EPUB or future chapters are exported.")
            .setPositiveButton("Share preview") { _, _ -> prepare(id, nonce, scope) }
            .setNegativeButton("Cancel") { _, _ -> finish() }.setOnCancelListener { finish() }.show()
    }

    private fun message(title: String, detail: String) {
        AlertDialog.Builder(this).setTitle(title).setMessage(detail)
            .setPositiveButton("OK") { _, _ -> finish() }.setOnCancelListener { finish() }.show()
    }

    private fun prepare(id: String, nonce: String, approved: CodexBridgeScope) {
        val progress = AlertDialog.Builder(this).setTitle("Preparing cached Codex")
            .setMessage("Checking the saved index and spoiler boundary…")
            .setNegativeButton("Cancel") { _, _ -> finish() }.setOnCancelListener { finish() }.show()
        worker.execute {
            val result = runCatching {
                check(CodexBridgeScope.read(this, id) == approved) { "Reading scope changed" }
                BookBrainStore(this).withOpenStore { store ->
                    val file = File(filesDir, "books/$id.epub")
                    val hash = store.fileHash(file)
                    check(hash == approved.hash && hash == id) { "Book edition changed" }
                    val index = requireNotNull(store.load(id, hash, includeGraph = false)) { "Open the Codex in GoblinReader to prepare this book first" }
                    val boundary = index.elements.singleOrNull { it.ordinal == approved.cutoff.elementOrdinal }
                    check(boundary != null && approved.cutoff.charLimit in 0..boundary.text.length) { "Reading scope is no longer valid" }
                    val brain = BookBrainData(id, hash, BookBrain.INDEX_VERSION, index.elements, index.descriptors,
                        index.premiseSources, emptyList(), emptyList(), emptyList(), emptyList(), journalOnly = true, prefixCache = store)
                    val wiki = PersonalCodexRules.wikiSnapshot(PersonalCodexStore(getSharedPreferences("reader", MODE_PRIVATE), id).list(),
                        index.elements, approved.cutoff, false)
                    val suggestions = BookBrain.browser(brain, approved.cutoff, overrides = store.overrides(id),
                        onProgress = { check(!Thread.currentThread().isInterrupted) { "Cancelled" } })
                        .filter { PersonalCodexRules.adoptedEntity(wiki.entries, it.entity.id) == null }
                    check(CodexBridgeScope.read(this, id) == approved) { "Reading scope changed" }
                    CodexPreviewPayload.encode(wiki, suggestions, approved.cutoff.label)
                }
            }
            runOnUiThread {
                if (isFinishing || isDestroyed) return@runOnUiThread
                progress.dismiss()
                if (CodexBridgeScope.read(this, id) != approved || !trustedCaller()) {
                    message("Scope changed", "Open GoblinReader and refresh the Codex before sharing.")
                    return@runOnUiThread
                }
                result.fold(onSuccess = { payload ->
                    setResult(RESULT_OK, Intent().putExtra(CodexBridge.EXTRA_VERSION, CodexBridge.VERSION)
                        .putExtra(CodexBridge.FILE_ID, id).putExtra(CodexBridge.NONCE, nonce).putExtra(CodexBridge.PAYLOAD, payload))
                    finish()
                }, onFailure = { message("Preview unavailable", it.message ?: "Open the Codex in GoblinReader and try again.") })
            }
        }
    }

    override fun onDestroy() { worker.shutdownNow(); super.onDestroy() }
}

/** Size-bounded, optional extension of the existing v1 journal preview wire format. */
internal object CodexPreviewPayload {
    fun encode(wiki: CodexWikiSnapshot, suggestions: List<BrainBrowserEntry>, scope: String): String {
        val entries = JSONArray(); val notes = JSONArray(); val links = JSONArray(); val discovered = JSONArray()
        var bytes = 0
        var rows = 0
        var truncated = false
        fun add(array: JSONArray, row: JSONObject) {
            val size = row.toString().toByteArray(Charsets.UTF_8).size + 1
            if (rows >= CodexBridge.MAX_ROWS || bytes + size > CodexBridge.MAX_BYTES - 4096) {
                truncated = true
                return
            }
            array.put(row); bytes += size; rows++
        }
        wiki.entries.forEach { add(entries, JSONObject().put("name", it.entityName.take(500)).put("category", it.label.take(100))) }
        wiki.notes.forEach { add(notes, JSONObject().put("owner", wiki.ownerName(it).take(500)).put("kind", it.kind.take(50))
            .put("label", it.label.take(100)).put("text", it.text.take(12000))) }
        wiki.links.forEach { add(links, JSONObject().put("source", it.source.entityName.take(500)).put("target", it.target.entityName.take(500))
            .put("label", it.record.label.take(100)).put("text", it.record.text.take(12000))) }
        suggestions.forEach { add(discovered, JSONObject().put("name", it.entity.name.take(500)).put("category", it.entity.type.label.take(100))
            .put("detail", "${it.mentionCount} mentions · first known: ${it.firstChapter}".take(1000))) }
        return JSONObject().put("version", CodexBridge.VERSION).put("scope", scope.take(500)).put("truncated", truncated)
            .put("entries", entries).put("notes", notes).put("links", links).put("suggestions", discovered).toString()
            .also { require(it.toByteArray(Charsets.UTF_8).size <= CodexBridge.MAX_BYTES) }
    }
}
