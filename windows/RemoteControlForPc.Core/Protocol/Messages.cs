using System.Buffers.Binary;
using System.Text;

namespace RemoteControlForPc.Core.Protocol;

public sealed record HelloMessage(byte Version, byte[] DeviceId, string Name, byte[] Token);
public sealed record PairRequestMessage(byte Version, byte[] DeviceId, string Name, byte[] ClientNonce, byte[] OneTimeToken);

/// <summary>Builders and parsers for frame payloads. Parsers return null on malformed input instead of throwing.</summary>
public static class Messages
{
    public const byte Version = 1;
    public const int DeviceIdLength = 16;
    public const int ClientNonceLength = 16;
    public const int KeyLength = 32;
    public const int MaxComboKeys = 8;
    public const int MaxTextBytes = 4096;

    // ---- builders (phone side, also used by tests) ----

    public static byte[] Button(MouseButton button, bool down) =>
        FrameCodec.Encode(MessageType.Button, [(byte)button, (byte)(down ? 1 : 0)]);

    public static byte[] Key(KeyStroke key)
    {
        Span<byte> p = stackalloc byte[3];
        BinaryPrimitives.WriteUInt16BigEndian(p, key.ScanCode);
        p[2] = Flags(key);
        return FrameCodec.Encode(MessageType.Key, p);
    }

    public static byte[] Text(string text) => FrameCodec.Encode(MessageType.Text, Encoding.UTF8.GetBytes(text));

    public static byte[] Media(MediaKey key) => FrameCodec.Encode(MessageType.Media, [(byte)key]);

    public static byte[] Combo(IReadOnlyList<KeyStroke> keys)
    {
        var p = new byte[1 + keys.Count * 3];
        p[0] = (byte)keys.Count;
        for (int i = 0; i < keys.Count; i++)
        {
            BinaryPrimitives.WriteUInt16BigEndian(p.AsSpan(1 + i * 3), keys[i].ScanCode);
            p[3 + i * 3] = Flags(keys[i]);
        }
        return FrameCodec.Encode(MessageType.Combo, p);
    }

    public static byte[] Ping(ulong timestamp) => Timestamp(MessageType.Ping, timestamp);
    public static byte[] Pong(ulong timestamp) => Timestamp(MessageType.Pong, timestamp);
    public static byte[] ReleaseAll() => FrameCodec.Encode(MessageType.ReleaseAll, []);

    public static byte[] MoveScroll(MotionKind kind, short dx, short dy)
    {
        Span<byte> p = stackalloc byte[5];
        p[0] = (byte)kind;
        BinaryPrimitives.WriteInt16BigEndian(p[1..], dx);
        BinaryPrimitives.WriteInt16BigEndian(p[3..], dy);
        return FrameCodec.Encode(MessageType.MoveScroll, p);
    }

    public static byte[] UdpOk() => FrameCodec.Encode(MessageType.UdpOk, []);

    public static byte[] SessionKey(uint sessionId, ReadOnlySpan<byte> key)
    {
        if (key.Length != KeyLength) throw new ArgumentException("Key must be 32 bytes.", nameof(key));
        var p = new byte[4 + KeyLength];
        BinaryPrimitives.WriteUInt32BigEndian(p, sessionId);
        key.CopyTo(p.AsSpan(4));
        return FrameCodec.Encode(MessageType.SessionKey, p);
    }

    public static byte[] Hello(HelloMessage m)
    {
        var name = Encoding.UTF8.GetBytes(m.Name);
        var p = new byte[1 + DeviceIdLength + 1 + name.Length + 1 + m.Token.Length];
        int o = 0;
        p[o++] = m.Version;
        m.DeviceId.CopyTo(p, o); o += DeviceIdLength;
        p[o++] = (byte)name.Length;
        name.CopyTo(p, o); o += name.Length;
        p[o++] = (byte)m.Token.Length;
        m.Token.CopyTo(p, o);
        return FrameCodec.Encode(MessageType.Hello, p);
    }

    public static byte[] PairRequest(PairRequestMessage m)
    {
        var name = Encoding.UTF8.GetBytes(m.Name);
        var p = new byte[1 + DeviceIdLength + 1 + name.Length + ClientNonceLength + 1 + m.OneTimeToken.Length];
        int o = 0;
        p[o++] = m.Version;
        m.DeviceId.CopyTo(p, o); o += DeviceIdLength;
        p[o++] = (byte)name.Length;
        name.CopyTo(p, o); o += name.Length;
        m.ClientNonce.CopyTo(p, o); o += ClientNonceLength;
        p[o++] = (byte)m.OneTimeToken.Length;
        m.OneTimeToken.CopyTo(p, o);
        return FrameCodec.Encode(MessageType.PairRequest, p);
    }

    public static byte[] PairResult(bool accepted, ReadOnlySpan<byte> deviceToken)
    {
        if (!accepted) return FrameCodec.Encode(MessageType.PairResult, [0]);
        var p = new byte[2 + deviceToken.Length];
        p[0] = 1;
        p[1] = (byte)deviceToken.Length;
        deviceToken.CopyTo(p.AsSpan(2));
        return FrameCodec.Encode(MessageType.PairResult, p);
    }

    public static byte[] Error(byte code, string message)
    {
        var text = Encoding.UTF8.GetBytes(message);
        var p = new byte[1 + text.Length];
        p[0] = code;
        text.CopyTo(p, 1);
        return FrameCodec.Encode(MessageType.Error, p);
    }

    private static byte Flags(KeyStroke k) => (byte)((k.Extended ? 1 : 0) | (k.Up ? 2 : 0) | (k.Virtual ? 4 : 0));

    private static byte[] Timestamp(MessageType type, ulong ts)
    {
        Span<byte> p = stackalloc byte[8];
        BinaryPrimitives.WriteUInt64BigEndian(p, ts);
        return FrameCodec.Encode(type, p);
    }

    // ---- parsers (server side) ----

    public static (MouseButton Button, bool Down)? ParseButton(ReadOnlySpan<byte> p)
    {
        if (p.Length != 2 || p[0] < 1 || p[0] > 5 || p[1] > 1) return null;
        return ((MouseButton)p[0], p[1] == 1);
    }

    public static KeyStroke? ParseKey(ReadOnlySpan<byte> p)
    {
        if (p.Length != 3 || (p[2] & ~7) != 0) return null;
        return new KeyStroke(BinaryPrimitives.ReadUInt16BigEndian(p), (p[2] & 1) != 0, (p[2] & 2) != 0, (p[2] & 4) != 0);
    }

    public static string? ParseText(ReadOnlySpan<byte> p)
    {
        if (p.Length > MaxTextBytes) return null;
        try { return new UTF8Encoding(false, true).GetString(p); }
        catch (DecoderFallbackException) { return null; }
    }

    public static MediaKey? ParseMedia(ReadOnlySpan<byte> p)
    {
        if (p.Length != 1 || p[0] < 1 || p[0] > 7) return null;
        return (MediaKey)p[0];
    }

    public static KeyStroke[]? ParseCombo(ReadOnlySpan<byte> p)
    {
        if (p.Length < 1) return null;
        int n = p[0];
        if (n < 1 || n > MaxComboKeys || p.Length != 1 + n * 3) return null;
        var keys = new KeyStroke[n];
        for (int i = 0; i < n; i++)
        {
            var k = ParseKey(p.Slice(1 + i * 3, 3));
            if (k is null) return null;
            keys[i] = k.Value;
        }
        return keys;
    }

    public static ulong? ParseTimestamp(ReadOnlySpan<byte> p) =>
        p.Length == 8 ? BinaryPrimitives.ReadUInt64BigEndian(p) : null;

    public static (MotionKind Kind, short Dx, short Dy)? ParseMoveScroll(ReadOnlySpan<byte> p)
    {
        if (p.Length != 5 || p[0] < 1 || p[0] > 2) return null;
        return ((MotionKind)p[0], BinaryPrimitives.ReadInt16BigEndian(p[1..]), BinaryPrimitives.ReadInt16BigEndian(p[3..]));
    }

    public static HelloMessage? ParseHello(ReadOnlySpan<byte> p)
    {
        int o = 0;
        if (p.Length < 1 + DeviceIdLength + 2) return null;
        byte version = p[o++];
        var id = p.Slice(o, DeviceIdLength).ToArray(); o += DeviceIdLength;
        int nameLen = p[o++];
        if (p.Length < o + nameLen + 1) return null;
        var name = DecodeName(p.Slice(o, nameLen)); if (name is null) return null; o += nameLen;
        int tokenLen = p[o++];
        if (p.Length != o + tokenLen) return null;
        return new HelloMessage(version, id, name, p.Slice(o, tokenLen).ToArray());
    }

    public static PairRequestMessage? ParsePairRequest(ReadOnlySpan<byte> p)
    {
        int o = 0;
        if (p.Length < 1 + DeviceIdLength + 1 + ClientNonceLength + 1) return null;
        byte version = p[o++];
        var id = p.Slice(o, DeviceIdLength).ToArray(); o += DeviceIdLength;
        int nameLen = p[o++];
        if (p.Length < o + nameLen + ClientNonceLength + 1) return null;
        var name = DecodeName(p.Slice(o, nameLen)); if (name is null) return null; o += nameLen;
        var nonce = p.Slice(o, ClientNonceLength).ToArray(); o += ClientNonceLength;
        int tokenLen = p[o++];
        if (p.Length != o + tokenLen) return null;
        return new PairRequestMessage(version, id, name, nonce, p.Slice(o, tokenLen).ToArray());
    }

    private static string? DecodeName(ReadOnlySpan<byte> bytes)
    {
        try { return new UTF8Encoding(false, true).GetString(bytes); }
        catch (DecoderFallbackException) { return null; }
    }
}
