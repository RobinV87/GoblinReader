package online.goblin.reader
import org.junit.Assert.*
import org.junit.Test
class WidgetRulesTest {
    @Test fun validLocalId() { assertTrue(WidgetRules.validId("a".repeat(64))); assertFalse(WidgetRules.validId("../book")); assertFalse(WidgetRules.validId(null)) }
    @Test fun epubProgress() { assertEquals(34, WidgetRules.epubPercent("""{"locations":{"totalProgression":0.34}}""")); assertNull(WidgetRules.epubPercent("""{"locations":{"totalProgression":1.5}}""")); assertNull(WidgetRules.epubPercent("bad")); assertNull(WidgetRules.epubPercent(null)) }
    @Test fun comicProgress() { assertEquals(25, WidgetRules.comicPercent(0,4)); assertEquals(100, WidgetRules.comicPercent(3,4)); assertNull(WidgetRules.comicPercent(4,4)); assertNull(WidgetRules.comicPercent(0,0)) }
    @Test fun sizing() { assertTrue(WidgetRules.compact(120)); assertFalse(WidgetRules.compact(260)); assertFalse(WidgetRules.compact(0)) }
}
