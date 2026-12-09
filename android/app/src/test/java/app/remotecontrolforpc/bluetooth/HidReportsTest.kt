package app.remotecontrolforpc.bluetooth

import app.remotecontrolforpc.input.Keys
import app.remotecontrolforpc.protocol.KeyStroke
import app.remotecontrolforpc.protocol.MediaKey
import app.remotecontrolforpc.protocol.MouseButton
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class HidReportsTest {
    /** Walks the descriptor like a host would and totals the input bits declared for each report id. */
    private fun inputBitsPerReport(d: ByteArray): Map<Int, Int> {
        val bits = mutableMapOf<Int, Int>()
        var size = 0; var count = 0; var id = 0; var depth = 0
        var i = 0
        while (i < d.size) {
            val prefix = d[i].toInt() and 0xFF
            val len = when (prefix and 3) { 3 -> 4; else -> prefix and 3 }
            var value = 0
            for (k in 0 until len) value = value or ((d[i + 1 + k].toInt() and 0xFF) shl (8 * k))
            when (prefix and 0xFC) {
                0x74 -> size = value                 // Report Size
                0x94 -> count = value                // Report Count
                0x84 -> id = value                   // Report ID
                0x80 -> bits[id] = (bits[id] ?: 0) + size * count      // Input
                0xA0 -> depth++                      // Collection
                0xC0 -> depth--                      // End collection
            }
            i += 1 + len
            assertTrue("descriptor must not run past its end", i <= d.size)
        }
        assertEquals("collections must be balanced", 0, depth)
        return bits
    }

    @Test fun `the descriptor declares input reports exactly as big as the ones we send`() {
        val bits = inputBitsPerReport(HidReports.DESCRIPTOR)
        assertEquals(setOf(1, 2, 3), bits.keys)
        assertEquals(HidReports.mouse(0, 0, 0, 0, 0).size * 8, bits[HidReports.MOUSE_ID])
        assertEquals(HidReports.keyboard(0, emptyList()).size * 8, bits[HidReports.KEYBOARD_ID])
        assertEquals(HidReports.consumer(0).size * 8, bits[HidReports.CONSUMER_ID])
    }

    @Test fun `mouse report layout is buttons then little endian x and y then wheel and pan`() {
        val r = HidReports.mouse(HidReports.mouseMask(setOf(MouseButton.Left, MouseButton.Middle)), 300, -2, 1, -1)
        assertArrayEquals(byteArrayOf(5, 0x2C, 0x01, 0xFE.toByte(), 0xFF.toByte(), 1, 0xFF.toByte()), r)
    }

    @Test fun `mouse deltas are clamped to what the descriptor allows`() {
        val r = HidReports.mouse(0, 100_000, -100_000, 500, -500)
        assertArrayEquals(byteArrayOf(0, 0xFF.toByte(), 0x7F, 0x01, 0x80.toByte(), 127, 0x81.toByte()), r)
    }

    @Test fun `keyboard report has modifiers a reserved byte and at most six keys`() {
        val r = HidReports.keyboard(0x03, listOf(4, 5, 6, 7, 8, 9, 10))
        assertArrayEquals(byteArrayOf(3, 0, 4, 5, 6, 7, 8, 9), r)
    }

    @Test fun `letters map to usages whatever the layout and digits follow them`() {
        assertEquals(0x04, HidReports.map(Keys.letter('a')!!)!!.usage)
        assertEquals(0x1D, HidReports.map(Keys.letter('Z')!!)!!.usage)
        assertEquals(0x1E, HidReports.map(Keys.letter('1')!!)!!.usage)
        assertEquals(0x26, HidReports.map(Keys.letter('9')!!)!!.usage)
        assertEquals(0x27, HidReports.map(Keys.letter('0')!!)!!.usage)
    }

    @Test fun `modifiers map to their bits including the Windows key`() {
        assertEquals(0x01, HidReports.map(Keys.Ctrl)!!.modifierBit)
        assertEquals(0x02, HidReports.map(Keys.Shift)!!.modifierBit)
        assertEquals(0x04, HidReports.map(Keys.Alt)!!.modifierBit)
        assertEquals(0x08, HidReports.map(Keys.Win)!!.modifierBit)
        assertEquals(0x10, HidReports.map(KeyStroke(0x1D, extended = true))!!.modifierBit)    // right Ctrl
    }

    @Test fun `navigation and function keys map to their usages`() {
        val expected = mapOf(
            Keys.Esc to 0x29, Keys.Enter to 0x28, Keys.Backspace to 0x2A, Keys.Tab to 0x2B, Keys.Space to 0x2C,
            Keys.Up to 0x52, Keys.Down to 0x51, Keys.Left to 0x50, Keys.Right to 0x4F,
            Keys.Delete to 0x4C, Keys.Home to 0x4A, Keys.End to 0x4D, Keys.PageUp to 0x4B, Keys.PageDown to 0x4E,
            Keys.f(1) to 0x3A, Keys.f(10) to 0x43, Keys.f(11) to 0x44, Keys.f(12) to 0x45,
        )
        for ((key, usage) in expected) assertEquals("key ${key.code}", usage, HidReports.map(key)!!.usage)
    }

    @Test fun `unknown keys have no mapping`() {
        assertNull(HidReports.map(KeyStroke(0x7F)))
        assertNull(HidReports.map(KeyStroke(0x20, virtual = true)))
    }

    @Test fun `every printable ASCII character can be typed and others cannot`() {
        for (c in ' '..'~') assertNotNull("'$c'", HidReports.typed(c))
        assertNull(HidReports.typed('š'))
        assertNull(HidReports.typed('€'))
    }

    @Test fun `typed characters use shift where a US keyboard does`() {
        assertEquals(HidReports.TypedKey(0x04, false), HidReports.typed('a'))
        assertEquals(HidReports.TypedKey(0x04, true), HidReports.typed('A'))
        assertEquals(HidReports.TypedKey(0x1E, true), HidReports.typed('!'))
        assertEquals(HidReports.TypedKey(0x1F, true), HidReports.typed('@'))
        assertEquals(HidReports.TypedKey(0x27, true), HidReports.typed(')'))
        assertEquals(HidReports.TypedKey(0x2D, false), HidReports.typed('-'))
        assertEquals(HidReports.TypedKey(0x2D, true), HidReports.typed('_'))
        assertEquals(HidReports.TypedKey(0x38, true), HidReports.typed('?'))
        assertEquals(HidReports.TypedKey(0x34, true), HidReports.typed('"'))
        assertEquals(HidReports.TypedKey(0x28, false), HidReports.typed('\n'))
    }

    @Test fun `no two printable characters share a key press`() {
        val seen = HashMap<HidReports.TypedKey, Char>()
        for (c in ' '..'~') {
            val t = HidReports.typed(c)!!
            val other = seen.put(t, c)
            assertTrue("'$c' and '$other' would type the same thing", other == null)
        }
    }

    @Test fun `media keys use the consumer usages`() {
        assertEquals(0xCD, HidReports.mediaUsage(MediaKey.PlayPause))
        assertEquals(0xE9, HidReports.mediaUsage(MediaKey.VolumeUp))
        assertArrayEquals(byteArrayOf(0xCD.toByte(), 0), HidReports.consumer(0xCD))
    }
}
