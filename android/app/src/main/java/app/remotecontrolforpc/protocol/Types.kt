package app.remotecontrolforpc.protocol

/** TCP frame types. Mirrors docs/protocol.md and windows/RemoteControlForPc.Core/Protocol/MessageType.cs. */
enum class MessageType(val code: Int) {
    Hello(0x01), Button(0x02), Key(0x03), Text(0x04), Media(0x05), Combo(0x06), Ping(0x07), ReleaseAll(0x08),
    SessionKey(0x09), MoveScroll(0x0A), Pong(0x0B), PairRequest(0x0C), PairResult(0x0D), Error(0x0E), UdpOk(0x0F);

    companion object {
        fun of(code: Int): MessageType? = entries.firstOrNull { it.code == code }
    }
}

enum class MouseButton(val code: Int) { Left(1), Right(2), Middle(3), X1(4), X2(5) }

enum class MediaKey(val code: Int) { PlayPause(1), Next(2), Previous(3), VolumeUp(4), VolumeDown(5), Mute(6), Stop(7) }

enum class MotionKind(val code: Int) { Move(1), Scroll(2), Probe(3) }

/**
 * A key press or release. [code] is a hardware scan code by default (modifiers, arrows, function keys).
 * With [virtual] it is a Windows virtual-key code, which follows the PC's keyboard layout; letter shortcuts use it
 * so that Ctrl+Z is Z on QWERTY, QWERTZ and AZERTY alike.
 */
data class KeyStroke(val code: Int, val extended: Boolean = false, val up: Boolean = false, val virtual: Boolean = false) {
    fun released() = copy(up = true)
    fun pressed() = copy(up = false)
}

class Frame(val type: MessageType, val payload: ByteArray)

class ProtocolException(message: String) : Exception(message)
