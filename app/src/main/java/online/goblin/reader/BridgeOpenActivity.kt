package online.goblin.reader

import android.app.Activity
import android.app.AlertDialog
import android.content.Intent
import android.os.Bundle
import java.io.File

/** Public navigation request only. Never returns book data or grants file access. */
class BridgeOpenActivity : Activity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val id = runCatching { intent.getStringExtra("com.goblinengine.bridge.FILE_ID") }.getOrNull().orEmpty()
        val version = runCatching { intent.getIntExtra("com.goblinengine.bridge.VERSION", -1) }.getOrDefault(-1)
        val codex = intent.action == com.goblinengine.codex.CodexBridge.ACTION_OPEN
        if ((!codex && intent.action != "com.goblinengine.bridge.OPEN_BOOK") || version != 1 ||
            !id.matches(Regex("[a-f0-9]{64}")) || !File(filesDir, "books/$id.epub").isFile) {
            AlertDialog.Builder(this).setTitle("Cannot open linked book")
                .setMessage("The request is invalid or the exact EPUB is not in your GoblinReader library. Import it first or change the link.")
                .setPositiveButton("OK") { _, _ -> finish() }.setOnCancelListener { finish() }.show()
            return
        }
        if (codex) {
            AlertDialog.Builder(this).setTitle("Open linked Living Codex?")
                .setMessage("Open this local book's spoiler-safe journal at your reading position.")
                .setPositiveButton("Open Codex") { _, _ ->
                    startActivity(Intent(this, ReaderActivity::class.java).putExtra("book_id", id).putExtra("open_codex", true))
                    finish()
                }.setNegativeButton("Cancel") { _, _ -> finish() }.setOnCancelListener { finish() }.show()
            return
        }
        val suppliedPages = runCatching { intent.getIntExtra("com.goblinengine.bridge.EDITION_PAGES", 0) }.getOrDefault(0)
            .takeIf { ReaderPageProgress.validEditionCount(it) }
        val preferences = getSharedPreferences("reader", MODE_PRIVATE)
        val acceptPages = suppliedPages != null && !preferences.contains("editionPages:$id")
        AlertDialog.Builder(this)
            .setTitle("Open linked book?")
            .setMessage("Another app requested to open a book in your local library." +
                if (acceptPages) "\n\nUse the supplied edition page count ($suppliedPages) for estimated print progress? You can change or remove it in reading settings." else "")
            .setPositiveButton(if (acceptPages) "Open & use pages" else "Open") { _, _ ->
                if (acceptPages && suppliedPages != null) preferences.edit().putInt("editionPages:$id", suppliedPages).apply()
                startActivity(Intent(this, ReaderActivity::class.java).putExtra("book_id", id))
                finish()
            }
            .setNeutralButton(if (acceptPages) "Open only" else null) { _, _ ->
                startActivity(Intent(this, ReaderActivity::class.java).putExtra("book_id", id))
                finish()
            }
            .setNegativeButton("Cancel") { _, _ -> finish() }
            .setOnCancelListener { finish() }
            .show()
    }
}
