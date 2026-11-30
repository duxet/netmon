package io.github.duxet.netmon.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class ServerAddressTest {
    private fun parsed(input: String) = parseServerAddress(input)?.toString()

    @Test
    fun `an address without a scheme is plain HTTP on netmon's port`() {
        assertEquals("http://192.168.1.1:2137/", parsed("192.168.1.1"))
        assertEquals("http://router.lan:2137/", parsed(" router.lan "))
    }

    @Test
    fun `a port given without a scheme is kept`() {
        assertEquals("http://router.lan:8080/", parsed("router.lan:8080"))
        assertEquals(80, parseServerAddress("[fd00::1]:80")?.port)
        assertEquals("http://[fd00::1]:8080/", parsed("[fd00::1]:8080"))
        assertEquals("http://[fd00::1]:2137/", parsed("[fd00::1]"))
    }

    @Test
    fun `with a scheme the scheme's port is used, as behind a reverse proxy`() {
        assertEquals("https://netmon.example.com/", parsed("https://netmon.example.com"))
        assertEquals("http://netmon.example.com/", parsed("http://netmon.example.com/"))
        assertEquals("https://example.com:8443/", parsed("https://example.com:8443"))
    }

    @Test
    fun `paths end with a slash, and queries and fragments are dropped`() {
        assertEquals("https://example.com/netmon/", parsed("https://example.com/netmon?x=1#top"))
        assertEquals("http://nas.lan:2137/netmon/", parsed("nas.lan/netmon/"))
    }

    @Test
    fun `nonsense is no address`() {
        assertNull(parsed(""))
        assertNull(parsed("   "))
        assertNull(parsed("not an address"))
        assertNull(parsed("ftp://example.com"))
    }
}
