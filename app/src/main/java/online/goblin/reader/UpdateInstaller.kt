package online.goblin.reader

import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import androidx.core.content.FileProvider
import java.io.File
import java.net.URL
import java.net.HttpURLConnection
import java.security.MessageDigest
import org.json.JSONObject

object UpdateInstaller {
    private const val root = "https://github.com/RobinV87/GoblinReader/releases/download/"
    private fun download(url: String, limit: Long, output: java.io.OutputStream, progress: (Long, Long) -> Unit) {
        require(url.startsWith(root))
        var next = URL(url)
        // GitHub release assets redirect to signed HTTPS object URLs. Never
        // follow an insecure or arbitrary host, or forward any credentials.
        repeat(6) {
            require(next.protocol == "https" && next.userInfo == null &&
                (next.port == -1 || next.port == 443) && next.host in setOf(
                    "github.com", "release-assets.githubusercontent.com", "objects.githubusercontent.com",
                    "github-releases.githubusercontent.com"))
            val connection = next.openConnection() as HttpURLConnection
            connection.instanceFollowRedirects = false
            connection.connectTimeout = 15000
            connection.readTimeout = 30000
            try {
                val status = connection.responseCode
                if (status in setOf(301, 302, 303, 307, 308)) {
                    next = URL(next, requireNotNull(connection.getHeaderField("Location")))
                    return@repeat
                }
                check(status == 200) { "Download failed" }
                val length = connection.contentLengthLong
                check(length <= limit)
                connection.inputStream.use { input ->
                    val buffer = ByteArray(65536)
                    var total = 0L
                    while (true) {
                        val n = input.read(buffer)
                        if (n < 0) break
                        total += n
                        check(total <= limit) { "Download too large" }
                        output.write(buffer, 0, n)
                        progress(total, length)
                    }
                    check(length < 0 || total == length) { "Incomplete download" }
                }
                return
            } finally { connection.disconnect() }
        }
        error("Too many download redirects")
    }

    @Suppress("DEPRECATION")
    fun prepare(context: Context, release: JSONObject, progress: (Long, Long) -> Unit): Intent {
        val tag = release.getString("tag_name")
        require(ReleaseVersion.parse(tag) != null && tag.startsWith("v"))
        val assets = release.getJSONArray("assets")
        fun asset(name: String): String {
            for (i in 0 until assets.length()) {
                val item = assets.getJSONObject(i)
                if (item.getString("name") == name) {
                    val expected = root + tag + "/" + name
                    require(item.getString("browser_download_url") == expected) { "Unexpected release asset location" }
                    return expected
                }
            }
            error("Release asset missing: " + name)
        }
        val dir = File(context.cacheDir, "updates").apply { mkdirs() }
        dir.listFiles()?.forEach { it.delete() }
        val apk = File(dir, "GoblinReader.apk")
        try {
            val checksum = java.io.ByteArrayOutputStream()
            download(asset("GoblinReader.apk.sha256"), 4096, checksum) { _, _ -> }
            val expected = checksum.toString("UTF-8").trim().substringBefore(' ').lowercase()
            check(expected.matches(Regex("[a-f0-9]{64}"))) { "Invalid checksum" }
            apk.outputStream().use { download(asset("GoblinReader.apk"), 256L * 1024 * 1024, it, progress) }
            val digest = MessageDigest.getInstance("SHA-256")
            apk.inputStream().use { input ->
                val buffer = ByteArray(65536)
                while (true) { val n = input.read(buffer); if (n < 0) break; digest.update(buffer, 0, n) }
            }
            check(digest.digest().joinToString("") { "%02x".format(it.toInt() and 255) } == expected) { "APK checksum mismatch" }
            val pm = context.packageManager
            val flags = if (Build.VERSION.SDK_INT >= 28) PackageManager.GET_SIGNING_CERTIFICATES else PackageManager.GET_SIGNATURES
            val installed = pm.getPackageInfo(context.packageName, flags)
            val candidate = pm.getPackageArchiveInfo(apk.absolutePath, flags) ?: error("Invalid APK")
            check(candidate.packageName == context.packageName) { "Wrong application" }
            fun signatures(info: android.content.pm.PackageInfo): Set<String> {
                val signers = if (Build.VERSION.SDK_INT >= 28) info.signingInfo?.apkContentsSigners else info.signatures
                return signers.orEmpty().map { it.toCharsString() }.toSet()
            }
            val trusted = signatures(installed)
            check(trusted.isNotEmpty() && trusted == signatures(candidate)) { "Signing key differs. Export a backup before migrating to a signed release." }
            val newer = if (Build.VERSION.SDK_INT >= 28) candidate.longVersionCode > installed.longVersionCode else candidate.versionCode > installed.versionCode
            check(newer) { "APK is not newer than installed version" }
            return Intent(Intent.ACTION_VIEW).setDataAndType(FileProvider.getUriForFile(context, context.packageName + ".updates", apk), "application/vnd.android.package-archive").addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        } catch (e: Exception) { apk.delete(); throw e }
    }
}
