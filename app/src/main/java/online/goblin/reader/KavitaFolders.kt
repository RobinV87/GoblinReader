package online.goblin.reader

import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.runtime.mutableStateOf
import org.json.JSONArray
import org.json.JSONObject

internal enum class KavitaKind { LIBRARY, SERIES, VOLUME, CHAPTER }

internal data class KavitaRow(
    val id: Int,
    val title: String,
    val kind: KavitaKind,
    val format: Int? = null,
    val pages: Int = 0,
    val pagesRead: Int = 0,
    val children: List<KavitaRow> = emptyList()
) {
    // Unknown metadata can be checked by the existing authenticated chapter-info API.
    // Known EPUB/PDF items retain the existing download path.
    val streamable get() = kind == KavitaKind.CHAPTER && (format == null || format in 0..2)
    fun subtitle(stream: Boolean): String = when (kind) {
        KavitaKind.LIBRARY -> "Library folder"
        KavitaKind.SERIES -> "Series folder"
        KavitaKind.VOLUME -> "${children.size} comics"
        KavitaKind.CHAPTER -> buildList {
            add(if (stream) "Read online" else if (streamable) "Auth key required to stream" else "Download to read")
            if (pages > 0) add("${pages} pages")
            if (pages > 0 && pagesRead >= pages) add("Finished")
            else if (pagesRead > 0) add("${pagesRead} read")
        }.joinToString(" · ")
    }
}

internal data class KavitaFolder(val title: String, val rows: List<KavitaRow>,
                                val query: String = "", val scrollIndex: Int = 0, val scrollOffset: Int = 0)

/** In-memory only; the existing encrypted credential store remains the sole saved login. */
internal class KavitaBrowserSession {
    val client = mutableStateOf<KavitaClient?>(null)
    val folder = mutableStateOf(KavitaFolder("Libraries", emptyList()))
    val history = mutableStateOf(emptyList<KavitaFolder>())
    val query = mutableStateOf("")
    val status = mutableStateOf("Connect to your Kavita server")
    val listState = LazyListState()
    fun reset() {
        client.value = null
        folder.value = KavitaFolder("Libraries", emptyList())
        history.value = emptyList()
        query.value = ""
        status.value = "Disconnected"
        listState.requestScrollToItem(0)
    }
}

internal object KavitaFolders {
    private fun label(o: JSONObject, field: String): String =
        if (o.isNull(field)) "" else o.optString(field).trim().take(500)

    fun rows(array: JSONArray, kind: KavitaKind, inheritedFormat: Int? = null): List<KavitaRow> {
        val seen = hashSetOf<Int>()
        return (0 until array.length()).mapNotNull { i ->
            val o = array.optJSONObject(i) ?: return@mapNotNull null
            val id = o.optInt("id", -1)
            if (id <= 0 || !seen.add(id)) return@mapNotNull null
            val number = label(o, "number").ifBlank { label(o, "range") }
            val name = if (kind == KavitaKind.CHAPTER) {
                label(o, "title").ifBlank { label(o, "name") }.ifBlank { number }
            } else label(o, "name").ifBlank { label(o, "title") }.ifBlank { number }
            val format = o.optInt("format", -1).takeIf { it in 0..4 } ?: inheritedFormat
            val pages = o.optInt("pages", 0).coerceIn(0, 1000000)
            KavitaRow(id, name.ifBlank { "Item $id" }, kind, format, pages,
                o.optInt("pagesRead", 0).coerceIn(0, pages))
        }
    }

    /** Preserve server reading order; keep real volumes as folders and flatten synthetic specials/loose issues. */
    fun volumes(array: JSONArray, seriesFormat: Int?): List<KavitaRow> {
        val seen = hashSetOf<Int>()
        val chapterIds = hashSetOf<Int>()
        return buildList {
            for (i in 0 until array.length()) {
                val volume = array.optJSONObject(i) ?: continue
                val id = volume.optInt("id", -1)
                if (id <= 0 || !seen.add(id)) continue
                val chapters = rows(volume.optJSONArray("chapters") ?: JSONArray(), KavitaKind.CHAPTER, seriesFormat)
                    .filter { chapterIds.add(it.id) }
                if (chapters.isEmpty()) continue
                val number = volume.optInt("number", 0)
                val min = volume.optDouble("minNumber", number.toDouble())
                val synthetic = number <= 0 || number >= 100000 || min <= -100000 || min >= 100000
                if (synthetic || chapters.size == 1) {
                    addAll(chapters)
                } else {
                    val raw = label(volume, "name")
                    val title = if (raw.isBlank() || raw.toIntOrNull() != null) "Volume $number" else raw
                    add(KavitaRow(id, title, KavitaKind.VOLUME, seriesFormat, children = chapters))
                }
            }
        }
    }
}
