package online.goblin.reader

import android.database.sqlite.SQLiteDatabase
import java.io.File
import java.io.InputStream
import java.util.UUID
import java.nio.file.Files
import java.nio.file.StandardCopyOption

internal data class CustomDictionary(val id: String, val name: String, val language: String,
    val attribution: String, val count: Int, val enabled: Boolean, val priority: Int)

internal data class CustomMatch(val dictionary: CustomDictionary, val definition: LexiconDefinition)

internal class CustomDictionaries(private val root: File) {
    companion object { private val lock = Any(); const val MAX_PACKS = 32 }
    private fun path(id: String): File {
        require(UUID.fromString(id).toString() == id)
        return File(root, "$id.sqlite")
    }
    private fun db(file: File, write: Boolean = false): SQLiteDatabase =
        SQLiteDatabase.openDatabase(file.absolutePath, null, (if (write) SQLiteDatabase.OPEN_READWRITE else SQLiteDatabase.OPEN_READONLY) or SQLiteDatabase.NO_LOCALIZED_COLLATORS)

    private fun metadata(db: SQLiteDatabase, id: String): CustomDictionary {
        val fields = mutableMapOf<String, String>()
        db.rawQuery("SELECT name,value FROM metadata", null).use { while (it.moveToNext()) fields[it.getString(0)] = it.getString(1) }
        return CustomDictionary(id, fields.getValue("name"), fields.getValue("language"),
            fields["attribution"].orEmpty(), fields.getValue("count").toInt(),
            fields["enabled"] != "0", fields["priority"]?.toIntOrNull() ?: 0)
    }

    fun list(): List<CustomDictionary> = synchronized(lock) {
        root.listFiles().orEmpty().filter { it.name.endsWith(".sqlite") }.mapNotNull { file ->
            runCatching { path(file.nameWithoutExtension); db(file).use { metadata(it, file.nameWithoutExtension) } }.getOrNull()
        }.sortedWith(compareByDescending<CustomDictionary> { it.priority }.thenBy { it.name }.thenBy { it.id })
    }

    fun importPack(name: String, language: String, attribution: String, format: String, input: InputStream): CustomDictionary = synchronized(lock) {
        require(name.trim().length in 1..100 && attribution.length <= 500)
        require(language in DictionaryCatalog.languages)
        require(list().size < MAX_PACKS) { "Custom dictionary limit reached" }
        check(root.mkdirs() || root.isDirectory)
        val stage = Files.createTempDirectory(root.toPath(), "import-").toFile()
        val target = path(UUID.randomUUID().toString())
        try {
            val source = File(stage, "source")
            input.use { stream -> source.outputStream().use { CustomDictionaryFormat.copy(stream, it,
                if (format == "zip") CustomDictionaryFormat.MAX_ARCHIVE else CustomDictionaryFormat.MAX_TEXT_FILE) } }
            val temporary = File(stage, "new.sqlite")
            var count = 0
            SQLiteDatabase.openOrCreateDatabase(temporary, null as SQLiteDatabase.CursorFactory?).use { database ->
                database.setMaximumSize(CustomDictionaryFormat.MAX_EXPANDED)
                database.execSQL("CREATE TABLE entries (key TEXT NOT NULL, lemma TEXT NOT NULL, pos TEXT NOT NULL, gloss TEXT NOT NULL)")
                database.execSQL("CREATE TABLE metadata (name TEXT PRIMARY KEY, value TEXT NOT NULL)")
                database.beginTransaction()
                try {
                    database.compileStatement("INSERT INTO entries VALUES (?,?,?,?)").use { insert ->
                        var textBytes = 0L
                        val emit: (CustomWord) -> Unit = { word ->
                            textBytes += (word.word.toByteArray(Charsets.UTF_8).size + word.definition.toByteArray(Charsets.UTF_8).size + word.pos.toByteArray(Charsets.UTF_8).size).toLong()
                            require(textBytes <= CustomDictionaryFormat.MAX_TEXT_FILE * 8) { "Expanded definitions exceed storage limit" }
                            insert.bindString(1, DictionaryCatalog.key(word.word))
                            insert.bindString(2, word.word)
                            insert.bindString(3, word.pos)
                            insert.bindString(4, word.definition)
                            insert.executeInsert()
                        }
                        count = when (format) {
                            "tsv" -> CustomDictionaryFormat.tsv(CustomDictionaryFormat.utf8(source.readBytes()), emit)
                            "json" -> CustomDictionaryFormat.json(CustomDictionaryFormat.utf8(source.readBytes()), emit)
                            "zip" -> source.inputStream().use { CustomDictionaryFormat.zip(it, stage, emit) }
                            else -> error("Unsupported dictionary format")
                        }
                    }
                    database.execSQL("CREATE INDEX entries_key ON entries(key)")
                    for ((key, value) in mapOf("name" to name.trim(), "language" to language,
                        "attribution" to attribution.trim(), "count" to count.toString(), "enabled" to "1", "priority" to "0")) {
                        database.execSQL("INSERT INTO metadata VALUES (?,?)", arrayOf(key, value))
                    }
                    database.setTransactionSuccessful()
                } finally { database.endTransaction() }
            }
            check(temporary.length() <= CustomDictionaryFormat.MAX_EXPANDED) { "Dictionary database exceeds storage limit" }
            Files.move(temporary.toPath(), target.toPath(), StandardCopyOption.ATOMIC_MOVE)
            db(target).use { metadata(it, target.nameWithoutExtension) }
        } finally { stage.deleteRecursively() }
    }

    fun configure(id: String, enabled: Boolean, priority: Int) = synchronized(lock) {
        require(priority in 0..100)
        db(path(id), true).use { database ->
            database.beginTransaction()
            try {
                for ((key, value) in mapOf("enabled" to if (enabled) "1" else "0", "priority" to priority.toString())) {
                    database.execSQL("UPDATE metadata SET value=? WHERE name=?", arrayOf(value, key))
                }
                database.setTransactionSuccessful()
            } finally { database.endTransaction() }
        }
    }

    fun remove(id: String) = synchronized(lock) { check(path(id).delete()) { "Unable to remove dictionary" } }

    fun lookup(text: String, language: String?): List<CustomMatch> = synchronized(lock) {
        val key = DictionaryCatalog.key(text)
        if (key.isBlank() || key.length > 160) return@synchronized emptyList()
        val result = mutableListOf<CustomMatch>()
        for (pack in list().filter { it.enabled && (language == null || it.language == language) }) {
            db(path(pack.id)).use { database ->
                database.rawQuery("SELECT lemma,pos,gloss FROM entries WHERE key=? LIMIT 12", arrayOf(key)).use { cursor ->
                    while (cursor.moveToNext()) result.add(CustomMatch(pack, LexiconDefinition(cursor.getString(0), cursor.getString(1), cursor.getString(2))))
                }
            }
            if (result.size >= 48) break
        }
        result.take(48)
    }

    fun export(id: String, output: java.io.OutputStream) = synchronized(lock) {
        output.use { destination ->
        db(path(id)).use { database ->
            val pack = metadata(database, id)
            // Bound export to the same size accepted by the JSON importer.
            val bytes = java.io.ByteArrayOutputStream()
            val limited = object : java.io.OutputStream() {
                override fun write(b: Int) { require(bytes.size() < CustomDictionaryFormat.MAX_TEXT_FILE) { "Dictionary too large for JSON export; keep original archive" }; bytes.write(b) }
                override fun write(b: ByteArray, off: Int, len: Int) { require(bytes.size().toLong() + len <= CustomDictionaryFormat.MAX_TEXT_FILE) { "Dictionary too large for JSON export; keep original archive" }; bytes.write(b, off, len) }
            }
            limited.bufferedWriter(Charsets.UTF_8).use { writer ->
                writer.write("{\"name\":" + org.json.JSONObject.quote(pack.name) +
                    ",\"language\":" + org.json.JSONObject.quote(pack.language) +
                    ",\"attribution\":" + org.json.JSONObject.quote(pack.attribution) + ",\"entries\":[")
                var first = true
                database.rawQuery("SELECT lemma,pos,gloss FROM entries", null).use { cursor ->
                    while (cursor.moveToNext()) {
                        if (!first) writer.write(",")
                        first = false
                        writer.write(org.json.JSONObject().put("word", cursor.getString(0)).put("pos", cursor.getString(1))
                            .put("definition", cursor.getString(2)).toString())
                    }
                }
                writer.write("]}")
            }
            bytes.writeTo(destination)
        }
        }
    }
}
