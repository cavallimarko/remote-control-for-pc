package app.remotecontrolforpc.input

import app.remotecontrolforpc.protocol.KeyStroke
import app.remotecontrolforpc.protocol.MediaKey
import app.remotecontrolforpc.protocol.MouseButton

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
