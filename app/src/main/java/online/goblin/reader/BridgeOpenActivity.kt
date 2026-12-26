package online.goblin.reader

import android.app.Activity
import android.app.AlertDialog
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import java.security.MessageDigest
import android.os.Bundle
import java.io.File

/** Explicit navigation or consented, scoped preview; never grants file access. */
class BridgeOpenActivity : Activity() {
    @Suppress("DEPRECATION")
    private fun trustedPreviewCaller(): Boolean = runCatching {
        val expected = BuildConfig.BOOKGOBLIN_BRIDGE_PIN
        if (callingPackage != "com.bookgoblin" || !expected.matches(Regex("[a-f0-9]{64}"))) return@runCatching false
        val signatures = if (Build.VERSION.SDK_INT >= 28) {
            packageManager.getPackageInfo("com.bookgoblin", PackageManager.GET_SIGNING_CERTIFICATES).signingInfo?.apkContentsSigners
        } else packageManager.getPackageInfo("com.bookgoblin", PackageManager.GET_SIGNATURES).signatures
        signatures != null && signatures.size == 1 && MessageDigest.getInstance("SHA-256")
            .digest(signatures[0].toByteArray()).joinToString("") { "%02x".format(it.toInt() and 255) } == expected
    }.getOrDefault(false)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val id = runCatching { intent.getStringExtra("com.goblinengine.bridge.FILE_ID") }.getOrNull().orEmpty()
        val version = runCatching { intent.getIntExtra("com.goblinengine.bridge.VERSION", -1) }.getOrDefault(-1)
        val preview = intent.action == CodexBridgePreview.ACTION
        val nonce = runCatching { intent.getStringExtra(CodexBridgePreview.NONCE) }.getOrNull().orEmpty()
        val codex = preview || intent.action == "com.goblinengine.bridge.OPEN_CODEX"
        if (preview && (!trustedPreviewCaller() || !CodexBridgePreview.validNonce(nonce))) {
            setResult(RESULT_CANCELED); finish(); return
        }
        if ((!codex && intent.action != "com.goblinengine.bridge.OPEN_BOOK") || version != 1 ||
            !id.matches(Regex("[a-f0-9]{64}")) || !File(filesDir, "books/$id.epub").isFile) {
            AlertDialog.Builder(this).setTitle("Cannot open linked book")
                .setMessage("The request is invalid or the exact EPUB is not in your GoblinReader library. Import it first or change the link.")
                .setPositiveButton("OK") { _, _ -> finish() }.setOnCancelListener { finish() }.show()
            return
        }
        val suppliedPages = runCatching { intent.getIntExtra("com.goblinengine.bridge.EDITION_PAGES", 0) }.getOrDefault(0)
            .takeIf { ReaderPageProgress.validEditionCount(it) }
        val preferences = getSharedPreferences("reader", MODE_PRIVATE)
        val acceptPages = !codex && suppliedPages != null && !preferences.contains("editionPages:$id")
        AlertDialog.Builder(this)
            .setTitle(if (preview) "Preview linked Living Codex?" else if (codex) "Open linked Living Codex?" else "Open linked book?")
            .setMessage((if (preview) "BookGoblin requests a preview of this exact EPUB. Review the spoiler-safe wiki, then explicitly choose Return preview to share visible entries and notes. No journal backup or file is shared." else if (codex) "Another app requested to open this book’s Living Codex. Your records stay in GoblinReader and the normal spoiler shield remains active." else "Another app requested to open a book in your local library.") +
                if (acceptPages) "\n\nUse the supplied edition page count ($suppliedPages) for estimated print progress? You can change or remove it in reading settings." else "")
            .setPositiveButton(if (acceptPages) "Open & use pages" else "Open") { _, _ ->
                if (acceptPages && suppliedPages != null) preferences.edit().putInt("editionPages:$id", suppliedPages).apply()
                startActivity(Intent(this, ReaderActivity::class.java).putExtra("book_id", id).putExtra("open_codex", codex).apply {
                    if (preview) {
                        addFlags(Intent.FLAG_ACTIVITY_FORWARD_RESULT)
                        putExtra("codex_preview_nonce", nonce)
                    }
                })
                finish()
            }
            .setNeutralButton(if (acceptPages) "Open only" else null) { _, _ ->
                startActivity(Intent(this, ReaderActivity::class.java).putExtra("book_id", id).putExtra("open_codex", codex))
                finish()
            }
            .setNegativeButton("Cancel") { _, _ -> finish() }
            .setOnCancelListener { finish() }
            .show()
    }
}
