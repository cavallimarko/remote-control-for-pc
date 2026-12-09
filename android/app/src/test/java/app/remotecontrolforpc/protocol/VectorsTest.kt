package app.remotecontrolforpc.protocol

import org.json.JSONObject
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Test
import java.io.File

/** Holds the Kotlin port to the exact bytes the C# implementation produced (protocol/vectors.json). */
class VectorsTest {
    private val json = JSONObject(File("../../protocol/vectors.json").readText())
    private val key = Hex.decode(json.getString("keyHex"))
    private val deviceId = Hex.decode(json.getString("deviceIdHex"))
    private val nonce = Hex.decode(json.getString("nonceHex"))

    private fun frameHex(name: String): String {
        val frames = json.getJSONArray("frames")
        for (i in 0 until frames.length()) {
            val f = frames.getJSONObject(i)
            if (f.getString("name") == name) return f.getString("hex")
        }
        error("no vector named $name")
    }

    private fun check(name: String, actual: ByteArray) = assertEquals(name, frameHex(name), Hex.encode(actual))

    @Test fun `frames the phone sends match the C# bytes`() {
        check("button_left_down", Messages.button(MouseButton.Left, true))
        check("button_x2_up", Messages.button(MouseButton.X2, false))
        check("key_right_alt_up", Messages.key(KeyStroke(0x38, extended = true, up = true)))
        check("key_virtual_a_down", Messages.key(KeyStroke(0x41, virtual = true)))
        check("text_unicode", Messages.text("Zdravo šđčćž 😀"))
        check("media_mute", Messages.media(MediaKey.Mute))
        check("combo_ctrl_c", Messages.combo(listOf(KeyStroke(0x1D), KeyStroke(0x2E))))
        check("combo_ctrl_virtual_z", Messages.combo(listOf(KeyStroke(0x1D), KeyStroke(0x5A, virtual = true))))
        check("ping", Messages.ping(0x0102030405060708L))
        check("pong", Messages.pong(0x0102030405060708L))
        check("release_all", Messages.releaseAll())
        check("move", Messages.moveScroll(MotionKind.Move, -17, 300))
        check("scroll", Messages.moveScroll(MotionKind.Scroll, -120, 32767))
        check("hello", Messages.hello(deviceId, "Pixel 8", byteArrayOf(9, 8, 7)))
        check("pair_request_with_token", Messages.pairRequest(deviceId, "Pixel 8", nonce, "abc".toByteArray()))
        check("pair_request_by_code", Messages.pairRequest(deviceId, "Pixel 8", nonce, ByteArray(0)))
    }

    @Test fun `frames the PC sends parse`() {
        val sk = Messages.parseSessionKey(FrameCodec.read(Hex.decode(frameHex("session_key")).inputStream())!!.payload)
        assertNotNull(sk)
        assertEquals(0xAABBCCDDL, sk!!.sessionId)
        assertArrayEquals(key, sk.key)

        val ok = Messages.parsePairResult(FrameCodec.read(Hex.decode(frameHex("pair_result_accepted")).inputStream())!!.payload)
        assertEquals(true, ok!!.accepted)
        assertArrayEquals(key, ok.token)

        val denied = Messages.parsePairResult(FrameCodec.read(Hex.decode(frameHex("pair_result_denied")).inputStream())!!.payload)
        assertEquals(false, denied!!.accepted)

        val err = Messages.parseError(FrameCodec.read(Hex.decode(frameHex("error_unauthorized")).inputStream())!!.payload)
        assertEquals(1, err!!.code)
        assertEquals("not paired", err.text)
    }

    @Test fun `motion datagrams are byte-identical to the C# ones`() {
        val motion = json.getJSONArray("motion")
        for (i in 0 until motion.length()) {
            val m = motion.getJSONObject(i)
            val kind = MotionKind.entries.first { it.code == m.getInt("kind") }
            val sealed = MotionPacket.seal(key, m.getLong("sessionId"), m.getString("counter").toLong(), kind, m.getInt("dx"), m.getInt("dy"))
            assertEquals("motion[$i]", m.getString("datagramHex"), Hex.encode(sealed))
            assertEquals(MotionPacket.TOTAL_LENGTH, sealed.size)
        }
    }

    @Test fun `pairing code matches the C# one`() {
        val p = json.getJSONObject("pairingCode")
        assertEquals(p.getString("code"), PairingCode.compute(Hex.decode(p.getString("certHex")), Hex.decode(p.getString("nonceHex"))))
    }
}
