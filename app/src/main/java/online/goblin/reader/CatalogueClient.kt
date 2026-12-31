package online.goblin.reader

import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import java.io.ByteArrayOutputStream
import org.json.JSONArray
import java.security.MessageDigest

/** Wire-compatible mirror of GoblinEngine LibraryCatalogueBridge v1. */
internal object CatalogueWire {
    const val URI = "content://com.bookgoblin.catalogue/v1/books"
    const val COVER_URI = "content://com.bookgoblin.catalogue/v1/covers"
    const val MAX_COVER_BYTES = 5 * 1024 * 1024
    const val ACTION_OPEN = "com.goblinengine.bridge.OPEN_CATALOGUE_BOOK"
    const val EXTRA_ID = "com.goblinengine.bridge.CATALOGUE_ID"
    const val MAX_ROWS = 50000
    const val MAX_FIELD = 1024
    val columns = listOf("id", "title", "author", "genre", "series", "isbn", "file_id",
        "status", "formats", "wanted", "favorite")
    fun validId(id: String) = id.isNotBlank() && id.length <= 256 && id.none { it.isISOControl() }
    fun validFileId(id: String) = id.matches(Regex("[a-f0-9]{64}"))
}

internal data class CatalogueBook(val id: String, val title: String, val author: String, val genre: String,
    val series: String, val isbn: String, val fileId: String, val status: String,
    val formats: Set<String>, val wanted: Boolean, val favorite: Boolean)
internal data class CatalogueResult(val available: Boolean, val books: List<CatalogueBook> = emptyList())

internal object CatalogueClient {
    private const val PACKAGE = "com.bookgoblin"
    @Suppress("DEPRECATION")
    private fun trusted(context: Context): Boolean = runCatching {
        val pin = context.getString(R.string.bookgoblin_peer_pin)
        if (!CatalogueWire.validFileId(pin)) return false
        val pm = context.packageManager
        val signatures = if (Build.VERSION.SDK_INT >= 28) {
            pm.getPackageInfo(PACKAGE, PackageManager.GET_SIGNING_CERTIFICATES)
                .signingInfo?.apkContentsSigners.orEmpty()
        } else pm.getPackageInfo(PACKAGE, PackageManager.GET_SIGNATURES).signatures.orEmpty()
        signatures.size == 1 && MessageDigest.getInstance("SHA-256").digest(signatures.single().toByteArray())
            .joinToString("") { "%02x".format(it.toInt() and 255) } == pin
    }.getOrDefault(false)

    fun read(context: Context): CatalogueResult = runCatching {
        if (!trusted(context) || context.packageManager.resolveContentProvider("com.bookgoblin.catalogue", 0)?.packageName != PACKAGE)
            return CatalogueResult(false)
        val rows = context.contentResolver.query(Uri.parse(CatalogueWire.URI), null, null, null, null)
            ?.use { cursor ->
                require(cursor.columnNames.toList() == CatalogueWire.columns && cursor.count in 0..CatalogueWire.MAX_ROWS)
                val result = ArrayList<CatalogueBook>(cursor.count)
                val ids = HashSet<String>()
                while (cursor.moveToNext()) {
                    require(result.size < CatalogueWire.MAX_ROWS)
                    fun field(index: Int): String = cursor.getString(index).orEmpty().also {
                        require(it.length <= CatalogueWire.MAX_FIELD)
                    }
                    val id = field(0)
                    val title = field(1)
                    val fileId = field(6)
                    require(CatalogueWire.validId(id) && ids.add(id) && title.isNotBlank())
                    require(fileId.isEmpty() || CatalogueWire.validFileId(fileId))
                    val formats = JSONArray(field(8))
                    require(formats.length() <= 32)
                    val wanted = cursor.getInt(9)
                    val favorite = cursor.getInt(10)
                    require(wanted in 0..1 && favorite in 0..1)
                    result += CatalogueBook(id, title, field(2), field(3), field(4), field(5), fileId,
                        field(7), (0 until formats.length()).map { formats.getString(it) }.toSet(),
                        wanted == 1, favorite == 1)
                }
                result
            } ?: return CatalogueResult(false)
        if (trusted(context)) CatalogueResult(true, rows) else CatalogueResult(false)
    }.getOrDefault(CatalogueResult(false))

    /** Read a bounded thumbnail from the signed companion; never contacts the network. */
    fun cover(context: Context, id: String): Bitmap? = runCatching {
        if (!CatalogueWire.validId(id) || !trusted(context) ||
            context.packageManager.resolveContentProvider("com.bookgoblin.catalogue", 0)?.packageName != PACKAGE)
            return null
        val uri = Uri.parse(CatalogueWire.COVER_URI).buildUpon().appendPath(id).build()
        val bytes = context.contentResolver.openInputStream(uri)?.use { input ->
            val output = ByteArrayOutputStream()
            val buffer = ByteArray(8192)
            while (true) {
                val count = input.read(buffer)
                if (count < 0) break
                if (output.size() + count > CatalogueWire.MAX_COVER_BYTES) return null
                output.write(buffer, 0, count)
            }
            output.toByteArray()
        } ?: return null
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeByteArray(bytes, 0, bytes.size, bounds)
        if (bounds.outWidth !in 2..20000 || bounds.outHeight !in 2..20000) return null
        var sample = 1
        while (bounds.outWidth / sample > 512 || bounds.outHeight / sample > 768) sample *= 2
        if (!trusted(context)) return null
        BitmapFactory.decodeByteArray(bytes, 0, bytes.size, BitmapFactory.Options().apply { inSampleSize = sample })
    }.getOrNull()

    fun open(context: Context, id: String): Boolean = runCatching {
        if (!trusted(context) || !CatalogueWire.validId(id)) return false
        context.startActivity(Intent(CatalogueWire.ACTION_OPEN).setClassName(PACKAGE, "$PACKAGE.MainActivity")
            .putExtra(CatalogueWire.EXTRA_ID, id)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP))
        true
    }.getOrDefault(false)
}
