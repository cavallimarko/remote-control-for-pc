package app.remotecontrolforpc.protocol

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Test
import java.io.ByteArrayInputStream
import java.io.EOFException
import java.io.InputStream

class FrameCodecTest {
    @Test fun `round trip`() {
        val bytes = FrameCodec.encode(MessageType.Text, byteArrayOf(1, 2, 3))
        assertArrayEquals(byteArrayOf(0, 4, 4, 1, 2, 3), bytes)
        val frame = FrameCodec.read(ByteArrayInputStream(bytes))!!
        assertEquals(MessageType.Text, frame.type)
        assertArrayEquals(byteArrayOf(1, 2, 3), frame.payload)
    }

    @Test fun `reads two frames in a row and then reports clean end`() {
        val stream = ByteArrayInputStream(Messages.releaseAll() + Messages.button(MouseButton.Left, true))
        assertEquals(MessageType.ReleaseAll, FrameCodec.read(stream)!!.type)
        assertEquals(MessageType.Button, FrameCodec.read(stream)!!.type)
        assertNull(FrameCodec.read(stream))
    }

    @Test fun `handles a stream that delivers one byte at a time`() {
        val bytes = Messages.hello(ByteArray(16), "x", ByteArray(3))
        val slow = object : InputStream() {
            var i = 0
            override fun read(): Int = if (i < bytes.size) bytes[i++].toInt() and 0xFF else -1
            override fun read(b: ByteArray, off: Int, len: Int): Int {
                if (i >= bytes.size) return -1
                b[off] = bytes[i++]
                return 1
            }
        }
        assertEquals(MessageType.Hello, FrameCodec.read(slow)!!.type)
    }

    @Test fun `rejects corrupt streams`() {
        assertThrows(ProtocolException::class.java) { FrameCodec.read(ByteArrayInputStream(byteArrayOf(0, 0))) }
        assertThrows(ProtocolException::class.java) { FrameCodec.read(ByteArrayInputStream(byteArrayOf(0x40, 1, 2))) }
        assertThrows(ProtocolException::class.java) { FrameCodec.read(ByteArrayInputStream(byteArrayOf(0, 1, 0x7F))) }
    }

    @Test fun `truncated frame is an error not a clean end`() {
        assertThrows(EOFException::class.java) { FrameCodec.read(ByteArrayInputStream(byteArrayOf(0, 5, 4, 1))) }
    }

    @Test fun `long names are cut to fit one length byte without breaking characters`() {
        val frame = FrameCodec.read(ByteArrayInputStream(Messages.hello(ByteArray(16), "š".repeat(200), ByteArray(0))))!!
        val nameLen = frame.payload[17].toInt() and 0xFF
        assertEquals(true, nameLen <= 255 && nameLen % 2 == 0)
    }
}
