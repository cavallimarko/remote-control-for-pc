package app.remotecontrolforpc.bluetooth

import app.remotecontrolforpc.protocol.KeyStroke
import app.remotecontrolforpc.protocol.MediaKey
import app.remotecontrolforpc.protocol.MouseButton

/**
 * The USB HID side of Bluetooth mode: the report descriptor the phone announces, builders for the three reports it sends
 * (mouse, keyboard, media keys), and the tables that turn the app's key codes and typed text into HID usages.
 * Pure Kotlin so it can be unit-tested without a Bluetooth stack.
 */
object HidReports {
    const val MOUSE_ID = 1
    const val KEYBOARD_ID = 2
    const val CONSUMER_ID = 3

    private fun b(vararg v: Int) = ByteArray(v.size) { v[it].toByte() }

    /** One composite device: relative mouse with wheel and horizontal pan (id 1), keyboard (id 2), media keys (id 3). */
    val DESCRIPTOR: ByteArray = b(
        // ---- mouse ----
        0x05, 0x01, 0x09, 0x02, 0xA1, 0x01, 0x85, MOUSE_ID, 0x09, 0x01, 0xA1, 0x00,
        0x05, 0x09, 0x19, 0x01, 0x29, 0x03, 0x15, 0x00, 0x25, 0x01, 0x95, 0x03, 0x75, 0x01, 0x81, 0x02,   // 3 buttons
        0x95, 0x01, 0x75, 0x05, 0x81, 0x03,                                                               // padding
        0x05, 0x01, 0x09, 0x30, 0x09, 0x31, 0x16, 0x01, 0x80, 0x26, 0xFF, 0x7F, 0x75, 0x10, 0x95, 0x02, 0x81, 0x06,   // X, Y: 16 bit
        0x09, 0x38, 0x15, 0x81, 0x25, 0x7F, 0x75, 0x08, 0x95, 0x01, 0x81, 0x06,                           // wheel
        0x05, 0x0C, 0x0A, 0x38, 0x02, 0x15, 0x81, 0x25, 0x7F, 0x75, 0x08, 0x95, 0x01, 0x81, 0x06,         // horizontal pan
        0xC0, 0xC0,
        // ---- keyboard ----
        0x05, 0x01, 0x09, 0x06, 0xA1, 0x01, 0x85, KEYBOARD_ID,
        0x05, 0x07, 0x19, 0xE0, 0x29, 0xE7, 0x15, 0x00, 0x25, 0x01, 0x75, 0x01, 0x95, 0x08, 0x81, 0x02,   // modifiers
        0x95, 0x01, 0x75, 0x08, 0x81, 0x03,                                                               // reserved
        0x95, 0x05, 0x75, 0x01, 0x05, 0x08, 0x19, 0x01, 0x29, 0x05, 0x91, 0x02,                           // LEDs out
        0x95, 0x01, 0x75, 0x03, 0x91, 0x03,
        0x95, 0x06, 0x75, 0x08, 0x15, 0x00, 0x25, 0x65, 0x05, 0x07, 0x19, 0x00, 0x29, 0x65, 0x81, 0x00,   // 6 keys
        0xC0,
        // ---- media keys ----
        0x05, 0x0C, 0x09, 0x01, 0xA1, 0x01, 0x85, CONSUMER_ID,
        0x15, 0x00, 0x26, 0xFF, 0x03, 0x19, 0x00, 0x2A, 0xFF, 0x03, 0x75, 0x10, 0x95, 0x01, 0x81, 0x00,
        0xC0,
    )

    // ---- reports (the report id is passed separately to BluetoothHidDevice.sendReport) ----

    fun mouseMask(buttons: Set<MouseButton>): Int {
        var m = 0
        if (MouseButton.Left in buttons) m = m or 1
        if (MouseButton.Right in buttons) m = m or 2
        if (MouseButton.Middle in buttons) m = m or 4
        return m
    }

    /** buttons (3 bits), dx and dy as signed 16 bit little endian, wheel and pan as signed bytes. */
    fun mouse(mask: Int, dx: Int, dy: Int, wheel: Int, pan: Int): ByteArray {
        val x = dx.coerceIn(-32767, 32767)
        val y = dy.coerceIn(-32767, 32767)
        return b(mask and 7, x and 0xFF, (x shr 8) and 0xFF, y and 0xFF, (y shr 8) and 0xFF, wheel.coerceIn(-127, 127) and 0xFF, pan.coerceIn(-127, 127) and 0xFF)
    }

    /** modifier bits, reserved byte, up to six pressed usages. */
    fun keyboard(modifiers: Int, pressed: List<Int>): ByteArray {
        val keys = pressed.take(6)
        return ByteArray(8).also {
            it[0] = modifiers.toByte()
            keys.forEachIndexed { i, usage -> it[2 + i] = usage.toByte() }
        }
    }

    fun consumer(usage: Int): ByteArray = b(usage and 0xFF, (usage shr 8) and 0xFF)

    fun mediaUsage(key: MediaKey): Int = when (key) {
        MediaKey.PlayPause -> 0xCD
        MediaKey.Next -> 0xB5
        MediaKey.Previous -> 0xB6
        MediaKey.VolumeUp -> 0xE9
        MediaKey.VolumeDown -> 0xEA
        MediaKey.Mute -> 0xE2
        MediaKey.Stop -> 0xB7
    }

    // ---- key mapping ----

    /** A key as the keyboard report needs it: either a modifier bit or a usage code. */
    data class HidKey(val modifierBit: Int = 0, val usage: Int = 0)

    /** Maps the app's key codes (Set 1 scan codes, or Windows virtual-key codes for letters) to HID. Null if the key has no mapping. */
    fun map(k: KeyStroke): HidKey? {
        if (k.virtual) {
            return when (k.code) {
                in 0x41..0x5A -> HidKey(usage = 0x04 + (k.code - 0x41))
                in 0x31..0x39 -> HidKey(usage = 0x1E + (k.code - 0x31))
                0x30 -> HidKey(usage = 0x27)
                else -> null
            }
        }
        if (!k.extended) {
            when (k.code) {
                0x1D -> return HidKey(modifierBit = 0x01)
                0x2A -> return HidKey(modifierBit = 0x02)
                0x38 -> return HidKey(modifierBit = 0x04)
                0x36 -> return HidKey(modifierBit = 0x20)
                in 0x02..0x0A -> return HidKey(usage = 0x1E + (k.code - 0x02))
                0x0B -> return HidKey(usage = 0x27)
                in 0x3B..0x44 -> return HidKey(usage = 0x3A + (k.code - 0x3B))
                0x57 -> return HidKey(usage = 0x44)
                0x58 -> return HidKey(usage = 0x45)
            }
            return SCAN[k.code]?.let { HidKey(usage = it) }
        }
        return when (k.code) {
            0x1D -> HidKey(modifierBit = 0x10)
            0x38 -> HidKey(modifierBit = 0x40)
            0x5B -> HidKey(modifierBit = 0x08)
            0x5C -> HidKey(modifierBit = 0x80)
            else -> EXTENDED[k.code]?.let { HidKey(usage = it) }
        }
    }

    private val SCAN = mapOf(
        0x01 to 0x29, 0x0C to 0x2D, 0x0D to 0x2E, 0x0E to 0x2A, 0x0F to 0x2B, 0x1C to 0x28, 0x39 to 0x2C,
        0x1A to 0x2F, 0x1B to 0x30, 0x2B to 0x31, 0x27 to 0x33, 0x28 to 0x34, 0x29 to 0x35, 0x33 to 0x36, 0x34 to 0x37, 0x35 to 0x38,
        0x3A to 0x39,
    )

    private val EXTENDED = mapOf(
        0x48 to 0x52, 0x50 to 0x51, 0x4B to 0x50, 0x4D to 0x4F, 0x53 to 0x4C, 0x47 to 0x4A, 0x4F to 0x4D, 0x49 to 0x4B, 0x51 to 0x4E,
        0x52 to 0x49, 0x1C to 0x58,
    )

    /** A typed character as a key press: the usage and whether Shift is held. US layout; null for characters HID cannot type this way. */
    data class TypedKey(val usage: Int, val shift: Boolean)

    fun typed(c: Char): TypedKey? = when (c) {
        in 'a'..'z' -> TypedKey(0x04 + (c - 'a'), false)
        in 'A'..'Z' -> TypedKey(0x04 + (c - 'A'), true)
        in '1'..'9' -> TypedKey(0x1E + (c - '1'), false)
        '0' -> TypedKey(0x27, false)
        '\n' -> TypedKey(0x28, false)
        '\t' -> TypedKey(0x2B, false)
        ' ' -> TypedKey(0x2C, false)
        else -> PUNCTUATION[c]
    }

    private val PUNCTUATION: Map<Char, TypedKey> = buildMap {
        "!@#$%^&*()".forEachIndexed { i, ch -> put(ch, TypedKey(if (i < 9) 0x1E + i else 0x27, true)) }
        val pairs = listOf(
            '-' to '_', '=' to '+', '[' to '{', ']' to '}', '\\' to '|', ';' to ':', '\'' to '"', '`' to '~', ',' to '<', '.' to '>', '/' to '?',
        )
        val usages = listOf(0x2D, 0x2E, 0x2F, 0x30, 0x31, 0x33, 0x34, 0x35, 0x36, 0x37, 0x38)
        pairs.forEachIndexed { i, (plain, shifted) ->
            put(plain, TypedKey(usages[i], false))
            put(shifted, TypedKey(usages[i], true))
        }
    }
}
