package online.goblin.reader

import org.json.JSONArray
import org.json.JSONObject
import java.io.*
import java.nio.ByteBuffer
import java.nio.charset.CodingErrorAction
import java.util.zip.GZIPInputStream
import java.util.zip.ZipInputStream

internal data class CustomWord(val word: String, val definition: String, val pos: String = "")

internal object CustomDictionaryFormat {
    const val MAX_TEXT_FILE = 16L * 1024 * 1024
    const val MAX_ARCHIVE = 128L * 1024 * 1024
    const val MAX_EXPANDED = 256L * 1024 * 1024
    const val MAX_ENTRIES = 500_000
    private const val MAX_DEFINITION = 32_000

    fun utf8(bytes: ByteArray): String = Charsets.UTF_8.newDecoder()
        .onMalformedInput(CodingErrorAction.REPORT).onUnmappableCharacter(CodingErrorAction.REPORT)
        .decode(ByteBuffer.wrap(bytes)).toString().removePrefix("\uFEFF")

    fun copy(input: InputStream, output: OutputStream, limit: Long): Long {
        val buffer = ByteArray(32768)
        var total = 0L
        while (true) {
            if (Thread.currentThread().isInterrupted) throw InterruptedIOException()
            val n = input.read(buffer)
            if (n < 0) break
            total += n
            require(total <= limit) { "Dictionary file exceeds size limit" }
            output.write(buffer, 0, n)
        }
        return total
    }

    private fun checked(word: String, definition: String, pos: String = ""): CustomWord {
        require(word.trim().length in 1..160 && DictionaryCatalog.key(word).isNotBlank()) { "Invalid headword" }
        require(definition.isNotBlank() && definition.length <= MAX_DEFINITION && pos.length <= 80) { "Invalid or oversized definition" }
        require('\u0000' !in word && '\u0000' !in definition && '\u0000' !in pos) { "Unexpected binary text" }
        return CustomWord(word.trim(), definition.trim(), pos.trim())
    }

    fun tsv(text: String, emit: (CustomWord) -> Unit): Int {
        var count = 0
        text.removePrefix("\uFEFF").lineSequence().forEachIndexed { index, raw ->
            if (raw.isBlank()) return@forEachIndexed
            val parts = raw.split('\t', limit = 3)
            if (index == 0 && parts.size >= 2 && parts[0].equals("word", true) && parts[1].equals("definition", true)) return@forEachIndexed
            require(parts.size >= 2) { "TSV line ${index + 1} needs word and definition separated by a tab" }
            require(++count <= MAX_ENTRIES) { "Too many entries" }
            emit(checked(parts[0], parts[1], parts.getOrElse(2) { "" }))
        }
        require(count > 0) { "Dictionary is empty" }
        return count
    }

    fun json(text: String, emit: (CustomWord) -> Unit): Int {
        val clean = text.removePrefix("\uFEFF").trim()
        val rows = if (clean.startsWith("[")) JSONArray(clean) else JSONObject(clean).getJSONArray("entries")
        require(rows.length() in 1..MAX_ENTRIES) { "Invalid dictionary entry count" }
        for (i in 0 until rows.length()) {
            val row = rows.getJSONObject(i)
            emit(checked(row.getString("word"), row.getString("definition"), row.optString("pos")))
        }
        return rows.length()
    }

    // Only the plain-text StarDict subset is supported; markup and binary fields
    // are not rendered or interpreted. Offsets and sizes are unsigned big endian.
    fun starDict(ifo: File, index: File, data: File, emit: (CustomWord) -> Unit): Int {
        require(ifo.length() <= 65536 && index.length() <= MAX_EXPANDED && data.length() <= MAX_EXPANDED)
        val lines = utf8(ifo.readBytes()).lineSequence().toList()
        require(lines.firstOrNull()?.trim() == "StarDict's dict ifo file") { "Invalid StarDict metadata" }
        val fields = lines.drop(1).filter { it.contains('=') }.associate { it.substringBefore('=') to it.substringAfter('=').trim() }
        require(fields["version"] in setOf("2.4.2", "3.0.0")) { "Unsupported StarDict version" }
        require(fields["idxoffsetbits"].orEmpty() in setOf("", "32", "64"))
        val wide = fields["idxoffsetbits"] == "64"
        require(fields["sametypesequence"] == "m") { "Only StarDict plain-text sametypesequence=m is supported; convert other types to TSV/JSON" }
        require(fields["idxfilesize"]?.toLongOrNull() == index.length()) { "StarDict index size mismatch" }
        val expected = fields["wordcount"]?.toIntOrNull() ?: error("Missing StarDict word count")
        require(expected in 1..MAX_ENTRIES)
        var count = 0
        DataInputStream(index.inputStream().buffered()).use { input ->
            RandomAccessFile(data, "r").use { dictionary ->
                while (true) {
                    val first = input.read()
                    if (first < 0) break
                    val word = ByteArrayOutputStream()
                    var next = first
                    while (next != 0) {
                        require(next >= 0 && word.size() < 1024) { "Invalid StarDict headword" }
                        word.write(next)
                        next = input.read()
                    }
                    val offset = if (wide) input.readLong() else input.readInt().toLong() and 0xffffffffL
                    val size = input.readInt().toLong() and 0xffffffffL
                    require(offset >= 0 && size in 1..128_000L && offset <= dictionary.length() - size) { "StarDict entry outside data file" }
                    require(++count <= expected) { "StarDict word count mismatch" }
                    dictionary.seek(offset)
                    val bytes = ByteArray(size.toInt())
                    dictionary.readFully(bytes)
                    emit(checked(utf8(word.toByteArray()), utf8(bytes).trimEnd('\u0000')))
                }
            }
        }
        require(count == expected) { "StarDict word count mismatch" }
        return count
    }

    fun zip(input: InputStream, stage: File, emit: (CustomWord) -> Unit): Int {
        val files = linkedMapOf<String, File>()
        val seen = hashSetOf<String>()
        var total = 0L
        var entries = 0
        ZipInputStream(input.buffered()).use { archive ->
            while (true) {
                val entry = archive.nextEntry ?: break
                require(++entries <= 128) { "Too many archive entries" }
                val path = entry.name
                require(!path.startsWith('/') && '\\' !in path && ':' !in path &&
                    path.split('/').none { it == ".." || it == "." } && seen.add(path)) { "Unsafe or duplicate ZIP path" }
                if (!entry.isDirectory) {
                    // Drain even ignored entries with the shared expanded-byte limit.
                    val suffix = listOf(".ifo", ".idx.gz", ".idx", ".dict.dz", ".dict")
                        .firstOrNull { path.endsWith(it, true) }
                    if (suffix == null) {
                        total += copy(archive, object : OutputStream() {
                            override fun write(b: Int) {}
                            override fun write(b: ByteArray, off: Int, len: Int) {}
                        }, MAX_EXPANDED - total)
                    } else {
                        val target = File.createTempFile("part-", ".tmp", stage)
                        target.outputStream().use { total += copy(archive, it, MAX_EXPANDED - total) }
                        files[path] = target
                    }
                }
                else {
                    total += copy(archive, object : OutputStream() {
                        override fun write(b: Int) {}
                        override fun write(b: ByteArray, off: Int, len: Int) {}
                    }, MAX_EXPANDED - total)
                }
                archive.closeEntry()
            }
        }
        val ifos = files.keys.filter { it.endsWith(".ifo", true) }
        require(ifos.size == 1) { "ZIP must contain exactly one StarDict dictionary" }
        val ifoName = ifos.single()
        val prefix = ifoName.dropLast(4)
        fun component(plain: String, compressed: String): File {
            val names = listOf(prefix + plain, prefix + compressed).filter { it in files }
            require(names.size == 1) { "Missing or ambiguous StarDict component $plain" }
            val name = names.single()
            val file = files.getValue(name)
            if (name.endsWith(compressed)) {
                val expanded = File.createTempFile("expanded-", ".tmp", stage)
                GZIPInputStream(file.inputStream().buffered()).use { stream ->
                    expanded.outputStream().use { total += copy(stream, it, MAX_EXPANDED - total) }
                }
                return expanded
            }
            return file
        }
        return starDict(files.getValue(ifoName), component(".idx", ".idx.gz"), component(".dict", ".dict.dz"), emit)
    }
}
