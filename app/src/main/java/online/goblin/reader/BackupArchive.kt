package online.goblin.reader

import org.json.JSONArray
import org.json.JSONObject
import java.io.*
import java.security.MessageDigest
import java.util.zip.CRC32
import java.util.zip.CheckedInputStream
import java.util.zip.ZipEntry
import java.util.zip.ZipFile
import java.util.zip.ZipOutputStream

/** No user-owned files are modified by parsing or writing an archive. */
internal object BackupArchive {
    const val VERSION = 2
    const val MAX_METADATA = 16L * 1024 * 1024
    const val MAX_BOOK = 512L * 1024 * 1024
    const val MAX_TOTAL = 8L * 1024 * 1024 * 1024
    const val MAX_ARCHIVE = MAX_TOTAL + 64L * 1024 * 1024
    const val MAX_BOOKS = 10000
    val bookName = Regex("[a-f0-9]{64}\\.(epub|cbz)")
    data class Staged(val manifest: JSONObject, val files: List<File>)

    fun copy(input: InputStream, output: OutputStream, limit: Long, checkActive: () -> Unit = {}): Long {
        require(limit >= 0)
        val buffer = ByteArray(64 * 1024)
        var count = 0L
        while (true) {
            checkActive()
            val n = input.read(buffer)
            if (n < 0) break
            count += n
            require(count <= limit) { "Backup exceeds supported size" }
            output.write(buffer, 0, n)
        }
        return count
    }

    data class Fingerprint(val bytes: Long, val sha256: String)

    /** Stream read-back verification, including multi-gigabyte ZIPs, without
     * loading the archive or allocating a second temporary copy. */
    fun fingerprint(input: InputStream, checkActive: () -> Unit = {}): Fingerprint {
        val digest = MessageDigest.getInstance("SHA-256")
        val counted = copy(java.security.DigestInputStream(input, digest), object : OutputStream() {
            override fun write(b: Int) = Unit
            override fun write(b: ByteArray, off: Int, len: Int) = Unit
        }, MAX_ARCHIVE, checkActive)
        require(counted > 0) { "Empty backup file" }
        return Fingerprint(counted, hex(digest))
    }

    fun requireReadBack(expected: Fingerprint, input: InputStream, checkActive: () -> Unit = {}) {
        require(fingerprint(input, checkActive) == expected) { "Saved backup does not match the exported archive" }
    }

    private fun hex(digest: MessageDigest) = digest.digest().joinToString("") { "%02x".format(it.toInt() and 255) }

    fun verifiedCopy(input: InputStream, output: OutputStream, name: String, size: Long, checkActive: () -> Unit = {}) {
        require(bookName.matches(name) && size in 1..MAX_BOOK) { "Invalid backup book" }
        val digest = MessageDigest.getInstance("SHA-256")
        val counted = copy(java.security.DigestInputStream(input, digest), output, size, checkActive)
        require(counted == size && hex(digest) == name.substringBeforeLast('.')) { "Book checksum or length mismatch: $name" }
    }

    fun write(output: OutputStream, manifest: JSONObject, files: List<File>, checkActive: () -> Unit = {}) {
        require(files.size <= MAX_BOOKS && files.map { it.name }.distinct().size == files.size)
        val inventory = linkedMapOf<String, Long>()
        var total = 0L
        files.sortedBy { it.name }.forEach { file ->
            val size = file.length()
            require(file.isFile && bookName.matches(file.name) && size in 1..MAX_BOOK) { "Invalid local publication" }
            total += size
            require(total <= MAX_TOTAL) { "Library exceeds backup size limit" }
            inventory[file.name] = size
        }
        manifest.put("version", VERSION).put("books", JSONArray(inventory.map { (name, size) ->
            JSONObject().put("name", name).put("bytes", size)
        }))
        val metadata = manifest.toString().toByteArray(Charsets.UTF_8)
        require(metadata.size.toLong() <= MAX_METADATA) { "Backup metadata exceeds supported size" }
        ZipOutputStream(output).use { zip ->
            zip.putNextEntry(ZipEntry("reader.json")); zip.write(metadata); zip.closeEntry()
            files.sortedBy { it.name }.forEach { file ->
                checkActive()
                zip.putNextEntry(ZipEntry("books/" + file.name))
                file.inputStream().use { verifiedCopy(it, zip, file.name, inventory.getValue(file.name), checkActive) }
                zip.closeEntry()
            }
        }
    }

    private fun exactLong(value: Any): Long {
        require(value is Number && value.toDouble().isFinite() && value.toDouble() == value.toLong().toDouble()) { "Invalid backup size" }
        return value.toLong()
    }

    fun stage(archive: File, directory: File, inspect: (File) -> Unit, checkActive: () -> Unit = {}): Staged {
        require(archive.length() in 1..MAX_ARCHIVE)
        require(directory.isDirectory && directory.listFiles().orEmpty().isEmpty()) { "Restore staging directory is not empty" }
        return ZipFile(archive).use { zip ->
            require(zip.size() in 1..MAX_BOOKS + 1) { "Invalid backup entry count" }
            val entries = zip.entries().asSequence().toList()
            require(entries.map { it.name }.distinct().size == entries.size) { "Duplicate backup entries" }
            require(entries.all { !it.isDirectory && (it.name == "reader.json" ||
                it.name.startsWith("books/") && bookName.matches(it.name.removePrefix("books/"))) }) { "Unexpected backup entry" }
            val meta = entries.singleOrNull { it.name == "reader.json" } ?: error("Missing backup metadata")
            require(meta.size in 1..MAX_METADATA) { "Invalid backup metadata size" }
            val bytes = ByteArrayOutputStream()
            val crc = CRC32()
            zip.getInputStream(meta).use { input ->
                require(copy(CheckedInputStream(input, crc), bytes, MAX_METADATA, checkActive) == meta.size && crc.value == meta.crc) { "Backup metadata checksum mismatch" }
            }
            val manifest = JSONObject(ReaderParserGuard.backup(bytes.toByteArray()))
            val version = exactLong(manifest.get("version"))
            require(version == 1L || version == VERSION.toLong()) { "Unsupported backup version" }
            require(manifest.optJSONObject("preferences") != null) { "Missing backup preferences" }
            val books = entries.filter { it.name != "reader.json" }
            val actual = books.associate { it.name.removePrefix("books/") to it.size }
            if (version == VERSION.toLong()) {
                val rows = manifest.getJSONArray("books")
                require(rows.length() <= MAX_BOOKS)
                val inventory = linkedMapOf<String, Long>()
                for (i in 0 until rows.length()) {
                    val row = rows.getJSONObject(i)
                    val name = row.getString("name")
                    val size = exactLong(row.get("bytes"))
                    require(bookName.matches(name) && size in 1..MAX_BOOK && inventory.put(name, size) == null) { "Invalid backup inventory" }
                }
                require(actual == inventory) { "Incomplete backup: publication inventory does not match" }
            }
            var total = 0L
            val files = books.map { entry ->
                checkActive()
                require(entry.size in 1..MAX_BOOK) { "Invalid publication size" }
                total += entry.size
                require(total <= MAX_TOTAL) { "Backup exceeds library size limit" }
                val name = entry.name.removePrefix("books/")
                val file = File(directory, name)
                val bookCrc = CRC32()
                zip.getInputStream(entry).use { input ->
                    file.outputStream().use { out ->
                        verifiedCopy(CheckedInputStream(input, bookCrc), out, name, entry.size, checkActive)
                    }
                }
                require(bookCrc.value == entry.crc) { "Book archive checksum mismatch" }
                inspect(file)
                file
            }
            Staged(manifest, files)
        }
    }
}
