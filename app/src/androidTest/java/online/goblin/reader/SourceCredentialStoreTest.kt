package online.goblin.reader

import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File

@RunWith(AndroidJUnit4::class)
class SourceCredentialStoreTest {
    @Test fun encryptedProfilesAreDeviceLocalAndIndependent() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val store = SourceCredentialStore(context)
        val secret = "test-secret-" + java.util.UUID.randomUUID()
        val kavita = SourceLogin("http://192.168.1.9:5000", "", "reader", "", true, secret, "http://192.168.1.9:5000")
        val smb = SourceLogin("192.0.2.1", "Books", "reader", "WORKGROUP", false, "other-secret")
        try {
            store.forget(SourceKind.KAVITA); store.forget(SourceKind.SMB)
            assertNull(store.read(SourceKind.KAVITA))
            store.save(SourceKind.KAVITA, kavita)
            store.save(SourceKind.SMB, smb)
            val restored = requireNotNull(SourceCredentialStore(context).read(SourceKind.KAVITA))
            assertEquals(kavita.endpoint, restored.endpoint)
            assertEquals(kavita.user, restored.user)
            assertEquals(kavita.useKey, restored.useKey)
            assertEquals(kavita.cleartextApproval, restored.cleartextApproval)
            assertNull(store.read(SourceKind.SMB)?.cleartextApproval)
            assertTrue(restored.secret == secret)
            assertEquals("Books", store.read(SourceKind.SMB)?.path)
            val encrypted = File(context.noBackupFilesDir, "source-login-v1-kavita")
            assertTrue(encrypted.isFile)
            val before = encrypted.readBytes()
            assertFalse(String(before, Charsets.ISO_8859_1).contains(secret))
            assertFalse(String(before, Charsets.ISO_8859_1).contains(kavita.endpoint))
            store.save(SourceKind.KAVITA, kavita)
            assertFalse(before.contentEquals(encrypted.readBytes()))
            val tampered = encrypted.readBytes()
            tampered[tampered.lastIndex] = (tampered.last().toInt() xor 1).toByte()
            encrypted.writeBytes(tampered)
            assertTrue(runCatching { store.read(SourceKind.KAVITA) }.isFailure)
            store.forget(SourceKind.KAVITA)
            assertFalse(encrypted.exists())
            assertNull(store.read(SourceKind.KAVITA))
            assertEquals("Books", store.read(SourceKind.SMB)?.path)
        } finally {
            store.forget(SourceKind.KAVITA)
            store.forget(SourceKind.SMB)
        }
    }
}
