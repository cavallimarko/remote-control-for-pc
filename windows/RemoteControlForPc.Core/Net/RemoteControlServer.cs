using System.Net;
using System.Net.Security;
using System.Net.Sockets;
using System.Security.Authentication;
using System.Security.Cryptography.X509Certificates;
using System.Text;
using RemoteControlForPc.Core.Input;
using RemoteControlForPc.Core.Protocol;
using RemoteControlForPc.Core.Security;

namespace RemoteControlForPc.Core.Net;

public static class ErrorCode
{
    public const byte Unauthorized = 1;
    public const byte Paused = 2;
    public const byte PairingClosed = 3;
    public const byte BadVersion = 4;
}

/// <summary>
/// TCP+TLS control channel and UDP motion channel. Only one phone controls the PC at a time.
/// Unauthenticated peers can do nothing except pair (while pairing is open) or present a device token.
/// </summary>
public sealed class RemoteControlServer : IDisposable
{
    public const int DefaultTcpPort = 47800;
    public const int DefaultUdpPort = 47801;

    public static readonly TimeSpan HandshakeTimeout = TimeSpan.FromSeconds(5);
    public static readonly TimeSpan FirstFrameTimeout = TimeSpan.FromSeconds(5);
    public static readonly TimeSpan IdleTimeout = TimeSpan.FromSeconds(15);
    public static readonly TimeSpan SilenceRelease = TimeSpan.FromSeconds(3);
    private const int MaxPreAuthConnections = 8;

    private readonly X509Certificate2 _cert;
    private readonly DeviceStore _devices;
    private readonly PairingManager _pairing;
    private readonly InputDispatcher _dispatcher;
    private readonly Watchdog _watchdog;
    private TcpListener _tcp;
    private UdpClient _udp;
    private CancellationTokenSource _gen = new();   // ends the accept and receive loops of the current sockets
    private readonly CancellationTokenSource _stop = new();
    private readonly SemaphoreSlim _preAuthSlots = new(MaxPreAuthConnections);
    private readonly object _sessionGate = new();
    private readonly Timer _watchdogTimer;
    private volatile ActiveSession? _active;
    private volatile bool _paused;

    public RemoteControlServer(X509Certificate2 cert, DeviceStore devices, PairingManager pairing, InputDispatcher dispatcher,
        IPEndPoint tcpEndpoint, IPEndPoint udpEndpoint)
    {
        _cert = cert;
        _devices = devices;
        _pairing = pairing;
        _dispatcher = dispatcher;
        _watchdog = new Watchdog(dispatcher, SilenceRelease);
        _tcp = new TcpListener(tcpEndpoint);
        _udp = new UdpClient(udpEndpoint);
        _watchdogTimer = new Timer(_ => _watchdog.Check(), null, Timeout.Infinite, Timeout.Infinite);
    }

    public Action<string>? Log { get; set; }
    public int TcpPort => ((IPEndPoint)_tcp.LocalEndpoint).Port;
    public int UdpPort => ((IPEndPoint)_udp.Client.LocalEndPoint!).Port;
    public string? ActiveDeviceName => _active?.DeviceName;
    public event Action? ActiveChanged;

    public bool Paused
    {
        get => _paused;
        set
        {
            _paused = value;
            if (value) DisconnectActive();
        }
    }

    public void Start()
    {
        TryDisableUdpConnReset();
        _tcp.Start();
        _watchdogTimer.Change(500, 500);
        StartLoops();
    }

    private void StartLoops()
    {
        var tcp = _tcp; var udp = _udp; var ct = _gen.Token;
        _ = Task.Run(() => AcceptLoopAsync(tcp, ct));
        _ = Task.Run(() => UdpLoopAsync(udp, ct));
    }

    /// <summary>
    /// Drops the current phone and opens fresh listening sockets on the same ports. After the PC sleeps or the network
    /// changes, the old sockets can be dead without any error, which leaves the phone unable to connect until the app restarts.
    /// </summary>
    public void Restart()
    {
        if (_stop.IsCancellationRequested) return;
        var tcpEp = (IPEndPoint)_tcp.LocalEndpoint;
        var udpEp = (IPEndPoint)_udp.Client.LocalEndPoint!;
        DisconnectActive();
        _gen.Cancel();
        try { _tcp.Stop(); } catch (SocketException) { }
        _udp.Dispose();
        _dispatcher.ReleaseAll();
        _gen = new CancellationTokenSource();
        for (int attempt = 0; ; attempt++)
        {
            try
            {
                _tcp = new TcpListener(tcpEp);
                _udp = new UdpClient(udpEp);
                break;
            }
            catch (SocketException) when (attempt < 10)
            {
                try { _tcp.Stop(); } catch (SocketException) { }
                Thread.Sleep(300);                                  // the old socket may still be closing
            }
        }
        TryDisableUdpConnReset();
        _tcp.Start();
        StartLoops();
        Log?.Invoke("listeners restarted");
    }

    public void DisconnectActive()
    {
        lock (_sessionGate)
        {
            _active?.Cancel.Cancel();
        }
    }

    public void Dispose()
    {
        _stop.Cancel();
        _gen.Cancel();
        _watchdogTimer.Dispose();
        _tcp.Stop();
        _udp.Dispose();
        DisconnectActive();
    }

    // ---------------- TCP ----------------

    private async Task AcceptLoopAsync(TcpListener tcp, CancellationToken ct)
    {
        while (!ct.IsCancellationRequested && !_stop.IsCancellationRequested)
        {
            TcpClient client;
            try { client = await tcp.AcceptTcpClientAsync(ct).ConfigureAwait(false); }
            catch (OperationCanceledException) { return; }
            catch (ObjectDisposedException) { return; }
            catch (SocketException) { if (ct.IsCancellationRequested) return; await Task.Delay(100, CancellationToken.None).ConfigureAwait(false); continue; }
            _ = Task.Run(() => HandleAsync(client));
        }
    }

    private async Task HandleAsync(TcpClient client)
    {
        using var _ = client;
        bool holdsSlot = await _preAuthSlots.WaitAsync(0).ConfigureAwait(false);
        if (!holdsSlot) return;                                     // too many unauthenticated connections: drop silently

        ActiveSession? session = null;
        try
        {
            client.NoDelay = true;
            await using var tls = new SslStream(client.GetStream(), false);
            using (var hs = CancellationTokenSource.CreateLinkedTokenSource(_stop.Token))
            {
                hs.CancelAfter(HandshakeTimeout);
                await tls.AuthenticateAsServerAsync(new SslServerAuthenticationOptions
                {
                    ServerCertificate = _cert,
                    ClientCertificateRequired = false,
                    EnabledSslProtocols = SslProtocols.Tls12 | SslProtocols.Tls13,
                }, hs.Token).ConfigureAwait(false);
            }

            var reader = new FrameReader(tls);
            var name = await AuthenticateAsync(tls, reader).ConfigureAwait(false);
            if (name is null) return;

            session = new ActiveSession(name);
            lock (_sessionGate)
            {
                var old = _active;
                old?.Cancel.Cancel();
                _dispatcher.ReleaseAll();                           // clean slate for the new phone
                _active = session;
            }
            _watchdog.Touch();
            _preAuthSlots.Release(); holdsSlot = false;
            ActiveChanged?.Invoke();
            Log?.Invoke($"connected: {name}");

            await tls.WriteAsync(Messages.SessionKey(session.Id, session.Key), _stop.Token).ConfigureAwait(false);
            await ServeAsync(tls, reader, session).ConfigureAwait(false);
        }
        catch (Exception e) when (e is IOException or InvalidDataException or OperationCanceledException
                                      or AuthenticationException or ObjectDisposedException or SocketException)
        {
            // Normal ways for a connection to end, but worth a line in the log when diagnosing.
            Log?.Invoke($"connection ended: {e.GetType().Name}: {e.Message} {e.InnerException?.Message}");
        }
        finally
        {
            if (holdsSlot) _preAuthSlots.Release();
            if (session is not null)
            {
                bool wasActive;
                lock (_sessionGate)
                {
                    wasActive = ReferenceEquals(_active, session);
                    if (wasActive) { _active = null; _dispatcher.ReleaseAll(); }
                }
                if (wasActive) { ActiveChanged?.Invoke(); Log?.Invoke($"disconnected: {session.DeviceName}"); }
            }
        }
    }

    /// <returns>The device name when the peer is authenticated, otherwise null (after replying with an error where useful).</returns>
    private async Task<string?> AuthenticateAsync(SslStream tls, FrameReader reader)
    {
        Frame? first;
        using (var cts = CancellationTokenSource.CreateLinkedTokenSource(_stop.Token))
        {
            cts.CancelAfter(FirstFrameTimeout);
            first = await reader.ReadAsync(cts.Token).ConfigureAwait(false);
        }
        if (first is null) return null;

        switch (first.Value.Type)
        {
            case MessageType.Hello:
            {
                var hello = Messages.ParseHello(first.Value.Payload);
                if (hello is null) return null;
                if (hello.Version != Messages.Version) { await SendErrorAsync(tls, ErrorCode.BadVersion, "unsupported version"); return null; }
                if (_paused) { await SendErrorAsync(tls, ErrorCode.Paused, "paused on the PC"); return null; }
                var device = _devices.Validate(hello.DeviceId, hello.Token);
                if (device is null)
                {
                    await Task.Delay(300, _stop.Token).ConfigureAwait(false);   // slow down guessing
                    await SendErrorAsync(tls, ErrorCode.Unauthorized, "not paired");
                    return null;
                }
                return device.Name;
            }
            case MessageType.PairRequest:
            {
                var req = Messages.ParsePairRequest(first.Value.Payload);
                if (req is null) return null;
                if (req.Version != Messages.Version) { await SendErrorAsync(tls, ErrorCode.BadVersion, "unsupported version"); return null; }
                var name = Sanitize(req.Name);
                var outcome = await _pairing.AuthorizeAsync(name, req.ClientNonce, req.OneTimeToken, _cert.RawData).ConfigureAwait(false);
                if (outcome != PairingOutcome.Accepted)
                {
                    await tls.WriteAsync(Messages.PairResult(false, []), _stop.Token).ConfigureAwait(false);
                    if (outcome == PairingOutcome.Closed) await SendErrorAsync(tls, ErrorCode.PairingClosed, "pairing is not open on the PC");
                    return null;
                }
                var token = _devices.Add(req.DeviceId, name);
                await tls.WriteAsync(Messages.PairResult(true, token), _stop.Token).ConfigureAwait(false);
                if (_paused) { await SendErrorAsync(tls, ErrorCode.Paused, "paused on the PC"); return null; }
                return name;
            }
            default:
                return null;
        }
    }

    private async Task ServeAsync(SslStream tls, FrameReader reader, ActiveSession session)
    {
        using var link = CancellationTokenSource.CreateLinkedTokenSource(_stop.Token, session.Cancel.Token);
        session.Attach(tls);
        while (true)
        {
            Frame? frame;
            using (var cts = CancellationTokenSource.CreateLinkedTokenSource(link.Token))
            {
                cts.CancelAfter(IdleTimeout);
                frame = await reader.ReadAsync(cts.Token).ConfigureAwait(false);
            }
            if (frame is null || _paused) return;

            _watchdog.Touch();
            switch (frame.Value.Type)
            {
                case MessageType.Ping:
                    if (Messages.ParseTimestamp(frame.Value.Payload) is not { } ts) return;
                    await session.WriteAsync(Messages.Pong(ts), link.Token).ConfigureAwait(false);
                    break;
                case MessageType.Pong:
                    break;
                default:
                    if (!_dispatcher.Apply(frame.Value)) return;    // unknown or malformed: protocol violation, hang up
                    break;
            }
        }
    }

    private async Task SendErrorAsync(Stream tls, byte code, string message)
    {
        try { await tls.WriteAsync(Messages.Error(code, message), _stop.Token).ConfigureAwait(false); }
        catch (Exception e) when (e is IOException or OperationCanceledException or ObjectDisposedException) { }
    }

    private static string Sanitize(string name)
    {
        var sb = new StringBuilder();
        foreach (var ch in name)
            if (!char.IsControl(ch)) sb.Append(ch);
        var s = sb.ToString().Trim();
        return s.Length == 0 ? "Phone" : s.Length > 40 ? s[..40] : s;
    }

    // ---------------- UDP ----------------

    private async Task UdpLoopAsync(UdpClient udp, CancellationToken ct)
    {
        while (!ct.IsCancellationRequested && !_stop.IsCancellationRequested)
        {
            UdpReceiveResult r;
            try { r = await udp.ReceiveAsync(ct).ConfigureAwait(false); }
            catch (OperationCanceledException) { return; }
            catch (ObjectDisposedException) { return; }
            catch (SocketException) { if (ct.IsCancellationRequested) return; await Task.Delay(100, CancellationToken.None).ConfigureAwait(false); continue; }

            if (_paused) continue;
            var datagram = r.Buffer;
            var s = _active;
            if (s is null || !MotionPacket.TryReadSessionId(datagram, out var id) || id != s.Id) continue;
            if (!MotionPacket.TryOpen(s.Key, datagram, out var counter, out var kind, out var dx, out var dy)) continue;
            if (!s.AcceptCounter(counter)) continue;

            _watchdog.Touch();
            switch (kind)
            {
                case MotionKind.Move: _dispatcher.Move(dx, dy); break;
                case MotionKind.Scroll: _dispatcher.Scroll(dx, dy); break;
                case MotionKind.Probe:                      // tell the phone over TCP that UDP gets through
                    try { await s.WriteAsync(Messages.UdpOk(), _stop.Token).ConfigureAwait(false); }
                    catch (Exception e) when (e is IOException or OperationCanceledException or ObjectDisposedException) { }
                    break;
            }
        }
    }

    /// <summary>On Windows an ICMP "port unreachable" can make UDP receive throw; turn that off.</summary>
    private void TryDisableUdpConnReset()
    {
        if (!OperatingSystem.IsWindows()) return;
        try { _udp.Client.IOControl(unchecked((int)0x9800000C), [0, 0, 0, 0], null); }
        catch (Exception e) when (e is SocketException or NotSupportedException) { }
    }
}
