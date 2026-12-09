namespace RemoteMouse.Core.Protocol;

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
}

public enum MouseButton : byte { Left = 1, Right = 2, Middle = 3, X1 = 4, X2 = 5 }

public enum MediaKey : byte { PlayPause = 1, Next = 2, Previous = 3, VolumeUp = 4, VolumeDown = 5, Mute = 6, Stop = 7 }

public enum MotionKind : byte { Move = 1, Scroll = 2 }

/// <summary>A key identified by hardware scan code, so it does not depend on the keyboard layout.</summary>
public readonly record struct KeyStroke(ushort ScanCode, bool Extended, bool Up);
