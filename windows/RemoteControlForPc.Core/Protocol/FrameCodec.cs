using System.Buffers.Binary;

namespace RemoteControlForPc.Core.Protocol;

public readonly record struct Frame(MessageType Type, byte[] Payload);

/// <summary>Encodes and incrementally decodes TCP frames: [u16 length][u8 type][payload].</summary>
public static class FrameCodec
{
    /// <summary>Largest allowed value of the length field (type byte plus payload).</summary>
    public const int MaxLength = 16384;

    public static byte[] Encode(MessageType type, ReadOnlySpan<byte> payload)
    {
        int length = 1 + payload.Length;
        if (length > MaxLength) throw new ArgumentException("Payload too large.", nameof(payload));
        var buf = new byte[2 + length];
        BinaryPrimitives.WriteUInt16BigEndian(buf, (ushort)length);
        buf[2] = (byte)type;
        payload.CopyTo(buf.AsSpan(3));
        return buf;
    }

    public enum DecodeStatus { NeedMore, Ok, Invalid }

    /// <summary>
    /// Tries to read one frame from the start of <paramref name="data"/>.
    /// Invalid means the stream is corrupt (zero or oversized length, unknown type) and the connection must be closed.
    /// </summary>
    public static DecodeStatus TryDecode(ReadOnlySpan<byte> data, out Frame frame, out int consumed)
    {
        frame = default;
        consumed = 0;
        if (data.Length < 2) return DecodeStatus.NeedMore;

        int length = BinaryPrimitives.ReadUInt16BigEndian(data);
        if (length < 1 || length > MaxLength) return DecodeStatus.Invalid;
        if (data.Length < 2 + length) return DecodeStatus.NeedMore;

        byte type = data[2];
        if (!Enum.IsDefined(typeof(MessageType), type)) return DecodeStatus.Invalid;

        frame = new Frame((MessageType)type, data.Slice(3, length - 1).ToArray());
        consumed = 2 + length;
        return DecodeStatus.Ok;
    }
}
