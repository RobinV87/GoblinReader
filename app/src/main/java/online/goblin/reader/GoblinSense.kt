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

internal enum class SenseMode { OBSERVE, SUGGEST, ADAPT }

internal enum class SenseSetting(val key: String, val label: String, val min: Int, val max: Int, val tolerance: Int) {
    BRIGHTNESS("paperBrightness", "Normal brightness %", 1, 100, 5),
    ZOOM("zoom", "Font size %", 70, 220, 5),
    SPACING("spacing", "Line spacing %", 110, 200, 5),
    MARGIN("margin", "Margins", 8, 48, 3),
    FONT("font", "Font", 0, 2, 0),
    MIDNIGHT_BRIGHTNESS("midnightBrightness", "Midnight brightness %", MidnightMode.MIN_BRIGHTNESS, 100, 5),
    MIDNIGHT_INK("midnightInk", "Midnight ink intensity %", 45, 100, 5),
    MIDNIGHT_DIM("midnightDim", "Midnight extra dim %", 0, MidnightMode.MAX_DIM, 3),
    MIDNIGHT_COLOR("midnightInkColor", "Midnight ink color", 0, 2, 0);
    fun display(value: Int): String = when (this) {
        FONT -> listOf("Serif", "Sans serif", "OpenDyslexic")[value.coerceIn(0, 2)]
        MIDNIGHT_COLOR -> MidnightMode.inks[value.coerceIn(MidnightMode.inks.indices)]
        else -> value.toString()
    }
}

internal data class SenseSample(val setting: SenseSetting, val period: SensePeriod, val day: Long, val value: Int)
internal data class SenseSuggestion(val setting: SenseSetting, val value: Int, val agreeingDays: Int, val observedDays: Int, val confidence: Int)
internal data class SenseSession(val day: Long, val period: SensePeriod, val seconds: Long)

internal object GoblinSenseRules {
    const val WINDOW_DAYS = 30L
    fun samples(rows: List<SenseSample>, day: Long): List<SenseSample> =
        rows.filter { it.day in (day - WINDOW_DAYS + 1)..day && it.value in it.setting.min..it.setting.max }
            .associateBy { Triple(it.setting, it.period, it.day) }.values.toList()

    fun suggestions(rows: List<SenseSample>, period: SensePeriod, day: Long): List<SenseSuggestion> =
        SenseSetting.entries.mapNotNull { setting ->
            val values = samples(rows, day).filter { it.setting == setting && it.period == period }.sortedBy { it.value }
            if (values.size < 3) return@mapNotNull null
            fun weight(sample: SenseSample) = when (day - sample.day) {
                in 0L..6L -> 3
                in 7L..13L -> 2
                else -> 1
            }
            val total = values.sumOf { weight(it) }
            val candidate = if (setting.tolerance == 0) {
                values.groupBy { it.value }.maxByOrNull { (_, rows) -> rows.sumOf { weight(it) } }!!.key
            } else {
                var cumulative = 0
                values.first { cumulative += weight(it); cumulative * 2 > total }.value
            }
            val agreeing = values.filter { abs(it.value - candidate) <= setting.tolerance }
            val supported = agreeing.sumOf { weight(it) }
            if (agreeing.size < 3 || agreeing.size * 4 < values.size * 3 || supported * 4 < total * 3) null
            else SenseSuggestion(setting, candidate, agreeing.size, values.size, supported * 100 / total)
        }

    // An approval is scoped to an exact setting, value and local daypart.
    fun adaptiveValues(mode: SenseMode, paused: Boolean, proposals: List<SenseSuggestion>, approved: Map<SenseSetting, Int>): Map<String, Int> =
        if (mode != SenseMode.ADAPT || paused) emptyMap()
        else proposals.filter { approved[it.setting] == it.value && it.value in it.setting.min..it.setting.max }
            .associate { it.setting.key to it.value }

    fun sessions(rows: List<SenseSession>, day: Long): List<SenseSession> =
        rows.filter { it.day in (day - WINDOW_DAYS + 1)..day && it.seconds in 60..86400 }.takeLast(120)
}

/** Device-local, opt-in. Pace separately consents to local book IDs. No book text, account or network. */
internal class GoblinSense(context: Context) {
    private val store = context.getSharedPreferences("goblin_sense_local_v1", Context.MODE_PRIVATE)
    val enabled: Boolean get() = token() != null
    fun token(): String? = store.getString("token", null)
    val mode: SenseMode get() = if (!enabled) SenseMode.OBSERVE else
        SenseMode.entries.firstOrNull { it.name == store.getString("mode", null) } ?: SenseMode.SUGGEST
    val paused: Boolean get() = enabled && store.getBoolean("paused", false)
    fun setMode(mode: SenseMode) { if (enabled) store.edit().putString("mode", mode.name).apply() }
    fun setPaused(value: Boolean) { if (enabled) store.edit().putBoolean("paused", value).apply() }
    private fun approvalKey(setting: SenseSetting, period: SensePeriod) = "approval:${period.name}:${setting.name}"
    fun approved(setting: SenseSetting, period: SensePeriod = period()): Int? =
        store.getInt(approvalKey(setting, period), -1).takeIf { enabled && it in setting.min..setting.max }
    fun approve(proposal: SenseSuggestion, period: SensePeriod) {
        if (enabled && period == period() && suggestions().any { it.setting == proposal.setting && it.value == proposal.value })
            store.edit().putInt(approvalKey(proposal.setting, period), proposal.value).apply()
    }
    fun revoke(key: String, period: SensePeriod) {
        val setting = SenseSetting.entries.firstOrNull { it.key == key } ?: return
        store.edit().remove(approvalKey(setting, period)).apply()
    }
    fun adaptiveValues(period: SensePeriod): Map<String, Int> =
        if (!enabled) emptyMap() else GoblinSenseRules.adaptiveValues(mode, paused,
            GoblinSenseRules.suggestions(samples(), period, day()),
            SenseSetting.entries.mapNotNull { setting -> approved(setting, period)?.let { setting to it } }.toMap())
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
    val memoryEnabled: Boolean get() = enabled && store.getBoolean("memoryEnabled", false)
    val memoryPrompt: Boolean get() = memoryEnabled && store.getBoolean("memoryPrompt", true)
    fun memoryToken(): String? = if (memoryEnabled) store.getString("memoryToken", null) else null
    fun setMemoryEnabled(value: Boolean) {
        if (!enabled) return
        val edit = store.edit().putBoolean("memoryEnabled", value)
        if (!value) edit.remove("memoryRows").remove("memoryToken").remove("memoryPrompt")
        else if (!memoryEnabled) edit.putString("memoryToken", UUID.randomUUID().toString())
        edit.apply()
    }
    fun setMemoryPrompt(value: Boolean) { if (memoryEnabled) store.edit().putBoolean("memoryPrompt", value).apply() }
    private fun memoryRows(now: Long): List<MemoryCheckpoint> = if (!memoryEnabled) emptyList() else
        MemoryRules.valid(read("memoryRows").mapNotNull { row ->
            runCatching { MemoryCheckpoint(row.getString("book"), row.getLong("at"), row.getString("anchorHash")) }.getOrNull()
        }, now)
    fun memoryAbsence(book: String, raw: String, now: Long = System.currentTimeMillis()): Long? =
        MemoryRules.absence(memoryRows(now).lastOrNull { it.book == book }, book, raw, now)
    fun recordMemory(token: String?, book: String, raw: String, now: Long = System.currentTimeMillis()) {
        if (token == null || token != memoryToken()) return
        val rows = MemoryRules.valid(memoryRows(now) + MemoryCheckpoint(book, now, MemoryRules.hash(raw)), now)
        val array = JSONArray()
        rows.forEach { array.put(JSONObject().put("book", it.book).put("at", it.at).put("anchorHash", it.anchorHash)) }
        store.edit().putString("memoryRows", array.toString()).apply()
    }

    val environmentEnabled: Boolean get() = enabled && store.getBoolean("environmentEnabled", false)
    fun setEnvironmentEnabled(value: Boolean) {
        if (!enabled) return
        val edit = store.edit().putBoolean("environmentEnabled", value)
        if (!value) {
            edit.remove("environmentRows")
            store.all.keys.filter { it.startsWith("environmentApproval:") }.forEach { edit.remove(it) }
        }
        edit.apply()
    }
    private fun environmentRows(): List<EnvironmentSample> = if (!environmentEnabled) emptyList() else
        EnvironmentRules.valid(read("environmentRows").mapNotNull { row ->
            runCatching { EnvironmentSample(EnvironmentSetting.valueOf(row.getString("setting")),
                LightBand.valueOf(row.getString("band")), SensePeriod.valueOf(row.getString("period")),
                row.getLong("day"), row.getInt("value")) }.getOrNull()
        }, day())
    private fun envApprovalKey(setting: EnvironmentSetting, band: LightBand, period: SensePeriod) =
        "environmentApproval:${setting.name}:${band.name}:${period.name}"
    fun environmentApproved(setting: EnvironmentSetting, band: LightBand, period: SensePeriod): Int? =
        store.getInt(envApprovalKey(setting, band, period), -1)
            .takeIf { environmentEnabled && setting.automatic && it in setting.min..setting.max }
    fun environmentSuggestions(band: LightBand, period: SensePeriod = period()): List<EnvironmentSuggestion> =
        if (environmentEnabled) EnvironmentRules.suggestions(environmentRows(), band, period, day()) else emptyList()
    fun approveEnvironment(proposal: EnvironmentSuggestion) {
        if (environmentEnabled && proposal.setting.automatic &&
            environmentSuggestions(proposal.band, proposal.period).any { it.setting == proposal.setting && it.value == proposal.value })
            store.edit().putInt(envApprovalKey(proposal.setting, proposal.band, proposal.period), proposal.value).apply()
    }
    fun revokeEnvironment(setting: EnvironmentSetting, band: LightBand, period: SensePeriod) {
        store.edit().remove(envApprovalKey(setting, band, period)).apply()
    }
    private fun saveEnvironmentRows(rows: List<EnvironmentSample>, edit: android.content.SharedPreferences.Editor) {
        val array = JSONArray()
        EnvironmentRules.valid(rows, day()).forEach {
            array.put(JSONObject().put("setting", it.setting.name).put("band", it.band.name)
                .put("period", it.period.name).put("day", it.day).put("value", it.value))
        }
        edit.putString("environmentRows", array.toString())
    }
    fun observeEnvironment(key: String, value: Int, band: LightBand?) {
        if (!environmentEnabled || band == null) return
        val setting = EnvironmentSetting.entries.firstOrNull { it.key == key } ?: return
        if (value !in setting.min..setting.max) return
        val period = period()
        val edit = store.edit()
        if (environmentApproved(setting, band, period)?.let { it != value } == true)
            edit.remove(envApprovalKey(setting, band, period))
        saveEnvironmentRows(environmentRows() + EnvironmentSample(setting, band, period, day(), value), edit)
        edit.apply()
    }
    fun forgetEnvironmentBrightness() {
        if (!environmentEnabled) return
        val edit = store.edit()
        saveEnvironmentRows(environmentRows().filter { it.setting != EnvironmentSetting.BRIGHTNESS }, edit)
        LightBand.entries.forEach { band -> SensePeriod.entries.forEach { period ->
            edit.remove(envApprovalKey(EnvironmentSetting.BRIGHTNESS, band, period))
        } }
        edit.apply()
    }
    fun environmentTarget(band: LightBand, midnight: Boolean, manual: Boolean): Int? {
        val period = period()
        val setting = if (midnight) EnvironmentSetting.MIDNIGHT_BRIGHTNESS else EnvironmentSetting.BRIGHTNESS
        return EnvironmentRules.target(mode, paused, manual, midnight, environmentSuggestions(band, period),
            environmentApproved(setting, band, period))
    }

    // Pace requires separate consent: unlike appearance habits, it stores local book IDs.
    val paceEnabled: Boolean get() = enabled && store.getBoolean("paceEnabled", false)
    val paceFooter: Boolean get() = paceEnabled && store.getBoolean("paceFooter", true)
    fun setPaceEnabled(value: Boolean) {
        if (!enabled) return
        val edit = store.edit().putBoolean("paceEnabled", value)
        if (!value) edit.remove("paceRows").remove("paceFooter").remove("paceToken")
        else if (!paceEnabled) edit.putString("paceToken", UUID.randomUUID().toString())
        edit.apply()
    }
    fun setPaceFooter(value: Boolean) { if (paceEnabled) store.edit().putBoolean("paceFooter", value).apply() }
    fun paceToken(): String? = if (paceEnabled) store.getString("paceToken", null) else null
    private fun paceRows(): List<PaceSample> = if (!paceEnabled) emptyList() else PaceRules.valid(read("paceRows").mapNotNull { row ->
        runCatching { PaceSample(row.getString("book"), row.getLong("day"), row.getInt("words"), row.getLong("millis")) }.getOrNull()
    }, day())
    fun paceRate(book: String): PaceRate? = PaceRules.rate(paceRows(), book, day())
    fun recordPace(token: String?, book: String, interval: PaceInterval) {
        if (token == null || token != paceToken()) return
        val rows = PaceRules.valid(paceRows() + PaceSample(book, day(), interval.words, interval.millis), day())
        val array = JSONArray()
        rows.forEach { array.put(JSONObject().put("book", it.book).put("day", it.day).put("words", it.words).put("millis", it.millis)) }
        store.edit().putString("paceRows", array.toString()).apply()
    }
    private fun samples(): List<SenseSample> = read("samples").mapNotNull { row ->
        runCatching { SenseSample(SenseSetting.valueOf(row.getString("setting")), SensePeriod.valueOf(row.getString("period")), row.getLong("day"), row.getInt("value")) }.getOrNull()
    }
    fun observe(key: String, value: Int) {
        if (!enabled) return
        val setting = SenseSetting.entries.firstOrNull { it.key == key } ?: return
        if (value !in setting.min..setting.max) return
        val currentPeriod = period()
        if (approved(setting, currentPeriod)?.let { it != value } == true) revoke(key, currentPeriod)
        val today = day()
        val rows = GoblinSenseRules.samples(samples() + SenseSample(setting, currentPeriod, today, value), today)
        val array = JSONArray()
        rows.forEach { array.put(JSONObject().put("setting", it.setting.name).put("period", it.period.name).put("day", it.day).put("value", it.value)) }
        store.edit().putString("samples", array.toString()).apply()
    }
    fun forgetBrightness() {
        if (!enabled) return
        val array = JSONArray()
        read("samples").filter { it.optString("setting") != SenseSetting.BRIGHTNESS.name }.forEach { array.put(it) }
        val edit = store.edit().putString("samples", array.toString())
        SensePeriod.entries.forEach { edit.remove(approvalKey(SenseSetting.BRIGHTNESS, it)) }
        edit.apply()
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
