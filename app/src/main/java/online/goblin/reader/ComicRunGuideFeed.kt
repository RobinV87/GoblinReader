package online.goblin.reader

import android.content.Context
import android.util.AtomicFile
import org.json.JSONObject
import java.net.URL
import javax.net.ssl.HttpsURLConnection
import java.io.ByteArrayOutputStream
import java.io.File

/** Public editorial data only. No library metadata, credentials or search
 * terms are sent. Validate before replacing the last good local catalogue. */
internal class ComicRunGuideFeed(context: Context) {
    private val cache = AtomicFile(File(context.applicationContext.noBackupFilesDir, "comic-run-guides-v1.json"))

    fun cached(): List<ComicRunGuide> = synchronized(lock) {
        if (!cache.baseFile.exists()) emptyList()
        else cache.openRead().use { decode(readBounded(it)) }
    }

    fun refresh(): List<ComicRunGuide> {
        val connection = URL(ENDPOINT).openConnection() as HttpsURLConnection
        val bytes = try {
            connection.instanceFollowRedirects = false
            connection.connectTimeout = 5000
            connection.readTimeout = 5000
            connection.setRequestProperty("Accept", "application/json")
            connection.setRequestProperty("User-Agent", "GoblinReader")
            require(connection.responseCode == 200)
            connection.inputStream.use { readBounded(it) }
        } finally { connection.disconnect() }
        val guides = decode(bytes)
        synchronized(lock) {
            val out = cache.startWrite()
            try { out.write(bytes); cache.finishWrite(out) }
            catch (e: Exception) { cache.failWrite(out); throw e }
        }
        return guides
    }

    companion object {
        private val lock = Any()
        private const val MAX_BYTES = 256 * 1024
        private const val ENDPOINT = "https://raw.githubusercontent.com/RobinV87/GoblinReader/main/catalogue/comic-runs-v1.json"

        private fun readBounded(input: java.io.InputStream): ByteArray {
            val out = ByteArrayOutputStream()
            val buffer = ByteArray(4096)
            while (true) {
                val count = input.read(buffer)
                if (count < 0) break
                require(out.size() + count <= MAX_BYTES)
                out.write(buffer, 0, count)
            }
            return out.toByteArray()
        }

        internal fun decode(bytes: ByteArray): List<ComicRunGuide> {
            require(bytes.size in 1..MAX_BYTES)
            val root = JSONObject(String(bytes, Charsets.UTF_8))
            require(root.getInt("version") == 1)
            val rows = root.getJSONArray("guides")
            require(rows.length() <= 100)
            val titles = hashSetOf<String>()
            var total = 0
            return (0 until rows.length()).map { i ->
                val row = rows.getJSONObject(i)
                fun string(field: String, max: Int): String =
                    (row.get(field) as String).also { require(it == it.trim() && it.length in 1..max && it.none { c -> c.isISOControl() }) }
                fun strings(field: String, count: Int, max: Int): List<String> {
                    val array = row.getJSONArray(field)
                    require(array.length() in 1..count)
                    return (0 until array.length()).map { j ->
                        (array.get(j) as String).also { require(it == it.trim() && it.length in 1..max && it.none { c -> c.isISOControl() }) }
                    }
                }
                val guide = ComicRunGuide(string("title",150), strings("characters",30,100),
                    string("publisher",100), string("kind",100), string("note",500),
                    strings("issues",ComicRunRules.MAX_SLOTS,300))
                total += guide.issues.size
                require(total <= ComicRunRules.MAX_TOTAL_SLOTS)
                require(titles.add(guide.title.lowercase(java.util.Locale.ROOT)))
                require(guide.issues.distinct().size == guide.issues.size && guide.issues.all { ComicShelfRules.infer(it) != null })
                guide
            }
        }
    }
}
