package online.goblin.reader

import com.hierynomus.smbj.SMBClient
import com.hierynomus.smbj.SmbConfig
import com.hierynomus.smbj.auth.AuthenticationContext
import com.hierynomus.smbj.share.DiskShare
import com.hierynomus.msdtyp.AccessMask
import com.hierynomus.msfscc.FileAttributes
import com.hierynomus.mssmb2.SMB2ShareAccess
import com.hierynomus.mssmb2.SMB2CreateDisposition
import com.hierynomus.mssmb2.SMB2CreateOptions
import com.hierynomus.mssmb2.SMBApiException
import java.io.InputStream
import java.util.EnumSet
import java.util.concurrent.TimeUnit

internal data class RemoteEntry(val name: String, val url: String, val folder: Boolean)

internal object SmbBackend {
    fun root(host: String, path: String): String {
        require(host.matches(Regex("[A-Za-z0-9.-]+"))) { "Enter an IP address or hostname" }
        val parts = path.trim().trim('/').split('/')
        require(parts.all { it.isNotBlank() && it != "." && it != ".." && !it.contains('\\') }) { "Enter share/folder" }
        return host + "/" + parts.joinToString("/")
    }

    private fun <T> access(target: String, domain: String, user: String, password: String, block: (DiskShare, String) -> T): T {
        val parts = target.split('/')
        val config = SmbConfig.builder().withSigningRequired(true)
            .withTimeout(15, TimeUnit.SECONDS).withSoTimeout(15, TimeUnit.SECONDS).build()
        SMBClient(config).use { client ->
            client.connect(parts[0]).use { connection ->
                val secret = password.toCharArray()
                try {
                    val session = connection.authenticate(AuthenticationContext(user, secret, domain))
                    (session.connectShare(parts[1]) as DiskShare).use { share ->
                        return block(share, parts.drop(2).joinToString("\\"))
                    }
                } finally { secret.fill(0.toChar()) }
            }
        }
    }

    fun list(target: String, domain: String, user: String, password: String): List<RemoteEntry> =
        access(target, domain, user, password) { share, path ->
            share.list(path).mapNotNull { item ->
                val name = item.fileName
                if (name == "." || name == ".." || name.contains('/') || name.contains('\\')) return@mapNotNull null
                val folder = item.fileAttributes and FileAttributes.FILE_ATTRIBUTE_DIRECTORY.value != 0L
                if (folder || name.endsWith(".epub", true)) RemoteEntry(name, "$target/$name", folder) else null
            }.sortedWith(compareBy<RemoteEntry> { !it.folder }.thenBy { it.name.lowercase() })
        }

    fun <T> download(target: String, domain: String, user: String, password: String, consume: (InputStream) -> T): T =
        access(target, domain, user, password) { share, path ->
            share.openFile(path, EnumSet.of(AccessMask.GENERIC_READ), null,
                EnumSet.of(SMB2ShareAccess.FILE_SHARE_READ), SMB2CreateDisposition.FILE_OPEN,
                EnumSet.of(SMB2CreateOptions.FILE_NON_DIRECTORY_FILE)).use { file ->
                file.inputStream.use(consume)
            }
        }

    fun diagnostic(e: Exception): String {
        val smb = generateSequence<Throwable>(e) { it.cause }.take(8).filterIsInstance<SMBApiException>().firstOrNull()
        return if (smb != null) "NT status 0x" + java.lang.Long.toHexString(smb.statusCode) else e.javaClass.simpleName
    }
}
