using System.Security.Cryptography;
using RemoteControlForPc.Core.Protocol;
using Xunit;

namespace RemoteControlForPc.Core.Tests;

public class MotionPacketTests
{
    private static readonly byte[] Key = Enumerable.Range(0, 32).Select(i => (byte)(i * 7)).ToArray();

    [Fact]
    public void Datagram_is_33_bytes() =>
        Assert.Equal(33, MotionPacket.Seal(Key, 1, 1, MotionKind.Move, 1, 1).Length);

    [Fact]
    public void Round_trip()
    {
        var packet = MotionPacket.Seal(Key, 0xAABBCCDD, 42, MotionKind.Scroll, -240, 16);
        Assert.True(MotionPacket.TryReadSessionId(packet, out var session));
        Assert.Equal(0xAABBCCDDu, session);

        Assert.True(MotionPacket.TryOpen(Key, packet, out var counter, out var kind, out var dx, out var dy));
        Assert.Equal((42UL, MotionKind.Scroll, (short)-240, (short)16), (counter, kind, dx, dy));
    }

    [Fact]
    public void Plaintext_is_not_visible_in_the_datagram()
    {
        var packet = MotionPacket.Seal(Key, 1, 1, MotionKind.Move, 0x1234, 0x5678);
        Assert.DoesNotContain((byte)0x12, packet.AsSpan(MotionPacket.HeaderLength, MotionPacket.PlaintextLength).ToArray());
    }

    [Fact]
    public void Wrong_key_is_rejected()
    {
        var packet = MotionPacket.Seal(Key, 1, 1, MotionKind.Move, 5, 5);
        var other = (byte[])Key.Clone(); other[0] ^= 1;
        Assert.False(MotionPacket.TryOpen(other, packet, out _, out _, out _, out _));
    }

    [Fact]
    public void Flipping_any_single_bit_is_rejected()
    {
        var packet = MotionPacket.Seal(Key, 1, 7, MotionKind.Move, 5, -5);
        for (int i = 0; i < packet.Length * 8; i++)
        {
            var bad = (byte[])packet.Clone();
            bad[i / 8] ^= (byte)(1 << (i % 8));
            Assert.False(MotionPacket.TryOpen(Key, bad, out _, out _, out _, out _), $"bit {i} was accepted");
        }
    }

    [Fact]
    public void Wrong_length_is_rejected()
    {
        var packet = MotionPacket.Seal(Key, 1, 1, MotionKind.Move, 5, 5);
        Assert.False(MotionPacket.TryOpen(Key, packet[..^1], out _, out _, out _, out _));
        Assert.False(MotionPacket.TryOpen(Key, [.. packet, 0], out _, out _, out _, out _));
        Assert.False(MotionPacket.TryReadSessionId(packet[..10], out _));
    }

    [Fact]
    public void Random_garbage_is_rejected()
    {
        var rng = new Random(99);
        for (int i = 0; i < 500; i++)
        {
            var junk = RandomNumberGenerator.GetBytes(MotionPacket.TotalLength);
            Assert.False(MotionPacket.TryOpen(Key, junk, out _, out _, out _, out _));
        }
        _ = rng;
    }
}
