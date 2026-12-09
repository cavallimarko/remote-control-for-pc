using System.Runtime.InteropServices;
using RemoteControlForPc.Core.Input;
using RemoteControlForPc.Core.Protocol;

namespace RemoteControlForPc.Server.Native;

/// <summary>Moves the pointer and types by calling Win32 SendInput. Needs a Per-Monitor-V2 DPI aware process.</summary>
public sealed class SendInputInjector : IInputInjector
{
    private const uint InputMouse = 0, InputKeyboard = 1;

    private const uint MouseMove = 0x0001, MouseLeftDown = 0x0002, MouseLeftUp = 0x0004, MouseRightDown = 0x0008, MouseRightUp = 0x0010,
        MouseMiddleDown = 0x0020, MouseMiddleUp = 0x0040, MouseXDown = 0x0080, MouseXUp = 0x0100, MouseWheel = 0x0800,
        MouseHWheel = 0x1000, MouseVirtualDesk = 0x4000, MouseAbsolute = 0x8000;

    private const uint KeyExtended = 0x0001, KeyUp = 0x0002, KeyUnicode = 0x0004, KeyScanCode = 0x0008;

    private const int SmXVirtual = 76, SmYVirtual = 77, SmCxVirtual = 78, SmCyVirtual = 79;

    public void MoveBy(int dx, int dy)
    {
        if (!GetCursorPos(out var p)) return;
        int vx = GetSystemMetrics(SmXVirtual), vy = GetSystemMetrics(SmYVirtual);
        int vw = Math.Max(2, GetSystemMetrics(SmCxVirtual)), vh = Math.Max(2, GetSystemMetrics(SmCyVirtual));

        int x = Math.Clamp(p.X + dx, vx, vx + vw - 1);
        int y = Math.Clamp(p.Y + dy, vy, vy + vh - 1);

        // Absolute coordinates are 0..65535 across the whole virtual desktop. Rounding up makes
        // Windows' own conversion land back on exactly this pixel.
        Send(MouseInput(Normalize(x - vx, vw), Normalize(y - vy, vh), 0, MouseMove | MouseAbsolute | MouseVirtualDesk));
    }

    private static int Normalize(int pixel, int size) => (int)Math.Min(65535, Math.Ceiling(pixel * 65536.0 / size));

    public void Scroll(int horizontal, int vertical)
    {
        if (vertical != 0) Send(MouseInput(0, 0, unchecked((uint)vertical), MouseWheel));
        if (horizontal != 0) Send(MouseInput(0, 0, unchecked((uint)horizontal), MouseHWheel));
    }

    public void Button(MouseButton button, bool down)
    {
        var (flag, data) = button switch
        {
            MouseButton.Left => (down ? MouseLeftDown : MouseLeftUp, 0u),
            MouseButton.Right => (down ? MouseRightDown : MouseRightUp, 0u),
            MouseButton.Middle => (down ? MouseMiddleDown : MouseMiddleUp, 0u),
            MouseButton.X1 => (down ? MouseXDown : MouseXUp, 1u),
            MouseButton.X2 => (down ? MouseXDown : MouseXUp, 2u),
            _ => (0u, 0u),
        };
        if (flag != 0) Send(MouseInput(0, 0, data, flag));
    }

    public void Key(KeyStroke key)
    {
        uint flags = (key.Extended ? KeyExtended : 0) | (key.Up ? KeyUp : 0);
        Send(key.Virtual ? VirtualKeyInput(key.Code, flags) : ScanInput(key.Code, flags | KeyScanCode));
    }

    public void Text(string text)
    {
        var inputs = new List<Input>(text.Length * 2);
        foreach (char c in text)
        {
            switch (c)
            {
                case '\r': continue;
                case '\n': inputs.Add(ScanInput(0x1C, KeyScanCode)); inputs.Add(ScanInput(0x1C, KeyScanCode | KeyUp)); break;
                case '\t': inputs.Add(ScanInput(0x0F, KeyScanCode)); inputs.Add(ScanInput(0x0F, KeyScanCode | KeyUp)); break;
                default:
                    inputs.Add(UnicodeInput(c, 0));
                    inputs.Add(UnicodeInput(c, KeyUp));
                    break;
            }
        }
        if (inputs.Count > 0) Send([.. inputs]);
    }

    public void Media(MediaKey key)
    {
        ushort vk = key switch
        {
            MediaKey.PlayPause => 0xB3, MediaKey.Next => 0xB0, MediaKey.Previous => 0xB1, MediaKey.Stop => 0xB2,
            MediaKey.VolumeUp => 0xAF, MediaKey.VolumeDown => 0xAE, MediaKey.Mute => 0xAD, _ => 0,
        };
        if (vk == 0) return;
        Send(VirtualKeyInput(vk, KeyExtended), VirtualKeyInput(vk, KeyExtended | KeyUp));
    }

    // ---- helpers ----

    private static Input MouseInput(int dx, int dy, uint data, uint flags) => new()
    {
        Type = InputMouse,
        U = new InputUnion { Mouse = new MouseInputData { Dx = dx, Dy = dy, MouseData = data, Flags = flags } },
    };

    private static Input ScanInput(ushort scan, uint flags) => new()
    {
        Type = InputKeyboard,
        U = new InputUnion { Keyboard = new KeyboardInputData { Scan = scan, Flags = flags } },
    };

    private static Input UnicodeInput(char c, uint extraFlags) => new()
    {
        Type = InputKeyboard,
        U = new InputUnion { Keyboard = new KeyboardInputData { Scan = c, Flags = KeyUnicode | extraFlags } },
    };

    private static Input VirtualKeyInput(ushort vk, uint flags) => new()
    {
        Type = InputKeyboard,
        U = new InputUnion { Keyboard = new KeyboardInputData { Vk = vk, Flags = flags } },
    };

    private static void Send(params Input[] inputs) => SendInput((uint)inputs.Length, inputs, Marshal.SizeOf<Input>());

    // ---- Win32 ----

    [StructLayout(LayoutKind.Sequential)]
    internal struct Input { public uint Type; public InputUnion U; }

    [StructLayout(LayoutKind.Explicit)]
    internal struct InputUnion
    {
        [FieldOffset(0)] public MouseInputData Mouse;
        [FieldOffset(0)] public KeyboardInputData Keyboard;
    }

    [StructLayout(LayoutKind.Sequential)]
    internal struct MouseInputData { public int Dx; public int Dy; public uint MouseData; public uint Flags; public uint Time; public nint ExtraInfo; }

    [StructLayout(LayoutKind.Sequential)]
    internal struct KeyboardInputData { public ushort Vk; public ushort Scan; public uint Flags; public uint Time; public nint ExtraInfo; }

    [StructLayout(LayoutKind.Sequential)]
    internal struct Point { public int X; public int Y; }

    [DllImport("user32.dll", SetLastError = true)]
    private static extern uint SendInput(uint count, Input[] inputs, int size);

    [DllImport("user32.dll")]
    internal static extern bool GetCursorPos(out Point p);

    [DllImport("user32.dll")]
    private static extern int GetSystemMetrics(int index);

    internal static int InputStructSize => Marshal.SizeOf<Input>();
}
