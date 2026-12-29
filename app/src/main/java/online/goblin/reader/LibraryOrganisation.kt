package online.goblin.reader

import android.content.SharedPreferences
import org.json.JSONArray
import org.json.JSONObject
import java.util.Locale
import java.util.UUID

internal data class LibraryFolder(val id: String, val name: String, val parent: String?, val modified: Long, val deleted: Boolean = false)
internal data class LibraryBookData(
    val id: String, val title: String? = null, val author: String? = null,
    val genres: List<String>? = null, val series: String? = null, val seriesNumber: Double? = null,
    val seriesNumberSet: Boolean = false, val folders: Set<String> = emptySet(),
    val status: String = "auto", val modified: Long = 0,
)
internal data class LibraryOrganisation(val folders: List<LibraryFolder> = emptyList(), val books: List<LibraryBookData> = emptyList())

internal enum class LibrarySort(val label: String) {
    TITLE("Title"), AUTHOR("Author"), ADDED("Recently added"), RECENT("Recently read"), PROGRESS("Reading progress"), SERIES("Series order")
}
internal enum class LibraryFilter(val label: String) { ALL("All"), UNREAD("Unread"), READING("Reading"), FINISHED("Finished") }
internal enum class LibraryFormat(val label: String) { ALL("All formats"), EPUB("EPUB"), COMIC("Comics") }
internal enum class LibraryView(val label: String) { GRID("Covers"), LIST("List"), COMPACT("Compact") }
internal enum class LibraryGroup(val label: String) { BOOKS("All books"), FOLDERS("Folders"), GENRES("Genres"), AUTHORS("Authors"), SERIES("Series"), COMICS("Comic shelf") }
internal data class LibraryItem(val book: Publication, val data: LibraryBookData?, val progress: Float?, val added: Long, val recent: Long) {
    val title get() = data?.title ?: book.title
    val author get() = data?.author ?: book.author
    val genres get() = data?.genres ?: book.genres
    val series get() = if (book.comic) ComicShelfRules.series(book, data) else data?.series ?: book.series
    val number get() = if (book.comic) ComicShelfRules.number(book, data) else if (data?.seriesNumberSet == true) data.seriesNumber else book.seriesNumber
    val status get() = data?.status?.takeUnless { it == "auto" } ?: when {
        progress == null || progress <= 0f -> "unread"
        progress >= .995f -> "finished"
        else -> "reading"
    }
}

internal object LibraryRules {
    const val KEY = "libraryOrganisation:v1"
    const val MAX_BYTES = 4 * 1024 * 1024
    private val bookId = Regex("[a-f0-9]{64}")
    private fun uuid(value: String) = runCatching { UUID.fromString(value).toString() == value }.getOrDefault(false)
    private fun stamp(previous: Long = 0) = maxOf(System.currentTimeMillis(), previous + 1)
    fun key(text: String) = text.trim().lowercase(Locale.ROOT)
    fun normalGenres(values: List<String>) = values.map { it.trim() }.filter { it.isNotBlank() }.distinctBy(::key)

    fun activeFolders(state: LibraryOrganisation): List<LibraryFolder> = state.folders.filterNot { it.deleted }
    fun parent(state: LibraryOrganisation, folder: LibraryFolder): String? =
        folder.parent?.takeIf { id -> activeFolders(state).any { it.id == id } }

    fun descendants(state: LibraryOrganisation, id: String): Set<String> {
        val result = mutableSetOf(id)
        val active = activeFolders(state)
        do {
            val size = result.size
            active.filter { it.parent in result }.forEach { result += it.id }
        } while (result.size != size)
        return result
    }

    private fun checkFolderName(state: LibraryOrganisation, name: String, parent: String?, except: String? = null) {
        require(name.trim().length in 1..100) { "Folder name must contain 1–100 characters" }
        require(parent == null || activeFolders(state).any { it.id == parent }) { "Parent folder no longer exists" }
        require(activeFolders(state).none { it.id != except && parent(state, it) == parent && key(it.name) == key(name) }) { "A folder with that name already exists here" }
    }
    fun createFolder(state: LibraryOrganisation, name: String, parent: String?): LibraryOrganisation {
        checkFolderName(state, name, parent)
        return state.copy(folders = state.folders + LibraryFolder(UUID.randomUUID().toString(), name.trim(), parent, stamp()))
    }
    fun editFolder(state: LibraryOrganisation, id: String, name: String, parent: String?): LibraryOrganisation {
        val old = activeFolders(state).firstOrNull { it.id == id } ?: error("Folder no longer exists")
        require(parent !in descendants(state, id)) { "Cannot move a folder inside itself or a descendant" }
        checkFolderName(state, name, parent, id)
        return state.copy(folders = state.folders.map { if (it.id == id) old.copy(name = name.trim(), parent = parent, modified = stamp(old.modified)) else it })
    }
    fun deleteFolder(state: LibraryOrganisation, id: String): LibraryOrganisation {
        require(activeFolders(state).any { it.id == id })
        val ids = descendants(state, id)
        return state.copy(folders = state.folders.map { if (it.id in ids && !it.deleted) it.copy(deleted = true, modified = stamp(it.modified)) else it },
            books = state.books.map { if (it.folders.any { folder -> folder in ids }) it.copy(folders = it.folders - ids, modified = stamp(it.modified)) else it })
    }
    fun updateBook(state: LibraryOrganisation, value: LibraryBookData): LibraryOrganisation {
        val old = state.books.firstOrNull { it.id == value.id }
        return state.copy(books = state.books.filterNot { it.id == value.id } + value.copy(modified = stamp(old?.modified ?: 0)))
    }
    fun assign(state: LibraryOrganisation, ids: Set<String>, folder: String, add: Boolean): LibraryOrganisation {
        require(activeFolders(state).any { it.id == folder }) { "Folder no longer exists" }
        val rows = state.books.associateBy { it.id }.toMutableMap()
        ids.forEach { id ->
            require(bookId.matches(id))
            val old = rows[id] ?: LibraryBookData(id)
            val next = if (add) old.folders + folder else old.folders - folder
            if (next != old.folders) rows[id] = old.copy(folders = next, modified = stamp(old.modified))
        }
        return state.copy(books = rows.values.toList())
    }

    fun filter(items: List<LibraryItem>, query: String, status: LibraryFilter, format: LibraryFormat): List<LibraryItem> {
        val terms = key(query).split(Regex("\\s+")).filter { it.isNotBlank() }
        return items.filter { item ->
            val text = key(listOf(item.title, item.author, item.series, item.genres.joinToString(" ")).joinToString(" "))
            terms.all { it in text } &&
                (status == LibraryFilter.ALL || item.status == status.name.lowercase(Locale.ROOT)) &&
                (format == LibraryFormat.ALL || item.book.comic == (format == LibraryFormat.COMIC))
        }
    }

    fun sort(items: List<LibraryItem>, order: LibrarySort, ascending: Boolean): List<LibraryItem> {
        val base = when (order) {
            LibrarySort.TITLE -> compareBy<LibraryItem> { key(it.title) }
            LibrarySort.AUTHOR -> compareBy<LibraryItem> { key(it.author) }.thenBy { key(it.title) }
            LibrarySort.ADDED -> compareBy<LibraryItem> { it.added }
            LibrarySort.RECENT -> compareBy<LibraryItem> { it.recent }
            LibrarySort.PROGRESS -> compareBy<LibraryItem> { it.progress ?: -1f }
            LibrarySort.SERIES -> compareBy<LibraryItem> { key(it.series) }.thenBy { it.number ?: Double.POSITIVE_INFINITY }
        }
        val direction = if (ascending) base else base.reversed()
        return items.sortedWith(direction.thenBy { key(it.title) }.thenBy { it.book.id })
    }
    fun groups(items: List<LibraryItem>, mode: LibraryGroup): Map<String, List<LibraryItem>> {
        if (mode == LibraryGroup.COMICS) return ComicShelfRules.groups(items)
        val entries = linkedMapOf<String, Pair<String, MutableList<LibraryItem>>>()
        items.forEach { item ->
            val names = when (mode) {
                LibraryGroup.GENRES -> item.genres.ifEmpty { listOf("Uncategorised") }
                LibraryGroup.AUTHORS -> listOf(item.author.ifBlank { "Unknown author" })
                LibraryGroup.SERIES -> listOf(item.series.ifBlank { "Standalone / unknown" })
                else -> emptyList()
            }
            names.distinctBy(::key).forEach { label ->
                val row = entries.getOrPut(key(label)) { label to mutableListOf() }
                row.second += item
            }
        }
        return entries.values.sortedBy { key(it.first) }.associate { it.first to it.second.toList() }
    }

    private fun validate(state: LibraryOrganisation) {
        require(state.folders.size <= 2000 && state.books.size <= 10000)
        require(state.folders.map { it.id }.toSet().size == state.folders.size && state.books.map { it.id }.toSet().size == state.books.size)
        state.folders.forEach {
            require(uuid(it.id) && it.name.length in 1..100 && it.name.isNotBlank() && (it.parent == null || uuid(it.parent)) &&
                it.parent != it.id && it.modified in 0 until Long.MAX_VALUE)
        }
        state.books.forEach {
            require(bookId.matches(it.id) && it.modified in 0 until Long.MAX_VALUE)
            require((it.title?.length ?: 0) <= 500 && (it.author?.length ?: 0) <= 500 && (it.series?.length ?: 0) <= 200)
            require(it.title == null || it.title.isNotBlank())
            require((it.genres?.size ?: 0) <= 32 && it.genres.orEmpty().all { name -> name.length in 1..120 && name.isNotBlank() })
            require(it.seriesNumber == null || (it.seriesNumber.isFinite() && it.seriesNumber in 0.0..100000.0))
            require(it.folders.size <= 2000 && it.folders.all(::uuid) && it.status in setOf("auto", "unread", "reading", "finished"))
        }
        val active = activeFolders(state).associateBy { it.id }
        active.values.forEach { folder ->
            val visited = hashSetOf(folder.id)
            var cursor = folder.parent
            while (cursor != null && cursor in active) {
                require(visited.add(cursor)) { "Folder hierarchy contains a cycle" }
                cursor = active[cursor]?.parent
            }
        }
    }

    fun encode(state: LibraryOrganisation): String {
        validate(state)
        val folders = JSONArray()
        state.folders.forEach { folders.put(JSONObject().put("id", it.id).put("name", it.name)
            .put("parent", it.parent ?: JSONObject.NULL).put("modified", it.modified).put("deleted", it.deleted)) }
        val books = JSONArray()
        state.books.forEach {
            books.put(JSONObject().put("id", it.id).put("title", it.title ?: JSONObject.NULL).put("author", it.author ?: JSONObject.NULL)
                .put("genres", it.genres?.let { values -> JSONArray(values) } ?: JSONObject.NULL)
                .put("series", it.series ?: JSONObject.NULL).put("number", it.seriesNumber ?: JSONObject.NULL)
                .put("numberSet", it.seriesNumberSet).put("folders", JSONArray(it.folders.sorted()))
                .put("status", it.status).put("modified", it.modified))
        }
        return JSONObject().put("folders", folders).put("books", books).toString().also {
            require(it.toByteArray(Charsets.UTF_8).size <= MAX_BYTES) { "Library organisation storage limit reached" }
        }
    }
    fun decode(raw: String): LibraryOrganisation {
        require(raw.toByteArray(Charsets.UTF_8).size <= MAX_BYTES)
        val json = JSONObject(raw)
        val f = json.getJSONArray("folders")
        val b = json.getJSONArray("books")
        require(f.length() <= 2000 && b.length() <= 10000)
        fun JSONObject.optional(name: String) = if (isNull(name)) null else getString(name)
        fun strings(array: JSONArray) = (0 until array.length()).map { array.getString(it) }
        return LibraryOrganisation(
            (0 until f.length()).map { i -> f.getJSONObject(i).let { LibraryFolder(it.getString("id"), it.getString("name"), it.optional("parent"), it.getLong("modified"), it.optBoolean("deleted")) } },
            (0 until b.length()).map { i -> b.getJSONObject(i).let {
                LibraryBookData(it.getString("id"), it.optional("title"), it.optional("author"), it.optJSONArray("genres")?.let(::strings),
                    it.optional("series"), if (it.isNull("number")) null else it.getDouble("number"), it.optBoolean("numberSet"),
                    strings(it.getJSONArray("folders")).toSet(), it.optString("status", "auto"), it.getLong("modified"))
            } }
        ).also(::validate)
    }

    fun merge(local: LibraryOrganisation, incoming: LibraryOrganisation): LibraryOrganisation {
        val folders = local.folders.associateBy { it.id }.toMutableMap()
        incoming.folders.forEach { row ->
            val old = folders[row.id]
            if (old == null || row.modified > old.modified || (row.modified == old.modified && row.deleted)) folders[row.id] = row
        }
        val books = local.books.associateBy { it.id }.toMutableMap()
        incoming.books.forEach { row ->
            val old = books[row.id]
            if (old == null || row.modified > old.modified) books[row.id] = row
        }
        // Combining two independently edited folder trees can create a cycle.
        // Repair by detaching cyclic nodes to root; never drop books.
        val active = folders.values.filterNot { it.deleted }.associateBy { it.id }
        val repaired = folders.values.map { folder ->
            var current = folder.parent
            val visited = hashSetOf(folder.id)
            var cyclic = false
            while (current != null && current in active) {
                if (!visited.add(current)) { cyclic = true; break }
                current = active[current]?.parent
            }
            if (cyclic) folder.copy(parent = null) else folder
        }
        val deleted = repaired.filter { it.deleted }.map { it.id }.toSet()
        return LibraryOrganisation(repaired, books.values.map { it.copy(folders = it.folders - deleted) }).also(::validate)
    }
    fun mergeBackup(local: String, incoming: String) = encode(merge(decode(local), decode(incoming)))
}

internal class LibraryOrganisationStore(private val prefs: SharedPreferences) {
    companion object { const val EMPTY = "{\"folders\":[],\"books\":[]}"; private val lock = Any() }
    fun load(): LibraryOrganisation = synchronized(lock) { LibraryRules.decode(prefs.getString(LibraryRules.KEY, EMPTY) ?: EMPTY) }
    fun change(action: (LibraryOrganisation) -> LibraryOrganisation): LibraryOrganisation = synchronized(lock) {
        val updated = action(load())
        check(prefs.edit().putString(LibraryRules.KEY, LibraryRules.encode(updated)).commit()) { "Unable to save library organisation" }
        updated
    }
}
