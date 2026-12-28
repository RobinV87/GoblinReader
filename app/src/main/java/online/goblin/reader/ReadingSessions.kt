package online.goblin.reader

import android.content.Context
import android.os.SystemClock
import org.json.JSONArray
import org.json.JSONObject
import java.util.UUID

internal class ReadingSessions(context: Context, private val id: String, private val sense: GoblinSense? = null,
                               private val memoryCheckpoint: ((String?) -> Unit)? = null) {
    private val prefs = context.getSharedPreferences("reading_sessions", Context.MODE_PRIVATE)
    private var start = 0L
    private val clock = ReadingClock()
    private var active = 0L
    private var first: Double? = null
    private var latest: Double? = null
    private var resumed = false
    private var ready = false
    private var event = ""
    private var senseToken: String? = null
    private var memoryToken: String? = null
    fun resume() { resumed = true; if (ready) begin() }
    private fun begin() {
        if (start != 0L) return
        start = System.currentTimeMillis()
        senseToken = sense?.token()
        memoryToken = sense?.memoryToken()
        clock.begin(SystemClock.elapsedRealtime())
        event = UUID.randomUUID().toString()
        active = 0
        first = latest
    }
    fun locator(value: Double?) {
        if (value == null || !value.isFinite() || value !in 0.0..1.0) return
        if (!ready) { ready = true; latest = value; if (resumed) begin(); return }
        if (value == latest) return
        if (resumed && start != 0L) {
            val now = SystemClock.elapsedRealtime()
            active += clock.activity(now)
        }
        latest = value
    }
    fun interaction() {
        if (resumed && start != 0L) active += clock.activity(SystemClock.elapsedRealtime())
    }
    fun pause() {
        resumed = false
        if (start == 0L) return
        active += clock.finish(SystemClock.elapsedRealtime())
        if (active >= 1000) {
            val row = JSONObject().put("id", event).put("started", start)
                .put("seconds", (active / 1000).coerceAtMost(86400)).put("delta", ((latest ?: 0.0) - (first ?: 0.0)).coerceIn(0.0, 1.0))
            synchronized(ReadingSessions::class.java) {
                val old = runCatching { JSONArray(prefs.getString(id, "[]")) }.getOrElse { JSONArray() }
                val next = JSONArray()
                for (i in (old.length() - 499).coerceAtLeast(0) until old.length()) next.put(old.getJSONObject(i))
                next.put(row)
                prefs.edit().putString(id, next.toString()).apply()
            }
        }
        sense?.completed(senseToken, start, active / 1000)
        if (active >= 60000L && memoryToken != null) memoryCheckpoint?.invoke(memoryToken)
        memoryToken = null
        senseToken = null
        start = 0L
    }
}

internal class ReadingClock(private val idleLimit: Long = 300000L, private val tailLimit: Long = 60000L) {
    private var last = 0L
    fun begin(now: Long) { last = now }
    fun activity(now: Long): Long {
        val elapsed = (now - last).coerceIn(0L, idleLimit)
        last = now
        return elapsed
    }
    fun finish(now: Long): Long = (now - last).coerceIn(0L, tailLimit)
}
