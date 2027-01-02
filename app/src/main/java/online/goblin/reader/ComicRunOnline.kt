package online.goblin.reader

import org.json.JSONObject
import java.net.URL
import java.net.URLEncoder
import javax.net.ssl.HttpsURLConnection
import java.io.ByteArrayOutputStream

internal data class ComicRunReference(val pageId: Long, val title: String)

/** Explicit user-triggered public metadata lookup. No cookies, credentials,
 * library data, HTML snippets, arbitrary endpoints or redirects. */
internal object ComicRunOnline {
    private const val LIMIT = 128 * 1024
    private val cache = linkedMapOf<String, Pair<Long, List<ComicRunReference>>>()

    fun search(query: String): List<ComicRunReference> {
        val key = query.trim()
        require(key.length in 1..100 && key.none { it.isISOControl() })
        synchronized(cache) {
            cache[key]?.takeIf { System.currentTimeMillis() - it.first in 0..600_000L }?.let { return it.second }
        }
        val term = URLEncoder.encode("$key comics storyline", "UTF-8")
        val connection = URL("https://en.wikipedia.org/w/api.php?action=query&list=search&format=json&srlimit=10&srnamespace=0&srprop=&srsearch=$term")
            .openConnection() as HttpsURLConnection
        val rows = try {
            connection.instanceFollowRedirects = false
            connection.connectTimeout = 5000
            connection.readTimeout = 5000
            connection.setRequestProperty("User-Agent", "GoblinReader/1.0 (https://github.com/RobinV87/GoblinReader)")
            connection.setRequestProperty("Accept", "application/json")
            require(connection.responseCode == 200)
            connection.inputStream.use { input ->
                val out = ByteArrayOutputStream()
                val buffer = ByteArray(4096)
                while (true) {
                    val count = input.read(buffer)
                    if (count < 0) break
                    require(out.size() + count <= LIMIT)
                    out.write(buffer, 0, count)
                }
                decode(out.toString("UTF-8"))
            }
        } finally { connection.disconnect() }
        synchronized(cache) {
            if (cache.size >= 10) cache.remove(cache.keys.first())
            cache[key] = System.currentTimeMillis() to rows
        }
        return rows
    }

    internal fun decode(raw: String): List<ComicRunReference> {
        require(raw.toByteArray(Charsets.UTF_8).size <= LIMIT)
        val rows = JSONObject(raw).getJSONObject("query").getJSONArray("search")
        require(rows.length() <= 10)
        return (0 until rows.length()).mapNotNull { i ->
            val row = rows.getJSONObject(i)
            val id = row.getLong("pageid")
            val title = row.getString("title").trim()
            if (id > 0 && title.length in 1..250 && title.none { it.isISOControl() })
                ComicRunReference(id, title) else null
        }.distinctBy { it.pageId }
    }
}
