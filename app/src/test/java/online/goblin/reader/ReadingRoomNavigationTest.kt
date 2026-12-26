package online.goblin.reader

import org.junit.Assert.assertEquals
import org.junit.Test

class ReadingRoomNavigationTest {
    @Test fun stableDestinationNames() {
        assertEquals("Reading room", roomTabTitle(0))
        assertEquals("Library", roomTabTitle(1))
        assertEquals("Settings", roomTabTitle(2))
        assertEquals("Sources", roomTabTitle(3))
    }
}
