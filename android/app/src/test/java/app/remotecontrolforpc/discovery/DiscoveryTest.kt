package app.remotecontrolforpc.discovery

import app.remotecontrolforpc.data.SavedPc
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Test

class DiscoveryTest {
    private fun txt(vararg pairs: Pair<String, String>) = pairs.associate { (k, v) -> k to v.toByteArray() as ByteArray? }
    private val fp = "0123456789abcdef"

    @Test fun `reads a valid announcement`() {
        val pc = Discovery.fromTxt("RemoteControlForPc-DESK", "192.168.1.24", 47800, txt("v" to "1", "name" to "DESK", "fp" to fp))
        assertEquals(DiscoveredPc("DESK", "192.168.1.24", 47800, fp), pc)
    }

    @Test fun `falls back to the instance name when the name record is missing`() {
        val pc = Discovery.fromTxt("RemoteControlForPc-DESK", "10.0.0.5", 47800, txt("v" to "1", "fp" to fp))
        assertEquals("RemoteControlForPc-DESK", pc!!.name)
    }

    @Test fun `ignores other protocol versions and malformed records`() {
        assertNull(Discovery.fromTxt("x", "h", 47800, txt("v" to "2", "fp" to fp)))
        assertNull(Discovery.fromTxt("x", "h", 47800, txt("fp" to fp)))
        assertNull(Discovery.fromTxt("x", "h", 47800, txt("v" to "1")))
        assertNull(Discovery.fromTxt("x", "h", 47800, txt("v" to "1", "fp" to "nothex!!nothex!!")))
        assertNull(Discovery.fromTxt("x", "h", 47800, txt("v" to "1", "fp" to "abc")))
        assertNull(Discovery.fromTxt("x", "h", 0, txt("v" to "1", "fp" to fp)))
    }

    @Test fun `long names are shortened`() {
        val pc = Discovery.fromTxt("x", "h", 47800, txt("v" to "1", "name" to "N".repeat(200), "fp" to fp))
        assertEquals(60, pc!!.name.length)
    }

    @Test fun `matches a saved PC by fingerprint even when the address changed`() {
        val saved = listOf(
            SavedPc("ff".repeat(32), "Other", "192.168.1.9", 47800, "00"),
            SavedPc(fp + "0".repeat(48), "Desk", "192.168.1.24", 47800, "00"),
        )
        val found = DiscoveredPc("Desk", "192.168.1.77", 47800, fp)
        assertEquals("Desk", Discovery.matchSaved(found, saved)!!.name)
        assertNotNull(Discovery.matchSaved(found.copy(fingerprintPrefix = fp.uppercase()), saved))
        assertNull(Discovery.matchSaved(found.copy(fingerprintPrefix = "1111111111111111"), saved))
    }
}
