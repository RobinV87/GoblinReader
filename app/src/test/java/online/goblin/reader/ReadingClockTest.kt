package online.goblin.reader

import org.junit.Assert.assertEquals
import org.junit.Test

class ReadingClockTest {
    @Test fun normalReading() {
        val clock = ReadingClock()
        clock.begin(1000)
        assertEquals(180000L, clock.activity(181000))
        assertEquals(30000L, clock.finish(211000))
    }
    @Test fun idleAndResume() {
        val clock = ReadingClock()
        clock.begin(0)
        assertEquals(300000L, clock.activity(900000))
        assertEquals(60000L, clock.finish(1500000))
        clock.begin(2000000)
        assertEquals(1000L, clock.activity(2001000))
    }
}
