package online.goblin.reader

import java.io.File
import java.io.RandomAccessFile
import java.net.URL
import java.security.MessageDigest
import java.util.Locale
import java.util.zip.ZipInputStream
import javax.net.ssl.HttpsURLConnection

internal data class LexiconDefinition(val lemma: String, val partOfSpeech: String, val gloss: String)

internal object WordNetFormat {
    fun key(text: String): String = text.trim()
        .trim { !it.isLetterOrDigit() && it != '\'' }
        .lowercase(Locale.ROOT).replace(Regex("\\s+"), "_")

    fun offsets(line: String): List<Long> {
        val fields = line.trim().split(Regex("\\s+"))
        val count = fields.getOrNull(2)?.toIntOrNull() ?: return emptyList()
        val pointers = fields.getOrNull(3)?.toIntOrNull() ?: return emptyList()
        if (count !in 1..1000 || pointers !in 0..1000) return emptyList()
        return fields.drop(6 + pointers).take(count).mapNotNull { it.toLongOrNull() }
    }

    fun gloss(line: String): String = line.substringAfter('|', "").trim()

    fun candidates(word: String, pos: String): List<String> {
        val rules = when (pos) {
            "noun" -> listOf("s" to "", "ses" to "s", "xes" to "x", "zes" to "z", "ches" to "ch", "shes" to "sh", "men" to "man", "ies" to "y")
            "verb" -> listOf("s" to "", "ies" to "y", "es" to "e", "es" to "", "ed" to "e", "ed" to "", "ing" to "e", "ing" to "")
            "adj" -> listOf("er" to "", "est" to "", "er" to "e", "est" to "e")
            else -> emptyList()
        }
        return (listOf(word) + rules.filter { word.endsWith(it.first) && word.length > it.first.length + 1 }
            .map { word.removeSuffix(it.first) + it.second }).distinct()
    }
}

/** English WordNet 3.0, installed only on explicit request. No lookup query leaves the device. */
internal class OfflineLexicon(private val root: File) {
    companion object {
        const val SOURCE = "https://raw.githubusercontent.com/nltk/nltk_data/gh-pages/packages/corpora/wordnet.zip"
        const val SHA256 = "cbda5ea6eef7f36a97a43d4a75f85e07fccbb4f23657d27b4ccbc93e2646ab59"
        private val lock = Any()
        private val parts = listOf("noun", "verb", "adj", "adv")
        private val required = parts.flatMap { listOf("index.$it", "data.$it", "$it.exc") }.toSet() + "LICENSE"
    }
    private val pack get() = File(root, "wordnet-en-3.0")
    fun installed(): Boolean = required.all { File(pack, it).isFile }

    fun install() = synchronized(lock) {
        if (installed()) return@synchronized
        check(root.mkdirs() || root.isDirectory)
        val stage = File(root, "wordnet-stage").apply { deleteRecursively(); mkdirs() }
        val archive = File(stage, "download.zip")
        try {
            val connection = URL(SOURCE).openConnection() as HttpsURLConnection
            connection.connectTimeout = 20_000
            connection.readTimeout = 30_000
            connection.instanceFollowRedirects = false
            try {
                check(connection.responseCode == 200) { "Dictionary download failed (HTTP ${connection.responseCode})" }
                val digest = MessageDigest.getInstance("SHA-256")
                connection.inputStream.use { input ->
                    archive.outputStream().use { output ->
                        val buffer = ByteArray(32_768)
                        var total = 0L
                        while (true) {
                            val count = input.read(buffer)
                            if (count < 0) break
                            total += count
                            check(total <= 16_000_000L) { "Dictionary archive too large" }
                            digest.update(buffer, 0, count)
                            output.write(buffer, 0, count)
                        }
                    }
                }
                check(digest.digest().joinToString("") { "%02x".format(it) } == SHA256) { "Dictionary checksum mismatch" }
            } finally { connection.disconnect() }
            ZipInputStream(archive.inputStream().buffered()).use { zip ->
                var total = 0L
                while (true) {
                    val entry = zip.nextEntry ?: break
                    val name = entry.name.substringAfterLast('/')
                    if (!entry.isDirectory && name in required) {
                        File(stage, name).outputStream().use { output ->
                            val buffer = ByteArray(32_768)
                            while (true) {
                                val count = zip.read(buffer)
                                if (count < 0) break
                                total += count
                                check(total <= 50_000_000L) { "Dictionary expanded size too large" }
                                output.write(buffer, 0, count)
                            }
                        }
                    }
                    zip.closeEntry()
                }
            }
            check(required.all { File(stage, it).isFile }) { "Incomplete dictionary archive" }
            archive.delete()
            if (pack.exists()) check(pack.deleteRecursively())
            check(stage.renameTo(pack)) { "Unable to install dictionary" }
        } finally { stage.deleteRecursively() }
    }

    fun remove() = synchronized(lock) { pack.deleteRecursively() }
    fun license(): String = synchronized(lock) { File(pack, "LICENSE").takeIf { it.isFile }?.readText().orEmpty() }

    fun lookup(text: String): List<LexiconDefinition> = synchronized(lock) {
        check(installed()) { "Download the English dictionary first" }
        val key = WordNetFormat.key(text)
        if (key.isBlank() || key.length > 100) return@synchronized emptyList()
        val definitions = mutableListOf<LexiconDefinition>()
        for (pos in parts) {
            val exceptions = File(pack, "$pos.exc").useLines { lines ->
                lines.firstOrNull { it.startsWith("$key ") }?.split(' ')?.drop(1).orEmpty()
            }
            val candidates = (WordNetFormat.candidates(key, pos) + exceptions).toSet()
            val found = File(pack, "index.$pos").useLines { lines ->
                lines.filter { it.substringBefore(' ') in candidates }.toList()
            }
            RandomAccessFile(File(pack, "data.$pos"), "r").use { data ->
                found.sortedBy { if (it.substringBefore(' ') == key) 0 else 1 }.forEach { line ->
                    val lemma = line.substringBefore(' ').replace('_', ' ')
                    WordNetFormat.offsets(line).take(8).forEach { offset ->
                        if (offset in 0 until data.length()) {
                            data.seek(offset)
                            val gloss = WordNetFormat.gloss(data.readLine().orEmpty())
                            if (gloss.isNotBlank()) definitions += LexiconDefinition(lemma, pos, gloss)
                        }
                    }
                }
            }
        }
        definitions.distinctBy { it.partOfSpeech to it.gloss }.take(24)
    }
}
