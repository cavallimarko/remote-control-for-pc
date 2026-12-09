using RemoteControlForPc.Core.Input;
using RemoteControlForPc.Core.Protocol;

namespace RemoteControlForPc.Core.Tests;

public sealed class FakeInjector : IInputInjector
{
    public List<string> Calls { get; } = [];

    public void MoveBy(int dx, int dy) => Calls.Add($"move {dx},{dy}");
    public void Scroll(int horizontal, int vertical) => Calls.Add($"scroll {horizontal},{vertical}");
    public void Button(MouseButton button, bool down) => Calls.Add($"btn {button} {(down ? "down" : "up")}");
    public void Key(KeyStroke key) => Calls.Add($"key {key.Code:X}{(key.Extended ? "e" : "")}{(key.Virtual ? "v" : "")} {(key.Up ? "up" : "down")}");
    public void Text(string text) => Calls.Add($"text {text}");
    public void Media(MediaKey key) => Calls.Add($"media {key}");
}
