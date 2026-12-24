package online.goblin.reader

import android.content.SharedPreferences
import java.io.File

internal object RestoreCommit {
    private fun write(prefs: SharedPreferences, changes: Map<String, Any?>): Boolean {
        val edit = prefs.edit()
        for ((key, value) in changes) when (value) {
            null -> edit.remove(key)
            is String -> edit.putString(key, value)
            is Boolean -> edit.putBoolean(key, value)
            is Int -> edit.putInt(key, value)
            is Long -> edit.putLong(key, value)
            is Float -> edit.putFloat(key, value)
            is Set<*> -> edit.putStringSet(key, value.map { it as String }.toSet())
            else -> error("Unsupported preference type")
        }
        return edit.commit()
    }

    /** Existing publications are never overwritten. Before adding files, check
     * an existing same-name file has the expected hash. Ordinary failures roll
     * back the touched preference keys and newly installed files. A process kill
     * is not a cross-store atomic transaction; retrying the restore is safe. */
    fun apply(
        directory: File,
        staged: List<File>,
        prefs: SharedPreferences,
        changes: Map<String, Any>,
        sessionPrefs: SharedPreferences,
        sessions: Map<String, String>,
        finish: () -> Unit = {},
    ) {
        require(directory.isDirectory || directory.mkdirs()) { "Cannot create library folder" }
        for (file in staged) {
            val target = File(directory, file.name)
            if (target.exists()) {
                require(target.isFile && target.length() == file.length()) { "Existing publication differs: ${file.name}" }
                target.inputStream().use { BackupArchive.verifiedCopy(it, object : java.io.OutputStream() {
                    override fun write(b: Int) = Unit
                    override fun write(b: ByteArray, off: Int, len: Int) = Unit
                }, file.name, file.length()) }
            }
        }
        val original = prefs.all.let { snapshot -> changes.keys.associateWith { snapshot[it] } }
        val originalSessions = sessionPrefs.all.let { snapshot -> sessions.keys.associateWith { snapshot[it] } }
        val installed = mutableListOf<File>()
        var prefsAttempted = false
        var sessionsAttempted = false
        try {
            for (file in staged) {
                val target = File(directory, file.name)
                if (target.exists()) continue
                val tmp = File.createTempFile("restore-", ".tmp", directory)
                try {
                    file.inputStream().use { input -> tmp.outputStream().use { output ->
                        BackupArchive.verifiedCopy(input, output, file.name, file.length())
                    } }
                    check(!target.exists()) { "Publication appeared during restore" }
                    check(tmp.renameTo(target)) { "Cannot install restored publication" }
                    installed += target
                } finally { tmp.delete() }
            }
            if (sessions.isNotEmpty()) {
                sessionsAttempted = true
                check(write(sessionPrefs, sessions)) { "Cannot save restored reading history" }
            }
            if (changes.isNotEmpty()) {
                prefsAttempted = true
                check(write(prefs, changes)) { "Cannot save restored reading preferences" }
            }
            finish()
        } catch (failure: Exception) {
            var rolledBack = true
            if (prefsAttempted) rolledBack = runCatching { write(prefs, original) }.getOrDefault(false) && rolledBack
            if (sessionsAttempted) rolledBack = runCatching { write(sessionPrefs, originalSessions) }.getOrDefault(false) && rolledBack
            // If preference rollback failed, keep restored books rather than leave
            // possibly committed metadata pointing at missing publications.
            if (rolledBack) installed.forEach { if (!it.delete()) rolledBack = false }
            if (!rolledBack) throw IllegalStateException("Restore interrupted; some additions may remain. Existing books were not overwritten. Retry with the same backup.", failure)
            throw failure
        }
    }
}
