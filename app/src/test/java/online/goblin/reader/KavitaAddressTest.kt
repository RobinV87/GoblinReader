package online.goblin.reader
import org.junit.Test
import org.junit.Assert.*
class KavitaAddressTest {
 @Test fun privateAddresses() {
  listOf("192.168.1.9","10.0.0.1","172.16.0.1","172.31.255.255").forEach { assertTrue(it,isPrivateIpv4(it)) }
  listOf("8.8.8.8","172.32.0.1","172.15.0.1","192.168.1.256","192.168.01.9","example.com","127.0.0.1").forEach { assertFalse(it,isPrivateIpv4(it)) }
 }

 @Test fun httpsWorksWithoutApproval() {
  assertEquals("https://example.org", KavitaSecurity.validate("https://example.org/", null))
  KavitaClient("https://example.org")
 }
 @Test fun httpRequiresExplicitExactOrigin() {
  val local = "http://192.168.1.9:5000"
  val approval = KavitaSecurity.privateHttpOrigin(local)
  assertEquals(local, approval)
  assertThrows(IllegalArgumentException::class.java) { KavitaClient(local) }
  KavitaClient(local, approval)
  assertThrows(IllegalArgumentException::class.java) { KavitaClient("http://192.168.1.9:5001", approval) }
  assertThrows(IllegalArgumentException::class.java) { KavitaClient("http://192.168.1.10:5000", approval) }
  assertThrows(IllegalArgumentException::class.java) { KavitaClient("http://example.org", "http://example.org:80") }
  assertNull(KavitaSecurity.privateHttpOrigin("https://192.168.1.9:5000"))
 }
 @Test fun malformedOrCredentialBearingBaseUrlsFail() {
  listOf("https://user@example.org", "https://example.org?x=1", "https://example.org/#x",
    "https://example.org:0", "https://example.org:65536", "ftp://example.org").forEach {
    assertThrows(IllegalArgumentException::class.java) { KavitaClient(it) }
  }
 }
}
