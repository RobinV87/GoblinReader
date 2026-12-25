package online.goblin.reader

import org.json.JSONArray
import org.json.JSONObject

/** Only official release tag grammar is accepted. A higher stage wins over
 * every sequence number in a lower stage at the same semantic version. */
internal data class ReleaseVersion(
    val major: Int, val minor: Int, val patch: Int, val stage: Int, val sequence: Int,
) : Comparable<ReleaseVersion> {
    override fun compareTo(other: ReleaseVersion): Int = compareValuesBy(this, other,
        { it.major }, { it.minor }, { it.patch }, { it.stage }, { it.sequence })

    companion object {
        private val grammar = Regex("v?(0|[1-9][0-9]*)\\.(0|[1-9][0-9]*)\\.(0|[1-9][0-9]*)(?:-(alpha|beta|rc)\\.(0|[1-9][0-9]*))?")
        fun parse(value: String): ReleaseVersion? {
            val groups = grammar.matchEntire(value)?.groupValues ?: return null
            val major = groups[1].toIntOrNull() ?: return null
            val minor = groups[2].toIntOrNull() ?: return null
            val patch = groups[3].toIntOrNull() ?: return null
            val stage = when (groups[4]) { "alpha" -> 0; "beta" -> 1; "rc" -> 2; else -> 3 }
            val sequence = if (stage == 3) 0 else groups[5].toIntOrNull() ?: return null
            return ReleaseVersion(major, minor, patch, stage, sequence)
        }

        /** Existing alpha/beta/RC installs may receive testing releases.
         * Stable installs do not opt into future prereleases implicitly. */
        fun selectNewer(installed: String, releases: JSONArray): JSONObject? {
            val current = parse(installed) ?: return null
            return (0 until releases.length()).mapNotNull { i ->
                val row = releases.optJSONObject(i) ?: return@mapNotNull null
                if (row.optBoolean("draft", true)) return@mapNotNull null
                val version = parse(row.optString("tag_name")) ?: return@mapNotNull null
                if (current.stage == 3 && (version.stage != 3 || row.optBoolean("prerelease"))) return@mapNotNull null
                if (version <= current) return@mapNotNull null
                val assets = row.optJSONArray("assets") ?: return@mapNotNull null
                val names = (0 until assets.length()).mapNotNull { assets.optJSONObject(it)?.optString("name") }
                if (names.count { it == "GoblinReader.apk" } != 1 ||
                    names.count { it == "GoblinReader.apk.sha256" } != 1) return@mapNotNull null
                version to row
            }.maxByOrNull { it.first }?.second
        }
    }
}
