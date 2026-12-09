package app.remotecontrolforpc.protocol

import java.io.EOFException
import java.io.InputStream
import java.nio.ByteBuffer

object FrameCodec {
    /** Largest allowed value of the length field (type byte plus payload). */
    const val MAX_LENGTH = 16384

    fun encode(type: MessageType, payload: ByteArray = ByteArray(0)): ByteArray {
        val length = 1 + payload.size
        require(length <= MAX_LENGTH) { "payload too large" }
        val buf = ByteBuffer.allocate(2 + length)
        buf.putShort(length.toShort())
        buf.put(type.code.toByte())
        buf.put(payload)
        return buf.array()
    }

    /** Blocking read of one frame. Returns null when the peer closed the stream cleanly between frames. */
    fun read(input: InputStream): Frame? {
        val head = ByteArray(2)
        if (!readFully(input, head, allowCleanEof = true)) return null
        val length = ((head[0].toInt() and 0xFF) shl 8) or (head[1].toInt() and 0xFF)
        if (length < 1 || length > MAX_LENGTH) throw ProtocolException("bad frame length $length")
        val body = ByteArray(length)
        readFully(input, body, allowCleanEof = false)
        val type = MessageType.of(body[0].toInt() and 0xFF) ?: throw ProtocolException("unknown frame type ${body[0]}")
        return Frame(type, body.copyOfRange(1, body.size))
    }

    private fun readFully(input: InputStream, buf: ByteArray, allowCleanEof: Boolean): Boolean {
        var off = 0
        while (off < buf.size) {
            val n = input.read(buf, off, buf.size - off)
            if (n < 0) {
                if (off == 0 && allowCleanEof) return false
                throw EOFException("stream ended inside a frame")
            }
            off += n
        }
        return true
    }
}

class SessionKeyMessage(val sessionId: Long, val key: ByteArray)
class PairResultMessage(val accepted: Boolean, val token: ByteArray)
class ErrorMessage(val code: Int, val text: String)

/** Builders for what the phone sends, and parsers for what the PC sends. */
object Messages {
    const val VERSION = 1
    const val DEVICE_ID_LENGTH = 16
    const val CLIENT_NONCE_LENGTH = 16
    const val MAX_COMBO_KEYS = 8
    const val MAX_TEXT_BYTES = 4096

    fun button(button: MouseButton, down: Boolean) =
        FrameCodec.encode(MessageType.Button, byteArrayOf(button.code.toByte(), if (down) 1 else 0))

    fun key(key: KeyStroke) = FrameCodec.encode(MessageType.Key, keyBytes(key))

    fun text(text: String): ByteArray {
        val bytes = text.toByteArray(Charsets.UTF_8)
        require(bytes.size <= MAX_TEXT_BYTES) { "text too long" }
        return FrameCodec.encode(MessageType.Text, bytes)
    }

    fun media(key: MediaKey) = FrameCodec.encode(MessageType.Media, byteArrayOf(key.code.toByte()))

    fun combo(keys: List<KeyStroke>): ByteArray {
        require(keys.size in 1..MAX_COMBO_KEYS) { "combo needs 1 to $MAX_COMBO_KEYS keys" }
        val buf = ByteBuffer.allocate(1 + keys.size * 3)
        buf.put(keys.size.toByte())
        keys.forEach { buf.put(keyBytes(it)) }
        return FrameCodec.encode(MessageType.Combo, buf.array())
    }

    fun ping(timestamp: Long) = FrameCodec.encode(MessageType.Ping, ByteBuffer.allocate(8).putLong(timestamp).array())
    fun pong(timestamp: Long) = FrameCodec.encode(MessageType.Pong, ByteBuffer.allocate(8).putLong(timestamp).array())
    fun releaseAll() = FrameCodec.encode(MessageType.ReleaseAll)

    /** MOVE_SCROLL over TCP, the fallback when UDP is blocked. Move deltas are 1/16 px, scroll deltas wheel units (120 = one notch). */
    fun moveScroll(kind: MotionKind, dx: Int, dy: Int): ByteArray {
        val buf = ByteBuffer.allocate(5)
        buf.put(kind.code.toByte()).putShort(dx.toShort()).putShort(dy.toShort())
        return FrameCodec.encode(MessageType.MoveScroll, buf.array())
    }

    fun hello(deviceId: ByteArray, name: String, token: ByteArray): ByteArray {
        require(deviceId.size == DEVICE_ID_LENGTH)
        val nameBytes = nameBytes(name)
        val buf = ByteBuffer.allocate(1 + DEVICE_ID_LENGTH + 1 + nameBytes.size + 1 + token.size)
        buf.put(VERSION.toByte()).put(deviceId).put(nameBytes.size.toByte()).put(nameBytes).put(token.size.toByte()).put(token)
        return FrameCodec.encode(MessageType.Hello, buf.array())
    }

    fun pairRequest(deviceId: ByteArray, name: String, clientNonce: ByteArray, oneTimeToken: ByteArray): ByteArray {
        require(deviceId.size == DEVICE_ID_LENGTH && clientNonce.size == CLIENT_NONCE_LENGTH)
        val nameBytes = nameBytes(name)
        val buf = ByteBuffer.allocate(1 + DEVICE_ID_LENGTH + 1 + nameBytes.size + CLIENT_NONCE_LENGTH + 1 + oneTimeToken.size)
        buf.put(VERSION.toByte()).put(deviceId).put(nameBytes.size.toByte()).put(nameBytes)
            .put(clientNonce).put(oneTimeToken.size.toByte()).put(oneTimeToken)
        return FrameCodec.encode(MessageType.PairRequest, buf.array())
    }

    // ---- parsers (null = malformed) ----

    fun parseSessionKey(p: ByteArray): SessionKeyMessage? {
        if (p.size != 4 + 32) return null
        val id = ByteBuffer.wrap(p, 0, 4).int.toLong() and 0xFFFFFFFFL
        return SessionKeyMessage(id, p.copyOfRange(4, 36))
    }

    fun parsePairResult(p: ByteArray): PairResultMessage? {
        if (p.isEmpty()) return null
        if (p[0].toInt() == 0) return if (p.size == 1) PairResultMessage(false, ByteArray(0)) else null
        if (p.size < 2) return null
        val len = p[1].toInt() and 0xFF
        if (p.size != 2 + len) return null
        return PairResultMessage(true, p.copyOfRange(2, 2 + len))
    }

    fun parseError(p: ByteArray): ErrorMessage? =
        if (p.isEmpty()) null else ErrorMessage(p[0].toInt() and 0xFF, String(p, 1, p.size - 1, Charsets.UTF_8))

    fun parseTimestamp(p: ByteArray): Long? = if (p.size == 8) ByteBuffer.wrap(p).long else null

    private fun keyBytes(key: KeyStroke): ByteArray {
        val flags = (if (key.extended) 1 else 0) or (if (key.up) 2 else 0) or (if (key.virtual) 4 else 0)
        return byteArrayOf((key.code shr 8).toByte(), key.code.toByte(), flags.toByte())
    }

    private fun nameBytes(name: String): ByteArray {
        var bytes = name.toByteArray(Charsets.UTF_8)
        var n = name
        while (bytes.size > 255) { n = n.dropLast(1); bytes = n.toByteArray(Charsets.UTF_8) }
        return bytes
    }
}
