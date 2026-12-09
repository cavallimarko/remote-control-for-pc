using System.Net;
using System.Net.Security;
using System.Net.Sockets;
using System.Security.Cryptography;
using System.Security.Cryptography.X509Certificates;
using RemoteControlForPc.Core.Input;
using RemoteControlForPc.Core.Net;
using RemoteControlForPc.Core.Protocol;
using RemoteControlForPc.Core.Security;
using Xunit;

namespace RemoteControlForPc.Core.Tests;

/// <summary>End-to-end over loopback with real TLS and UDP sockets and a fake injector.</summary>
public sealed class ServerIntegrationTests : IDisposable
{
    private static readonly X509Certificate2 Cert = CertificateStore.CreateSelfSigned("TEST");

    private readonly FakeInjector _fake = new();
    private readonly DeviceStore _devices = new(null);
    private readonly PairingManager _pairing = new();
    private readonly RemoteControlServer _server;
    private readonly byte[] _deviceId = RandomNumberGenerator.GetBytes(16);

    public ServerIntegrationTests()
    {
        _server = new RemoteControlServer(Cert, _devices, _pairing, new InputDispatcher(_fake),
            new IPEndPoint(IPAddress.Loopback, 0), new IPEndPoint(IPAddress.Loopback, 0));
        _server.Start();
    }

    public void Dispose() => _server.Dispose();

    private sealed record Client(TcpClient Tcp, SslStream Tls, FrameReader Reader, X509Certificate? ServerCert) : IDisposable
    {
        public void Dispose() { Tls.Dispose(); Tcp.Dispose(); }
        public async Task SendAsync(byte[] frame) => await Tls.WriteAsync(frame);
        public async Task<Frame?> ReadAsync(int ms = 3000)
        {
            using var cts = new CancellationTokenSource(ms);
            return await Reader.ReadAsync(cts.Token);
        }
    }

    private async Task<Client> ConnectAsync()
    {
        var tcp = new TcpClient();
        await tcp.ConnectAsync(IPAddress.Loopback, _server.TcpPort);
        X509Certificate? seen = null;
        var tls = new SslStream(tcp.GetStream(), false, (_, cert, _, _) => { seen = cert; return true; });
        await tls.AuthenticateAsClientAsync("remotecontrolforpc");
        return new Client(tcp, tls, new FrameReader(tls), seen);
    }

    private async Task<(Client client, byte[] token, uint sessionId, byte[] key)> PairAsync(string oneTimeToken)
    {
        var client = await ConnectAsync();
        await client.SendAsync(Messages.PairRequest(new PairRequestMessage(1, _deviceId, "Test phone", new byte[16],
            System.Text.Encoding.UTF8.GetBytes(oneTimeToken))));
        var result = await client.ReadAsync();
        Assert.Equal(MessageType.PairResult, result!.Value.Type);
        Assert.Equal(1, result.Value.Payload[0]);
        var token = result.Value.Payload[2..];
        var sk = await client.ReadAsync();
        Assert.Equal(MessageType.SessionKey, sk!.Value.Type);
        var sessionId = System.Buffers.Binary.BinaryPrimitives.ReadUInt32BigEndian(sk.Value.Payload);
        return (client, token, sessionId, sk.Value.Payload[4..]);
    }

    private async Task<Frame?> HelloAsync(Client c, byte[] token)
    {
        await c.SendAsync(Messages.Hello(new HelloMessage(1, _deviceId, "Test phone", token)));
        return await c.ReadAsync();
    }

    private async Task WaitForAsync(Func<bool> condition)
    {
        for (int i = 0; i < 100 && !condition(); i++) await Task.Delay(30);
        Assert.True(condition());
    }

    [Fact]
    public async Task Pairing_is_refused_while_the_pairing_window_is_closed()
    {
        using var c = await ConnectAsync();
        await c.SendAsync(Messages.PairRequest(new PairRequestMessage(1, _deviceId, "x", new byte[16], [])));
        var r = await c.ReadAsync();
        Assert.Equal(MessageType.PairResult, r!.Value.Type);
        Assert.Equal(0, r.Value.Payload[0]);
        Assert.Empty(_devices.List());
    }

    [Fact]
    public async Task Pairing_with_a_wrong_one_time_token_is_refused()
    {
        _pairing.Open(TimeSpan.FromMinutes(1));
        using var c = await ConnectAsync();
        await c.SendAsync(Messages.PairRequest(new PairRequestMessage(1, _deviceId, "x", new byte[16], "nope"u8.ToArray())));
        var r = await c.ReadAsync();
        Assert.Equal(0, r!.Value.Payload[0]);
        Assert.Empty(_devices.List());
    }

    [Fact]
    public async Task Pairing_by_qr_token_then_input_flows_and_token_is_single_use()
    {
        var oneTime = _pairing.Open(TimeSpan.FromMinutes(1));
        var (client, _, _, _) = await PairAsync(oneTime);
        using (client)
        {
            await client.SendAsync(Messages.Button(MouseButton.Left, true));
            await client.SendAsync(Messages.Button(MouseButton.Left, false));
            await WaitForAsync(() => _fake.Calls.Count >= 2);
            Assert.Equal(["btn Left down", "btn Left up"], _fake.Calls.ToArray());
        }

        using var second = await ConnectAsync();                // same token again
        await second.SendAsync(Messages.PairRequest(new PairRequestMessage(1, RandomNumberGenerator.GetBytes(16), "y", new byte[16],
            System.Text.Encoding.UTF8.GetBytes(oneTime))));
        Assert.Equal(0, (await second.ReadAsync())!.Value.Payload[0]);
    }

    [Fact]
    public async Task Pairing_by_code_requires_the_user_to_allow_and_shows_the_same_code_the_phone_computes()
    {
        string? shown = null;
        _pairing.Open(TimeSpan.FromMinutes(1));
        _pairing.ApprovalHandler = info => { shown = info.Code; return Task.FromResult(true); };

        using var c = await ConnectAsync();
        var nonce = RandomNumberGenerator.GetBytes(16);
        await c.SendAsync(Messages.PairRequest(new PairRequestMessage(1, _deviceId, "Code phone", nonce, [])));
        var r = await c.ReadAsync();
        Assert.Equal(1, r!.Value.Payload[0]);
        Assert.Equal(PairingManager.Code(c.ServerCert!.GetRawCertData(), nonce), shown);
        Assert.Single(_devices.List());
    }

    [Fact]
    public async Task Denied_code_pairing_stores_nothing()
    {
        _pairing.Open(TimeSpan.FromMinutes(1));
        _pairing.ApprovalHandler = _ => Task.FromResult(false);
        using var c = await ConnectAsync();
        await c.SendAsync(Messages.PairRequest(new PairRequestMessage(1, _deviceId, "x", new byte[16], [])));
        Assert.Equal(0, (await c.ReadAsync())!.Value.Payload[0]);
        Assert.Empty(_devices.List());
    }

    [Fact]
    public async Task Unpaired_hello_is_rejected_and_input_frames_before_auth_do_nothing()
    {
        using var a = await ConnectAsync();
        var reply = await HelloAsync(a, new byte[32]);
        Assert.Equal(MessageType.Error, reply!.Value.Type);
        Assert.Equal(ErrorCode.Unauthorized, reply.Value.Payload[0]);

        using var b = await ConnectAsync();
        await b.SendAsync(Messages.Button(MouseButton.Left, true));          // no auth first
        Assert.Null(await b.ReadAsync());                                    // server hangs up
        Assert.Empty(_fake.Calls);
    }

    [Fact]
    public async Task Returning_phone_authenticates_with_token_and_gets_a_session_key()
    {
        var (first, token, _, _) = await PairAsync(_pairing.Open(TimeSpan.FromMinutes(1)));
        first.Dispose();

        using var c = await ConnectAsync();
        var sk = await HelloAsync(c, token);
        Assert.Equal(MessageType.SessionKey, sk!.Value.Type);
        Assert.Equal(36, sk.Value.Payload.Length);

        await c.SendAsync(Messages.Ping(77));
        var pong = await c.ReadAsync();
        Assert.Equal(MessageType.Pong, pong!.Value.Type);
        Assert.Equal(77UL, Messages.ParseTimestamp(pong.Value.Payload));
    }

    [Fact]
    public async Task Revoked_device_can_no_longer_connect()
    {
        var (first, token, _, _) = await PairAsync(_pairing.Open(TimeSpan.FromMinutes(1)));
        first.Dispose();
        _devices.Revoke(Convert.ToHexString(_deviceId));

        using var c = await ConnectAsync();
        var reply = await HelloAsync(c, token);
        Assert.Equal(MessageType.Error, reply!.Value.Type);
    }

    [Fact]
    public async Task Udp_motion_moves_the_pointer_and_replays_and_forgeries_are_ignored()
    {
        var (client, _, sessionId, key) = await PairAsync(_pairing.Open(TimeSpan.FromMinutes(1)));
        using (client)
        {
            using var udp = new UdpClient();
            udp.Connect(IPAddress.Loopback, _server.UdpPort);

            var good = MotionPacket.Seal(key, sessionId, 1, MotionKind.Move, 32, 16);       // 2 px, 1 px
            await udp.SendAsync(good);
            await WaitForAsync(() => _fake.Calls.Contains("move 2,1"));

            _fake.Calls.Clear();
            await udp.SendAsync(good);                                                       // replay
            await udp.SendAsync(MotionPacket.Seal(new byte[32], sessionId, 2, MotionKind.Move, 160, 160));   // wrong key
            await udp.SendAsync(MotionPacket.Seal(key, sessionId + 1, 3, MotionKind.Move, 160, 160));        // wrong session
            await udp.SendAsync(MotionPacket.Seal(key, sessionId, 4, MotionKind.Scroll, 0, 120));            // real one, last
            await WaitForAsync(() => _fake.Calls.Contains("scroll 0,120"));
            Assert.Equal(["scroll 0,120"], _fake.Calls.ToArray());
        }
    }

    [Fact]
    public async Task A_udp_probe_is_answered_over_tcp_and_moves_nothing()
    {
        var (client, _, sessionId, key) = await PairAsync(_pairing.Open(TimeSpan.FromMinutes(1)));
        using (client)
        {
            using var udp = new UdpClient();
            udp.Connect(IPAddress.Loopback, _server.UdpPort);

            await udp.SendAsync(MotionPacket.Seal(new byte[32], sessionId, 1, MotionKind.Probe, 0, 0));   // wrong key: no answer
            await udp.SendAsync(MotionPacket.Seal(key, sessionId, 2, MotionKind.Probe, 0, 0));
            var reply = await client.ReadAsync();
            Assert.Equal(MessageType.UdpOk, reply!.Value.Type);
            Assert.Empty(_fake.Calls);

            // Motion sent as TCP frames works too (the fallback path) and shares the same pointer state.
            await client.SendAsync(Messages.MoveScroll(MotionKind.Move, 48, 32));
            await WaitForAsync(() => _fake.Calls.Contains("move 3,2"));
        }
    }

    [Fact]
    public async Task Dropping_the_connection_releases_held_buttons()
    {
        var (client, _, _, _) = await PairAsync(_pairing.Open(TimeSpan.FromMinutes(1)));
        await client.SendAsync(Messages.Button(MouseButton.Left, true));
        await client.SendAsync(Messages.Key(new KeyStroke(0x1D, false, false)));
        await WaitForAsync(() => _fake.Calls.Count == 2);

        client.Dispose();

        await WaitForAsync(() => _fake.Calls.Contains("btn Left up") && _fake.Calls.Contains("key 1D up"));
    }

    [Fact]
    public async Task A_new_phone_replaces_the_old_one_and_the_old_one_is_cut_off()
    {
        var (first, token, _, _) = await PairAsync(_pairing.Open(TimeSpan.FromMinutes(1)));
        using (first)
        {
            using var second = await ConnectAsync();
            Assert.Equal(MessageType.SessionKey, (await HelloAsync(second, token))!.Value.Type);
            Assert.Null(await first.ReadAsync());
        }
    }

    [Fact]
    public async Task Pausing_disconnects_and_refuses_new_connections()
    {
        var (first, token, _, _) = await PairAsync(_pairing.Open(TimeSpan.FromMinutes(1)));
        using (first)
        {
            _server.Paused = true;
            Assert.Null(await first.ReadAsync());

            using var c = await ConnectAsync();
            var reply = await HelloAsync(c, token);
            Assert.Equal(ErrorCode.Paused, reply!.Value.Payload[0]);
        }
    }
}
