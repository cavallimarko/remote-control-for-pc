using RemoteControlForPc.Core.Protocol;

namespace RemoteControlForPc.Core.Input;

/// <summary>
/// Turns decoded messages into injector calls and remembers what is held down,
/// so ReleaseAll can always put the PC back in a clean state. Thread-safe.
/// </summary>
public sealed class InputDispatcher
{
    private const int SubPixel = 16;

    private readonly IInputInjector _injector;
    private readonly object _gate = new();
    private readonly HashSet<MouseButton> _buttonsDown = [];
    private readonly HashSet<(ushort Code, bool Ext, bool Virtual)> _keysDown = [];
    private int _remX, _remY;

    public InputDispatcher(IInputInjector injector) => _injector = injector;

    public void Move(short dx16, short dy16)
    {
        int mx, my;
        lock (_gate)
        {
            // Keep the sub-pixel remainder so slow, precise movement is not lost to rounding.
            _remX += dx16; _remY += dy16;
            mx = _remX / SubPixel; my = _remY / SubPixel;
            _remX -= mx * SubPixel; _remY -= my * SubPixel;
            if (mx == 0 && my == 0) return;
            _injector.MoveBy(mx, my);
        }
    }

    public void Scroll(short horizontal, short vertical)
    {
        if (horizontal == 0 && vertical == 0) return;
        lock (_gate) _injector.Scroll(horizontal, vertical);
    }

    public void Button(MouseButton button, bool down)
    {
        lock (_gate)
        {
            if (down) { if (!_buttonsDown.Add(button)) return; }
            else if (!_buttonsDown.Remove(button)) return;
            _injector.Button(button, down);
        }
    }

    public void Key(KeyStroke key)
    {
        lock (_gate)
        {
            var id = (key.Code, key.Extended, key.Virtual);
            if (key.Up) { if (!_keysDown.Remove(id)) return; }
            else _keysDown.Add(id);
            _injector.Key(key);
        }
    }

    /// <summary>Presses the keys in order, then releases them in reverse. Always ends with nothing held.</summary>
    public void Combo(IReadOnlyList<KeyStroke> keys)
    {
        lock (_gate)
        {
            var pressed = new List<KeyStroke>();
            try
            {
                foreach (var k in keys)
                {
                    var down = k with { Up = false };
                    _injector.Key(down);
                    pressed.Add(down);
                }
            }
            finally
            {
                for (int i = pressed.Count - 1; i >= 0; i--) _injector.Key(pressed[i] with { Up = true });
            }
        }
    }

    public void Text(string text)
    {
        if (text.Length == 0) return;
        lock (_gate) _injector.Text(text);
    }

    public void Media(MediaKey key)
    {
        lock (_gate) _injector.Media(key);
    }

    public void ReleaseAll()
    {
        lock (_gate)
        {
            foreach (var b in _buttonsDown.ToArray()) _injector.Button(b, false);
            _buttonsDown.Clear();
            foreach (var (code, ext, virt) in _keysDown.ToArray()) _injector.Key(new KeyStroke(code, ext, true, virt));
            _keysDown.Clear();
            _remX = _remY = 0;
        }
    }

    public bool AnythingHeld
    {
        get { lock (_gate) return _buttonsDown.Count > 0 || _keysDown.Count > 0; }
    }

    /// <summary>Applies one decoded TCP frame that carries input. Returns false if the payload was malformed.</summary>
    public bool Apply(Frame frame)
    {
        switch (frame.Type)
        {
            case MessageType.Button:
                if (Messages.ParseButton(frame.Payload) is not { } b) return false;
                Button(b.Button, b.Down); return true;
            case MessageType.Key:
                if (Messages.ParseKey(frame.Payload) is not { } k) return false;
                Key(k); return true;
            case MessageType.Text:
                if (Messages.ParseText(frame.Payload) is not { } t) return false;
                Text(t); return true;
            case MessageType.Media:
                if (Messages.ParseMedia(frame.Payload) is not { } m) return false;
                Media(m); return true;
            case MessageType.Combo:
                if (Messages.ParseCombo(frame.Payload) is not { } c) return false;
                Combo(c); return true;
            case MessageType.MoveScroll:
                if (Messages.ParseMoveScroll(frame.Payload) is not { } ms) return false;
                if (ms.Kind == MotionKind.Move) Move(ms.Dx, ms.Dy); else Scroll(ms.Dx, ms.Dy);
                return true;
            case MessageType.ReleaseAll:
                ReleaseAll(); return true;
            default:
                return false;
        }
    }
}
