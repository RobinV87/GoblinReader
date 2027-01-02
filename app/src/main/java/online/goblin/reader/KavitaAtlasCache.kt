package online.goblin.reader

import android.content.Context
import android.util.AtomicFile
import com.goblinengine.android.catalogue.AtlasCatalogueStore
import com.goblinengine.catalogue.*
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.util.UUID

/** One cached Kavita account at a time. The binding is the existing opaque
 * credential-scoped stream fingerprint, kept outside all backup manifests.
 * The catalogue scope UUID is random, never derived from that fingerprint. */
internal class KavitaAtlasCache(private val context: Context) {
    private val app = context.applicationContext
    private val folder = File(app.noBackupFilesDir,"atlas-kavita")
    private val pointer = AtomicFile(File(folder,"active.json"))
    private data class Active(val scope: AtlasScope,val binding: String)
    private fun active(): Active? {
        if (!pointer.baseFile.exists()) return null
        val raw = pointer.openRead().use {
            require(pointer.baseFile.length() in 1..2048)
            JSONObject(String(it.readBytes(),Charsets.UTF_8))
        }
        val binding = raw.getString("binding")
        require(binding.matches(Regex("[a-f0-9]{64}")))
        return Active(AtlasScope(raw.getString("scope"),AtlasProvider.KAVITA),binding)
    }
    private fun db(scope: AtlasScope) = "atlas-kavita-${scope.id}.db"
    private fun routes(scope: AtlasScope,revision: Long) = File(folder,"${scope.id}-$revision.routes.json")
    private fun write(file: AtomicFile,bytes: ByteArray) {
        val out = file.startWrite()
        try { out.write(bytes); file.finishWrite(out) }
        catch (e: Exception) { file.failWrite(out); throw e }
    }
    fun read(api: KavitaClient?): AtlasSnapshot? = synchronized(lock) {
        val current = active() ?: return@synchronized null
        // Disconnected browsing is explicit. Never show another account's
        // cached catalogue while a different authenticated client is active.
        if (api != null && (!api.canStream || api.streamIdentity(1) != current.binding)) return@synchronized null
        AtlasCatalogueStore(app,db(current.scope)).use { store ->
            store.read(current.scope).takeIf { it.revision > 0 }
        }
    }
    fun refresh(api: KavitaClient,checkActive: () -> Unit = {}): AtlasSnapshot = synchronized(lock) {
        require(api.canStream) { "Connect with a Kavita auth key" }
        require(folder.isDirectory || folder.mkdirs())
        val binding = api.streamIdentity(1)
        val old = active()
        val current = old?.takeIf { it.binding == binding } ?: Active(
            AtlasScope(UUID.randomUUID().toString(),AtlasProvider.KAVITA),binding)
        val freshScope = old?.scope != current.scope
        try {
            val result = KavitaAtlasIndex.scan(current.scope,
                KavitaReaderAtlasFeed(KavitaReaderAtlasTransport(api),checkActive),checkActive=checkActive)
            checkActive()
            val snapshot = AtlasCatalogueStore(app,db(current.scope)).use { store ->
                val before = store.read(current.scope)
                val revision = before.revision + 1
                val routeFile = routes(current.scope,revision)
                val data = JSONArray().apply {
                    result.routes.forEach { route -> put(JSONArray().put(route.chapterId).put(route.seriesId).put(route.libraryId)) }
                }.toString().toByteArray(Charsets.UTF_8)
                require(data.size <= 4 * 1024 * 1024)
                // Publish generation-specific routes first. They cannot be
                // used until the corresponding database revision commits.
                write(AtomicFile(routeFile),data)
                try {
                    checkActive()
                    store.refresh(current.scope,before.revision,System.currentTimeMillis(),result.items)
                } catch (e: Exception) { AtomicFile(routeFile).delete(); throw e }
            }
            if (freshScope) write(pointer,JSONObject().put("scope",current.scope.id)
                .put("binding",binding).toString().toByteArray(Charsets.UTF_8))
            // Only after the pointer and metadata commit. Routes for earlier
            // generations are not used; cleanup failure is non-fatal.
            folder.listFiles().orEmpty().filter {
                it.name.endsWith(".routes.json") && it != routes(current.scope,snapshot.revision)
            }.forEach { it.delete() }
            if (freshScope && old != null) app.deleteDatabase(db(old.scope))
            snapshot
        } catch (e: Exception) {
            if (freshScope) {
                app.deleteDatabase(db(current.scope))
                folder.listFiles().orEmpty().filter { it.name.startsWith(current.scope.id+"-") }.forEach { it.delete() }
            }
            throw e
        }
    }
    /** Resolve cached routes only for the current authenticated account and
     * exact catalogue generation. Route keys are not stream identities. */
    fun runRoutes(api: KavitaClient, snapshot: AtlasSnapshot): Map<AtlasRef, KavitaIndexRoute> = synchronized(lock) {
        val current = active() ?: error("No cached catalogue")
        require(api.canStream && api.streamIdentity(1) == current.binding && snapshot.scope == current.scope)
        val latest = read(api) ?: error("Catalogue unavailable")
        require(latest.revision == snapshot.revision)
        val file = routes(current.scope, snapshot.revision)
        require(file.length() in 2..(4L * 1024 * 1024))
        val rows = JSONArray(file.readText(Charsets.UTF_8))
        require(rows.length() <= AtlasLimits.MAX_ITEMS)
        val result = LinkedHashMap<AtlasRef, KavitaIndexRoute>()
        for (i in 0 until rows.length()) {
            val row = rows.getJSONArray(i)
            require(row.length() == 3)
            val chapter = row.getInt(0)
            val ref = KavitaAtlasIndex.reference(current.scope, chapter)
            val route = KavitaIndexRoute(ref, chapter, row.getInt(1), row.getInt(2))
            require(result.put(ref, route) == null)
        }
        require(result.keys == latest.entries.filter { it.presentAtLastScan }.map { it.item.ref }.toSet())
        result
    }
    fun clear() = synchronized(lock) {
        // Only catalogue databases, not existing library or reading data.
        pointer.delete()
        app.databaseList().filter { it.matches(Regex("atlas-kavita-[a-f0-9-]{36}\\.db")) }
            .forEach { app.deleteDatabase(it) }
        folder.deleteRecursively()
        Unit
    }
    companion object { private val lock = Any() }
}
