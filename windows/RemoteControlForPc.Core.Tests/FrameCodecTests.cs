using RemoteControlForPc.Core.Protocol;
using Xunit;

namespace RemoteControlForPc.Core.Tests;

public class FrameCodecTests
{
    [Fact]
    public void Round_trips_a_frame()
    {
        var bytes = FrameCodec.Encode(MessageType.Text, [1, 2, 3]);
        Assert.Equal(new byte[] { 0, 4, 0x04, 1, 2, 3 }, bytes);

        var status = FrameCodec.TryDecode(bytes, out var frame, out var consumed);
        Assert.Equal(FrameCodec.DecodeStatus.Ok, status);
        Assert.Equal(MessageType.Text, frame.Type);
        Assert.Equal(new byte[] { 1, 2, 3 }, frame.Payload);
        Assert.Equal(bytes.Length, consumed);
    }

    [Fact]
    public void Waits_for_more_bytes_when_frame_is_split()
    {
        var bytes = FrameCodec.Encode(MessageType.Ping, new byte[8]);
        for (int cut = 0; cut < bytes.Length; cut++)
            Assert.Equal(FrameCodec.DecodeStatus.NeedMore, FrameCodec.TryDecode(bytes.AsSpan(0, cut), out _, out _));
    }

    [Fact]
    public void Decodes_two_frames_in_one_buffer()
    {
        var a = FrameCodec.Encode(MessageType.ReleaseAll, []);
        var b = Messages.Button(MouseButton.Left, true);
        var both = a.Concat(b).ToArray();

        Assert.Equal(FrameCodec.DecodeStatus.Ok, FrameCodec.TryDecode(both, out var f1, out var used));
        Assert.Equal(MessageType.ReleaseAll, f1.Type);
        Assert.Equal(FrameCodec.DecodeStatus.Ok, FrameCodec.TryDecode(both.AsSpan(used), out var f2, out _));
        Assert.Equal(MessageType.Button, f2.Type);
    }

    [Theory]
    [InlineData(new byte[] { 0, 0 })]                 // zero length
    [InlineData(new byte[] { 0x40, 0x01, 0x02 })]     // length 16385 > max
    [InlineData(new byte[] { 0, 1, 0xEE })]           // unknown type
    public void Rejects_corrupt_streams(byte[] data)
    {
        Assert.Equal(FrameCodec.DecodeStatus.Invalid, FrameCodec.TryDecode(data, out _, out _));
    }

    [Fact]
    public void Refuses_to_encode_oversized_payload()
    {
        Assert.Throws<ArgumentException>(() => FrameCodec.Encode(MessageType.Text, new byte[FrameCodec.MaxLength]));
    }
}
