using RemoteControlForPc.Core.Protocol;

namespace RemoteControlForPc.Core.Input;

/// <summary>The only way the server affects the PC. Implemented with SendInput on Windows and with a fake in tests.</summary>
public interface IInputInjector
{
    /// <summary>Move the pointer by whole pixels.</summary>
    void MoveBy(int dx, int dy);

    /// <summary>Scroll in wheel units (120 = one notch). Positive vertical scrolls up, positive horizontal scrolls right.</summary>
    void Scroll(int horizontal, int vertical);

    void Button(MouseButton button, bool down);

    void Key(KeyStroke key);

    void Text(string text);

    void Media(MediaKey key);
}
