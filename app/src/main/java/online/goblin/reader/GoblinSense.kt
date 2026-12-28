package online.goblin.reader

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject
import java.time.LocalDate
import java.time.LocalTime
import java.util.UUID
import kotlin.math.abs

internal enum class SensePeriod(val label: String) {
    NIGHT("Night (00–06)"), MORNING("Morning (06–12)"),
    AFTERNOON("Afternoon (12–18)"), EVENING("Evening (18–24)");
    companion object {
        fun at(hour: Int) = entries[(hour.coerceIn(0, 23)) / 6]
    }
}

internal enum class SenseSetting(val key: String, val label: String, val min: Int, val max: Int, val tolerance: Int) {
    BRIGHTNESS("paperBrightness", "Normal brightness %", 1, 100, 5),
    ZOOM("zoom", "Font size %", 70, 220, 5),
    SPACING("spacing", "Line spacing %", 110, 200, 5),
    MARGIN("margin", "Margins", 8, 48, 3),
    FONT("font", "Font", 0, 2, 0);
    fun display(value: Int): String = if (this == FONT) listOf("Serif", "Sans serif", "OpenDyslexic")[value.coerceIn(0, 2)] else value.toString()
}

internal data class SenseSample(val setting: SenseSetting, val period: SensePeriod, val day: Long, val value: Int)
internal data class SenseSuggestion(val setting: SenseSetting, val value: Int, val agreeingDays: Int, val observedDays: Int)
internal data class SenseSession(val day: Long, val period: SensePeriod, val seconds: Long)

internal object GoblinSenseRules {
    const val WINDOW_DAYS = 30L
    fun samples(rows: List<SenseSample>, day: Long): List<SenseSample> =
        rows.filter { it.day in (day - WINDOW_DAYS + 1)..day && it.value in it.setting.min..it.setting.max }
            .associateBy { Triple(it.setting, it.period, it.day) }.values.toList()

    fun suggestions(rows: List<SenseSample>, period: SensePeriod, day: Long): List<SenseSuggestion> =
        SenseSetting.entries.mapNotNull { setting ->
            val values = samples(rows, day).filter { it.setting == setting && it.period == period }.map { it.value }.sorted()
            if (values.size < 3) return@mapNotNull null
            // Use an observed value, not an averaged categorical font index.
            val candidate = if (setting.tolerance == 0) values.groupingBy { it }.eachCount().maxByOrNull { it.value }!!.key
                else values[values.size / 2]
            val agreeing = values.count { abs(it - candidate) <= setting.tolerance }
            if (agreeing < 3 || agreeing * 4 < values.size * 3) null
            else SenseSuggestion(setting, candidate, agreeing, values.size)
        }

    fun sessions(rows: List<SenseSession>, day: Long): List<SenseSession> =
        rows.filter { it.day in (day - WINDOW_DAYS + 1)..day && it.seconds in 60..86400 }.takeLast(120)
}

/** Device-local, opt-in. No book identifiers, text, account, network or background job. */
internal class GoblinSense(context: Context) {
    private val store = context.getSharedPreferences("goblin_sense_local_v1", Context.MODE_PRIVATE)
    val enabled: Boolean get() = token() != null
    fun token(): String? = store.getString("token", null)
    fun setEnabled(enabled: Boolean) {
        if (enabled == this.enabled) return
        if (enabled) store.edit().putString("token", UUID.randomUUID().toString()).apply()
        else store.edit().clear().apply()
    }
    fun reset() {
        val active = enabled
        val edit = store.edit().clear()
        if (active) edit.putString("token", UUID.randomUUID().toString())
        edit.apply()
    }
    private fun day() = LocalDate.now().toEpochDay()
    fun period() = SensePeriod.at(LocalTime.now().hour)
    private fun read(key: String): List<JSONObject> = runCatching {
        val array = JSONArray(store.getString(key, "[]"))
        (0 until array.length()).mapNotNull { array.optJSONObject(it) }
    }.getOrDefault(emptyList())
    private fun samples(): List<SenseSample> = read("samples").mapNotNull { row ->
        runCatching { SenseSample(SenseSetting.valueOf(row.getString("setting")), SensePeriod.valueOf(row.getString("period")), row.getLong("day"), row.getInt("value")) }.getOrNull()
    }
    fun observe(key: String, value: Int) {
        if (!enabled) return
        val setting = SenseSetting.entries.firstOrNull { it.key == key } ?: return
        if (value !in setting.min..setting.max) return
        val today = day()
        val rows = GoblinSenseRules.samples(samples() + SenseSample(setting, period(), today, value), today)
        val array = JSONArray()
        rows.forEach { array.put(JSONObject().put("setting", it.setting.name).put("period", it.period.name).put("day", it.day).put("value", it.value)) }
        store.edit().putString("samples", array.toString()).apply()
    }
    fun forgetBrightness() {
        if (!enabled) return
        val array = JSONArray()
        read("samples").filter { it.optString("setting") != SenseSetting.BRIGHTNESS.name }.forEach { array.put(it) }
        store.edit().putString("samples", array.toString()).apply()
    }
    fun suggestions(): List<SenseSuggestion> = if (enabled) GoblinSenseRules.suggestions(samples(), period(), day()) else emptyList()
    fun sessions(): List<SenseSession> = if (!enabled) emptyList() else GoblinSenseRules.sessions(read("sessions").mapNotNull { row ->
        runCatching { SenseSession(row.getLong("day"), SensePeriod.valueOf(row.getString("period")), row.getLong("seconds")) }.getOrNull()
    }, day())
    fun completed(token: String?, started: Long, seconds: Long) {
        if (token == null || token != token() || seconds !in 60..86400) return
        val time = java.time.Instant.ofEpochMilli(started).atZone(java.time.ZoneId.systemDefault())
        val rows = GoblinSenseRules.sessions(sessions() + SenseSession(time.toLocalDate().toEpochDay(), SensePeriod.at(time.hour), seconds), day())
        val array = JSONArray()
        rows.forEach { array.put(JSONObject().put("day", it.day).put("period", it.period.name).put("seconds", it.seconds)) }
        store.edit().putString("sessions", array.toString()).apply()
    }
}
