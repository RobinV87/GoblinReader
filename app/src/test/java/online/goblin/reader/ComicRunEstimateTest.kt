package online.goblin.reader

import com.goblinengine.comic.ComicMetadata
import com.goblinengine.comic.ComicReadingSession
import org.junit.Assert.*
import org.junit.Test
import java.util.UUID

class ComicRunEstimateTest {
    private val a = "a".repeat(64)
    private val b = "b".repeat(64)
    private val c = "c".repeat(64)
    private val d = "d".repeat(64)
    private fun edition(source: String, remote: Boolean, count: Int) =
        ComicBackupEdition(ComicEventIdentity.edition(source, remote, count), source, remote, ComicMetadata())
    private fun event(e: ComicBackupEdition, pages: List<Int>, complete: Boolean = false) =
        ComicBackupEvent(ComicReadingSession(UUID.randomUUID().toString(), e.edition, 10,20,5,pages,complete), complete)

    @Test fun knownCountsCoverageRereadsAndUnknownSlotsStaySeparate() {
        val local = edition(a,false,24)
        val remote = edition(b,true,30)
        val done = edition(c,false,2)
        val snapshot = ComicHistorySnapshot(listOf(local,remote,done),
            listOf(event(local,listOf(0,1,2)),event(local,listOf(1,2,3)),event(remote,listOf(0,1)),event(done,listOf(0,1),true)),
            emptyList())
        val run = ComicRun("run","Event",listOf(
            ComicRunSlot("a","One",a), ComicRunSlot("b","Two",remote=ComicRunRemote(2,b)),
            ComicRunSlot("c","Three",c), ComicRunSlot("d","Four",d), ComicRunSlot("e","Missing")))
        val index = ComicRunEstimateIndex.build(snapshot)
        val result = index.estimate(run,mapOf(a to 24,d to 40))
        assertEquals(88L,result.remainingKnownPages)
        assertEquals(3,result.knownIncompleteSlots)
        assertEquals(1,result.unknownIncompleteSlots)
        assertEquals(1,result.historicalCountSlots)
    }

    @Test fun changedAndAmbiguousEditionsNeverPoolCoverage() {
        val local = edition(a,false,24)
        val remoteOld = edition(b,true,20)
        val remoteNew = edition(b,true,30)
        val snapshot = ComicHistorySnapshot(listOf(local,remoteOld,remoteNew),
            listOf(event(local,listOf(0,1)),event(remoteOld,listOf(0)),event(remoteNew,listOf(1))),emptyList())
        val run = ComicRun("run","Event",listOf(ComicRunSlot("a","One",a),
            ComicRunSlot("b","Two",remote=ComicRunRemote(2,b))))
        val result = ComicRunEstimateIndex.build(snapshot).estimate(run,mapOf(a to 26))
        assertEquals(26L,result.remainingKnownPages)
        assertEquals(1,result.unknownIncompleteSlots)
        assertEquals(0,result.historicalCountSlots)
    }

    @Test fun linkedCompletionRequiresNoAdditionalPages() {
        val local = edition(a,false,2)
        val snapshot = ComicHistorySnapshot(listOf(local),listOf(event(local,listOf(0,1),true)),
            listOf(ComicBackupLink(b,a,1)))
        val run = ComicRun("run","Event",listOf(ComicRunSlot("b","Online",remote=ComicRunRemote(2,b))))
        val result = ComicRunEstimateIndex.build(snapshot).estimate(run,emptyMap())
        assertEquals(0L,result.remainingKnownPages)
        assertEquals(0,result.unknownIncompleteSlots)
    }
}
