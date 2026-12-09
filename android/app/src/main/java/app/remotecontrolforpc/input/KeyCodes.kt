package app.remotecontrolforpc.input

import app.remotecontrolforpc.protocol.KeyStroke

/** Keys the phone can send. Scan codes for physical keys; virtual-key codes for letters so shortcuts follow the PC's layout. */
object Keys {
    val Esc = KeyStroke(0x01)
    val Tab = KeyStroke(0x0F)
    val Backspace = KeyStroke(0x0E)
    val Enter = KeyStroke(0x1C)
    val Space = KeyStroke(0x39)

    val Ctrl = KeyStroke(0x1D)
    val Alt = KeyStroke(0x38)
    val Shift = KeyStroke(0x2A)
    val Win = KeyStroke(0x5B, extended = true)

    val Up = KeyStroke(0x48, extended = true)
    val Down = KeyStroke(0x50, extended = true)
    val Left = KeyStroke(0x4B, extended = true)
    val Right = KeyStroke(0x4D, extended = true)
    val Delete = KeyStroke(0x53, extended = true)
    val Home = KeyStroke(0x47, extended = true)
    val End = KeyStroke(0x4F, extended = true)
    val PageUp = KeyStroke(0x49, extended = true)
    val PageDown = KeyStroke(0x51, extended = true)

    fun f(n: Int): KeyStroke {
        require(n in 1..12)
        return KeyStroke(if (n <= 10) 0x3A + n else 0x57 + (n - 11))
    }

    /** Virtual-key code for a letter or digit, or null for anything else. */
    fun letter(c: Char): KeyStroke? = when (c) {
        in 'a'..'z' -> KeyStroke(c.uppercaseChar().code, virtual = true)
        in 'A'..'Z' -> KeyStroke(c.code, virtual = true)
        in '0'..'9' -> KeyStroke(c.code, virtual = true)
        else -> null
    }
}
