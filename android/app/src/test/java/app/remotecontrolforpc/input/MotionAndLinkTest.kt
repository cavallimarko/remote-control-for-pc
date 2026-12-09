package app.remotecontrolforpc.input

import app.remotecontrolforpc.net.PairingLink
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Test

class MotionAndLinkTest {
    @Test fun `slow movement is not lost to rounding`() {
        val m = MotionAccumulator()
        repeat(20) { m.addMove(0.1f, 0f) }         // 20 x 0.1 px = 2 px = 32 sixteenths
        var total = 0
        repeat(5) { total += m.drain()?.moveX ?: 0 }
        assertEquals(32.0, total.toDouble(), 1.0)
    }

    @Test fun `drain returns null when nothing is pending`() {
        assertNull(MotionAccumulator().drain())
    }

    @Test fun `remainder carries over to the next batch`() {
        val m = MotionAccumulator()
        m.addMove(0.09f, 0f)                       // 1.44 sixteenths
        assertEquals(1, m.drain()!!.moveX)
        m.addMove(0.09f, 0f)                       // 0.44 left + 1.44 = 1.88
        assertEquals(1, m.drain()!!.moveX)
        m.addMove(0.09f, 0f)                       // 0.88 left + 1.44 = 2.32
        assertEquals(2, m.drain()!!.moveX)
    }

    @Test fun `huge movement is clamped to 16 bits and the rest is sent later`() {
        val m = MotionAccumulator()
        m.addMove(5000f, 0f)                       // 80000 sixteenths
        assertEquals(32767, m.drain()!!.moveX)
        assertEquals(32767, m.drain()!!.moveX)
        assertEquals(80000 - 2 * 32767, m.drain()!!.moveX)
    }

    @Test fun `scroll accumulates separately`() {
        val m = MotionAccumulator()
        m.addScroll(0f, 30.6f)
        val d = m.drain()!!
        assertEquals(30, d.scrollV)
        assertEquals(0, d.moveX)
    }

    @Test fun `clear drops pending motion`() {
        val m = MotionAccumulator()
        m.addMove(10f, 10f); m.clear()
        assertNull(m.drain())
    }

    private val fp = "ab".repeat(32)

    @Test fun `valid pairing link`() {
        val link = PairingLink.parse("pcremote://192.168.1.24:47800?fp=$fp&t=abcdefghijklmnopqrstuv")
        assertNotNull(link)
        assertEquals("192.168.1.24", link!!.host)
        assertEquals(47800, link.port)
        assertEquals(fp, link.fingerprint)
        assertEquals("abcdefghijklmnopqrstuv", link.token)
    }

    @Test fun `uppercase fingerprint is normalised`() {
        assertEquals(fp, PairingLink.parse("pcremote://pc.local:1?fp=${fp.uppercase()}&t=abcdefghijklmnopqrstuv")!!.fingerprint)
    }

    @Test fun `malformed links are rejected`() {
        val good = "pcremote://192.168.1.24:47800?fp=$fp&t=abcdefghijklmnopqrstuv"
        assertNotNull(PairingLink.parse(good))
        listOf(
            "http://192.168.1.24:47800?fp=$fp&t=abcdefghijklmnopqrstuv",
            "pcremote://192.168.1.24?fp=$fp&t=abcdefghijklmnopqrstuv",                       // no port
            "pcremote://192.168.1.24:99999?fp=$fp&t=abcdefghijklmnopqrstuv",                 // bad port
            "pcremote://192.168.1.24:47800?fp=abc&t=abcdefghijklmnopqrstuv",                 // short fingerprint
            "pcremote://192.168.1.24:47800?fp=$fp",                                          // no token
            "pcremote://192.168.1.24:47800?fp=$fp&t=short",                                  // short token
            "pcremote://bad host:47800?fp=$fp&t=abcdefghijklmnopqrstuv",                     // space in host
            "pcremote://evil.com/x@y:47800?fp=$fp&t=abcdefghijklmnopqrstuv",                 // path trickery
            "",
        ).forEach { assertNull(it, PairingLink.parse(it)) }
    }
}
