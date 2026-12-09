namespace RemoteControlForPc.Core.Input;

/// <summary>
/// Releases everything if the phone goes quiet. Call Touch on every message from the phone
/// (from any thread) and Check on a timer (for example every 500 ms).
/// </summary>
public sealed class Watchdog
{
    private readonly InputDispatcher _dispatcher;
    private readonly long _timeoutTicks;
    private readonly Func<DateTimeOffset> _now;
    private long _lastTicks;
    private int _fired;

    public Watchdog(InputDispatcher dispatcher, TimeSpan timeout, Func<DateTimeOffset>? clock = null)
    {
        _dispatcher = dispatcher;
        _timeoutTicks = timeout.Ticks;
        _now = clock ?? (() => DateTimeOffset.UtcNow);
        _lastTicks = _now().UtcTicks;
    }

    public void Touch()
    {
        Interlocked.Exchange(ref _lastTicks, _now().UtcTicks);
        Volatile.Write(ref _fired, 0);
    }

    /// <returns>True when this call released held input.</returns>
    public bool Check()
    {
        if (_now().UtcTicks - Interlocked.Read(ref _lastTicks) < _timeoutTicks) return false;
        if (Interlocked.Exchange(ref _fired, 1) == 1) return false;
        bool held = _dispatcher.AnythingHeld;
        _dispatcher.ReleaseAll();
        return held;
    }
}
