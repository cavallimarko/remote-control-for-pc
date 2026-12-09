package app.remotemouse.input

import app.remotemouse.protocol.KeyStroke
import app.remotemouse.protocol.MediaKey
import app.remotemouse.protocol.MouseButton

/** Everything the touchpad and keyboard screens can ask of the PC. Implemented over the network and over Bluetooth HID. */
interface PcInput : InputSink {
    fun button(button: MouseButton, down: Boolean)
    fun click(button: MouseButton)
    fun key(key: KeyStroke)
    fun media(key: MediaKey)
    fun releaseAll()
    fun addMove(dxPx: Float, dyPx: Float)
    fun addScroll(horizontal: Float, vertical: Float)
}
