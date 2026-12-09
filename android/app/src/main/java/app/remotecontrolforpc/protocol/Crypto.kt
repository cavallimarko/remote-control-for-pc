package app.remotecontrolforpc.protocol

import java.nio.ByteBuffer
import java.security.MessageDigest
import javax.crypto.Cipher
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.SecretKeySpec

/**
 * Encrypted UDP datagram: [u32 session][u64 counter][5 bytes ciphertext][16 bytes tag].
 * AES-256-GCM, nonce = session || counter, associated data = the 12 header bytes.
 */
object MotionPacket {
    const val HEADER_LENGTH = 12
    const val TOTAL_LENGTH = 33

    /** Deltas are 1/16 pixel for moves and wheel units for scrolls. */
    fun seal(key: ByteArray, sessionId: Long, counter: Long, kind: MotionKind, dx: Int, dy: Int): ByteArray {
        val header = ByteBuffer.allocate(HEADER_LENGTH).putInt(sessionId.toInt()).putLong(counter).array()
        val plain = ByteBuffer.allocate(5).put(kind.code.toByte()).putShort(dx.toShort()).putShort(dy.toShort()).array()

        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.ENCRYPT_MODE, SecretKeySpec(key, "AES"), GCMParameterSpec(128, header))
        cipher.updateAAD(header)
        val sealed = cipher.doFinal(plain)          // 5 bytes ciphertext followed by the 16-byte tag

        return header + sealed
    }
}

/** The 6-digit code both screens show when pairing without a QR code. */
object PairingCode {
    fun compute(certificateDer: ByteArray, clientNonce: ByteArray): String {
        val h = MessageDigest.getInstance("SHA-256").digest(certificateDer + clientNonce)
        val value = (((h[0].toInt() and 0xFF) shl 16) or ((h[1].toInt() and 0xFF) shl 8) or (h[2].toInt() and 0xFF)) % 1_000_000
        return "%06d".format(value)
    }
}

object Hex {
    fun encode(bytes: ByteArray): String = bytes.joinToString("") { "%02x".format(it) }

    fun decode(hex: String): ByteArray {
        require(hex.length % 2 == 0) { "odd hex length" }
        return ByteArray(hex.length / 2) { hex.substring(it * 2, it * 2 + 2).toInt(16).toByte() }
    }
}
