package online.goblin.reader

import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test
import java.io.File
import java.nio.file.Files
import java.security.MessageDigest
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

class BackupArchiveTest {
    private val payload = "test publication".toByteArray()
    private val name = MessageDigest.getInstance("SHA-256").digest(payload)
        .joinToString("") { "%02x".format(it.toInt() and 255) } + ".epub"

    private fun fixture(action: (File) -> Unit) {
        val root = Files.createTempDirectory("backup-test-").toFile()
        try { action(root) } finally { root.deleteRecursively() }
    }

    private fun archive(file: File, manifest: JSONObject, entries: Map<String, ByteArray>) {
        ZipOutputStream(file.outputStream()).use { zip ->
            (mapOf("reader.json" to manifest.toString().toByteArray()) + entries).forEach { (name, bytes) ->
                zip.putNextEntry(ZipEntry(name)); zip.write(bytes); zip.closeEntry()
            }
        }
    }

    private fun manifest(version: Int) = JSONObject().put("version", version).put("preferences", JSONObject())
    private fun inventory() = JSONArray().put(JSONObject().put("name", name).put("bytes", payload.size))

    @Test fun versionTwoRoundTripAndLegacyRestore() = fixture { root ->
        val file = File(root, name).apply { writeBytes(payload) }
        val backup = File(root, "backup.zip")
        backup.outputStream().use { BackupArchive.write(it, manifest(1), listOf(file)) }
        val staged = BackupArchive.stage(backup, File(root, "stage").apply { mkdir() }, {})
        assertEquals(2, staged.manifest.getInt("version"))
        assertEquals(name, staged.files.single().name)
        assertArrayEquals(payload, staged.files.single().readBytes())
        archive(backup, manifest(1), mapOf("books/" + name to payload))
        val legacy = BackupArchive.stage(backup, File(root, "legacy").apply { mkdir() }, {})
        assertEquals(1, legacy.manifest.getInt("version"))
        assertArrayEquals(payload, legacy.files.single().readBytes())
    }

    @Test fun missingInventoryEntryAndUnexpectedPathRejected() = fixture { root ->
        val backup = File(root, "backup.zip")
        archive(backup, manifest(2).put("books", inventory()), emptyMap())
        assertThrows(IllegalArgumentException::class.java) {
            BackupArchive.stage(backup, File(root, "missing").apply { mkdir() }, {})
        }
        archive(backup, manifest(1), mapOf("books/../" + name to payload))
        assertThrows(IllegalArgumentException::class.java) {
            BackupArchive.stage(backup, File(root, "unsafe").apply { mkdir() }, {})
        }
    }

    @Test fun incorrectChecksumAndTruncationRejected() = fixture { root ->
        val backup = File(root, "backup.zip")
        val damaged = payload.copyOf().apply { this[0] = 0 }
        archive(backup, manifest(2).put("books", inventory()), mapOf("books/" + name to damaged))
        assertThrows(IllegalArgumentException::class.java) {
            BackupArchive.stage(backup, File(root, "corrupt").apply { mkdir() }, {})
        }
        archive(backup, manifest(2).put("books", inventory()), mapOf("books/" + name to payload))
        java.io.RandomAccessFile(backup, "rw").use { it.setLength(it.length() - 24) }
        assertThrows(java.util.zip.ZipException::class.java) {
            BackupArchive.stage(backup, File(root, "truncated").apply { mkdir() }, {})
        }
    }

    @Test fun readBackVerificationRejectsTruncationAndSameLengthTampering() = fixture { root ->
        val original = File(root, "original.zip")
        original.outputStream().use { BackupArchive.write(it, manifest(2), emptyList()) }
        val expected = original.inputStream().use { BackupArchive.fingerprint(it) }
        original.inputStream().use { BackupArchive.requireReadBack(expected, it) }
        val bytes = original.readBytes()
        assertThrows(IllegalArgumentException::class.java) {
            BackupArchive.requireReadBack(expected, bytes.copyOf(bytes.size - 1).inputStream())
        }
        bytes[bytes.lastIndex] = (bytes.last().toInt() xor 1).toByte()
        assertThrows(IllegalArgumentException::class.java) {
            BackupArchive.requireReadBack(expected, bytes.inputStream())
        }
    }

    @Test fun metadataOnlyPortableZipHasEmptyInventoryAndRestorablePreferences() = fixture { root ->
        val metadata = manifest(2).put("preferences", JSONObject().put("theme", 1))
        val backup = File(root, "metadata.zip")
        backup.outputStream().use { BackupArchive.write(it, metadata, emptyList()) }
        val staged = BackupArchive.stage(backup, File(root, "stage-metadata").apply { mkdir() }, {})
        assertTrue(staged.files.isEmpty())
        assertEquals(0, staged.manifest.getJSONArray("books").length())
        assertEquals(1, staged.manifest.getJSONObject("preferences").getInt("theme"))
    }

    @Test fun exportRefusesCorruptLocalFile() = fixture { root ->
        val file = File(root, name).apply { writeText("different data") }
        assertThrows(IllegalArgumentException::class.java) {
            File(root, "backup.zip").outputStream().use { BackupArchive.write(it, manifest(2), listOf(file)) }
        }
        assertArrayEquals("different data".toByteArray(), file.readBytes())
    }
}
