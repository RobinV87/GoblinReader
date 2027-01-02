package online.goblin.reader

import android.content.ContentProvider
import android.content.ContentValues
import android.database.Cursor
import android.net.Uri
import android.os.Bundle
import android.os.Binder
import com.goblinengine.security.AndroidPeerGuard
import org.json.JSONObject
import java.io.File

class BridgeProgressProvider : ContentProvider() {
    override fun onCreate() = true
    override fun call(method: String, arg: String?, extras: Bundle?): Bundle {
        val ctx = context ?: throw SecurityException("Untrusted caller")
        if (!AndroidPeerGuard.isBinderCaller(ctx, callingPackage, Binder.getCallingUid(),
                "com.bookgoblin", ctx.getString(R.string.bookgoblin_peer_pin))) throw SecurityException("Untrusted caller")
        if (method == ComicHistoryBridge.PERIOD_METHOD) {
            require(extras == null || extras.isEmpty)
            return ComicHistoryBridge.periodResponse(ctx, arg)
        }
        if (method == ComicHistoryBridge.METHOD) {
            require(arg == null && (extras == null || extras.isEmpty))
            return ComicHistoryBridge.response(ctx)
        }
        val id = arg.orEmpty()
        if (!id.matches(Regex("[a-f0-9]{64}")) ||
            !File(ctx.filesDir, "books/$id.epub").isFile) return Bundle()
        if (method == "sessions.v1") return Bundle().apply {
            putString("fileId", id)
            putString("sessions", ctx.getSharedPreferences("reading_sessions", 0).getString(id, "[]"))
        }
        if (method != "progress.v1") return Bundle()
        val raw = ctx.getSharedPreferences("reader", 0).getString("locator:$id", null) ?: return Bundle()
        val fraction = runCatching { JSONObject(raw).getJSONObject("locations").getDouble("totalProgression") }.getOrNull()
            ?: return Bundle()
        if (!fraction.isFinite() || fraction !in 0.0..1.0) return Bundle()
        return Bundle().apply { putDouble("fraction", fraction); putString("fileId", id) }
    }
    override fun query(uri: Uri, projection: Array<out String>?, selection: String?, selectionArgs: Array<out String>?, sortOrder: String?): Cursor? = null
    override fun getType(uri: Uri): String? = null
    override fun insert(uri: Uri, values: ContentValues?): Uri? = throw UnsupportedOperationException()
    override fun delete(uri: Uri, selection: String?, selectionArgs: Array<out String>?): Int = throw UnsupportedOperationException()
    override fun update(uri: Uri, values: ContentValues?, selection: String?, selectionArgs: Array<out String>?): Int = throw UnsupportedOperationException()
}
