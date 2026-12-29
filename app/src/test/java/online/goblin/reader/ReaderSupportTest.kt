package online.goblin.reader

import org.junit.Assert.*
import org.junit.Test
import java.net.URI

class ReaderSupportTest {
    @Test fun donationUsesFixedHttpsPayPalDestination() {
        val uri = URI(READER_SUPPORT_URL)
        assertEquals("https", uri.scheme)
        assertEquals("www.paypal.com", uri.host)
        assertEquals("/donate/", uri.path)
        assertEquals(-1, uri.port)
        assertNull(uri.userInfo)
        assertNull(uri.fragment)
        assertTrue(uri.rawQuery.startsWith("business="))
        assertTrue(uri.rawQuery.endsWith("&item_name=GoblinReader%20coffee%20tip"))
    }
}
