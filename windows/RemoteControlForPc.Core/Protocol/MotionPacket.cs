using System.Buffers.Binary;
using System.Security.Cryptography;

namespace RemoteControlForPc.Core.Protocol;

/// <summary>
/// Encrypted UDP datagram: [u32 session][u64 counter][5 bytes ciphertext][16 bytes tag].
/// AES-256-GCM, nonce = session || counter, associated data = the 12 header bytes.
/// </summary>
public static class MotionPacket
{
    public const int HeaderLength = 12;
    public const int PlaintextLength = 5;
    public const int TagLength = 16;
    public const int TotalLength = HeaderLength + PlaintextLength + TagLength;

    public static byte[] Seal(ReadOnlySpan<byte> key, uint sessionId, ulong counter, MotionKind kind, short dx, short dy)
    {
        var packet = new byte[TotalLength];
        BinaryPrimitives.WriteUInt32BigEndian(packet, sessionId);
        BinaryPrimitives.WriteUInt64BigEndian(packet.AsSpan(4), counter);

        Span<byte> plain = stackalloc byte[PlaintextLength];
        plain[0] = (byte)kind;
        BinaryPrimitives.WriteInt16BigEndian(plain[1..], dx);
        BinaryPrimitives.WriteInt16BigEndian(plain[3..], dy);

        using var aes = new AesGcm(key, TagLength);
        aes.Encrypt(packet.AsSpan(0, HeaderLength), plain, packet.AsSpan(HeaderLength, PlaintextLength),
            packet.AsSpan(HeaderLength + PlaintextLength, TagLength), packet.AsSpan(0, HeaderLength));
        return packet;
    }

    /// <summary>Reads the session id without authenticating, so the caller can pick the right key.</summary>
    public static bool TryReadSessionId(ReadOnlySpan<byte> datagram, out uint sessionId)
    {
        sessionId = 0;
        if (datagram.Length != TotalLength) return false;
        sessionId = BinaryPrimitives.ReadUInt32BigEndian(datagram);
        return true;
    }

    /// <summary>Verifies and decrypts a datagram. Returns false for any problem; callers must stay silent.</summary>
    public static bool TryOpen(ReadOnlySpan<byte> key, ReadOnlySpan<byte> datagram,
        out ulong counter, out MotionKind kind, out short dx, out short dy)
    {
        counter = 0; kind = 0; dx = 0; dy = 0;
        if (datagram.Length != TotalLength) return false;

        Span<byte> plain = stackalloc byte[PlaintextLength];
        try
        {
            using var aes = new AesGcm(key, TagLength);
            aes.Decrypt(datagram[..HeaderLength],
                datagram.Slice(HeaderLength, PlaintextLength),
                datagram.Slice(HeaderLength + PlaintextLength, TagLength),
                plain, datagram[..HeaderLength]);
        }
        catch (CryptographicException)
        {
            return false;
        }

        if (plain[0] < 1 || plain[0] > 3) return false;
        counter = BinaryPrimitives.ReadUInt64BigEndian(datagram[4..]);
        kind = (MotionKind)plain[0];
        dx = BinaryPrimitives.ReadInt16BigEndian(plain[1..]);
        dy = BinaryPrimitives.ReadInt16BigEndian(plain[3..]);
        return true;
    }
}
