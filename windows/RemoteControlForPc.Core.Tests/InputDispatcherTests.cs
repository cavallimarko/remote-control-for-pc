using RemoteControlForPc.Core.Input;
using RemoteControlForPc.Core.Protocol;
using Xunit;

namespace RemoteControlForPc.Core.Tests;

public class InputDispatcherTests
{
    private readonly FakeInjector _fake = new();
    private readonly InputDispatcher _d;

    public InputDispatcherTests() => _d = new InputDispatcher(_fake);

    [Fact]
    public void Sub_pixel_movement_accumulates_instead_of_being_lost()
    {
        for (int i = 0; i < 4; i++) _d.Move(4, 0);   // 4 x 1/4 px = 1 px
        Assert.Equal(["move 1,0"], _fake.Calls);
    }

    [Fact]
    public void Negative_sub_pixel_movement_accumulates_toward_zero()
    {
        _d.Move(-8, 0); _d.Move(-8, 0);
        Assert.Equal(["move -1,0"], _fake.Calls);
        _d.Move(-8, 0);                               // half a pixel left over, nothing sent
        Assert.Single(_fake.Calls);
    }

    [Fact]
    public void Tracks_buttons_and_ignores_duplicates()
    {
        _d.Button(MouseButton.Left, true);
        _d.Button(MouseButton.Left, true);
        _d.Button(MouseButton.Left, false);
        _d.Button(MouseButton.Left, false);
        Assert.Equal(["btn Left down", "btn Left up"], _fake.Calls);
    }

    [Fact]
    public void ReleaseAll_releases_held_buttons_and_keys()
    {
        _d.Button(MouseButton.Left, true);
        _d.Key(new KeyStroke(0x1D, false, false));         // Ctrl down
        _d.Key(new KeyStroke(0x38, true, false));          // right Alt down
        Assert.True(_d.AnythingHeld);
        _fake.Calls.Clear();

        _d.ReleaseAll();

        Assert.False(_d.AnythingHeld);
        Assert.Contains("btn Left up", _fake.Calls);
        Assert.Contains("key 1D up", _fake.Calls);
        Assert.Contains("key 38e up", _fake.Calls);
        Assert.Equal(3, _fake.Calls.Count);
    }

    [Fact]
    public void Combo_presses_in_order_and_releases_in_reverse()
    {
        _d.Combo([new KeyStroke(0x1D, false, false), new KeyStroke(0x2E, false, false)]);   // Ctrl+C
        Assert.Equal(["key 1D down", "key 2E down", "key 2E up", "key 1D up"], _fake.Calls);
        Assert.False(_d.AnythingHeld);
    }

    [Fact]
    public void Virtual_and_scan_keys_with_the_same_number_are_tracked_separately()
    {
        _d.Key(new KeyStroke(0x1D, false, false));                          // scan 0x1D
        _d.Key(new KeyStroke(0x1D, false, false, Virtual: true));           // VK 0x1D
        _fake.Calls.Clear();
        _d.ReleaseAll();
        Assert.Equal(2, _fake.Calls.Count);
        Assert.Contains("key 1D up", _fake.Calls);
        Assert.Contains("key 1Dv up", _fake.Calls);
    }

    [Fact]
    public void Release_of_a_key_that_is_not_held_is_ignored()
    {
        _d.Key(new KeyStroke(0x1D, false, true));
        Assert.Empty(_fake.Calls);
    }

    [Fact]
    public void Apply_routes_frames_and_rejects_malformed_ones()
    {
        Assert.True(_d.Apply(new Frame(MessageType.Button, [1, 1])));
        Assert.True(_d.Apply(new Frame(MessageType.Media, [(byte)MediaKey.Mute])));
        Assert.False(_d.Apply(new Frame(MessageType.Button, [9, 9])));
        Assert.False(_d.Apply(new Frame(MessageType.Hello, [])));       // not an input message
        Assert.Equal(["btn Left down", "media Mute"], _fake.Calls);
    }

    [Fact]
    public void Watchdog_releases_after_silence_and_only_once()
    {
        var now = DateTimeOffset.UnixEpoch;
        var dog = new Watchdog(_d, TimeSpan.FromSeconds(3), () => now);
        _d.Button(MouseButton.Left, true);

        now += TimeSpan.FromSeconds(2.9);
        Assert.False(dog.Check());
        Assert.True(_d.AnythingHeld);

        now += TimeSpan.FromSeconds(0.2);
        Assert.True(dog.Check());
        Assert.False(_d.AnythingHeld);
        Assert.False(dog.Check());                                      // does not fire again

        dog.Touch();                                                    // phone came back
        _d.Button(MouseButton.Right, true);
        now += TimeSpan.FromSeconds(3.1);
        Assert.True(dog.Check());
    }
}
