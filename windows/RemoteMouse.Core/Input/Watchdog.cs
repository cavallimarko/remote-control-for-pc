namespace RemoteMouse.Core.Input;

/// <summary>
/// Releases everything if the phone goes quiet. Call Touch on every message from the phone
/// and Check on a timer (for example every 500 ms).
/// </summary>
public sealed class Watchdog
{
    private readonly InputDispatcher _dispatcher;
    private readonly TimeSpan _timeout;
    private readonly Func<DateTimeOffset> _now;
    private DateTimeOffset _last;
    private bool _fired;

    public Watchdog(InputDispatcher dispatcher, TimeSpan timeout, Func<DateTimeOffset>? clock = null)
    {
        _dispatcher = dispatcher;
        _timeout = timeout;
        _now = clock ?? (() => DateTimeOffset.UtcNow);
        _last = _now();
    }

    public void Touch()
    {
        _last = _now();
        _fired = false;
    }

    /// <returns>True when this call released held input.</returns>
    public bool Check()
    {
        if (_fired || _now() - _last < _timeout) return false;
        _fired = true;
        bool held = _dispatcher.AnythingHeld;
        _dispatcher.ReleaseAll();
        return held;
    }
}
