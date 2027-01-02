package online.goblin.reader

import com.goblinengine.catalogue.*
import org.json.JSONArray
import org.junit.Assert.*
import org.junit.Test
import java.util.UUID

class KavitaReaderAtlasFeedTest {
    private fun header(page:Int,size:Int,total:Int) =
        """{"currentPage":$page,"itemsPerPage":$size,"totalItems":$total,"totalPages":${(total+size-1)/size}}"""
    @Test fun metadataFeedUsesPagedSeriesAndCompleteVolumeLists() {
        var seriesRequests=0
        var volumeRequests=0
        val transport=object: KavitaAtlasTransport {
            override fun libraries()=JSONArray("""[{"id":1},{"id":2}]""")
            override fun series(page:Int,size:Int):Pair<JSONArray,String> {
                seriesRequests++
                return JSONArray("""[{"id":3,"libraryId":1,"name":"Event","format":1},{"id":4,"libraryId":2,"name":"Books","format":3}]""") to header(page,size,2)
            }
            override fun volumes(seriesId:Int):JSONArray {
                volumeRequests++
                assertEquals(3,seriesId)
                return JSONArray("""[{"id":5,"chapters":[{"id":6,"volumeId":5,"title":"Issue #1","range":"1","pages":24}]}]""")
            }
        }
        val scope=AtlasScope(UUID.randomUUID().toString(),AtlasProvider.KAVITA)
        val result=KavitaAtlasIndex.scan(scope,KavitaReaderAtlasFeed(transport))
        assertEquals(1,seriesRequests)
        assertEquals(1,volumeRequests)
        assertEquals(6,result.routes.single().chapterId)
        assertEquals("Event",result.items.single().metadata.series)
        assertEquals(24,result.items.single().metadata.pageCount)
        assertTrue(result.items.single().capabilities.stream)
        assertNull(result.items.single().verifiedContentId)
    }
    @Test fun malformedOrTruncatedResponsesDoNotBecomeEmptyCatalogue() {
        assertTrue(runCatching { KavitaAtlasParsing.total(header(1,200,201),1,200,2) }.isFailure)
        assertTrue(runCatching { KavitaAtlasParsing.total("{}",1,200,0) }.isFailure)
        assertTrue(runCatching { KavitaAtlasParsing.chapters(JSONArray("""[{"id":1}]"""),1) }.isFailure)
        assertTrue(runCatching { KavitaAtlasParsing.chapters(JSONArray("""[{"id":1,"chapters":[{"id":2},{"id":2}]}]"""),1) }.isFailure)
    }
}
