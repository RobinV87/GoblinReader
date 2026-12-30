package online.goblin.reader

import org.json.JSONObject

/** Plan all metadata changes before writing any book or preference. Local
 * appearance and reading positions win; versioned user records merge by ID. */
internal object BackupPreferences {
    fun validLocator(raw: String): Boolean = runCatching {
        require(raw.length in 2..64000)
        val json = JSONObject(raw)
        val href = json.get("href") as String
        val type = json.get("type") as String
        require(href.isNotBlank() && href.length <= 4096 && type.isNotBlank() && type.length <= 256)
        val locations = json.optJSONObject("locations")
        if (json.has("locations")) require(locations != null)
        if (locations != null) {
            for (key in listOf("progression", "totalProgression")) if (locations.has(key)) {
                val n = locations.get(key)
                require(n is Number && n.toDouble().isFinite() && n.toDouble() in 0.0..1.0)
            }
            if (locations.has("position")) {
                val n = locations.get("position")
                require(n is Number && n.toDouble() == n.toInt().toDouble() && n.toInt() > 0)
            }
        }
        true
    }.getOrDefault(false)

    fun plan(local: Map<String, *>, values: JSONObject): Map<String, Any> {
        require(values.length() <= 150000) { "Too many backup preferences" }
        val changes = linkedMapOf<String, Any>()
        fun put(key: String, value: Any) { changes[key] = value }
        fun localString(key: String, default: String): String? =
            if (local.containsKey(key)) local[key] as String else default
        fun localLong(key: String, default: Long): Long =
            if (local.containsKey(key)) local[key] as Long else default
        for (key in values.keys()) {
            val value = values.get(key)
            if (key.matches(Regex("locator:[a-f0-9]{64}"))) {
                require(value is String && validLocator(value)) { "Invalid saved reading position" }
            }
            if (key == LibraryRules.KEY) {
                require(value is String) { "Invalid library organisation in backup" }
                put(key, LibraryRules.mergeBackup(localString(key, LibraryOrganisationStore.EMPTY) ?: LibraryOrganisationStore.EMPTY, value))
                continue
            }
            if (key.matches(Regex("library(Added|Read):[a-f0-9]{64}")) && value is Number) {
                val time = value.toLong()
                require(time >= 0 && value.toDouble().isFinite() && value.toDouble() == time.toDouble())
                val localTime = localLong(key, 0L)
                val merged = if (key.startsWith("libraryRead:")) maxOf(time, localTime) else if (!local.containsKey(key)) time else minOf(time, localTime)
                put(key, merged)
                continue
            }
            if (key == VocabularyRules.KEY) {
                require(value is String) { "Invalid vocabulary in backup" }
                put(key, VocabularyRules.mergeBackup(localString(key, "[]") ?: "[]", value))
                continue
            }
            if (PersonalCodexRules.isKey(key)) {
                require(value is String) { "Invalid personal Codex notes in backup" }
                put(key, PersonalCodexRules.mergeBackup(localString(key, "[]") ?: "[]", value))
                continue
            }
            if (ReaderMarks.isKey(key)) {
                require(value is String) { "Invalid notes in backup" }
                val merged = ReaderMarks.mergedBackup(localString(key, "[]") ?: "[]", value)
                put(key, merged)
                continue
            }
            if (local.containsKey(key)) continue
            when {
                key.matches(Regex("locator:[a-f0-9]{64}")) && value is String -> put(key, value)
                key.matches(Regex("comicTitle:[a-f0-9]{64}")) && value is String -> put(key, value)
                key.matches(Regex("comicPage:[a-f0-9]{64}")) && value is Int && value >= 0 -> put(key, value)
                key.matches(Regex("comicOptions:[a-f0-9]{64}:(rtl|width|cover|taps|swipes|smartNavigation|enhancedDetail|vision)")) && value is Boolean -> put(key, value)
                key.matches(Regex("comicOptions:[a-f0-9]{64}:fitMode")) && value is String && value in ComicZoomRules.fits -> put(key, value)
                key.matches(Regex("comicOptions:[a-f0-9]{64}:layout")) && value is String && value in ComicReadingRules.layouts -> put(key, value)
                key.matches(Regex("comicOptions:[a-f0-9]{64}:paper")) && value is String && value in ComicReadingRules.papers -> put(key, value)
                key.matches(Regex("comicOptions:[a-f0-9]{64}:contrast")) && value is Number && value.toDouble().isFinite() && value.toFloat() in 0.7f..1.4f -> put(key, value.toFloat())
                key.matches(Regex("comicOptions:[a-f0-9]{64}:brightness")) && value is Number && value.toDouble().isFinite() && (value.toFloat() == -1f || value.toFloat() in 0.05f..1f) -> put(key, value.toFloat())
                key.matches(Regex("comicOptions:[a-f0-9]{64}:marks")) && value is org.json.JSONArray && value.length() <= 10000 -> {
                    val marks = (0 until value.length()).mapNotNull { i -> value.optString(i).toIntOrNull()?.takeIf { it in 0..9999 }?.toString() }.toSet()
                    put(key, marks)
                }
                key == "last" && value is String && value.matches(Regex("[a-f0-9]{64}")) -> put(key, value)
                key == "two_pages" && value is Boolean -> put(key, value)
                key == "readerProgressMode" && value is Int && value in 0..2 -> put(key, value)
                key == "readerProgressFields" && value is Int && value in 0..7 -> put(key, value)
                key == "readerProgressRemaining" && value is Boolean -> put(key, value)
                key == "midnightPolicy" && value is String && MidnightPolicy.entries.any { it.name == value } -> put(key, value)
                key in setOf("midnightStart", "midnightEnd") && value is Int && value in 0..1439 -> put(key, value)
                key == "midnightBrightness" && value is Int && value in MidnightMode.MIN_BRIGHTNESS..100 -> put(key, value)
                key == "midnightInkColor" && value is Int && value in MidnightMode.inks.indices -> put(key, value)
                key == "midnightInk" && value is Int && value in 45..100 -> put(key, value)
                key == "midnightDim" && value is Int && value in 0..MidnightMode.MAX_DIM -> put(key, value)
                key == "libraryAscending" && value is Boolean -> put(key, value)
                key == "librarySort" && value is String && LibrarySort.entries.any { it.name == value } -> put(key, value)
                key == "libraryGroup" && value is String && LibraryGroup.entries.any { it.name == value } -> put(key, value)
                key == "libraryView" && value is String && LibraryView.entries.any { it.name == value } -> put(key, value)
                key == "libraryFilter" && value is String && LibraryFilter.entries.any { it.name == value } -> put(key, value)
                key == "libraryFormat" && value is String && LibraryFormat.entries.any { it.name == value } -> put(key, value)
                key.matches(Regex("dictionarySearchAll:[a-f0-9]{64}")) && value is Boolean -> put(key, value)
                key.matches(Regex("dictionaryLanguage:[a-f0-9]{64}")) && value is String && value in DictionaryCatalog.languages -> put(key, value)
                key.matches(Regex("editionPages:[a-f0-9]{64}")) && value is Int && ReaderPageProgress.validEditionCount(value) -> put(key, value)
                key == "theme" && value is Int && value in ReaderThemes.options.indices -> put(key, value)
                    key == "font" && value is Int && value in 0..2 -> put(key, value)
                    key == "zoom" && value is Int && value in 70..220 -> put(key, value)
                    key == "spacing" && value is Int && value in 110..200 -> put(key, value)
                    key == "margin" && value is Int && value in 8..48 -> put(key, value)
                    key == "paperBrightness" && value is Int && value in 1..100 -> put(key, value)
                    key in setOf("lexicon.source", "lexicon.target") && value is String && value.matches(Regex("[a-z]{2,3}")) -> put(key, value)
                    key.matches(Regex("[a-f0-9]{64}")) && value is Int && value in 0..10000 -> put(key, value)
            }
        }
        
        return changes
    }

    fun export(local: Map<String, *>): JSONObject = JSONObject().apply {
        local.forEach { (key, value) ->
            // Reader preferences only; connection credentials live separately.
            put(key, if (value is Set<*>) org.json.JSONArray(value.toList()) else value)
        }
    }
}
