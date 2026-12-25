package online.goblin.reader

import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test

class ReleaseVersionTest {
    private fun version(value: String) = requireNotNull(ReleaseVersion.parse(value))

    private fun release(tag: String, draft: Boolean = false, prerelease: Boolean = true, complete: Boolean = true) =
        JSONObject().put("tag_name", tag).put("draft", draft).put("prerelease", prerelease)
            .put("assets", JSONArray().put(JSONObject().put("name", "GoblinReader.apk")).apply {
                if (complete) put(JSONObject().put("name", "GoblinReader.apk.sha256"))
            })

    @Test fun stageTransitionsOutrankEarlierSequenceNumbers() {
        assertTrue(version("0.1.0-beta.1") > version("0.1.0-alpha.65"))
        assertTrue(version("v0.1.0-rc.1") > version("0.1.0-beta.99"))
        assertTrue(version("0.1.0") > version("0.1.0-rc.99"))
        assertTrue(version("0.1.0-beta.10") > version("0.1.0-beta.2"))
        assertTrue(version("1.0.0") > version("0.99.99"))
        assertNull(ReleaseVersion.parse("nightly-2026"))
        assertNull(ReleaseVersion.parse("0.1.0-beta.9999999999999"))
    }

    @Test fun selectsNewestCompletePublishedCandidateRegardlessOfApiOrder() {
        val beta = release("v0.1.0-beta.1")
        val list = JSONArray().put(release("v0.1.0-beta.3", draft = true))
            .put(release("v0.1.0-alpha.65", prerelease = false))
            .put(release("v0.1.0-beta.2", complete = false)).put(beta)
        assertEquals(beta, ReleaseVersion.selectNewer("0.1.0-alpha.65", list))
        assertNull(ReleaseVersion.selectNewer("0.1.0-beta.1", list))
    }

    @Test fun stableInstallNeverSilentlyJoinsTestingChannel() {
        val stable = release("v1.0.1", prerelease = false)
        val candidates = JSONArray().put(release("v1.1.0-beta.1"))
            .put(release("v1.2.0-alpha.1", prerelease = false)).put(stable)
        assertEquals(stable, ReleaseVersion.selectNewer("1.0.0", candidates))
        assertNull(ReleaseVersion.selectNewer("1.0.1", candidates))
        assertEquals("v1.2.0-alpha.1", ReleaseVersion.selectNewer("1.0.0-rc.1", candidates)?.getString("tag_name"))
    }
}
