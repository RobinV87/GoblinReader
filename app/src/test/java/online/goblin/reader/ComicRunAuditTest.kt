package online.goblin.reader

import com.goblinengine.comic.ComicMetadata
import com.goblinengine.comic.ComicReadingSession
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test
import java.io.File
import java.security.MessageDigest
import java.util.UUID

class ComicRunAuditTest {
    private val a = "a".repeat(64)
    private val b = "b".repeat(64)
    private val slot = ComicRunSlot(UUID.randomUUID().toString(), "Issue", a, ComicRunRemote(1,b))
    private val run = ComicRun(UUID.randomUUID().toString(), "Event", listOf(slot), 1)

    @Test fun dualSourceCompletionDoesNotDependOnGlobalLink() {
        val done = setOf("remote:$b")
        assertTrue(slot.isComplete(done))
        assertTrue(slot.isComplete(setOf("local:$a")))
        assertFalse(slot.isComplete(emptySet()))
        assertNull(ComicRunNavigation.resume(run,done))
        val rows = ComicDenRules.rows(ComicRunState(listOf(run)), emptySet(), done, emptySet()) { false }
        assertEquals(1,rows.single().completed)
    }

    @Test fun fallbackEstimateUsesOnlyTheSelectedEdition() {
        val local = ComicBackupEdition(ComicEventIdentity.edition(a,false,24),a,false,ComicMetadata())
        val remote = ComicBackupEdition(ComicEventIdentity.edition(b,true,30),b,true,ComicMetadata())
        fun event(e: ComicBackupEdition,pages: List<Int>) =
            ComicBackupEvent(ComicReadingSession(UUID.randomUUID().toString(),e.edition,10,20,5,pages,false),false)
        val index = ComicRunEstimateIndex.build(ComicHistorySnapshot(listOf(local,remote),
            listOf(event(local,listOf(0,1,2)),event(remote,listOf(0,1))),emptyList()))
        assertEquals(21L,index.estimate(run,mapOf(a to 24)).remainingKnownPages)
        assertEquals(28L,index.estimate(run,emptyMap()).remainingKnownPages)
    }

    @Test fun malformedExtraFieldsRejectedAndLargeValidStateRoundTrips() {
        val raw = JSONObject(ComicRunRules.encode(ComicRunState(listOf(run))))
        raw.getJSONArray("runs").getJSONObject(0).getJSONArray("slots").getJSONObject(0)
            .getJSONObject("remote").put("url","https://example.invalid")
        assertTrue(runCatching { ComicRunRules.decode(raw.toString()) }.isFailure)
        val large = ComicRunState((0 until 10).map { r ->
            ComicRun(UUID.randomUUID().toString(),"Run $r",(0 until 500).map { i ->
                val key = (r * 500 + i).toString(16).padStart(64,'0')
                ComicRunSlot(UUID.randomUUID().toString(),"Issue $i",key,ComicRunRemote(i+1,key))
            },1)
        })
        assertEquals(large,ComicRunRules.decode(ComicRunRules.encode(large)))
    }

    @Test fun contentAddressedReuseRejectsSameLengthCorruption() {
        val folder = java.nio.file.Files.createTempDirectory("run-checksum-").toFile()
        try {
            val bytes = byteArrayOf(1,2,3)
            val hash = MessageDigest.getInstance("SHA-256").digest(bytes).joinToString("") { "%02x".format(it) }
            val file = File(folder,"$hash.cbz")
            file.writeBytes(bytes)
            ComicRunDownloads.verifyLocal(file,3)
            file.writeBytes(byteArrayOf(3,2,1))
            assertTrue(runCatching { ComicRunDownloads.verifyLocal(file,3) }.isFailure)
        } finally { folder.deleteRecursively() }
    }
}
