package online.goblin.reader

import org.junit.Assert.*
import org.junit.Test

class ComicZoomRulesTest {
    @Test fun migratesLegacyFitAndCyclesModes() {
        assertEquals("Width", ComicZoomRules.restoreFit(null, true))
        assertEquals("Page", ComicZoomRules.restoreFit("invalid", false))
        assertEquals("Height", ComicZoomRules.restoreFit("Height", true))
        assertEquals("Width", ComicZoomRules.nextFit("Page"))
        assertEquals("Height", ComicZoomRules.nextFit("Width"))
        assertEquals("Page", ComicZoomRules.nextFit("Height"))
    }

    @Test fun fitModesPreserveProportionsAndAllowOverflow() {
        assertEquals(300f to 600f, ComicZoomRules.fittedSize(1000f, 600f, .5f, "Page"))
        assertEquals(1000f to 2000f, ComicZoomRules.fittedSize(1000f, 600f, .5f, "Width"))
        assertEquals(1200f to 600f, ComicZoomRules.fittedSize(1000f, 600f, 2f, "Height"))
        assertEquals(0f to 0f, ComicZoomRules.fittedSize(1000f, 600f, Float.NaN, "Page"))
        assertEquals(1f, ComicZoomRules.canvasScale(1600f, 2000f), .001f)
        assertEquals(8190f, 100000f * ComicZoomRules.canvasScale(500f, 100000f), .01f)
    }

    @Test fun anchoredZoomPreservesImagePoint() {
        val focus = 130f
        val offset = -20f
        val initialScale = 1.5f
        val nextScale = 3f
        val source = (focus - offset) / initialScale
        val nextOffset = ComicZoomRules.anchoredOffset(offset, focus, initialScale, nextScale)
        assertEquals(focus, source * nextScale + nextOffset, .001f)
        assertEquals(offset, ComicZoomRules.anchoredOffset(nextOffset, focus, nextScale, initialScale), .001f)
    }

    @Test fun detailOnlyUpgradesEligibleSinglePagesAndKeepsPixelLimit() {
        assertEquals(3072, ComicZoomRules.detailSide(3072, 1, 1.5f, 48))
        assertEquals(3072, ComicZoomRules.detailSide(3072, 1, 2f, 16))
        assertEquals(2048, ComicZoomRules.detailSide(2048, 2, 3f, 48))
        assertEquals(4096, ComicZoomRules.detailSide(3072, 1, 2f, 32))
        assertEquals(1, ComicReadingRules.sample(1400, 4000, 4096))
        assertEquals(2, ComicReadingRules.sample(1400, 4000, 3072))
        assertEquals(2, ComicReadingRules.sample(4096, 4096, 4096))
    }
}
