using RemoteControlForPc.Core.Protocol;
using Xunit;

namespace RemoteControlForPc.Core.Tests;

public class MessagesTests
{
    private static byte[] Payload(byte[] frame) => frame[3..];

    [Fact]
    public void Button_round_trip()
    {
        var parsed = Messages.ParseButton(Payload(Messages.Button(MouseButton.X2, true)));
        Assert.Equal((MouseButton.X2, true), parsed);
    }

    [Theory]
    [InlineData(new byte[] { 0, 1 })]
    [InlineData(new byte[] { 6, 1 })]
    [InlineData(new byte[] { 1, 2 })]
    [InlineData(new byte[] { 1 })]
    public void Button_rejects_bad_payloads(byte[] p) => Assert.Null(Messages.ParseButton(p));

    [Fact]
    public void Key_round_trip_with_flags()
    {
        var key = new KeyStroke(0x4D, Extended: true, Up: true);
        Assert.Equal(key, Messages.ParseKey(Payload(Messages.Key(key))));
    }

    [Fact]
    public void Virtual_key_flag_round_trips()
    {
        var key = new KeyStroke(0x5A, Extended: false, Up: false, Virtual: true);          // VK_Z
        Assert.Equal(key, Messages.ParseKey(Payload(Messages.Key(key))));
        Assert.Equal(4, Payload(Messages.Key(key))[2]);
    }

    [Fact]
    public void Key_rejects_unknown_flag_bits() => Assert.Null(Messages.ParseKey([0, 1, 8]));

    [Fact]
    public void Text_round_trip_keeps_unicode()
    {
        const string s = "Zdravo, svijete! šđčćž привет 😀";
        Assert.Equal(s, Messages.ParseText(Payload(Messages.Text(s))));
    }

    [Fact]
    public void Text_rejects_invalid_utf8_and_oversize()
    {
        Assert.Null(Messages.ParseText([0xFF, 0xFE]));
        Assert.Null(Messages.ParseText(new byte[Messages.MaxTextBytes + 1]));
    }

    [Fact]
    public void Combo_round_trip()
    {
        KeyStroke[] keys = [new(0x1D, false, false), new(0x2E, false, false)];
        Assert.Equal(keys, Messages.ParseCombo(Payload(Messages.Combo(keys))));
    }

    [Fact]
    public void Combo_rejects_wrong_length_or_count()
    {
        Assert.Null(Messages.ParseCombo([2, 0, 1, 0]));            // says 2 keys, has 1
        Assert.Null(Messages.ParseCombo([0]));                     // empty combo
        Assert.Null(Messages.ParseCombo([(byte)(Messages.MaxComboKeys + 1)]));
    }

    [Fact]
    public void MoveScroll_round_trip_with_negative_values()
    {
        var parsed = Messages.ParseMoveScroll(Payload(Messages.MoveScroll(MotionKind.Scroll, -120, 32767)));
        Assert.Equal((MotionKind.Scroll, (short)-120, (short)32767), parsed);
    }

    [Fact]
    public void Ping_round_trip() =>
        Assert.Equal(0x0102030405060708UL, Messages.ParseTimestamp(Payload(Messages.Ping(0x0102030405060708UL))));

    [Fact]
    public void Hello_round_trip()
    {
        var hello = new HelloMessage(1, Enumerable.Range(0, 16).Select(i => (byte)i).ToArray(), "Pixel 8", [9, 8, 7]);
        var parsed = Messages.ParseHello(Payload(Messages.Hello(hello)));
        Assert.NotNull(parsed);
        Assert.Equal(hello.Version, parsed!.Version);
        Assert.Equal(hello.DeviceId, parsed.DeviceId);
        Assert.Equal(hello.Name, parsed.Name);
        Assert.Equal(hello.Token, parsed.Token);
    }

    [Fact]
    public void Hello_rejects_truncated_and_trailing_bytes()
    {
        var p = Payload(Messages.Hello(new HelloMessage(1, new byte[16], "x", [1])));
        Assert.Null(Messages.ParseHello(p[..^1]));
        Assert.Null(Messages.ParseHello(p.Append((byte)0).ToArray()));
    }

    [Fact]
    public void PairRequest_round_trip_with_empty_token()
    {
        var req = new PairRequestMessage(1, new byte[16], "Phone", new byte[16], []);
        var parsed = Messages.ParsePairRequest(Payload(Messages.PairRequest(req)));
        Assert.NotNull(parsed);
        Assert.Equal("Phone", parsed!.Name);
        Assert.Empty(parsed.OneTimeToken);
    }

    [Fact]
    public void Every_parser_survives_random_garbage()
    {
        var rng = new Random(1234);
        for (int i = 0; i < 2000; i++)
        {
            var junk = new byte[rng.Next(0, 70)];
            rng.NextBytes(junk);
            _ = Messages.ParseButton(junk); _ = Messages.ParseKey(junk); _ = Messages.ParseText(junk);
            _ = Messages.ParseMedia(junk); _ = Messages.ParseCombo(junk); _ = Messages.ParseMoveScroll(junk);
            _ = Messages.ParseHello(junk); _ = Messages.ParsePairRequest(junk); _ = Messages.ParseTimestamp(junk);
        }
    }
}
