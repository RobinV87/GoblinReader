package online.goblin.reader

import android.database.sqlite.SQLiteDatabase
import org.json.JSONObject
import java.io.File
import java.io.InputStream
import java.net.URL
import java.security.MessageDigest
import java.text.Normalizer
import java.util.Locale
import java.util.zip.GZIPInputStream
import java.nio.file.Files
import java.nio.file.StandardCopyOption
import javax.net.ssl.HttpsURLConnection

internal object DictionaryCatalog {
    val languages = linkedMapOf("en" to "English", "nl" to "Dutch", "de" to "German",
        "fr" to "French", "es" to "Spanish", "it" to "Italian")
    fun choose(override: String?, metadata: List<String>): String =
        override?.takeIf { it in languages } ?: metadata.asSequence()
            .map { it.substringBefore('-').substringBefore('_').lowercase(Locale.ROOT) }
            .firstOrNull { it in languages } ?: "en"

    // Normalize before trimming so decomposed accents are not mistaken for punctuation.
    fun key(text: String): String = Normalizer.normalize(text.trim(), Normalizer.Form.NFC)
        .trim { !it.isLetterOrDigit() && it != '\'' &&
            Character.getType(it) !in setOf(Character.NON_SPACING_MARK.toInt(),
                Character.COMBINING_SPACING_MARK.toInt(), Character.ENCLOSING_MARK.toInt()) }
        .lowercase(Locale.ROOT).replace(Regex("\\s+"), " ")

    fun attribution(code: String): String =
        if (code == "en") "WordNet 3.0 · © 2006 Princeton University"
        else "Wiktionary contributors · Kaikki/Wiktextract · CC BY-SA 4.0"

    fun source(code: String): String = if (code == "en")
        "https://wordnet.princeton.edu/license-and-commercial-use"
        else "https://$code.wiktionary.org/ · https://creativecommons.org/licenses/by-sa/4.0/"
}

internal data class PackManifest(val language: String, val version: String, val filename: String,
                                 val sha256: String, val bytes: Long, val databaseBytes: Long, val entries: Long) {
    companion object {
        const val MAX_DOWNLOAD = 300L * 1024 * 1024
        const val MAX_DATABASE = 1024L * 1024 * 1024
        fun parse(json: JSONObject, code: String): PackManifest {
            require(code in DictionaryCatalog.languages && code != "en")
            require(json.getInt("format") == 1 && json.getString("language") == code)
            val version = json.getString("version")
            require(version.matches(Regex("[a-f0-9]{20}")))
            val filename = json.getString("filename")
            require(filename == "lexicon-$code-$version.sqlite.gz")
            val hash = json.getString("sha256")
            require(hash.matches(Regex("[a-f0-9]{64}")))
            val bytes = json.getLong("bytes")
            val expanded = json.getLong("databaseBytes")
            val entries = json.getLong("entries")
            require(bytes in 1..MAX_DOWNLOAD && expanded in 1..MAX_DATABASE && entries in 1..20_000_000L)
            return PackManifest(code, version, filename, hash, bytes, expanded, entries)
        }
    }
}

/** Only explicit installation/update makes network requests. Installed dictionaries are read-only SQLite. */
internal class DictionaryPacks(private val root: File) {
    companion object {
        private const val BASE = "https://github.com/RobinV87/GoblinReader/releases/download/lexicon-packs-v1/"
        private val lock = Any()
    }
    private val english get() = OfflineLexicon(root)
    private fun file(code: String): File {
        require(code in DictionaryCatalog.languages && code != "en")
        return File(root, "dictionary-$code.sqlite")
    }
    fun installed(code: String): Boolean = if (code == "en") english.installed() else file(code).isFile
    fun size(code: String): Long = if (code == "en") File(root, "wordnet-en-3.0").walkTopDown()
        .filter { it.isFile }.sumOf { it.length() } else file(code).length()
    fun remove(code: String) = synchronized(lock) {
        if (code == "en") check(english.remove()) { "Unable to remove dictionary" }
        else { val target = file(code); check(!target.exists() || target.delete()) { "Unable to remove dictionary" } }
    }
    fun license(code: String): String = if (code == "en")
        english.license().ifBlank { DictionaryCatalog.attribution(code) + "\n" + DictionaryCatalog.source(code) }
        else DictionaryCatalog.attribution(code) + "\n" + DictionaryCatalog.source(code) +
            "\nExtracted from Wiktionary by Kaikki/Wiktextract and reformatted into an indexed database. " +
            "Definitions are selected and flattened from the source entries. Individual article histories are available at the source."

    private fun open(url: String, block: (InputStream) -> Unit) {
        var current = URL(url)
        repeat(5) {
            require(current.protocol == "https" && current.host in setOf("github.com", "release-assets.githubusercontent.com", "objects.githubusercontent.com"))
            val connection = current.openConnection() as HttpsURLConnection
            connection.connectTimeout = 20_000
            connection.readTimeout = 45_000
            connection.instanceFollowRedirects = false
            try {
                when (val status = connection.responseCode) {
                    301, 302, 303, 307, 308 -> current = URL(current, connection.getHeaderField("Location") ?: error("Missing redirect"))
                    200 -> { connection.inputStream.use(block); return }
                    404 -> error("Dictionary pack is not published yet")
                    else -> error("Dictionary download failed (HTTP $status)")
                }
            } finally { connection.disconnect() }
        }
        error("Too many download redirects")
    }

    private fun manifest(code: String): PackManifest {
        var data = ""
        open(BASE + "lexicon-$code.json") { input ->
            val bytes = java.io.ByteArrayOutputStream()
            copyBounded(input, bytes, 16_384)
            data = bytes.toString("UTF-8")
        }
        return PackManifest.parse(JSONObject(data), code)
    }

    private fun copyBounded(input: InputStream, output: java.io.OutputStream, limit: Long,
                            digest: MessageDigest? = null): Long {
        val buffer = ByteArray(65536)
        var total = 0L
        while (true) {
            if (Thread.currentThread().isInterrupted) throw java.io.InterruptedIOException()
            val n = input.read(buffer)
            if (n < 0) break
            total += n
            check(total <= limit) { "Dictionary exceeds declared size" }
            digest?.update(buffer, 0, n)
            output.write(buffer, 0, n)
        }
        return total
    }

    private fun readDb(file: File): SQLiteDatabase =
        SQLiteDatabase.openDatabase(file.absolutePath, null, SQLiteDatabase.OPEN_READONLY or SQLiteDatabase.NO_LOCALIZED_COLLATORS)

    private fun metadata(db: SQLiteDatabase, key: String): String? =
        db.rawQuery("SELECT value FROM metadata WHERE name=?", arrayOf(key)).use {
            if (it.moveToFirst()) it.getString(0) else null
        }

    fun install(code: String, update: Boolean = false) = synchronized(lock) {
        if (code == "en") { english.install(); return@synchronized }
        val target = file(code)
        if (target.isFile && !update) return@synchronized
        val manifest = manifest(code)
        if (target.isFile && runCatching { readDb(target).use { metadata(it, "version") } }.getOrNull() == manifest.version)
            return@synchronized
        check(root.mkdirs() || root.isDirectory)
        check(root.usableSpace > manifest.bytes + manifest.databaseBytes + 16L * 1024 * 1024) { "Not enough storage for dictionary" }
        val archive = File.createTempFile("lexicon-", ".gz", root)
        val stage = File.createTempFile("lexicon-", ".sqlite.tmp", root)
        try {
            val digest = MessageDigest.getInstance("SHA-256")
            open(BASE + manifest.filename) { input ->
                archive.outputStream().use { output ->
                    check(copyBounded(input, output, manifest.bytes, digest) == manifest.bytes) { "Incomplete dictionary download" }
                }
            }
            check(digest.digest().joinToString("") { "%02x".format(it.toInt() and 255) } == manifest.sha256) { "Dictionary checksum mismatch" }
            GZIPInputStream(archive.inputStream().buffered()).use { input ->
                stage.outputStream().use { output ->
                    check(copyBounded(input, output, manifest.databaseBytes) == manifest.databaseBytes) { "Incomplete dictionary database" }
                }
            }
            readDb(stage).use { db ->
                check(metadata(db, "format") == "1" && metadata(db, "language") == code &&
                    metadata(db, "version") == manifest.version) { "Invalid dictionary metadata" }
                db.rawQuery("SELECT lemma,pos,gloss FROM entries WHERE key=? LIMIT 1", arrayOf("test")).use { it.moveToFirst() }
            }
            Files.move(stage.toPath(), target.toPath(), StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING)
        } finally { archive.delete(); stage.delete() }
    }

    fun lookup(code: String, text: String): List<LexiconDefinition> = synchronized(lock) {
        if (code == "en") return@synchronized english.lookup(text)
        val word = DictionaryCatalog.key(text)
        if (word.isBlank() || word.length > 160) return@synchronized emptyList()
        check(installed(code)) { "Download this dictionary first" }
        readDb(file(code)).use { db ->
            db.rawQuery("SELECT lemma,pos,gloss FROM entries WHERE key=? LIMIT 48", arrayOf(word)).use { cursor ->
                val entries = mutableListOf<LexiconDefinition>()
                while (cursor.moveToNext()) entries += LexiconDefinition(cursor.getString(0), cursor.getString(1), cursor.getString(2))
                entries.distinctBy { it.partOfSpeech to it.gloss }.take(24)
            }
        }
    }
}
