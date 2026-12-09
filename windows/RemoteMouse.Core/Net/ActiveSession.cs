using System.Security.Cryptography;

namespace RemoteMouse.Core.Net;

/// <summary>The one phone currently allowed to control the PC, plus the key for its UDP motion packets.</summary>
public sealed class ActiveSession
{
    private long _lastCounter;

    public ActiveSession(string deviceName)
    {
        DeviceName = deviceName;
        Id = BitConverter.ToUInt32(RandomNumberGenerator.GetBytes(4));
        Key = RandomNumberGenerator.GetBytes(32);
    }

    public string DeviceName { get; }
    public uint Id { get; }
    public byte[] Key { get; }
    internal CancellationTokenSource Cancel { get; } = new();

    /// <summary>Accepts a counter only if it is greater than every counter accepted before (blocks replays and reordering).</summary>
    public bool AcceptCounter(ulong counter)
    {
        if (counter == 0 || counter > long.MaxValue) return false;
        long c = (long)counter;
        while (true)
        {
            long last = Interlocked.Read(ref _lastCounter);
            if (c <= last) return false;
            if (Interlocked.CompareExchange(ref _lastCounter, c, last) == last) return true;
        }
    }
}
