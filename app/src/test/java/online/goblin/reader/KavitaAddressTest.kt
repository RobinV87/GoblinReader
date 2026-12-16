package online.goblin.reader
import org.junit.Test
import org.junit.Assert.*
class KavitaAddressTest {
 @Test fun privateAddresses() {
  listOf("192.168.1.9","10.0.0.1","172.16.0.1","172.31.255.255").forEach { assertTrue(it,isPrivateIpv4(it)) }
  listOf("8.8.8.8","172.32.0.1","172.15.0.1","192.168.1.256","192.168.01.9","example.com","127.0.0.1").forEach { assertFalse(it,isPrivateIpv4(it)) }
 }
}
