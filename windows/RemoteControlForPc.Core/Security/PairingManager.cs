using System.Security.Cryptography;

namespace RemoteControlForPc.Core.Security;

public sealed record PairingRequestInfo(string DeviceName, string Code);

public enum PairingOutcome { Accepted, Denied, Closed }

/// <summary>
/// Decides whether a phone may pair. Pairing only works while the "Add a phone" window is open
/// (Open … Close), so nobody on the network can trigger prompts at other times.
/// </summary>
public sealed class PairingManager
{
    private readonly object _gate = new();
    private readonly Func<DateTimeOffset> _now;
    private string? _token;
    private DateTimeOffset _expires;
    private int _approvalPending;

    public PairingManager(Func<DateTimeOffset>? clock = null) => _now = clock ?? (() => DateTimeOffset.UtcNow);

    /// <summary>Set by the UI: shows the 6-digit code and returns whether the user clicked Allow.</summary>
    public Func<PairingRequestInfo, Task<bool>>? ApprovalHandler { get; set; }

    public bool IsOpen
    {
        get { lock (_gate) return _token is not null && _now() < _expires; }
    }

    /// <summary>Opens pairing and returns a fresh one-time token (base64url) for the QR code.</summary>
    public string Open(TimeSpan lifetime)
    {
        lock (_gate)
        {
            _token = Convert.ToBase64String(RandomNumberGenerator.GetBytes(16)).TrimEnd('=').Replace('+', '-').Replace('/', '_');
            _expires = _now() + lifetime;
            return _token;
        }
    }

    public void Close()
    {
        lock (_gate) _token = null;
    }

    public async Task<PairingOutcome> AuthorizeAsync(string deviceName, byte[] clientNonce, byte[] oneTimeToken, byte[] certificateDer)
    {
        lock (_gate)
        {
            if (_token is null || _now() >= _expires) return PairingOutcome.Closed;

            if (oneTimeToken.Length > 0)
            {
                var given = System.Text.Encoding.UTF8.GetBytes(System.Text.Encoding.UTF8.GetString(oneTimeToken));
                var expected = System.Text.Encoding.UTF8.GetBytes(_token);
                bool ok = CryptographicOperations.FixedTimeEquals(given, expected);
                if (!ok) return PairingOutcome.Denied;
                _token = null;                       // single use
                return PairingOutcome.Accepted;
            }
        }

        var handler = ApprovalHandler;
        if (handler is null) return PairingOutcome.Denied;
        if (Interlocked.CompareExchange(ref _approvalPending, 1, 0) != 0) return PairingOutcome.Denied;   // one prompt at a time
        try
        {
            bool allowed = await handler(new PairingRequestInfo(deviceName, Code(certificateDer, clientNonce))).ConfigureAwait(false);
            if (!allowed) return PairingOutcome.Denied;
            lock (_gate) _token = null;              // approving ends this pairing session too
            return PairingOutcome.Accepted;
        }
        finally
        {
            Volatile.Write(ref _approvalPending, 0);
        }
    }

    /// <summary>The 6-digit code both screens show: first 3 bytes of SHA-256(certDer || clientNonce), mod 1,000,000.</summary>
    public static string Code(byte[] certificateDer, byte[] clientNonce)
    {
        var hash = SHA256.HashData([.. certificateDer, .. clientNonce]);
        int value = (hash[0] << 16 | hash[1] << 8 | hash[2]) % 1_000_000;
        return value.ToString("D6");
    }
}
