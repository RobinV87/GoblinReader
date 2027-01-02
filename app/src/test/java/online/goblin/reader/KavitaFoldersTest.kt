package online.goblin.reader

import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test

class KavitaFoldersTest {
    private fun chapter(id: Int, title: String, format: Int? = null) =
        JSONObject().put("id", id).put("title", title).put("pages", 24).put("pagesRead", 5)
            .apply { if (format != null) put("format", format) }

    @Test fun preservesVolumeFoldersAndServerOrder() {
        val volumes = JSONArray().put(JSONObject().put("id", 1).put("number", 2)
            .put("chapters", JSONArray().put(chapter(8, "Issue 10")).put(chapter(7, "Issue 2"))))
        val rows = KavitaFolders.volumes(volumes, 1)
        assertEquals(KavitaKind.VOLUME, rows.single().kind)
        assertEquals("Volume 2", rows.single().title)
        assertEquals(listOf(8, 7), rows.single().children.map { it.id })
        assertTrue(rows.single().children.all { it.streamable })
    }

    @Test fun looseIssuesAndSingleIssueVolumesAreDirectlyReadable() {
        val volumes = JSONArray().put(JSONObject().put("id", 2).put("number", -100000)
            .put("chapters", JSONArray().put(chapter(10, "Doom #1")).put(chapter(11, "Doom #2"))))
            .put(JSONObject().put("id", 3).put("number", 1)
                .put("chapters", JSONArray().put(chapter(12, "Doom #3"))))
        assertEquals(listOf(10, 11, 12), KavitaFolders.volumes(volumes, 1).map { it.id })
    }

    @Test fun nonComicFormatsKeepDownloadFlowAndIdsAreValidated() {
        val rows = KavitaFolders.rows(JSONArray().put(chapter(1, "Novel", 3))
            .put(chapter(1, "Duplicate")).put(chapter(-1, "Invalid"))
            .put(chapter(2, "Comic", 1)), KavitaKind.CHAPTER)
        assertEquals(listOf(1, 2), rows.map { it.id })
        assertFalse(rows[0].streamable)
        assertTrue(rows[1].streamable)
        assertTrue(rows[1].subtitle(true).contains("5 read"))
    }
}
