namespace RemoteControlForPc.Core.Protocol;

/// <summary>TCP frame types. See docs/protocol.md.</summary>
public enum MessageType : byte
{
    Hello = 0x01,
    Button = 0x02,
    Key = 0x03,
    Text = 0x04,
    Media = 0x05,
    Combo = 0x06,
    Ping = 0x07,
    ReleaseAll = 0x08,
    SessionKey = 0x09,
    MoveScroll = 0x0A,
    Pong = 0x0B,
    PairRequest = 0x0C,
    PairResult = 0x0D,
    Error = 0x0E,
    UdpOk = 0x0F,
}

public enum MouseButton : byte { Left = 1, Right = 2, Middle = 3, X1 = 4, X2 = 5 }

public enum MediaKey : byte { PlayPause = 1, Next = 2, Previous = 3, VolumeUp = 4, VolumeDown = 5, Mute = 6, Stop = 7 }

/// <summary>Probe carries no motion: the phone sends it over UDP and the PC answers with a UdpOk frame over TCP, proving UDP gets through.</summary>
public enum MotionKind : byte { Move = 1, Scroll = 2, Probe = 3 }

/// <summary>
/// A key press or release. By default <paramref name="Code"/> is a hardware scan code (position on the keyboard, for
/// modifiers, arrows and function keys). With <paramref name="Virtual"/> it is a Windows virtual-key code, which follows the
/// PC's keyboard layout: use it for letter shortcuts so Ctrl+Z is Z on QWERTY, QWERTZ and AZERTY alike.
/// </summary>
public readonly record struct KeyStroke(ushort Code, bool Extended, bool Up, bool Virtual = false)
{
    public ushort ScanCode => Code;
}
