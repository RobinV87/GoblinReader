package online.goblin.reader

import org.junit.Assert.*
import org.junit.Test

class GoblinVisionRulesTest {
    private fun grid(gutter: Int): IntArray = IntArray(100*100) { i ->
        val x = i%100; val y = i/100
        if (x in 48..51 || y in 48..51) gutter else 100 + (x+y)%90
    }

    @Test fun clearGuttersSplitRowsAndColumnsInReadingOrder() {
        val ltr = GoblinVisionRules.detect(100,100,grid(255),false)
        assertEquals(4,ltr.size)
        assertTrue(ltr[0].left < ltr[1].left)
        assertTrue(ltr[1].top < ltr[2].top)
        val rtl = GoblinVisionRules.detect(100,100,grid(255),true)
        assertEquals(listOf(ltr[1],ltr[0],ltr[3],ltr[2]),rtl)
        assertEquals(4,GoblinVisionRules.detect(100,100,grid(0),false).size)
    }

    @Test fun borderlessAndBlankPagesFallBack() {
        assertTrue(GoblinVisionRules.detect(100,100,IntArray(10000){120},false).isEmpty())
        assertTrue(GoblinVisionRules.detect(100,100,IntArray(10000){255},false).isEmpty())
    }

    @Test fun focusFitsPanelAndRespectsZoomCap() {
        val f = GoblinVisionRules.focus(VisionPanel(0f,0f,.5f,.5f),100f,100f,100f,100f)
        assertTrue(f.zoom in 1.8f..2f)
        assertTrue(f.x > 0 && f.y > 0)
        assertEquals(5f,GoblinVisionRules.focus(VisionPanel(0f,0f,.01f,.01f),100f,100f,100f,100f).zoom,.001f)
    }
}
