package online.goblin.reader

import android.content.Context
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.AtomicFile
import org.json.JSONObject
import java.io.File
import java.security.KeyStore
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

internal enum class SourceKind { KAVITA, SMB }

/** Credentials and their exact destination are encrypted together.
 * No generated toString containing credentials, no backup or cross-app access. */
internal class SourceLogin(val endpoint: String, val path: String, val user: String,
    val domain: String, val useKey: Boolean, val secret: String, val cleartextApproval: String? = null)

internal class SourceCredentialStore(context: Context) {
    private val directory = context.applicationContext.noBackupFilesDir
    private fun file(kind: SourceKind) = AtomicFile(File(directory, "source-login-v1-" + kind.name.lowercase(java.util.Locale.ROOT)))
    private fun alias(kind: SourceKind) = "online.goblin.reader.source-login.v1." + kind.name
    private fun keys() = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
    private fun key(kind: SourceKind, create: Boolean): SecretKey {
        val existing = keys().getKey(alias(kind), null) as? SecretKey
        if (existing != null) return existing
        check(create) { "Saved login key unavailable" }
        return KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, "AndroidKeyStore").apply {
            init(KeyGenParameterSpec.Builder(alias(kind), KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT)
                .setKeySize(256)
                .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                .setRandomizedEncryptionRequired(true)
                .build())
        }.generateKey()
    }
    private fun aad(kind: SourceKind) = alias(kind).toByteArray(Charsets.UTF_8)

    fun exists(kind: SourceKind): Boolean = file(kind).baseFile.exists()
    fun read(kind: SourceKind): SourceLogin? = synchronized(lock) {
        val storage = file(kind)
        if (!storage.baseFile.exists()) return@synchronized null
        val data = storage.openRead().use { input ->
            require(storage.baseFile.length() in 30L..MAX_BYTES.toLong()) { "Invalid saved login" }
            input.readBytes()
        }
        require(data.size in 30..MAX_BYTES && data[0] == 1.toByte())
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.DECRYPT_MODE, key(kind, false), GCMParameterSpec(128, data.copyOfRange(1, 13)))
        cipher.updateAAD(aad(kind))
        val clear = cipher.doFinal(data, 13, data.size - 13)
        try {
            val obj = JSONObject(String(clear, Charsets.UTF_8))
            SourceLogin(obj.getString("endpoint"), obj.getString("path"), obj.getString("user"),
                obj.getString("domain"), obj.getBoolean("useKey"), obj.getString("secret"),
                obj.optString("cleartextApproval", "").takeIf { it.isNotBlank() })
        } finally { clear.fill(0) }
    }

    fun save(kind: SourceKind, profile: SourceLogin) = synchronized(lock) {
        val clear = JSONObject().put("endpoint", profile.endpoint).put("path", profile.path)
            .put("user", profile.user).put("domain", profile.domain).put("useKey", profile.useKey)
            .put("secret", profile.secret).put("cleartextApproval", profile.cleartextApproval ?: "")
            .toString().toByteArray(Charsets.UTF_8)
        try {
            require(clear.size <= MAX_BYTES - 64) { "Saved login too large" }
            val cipher = Cipher.getInstance("AES/GCM/NoPadding")
            cipher.init(Cipher.ENCRYPT_MODE, key(kind, true))
            require(cipher.iv.size == 12)
            cipher.updateAAD(aad(kind))
            val encrypted = cipher.doFinal(clear)
            val storage = file(kind)
            val out = storage.startWrite()
            try {
                out.write(1); out.write(cipher.iv); out.write(encrypted)
                storage.finishWrite(out)
            } catch (e: Exception) { storage.failWrite(out); throw e }
        } finally { clear.fill(0) }
    }

    /** Delete the key as well as ciphertext, so a deleted profile cannot be reused. */
    fun forget(kind: SourceKind) = synchronized(lock) {
        keys().deleteEntry(alias(kind))
        file(kind).delete()
        check(!file(kind).baseFile.exists()) { "Could not remove saved login" }
    }

    companion object {
        private const val MAX_BYTES = 64 * 1024
        private val lock = Any()
    }
}
