// Headless server for interop tests: listens on loopback only (no firewall prompt), logs every injected input
// to stdout instead of moving the real pointer, auto-approves code pairing and keeps a pairing link available.
// Run by scripts/interop-test.ps1; reads stdin until it closes or says "quit".

using System.Net;
using RemoteControlForPc.Core.Input;
using RemoteControlForPc.Core.Net;
using RemoteControlForPc.Core.Protocol;
using RemoteControlForPc.Core.Security;

Console.OutputEncoding = new System.Text.UTF8Encoding(false);
var log = TextWriter.Synchronized(Console.Out);
using var cert = CertificateStore.CreateSelfSigned("INTEROP");
var fingerprint = CertificateStore.Fingerprint(cert).ToLowerInvariant();
var devices = new DeviceStore(null);
var pairing = new PairingManager();

using var server = new RemoteControlServer(cert, devices, pairing, new InputDispatcher(new LoggingInjector(log)),
    new IPEndPoint(IPAddress.Loopback, RemoteControlServer.DefaultTcpPort),
    new IPEndPoint(IPAddress.Loopback, RemoteControlServer.DefaultUdpPort))
{
    Log = m => log.WriteLine("LOG " + m),
};

pairing.ApprovalHandler = async info =>
{
    log.WriteLine($"APPROVAL {info.Code} {info.DeviceName}");
    await Task.Delay(500);                       // a person takes a moment to click Allow
    return true;
};

server.Start();
log.WriteLine($"READY tcp={server.TcpPort} udp={server.UdpPort} fp={fingerprint}");

// Keep a one-time pairing link available at all times.
using var reopen = new Timer(_ =>
{
    if (pairing.IsOpen) return;
    log.WriteLine($"LINK pcremote://127.0.0.1:{server.TcpPort}?fp={fingerprint}&t={pairing.Open(TimeSpan.FromMinutes(30))}");
}, null, 0, 200);

// Stop on an explicit "quit" line or after 10 minutes. End of input alone (no console attached) does not stop it.
using var cts = new CancellationTokenSource(TimeSpan.FromMinutes(10));
_ = Task.Run(() =>
{
    string? line;
    while ((line = Console.In.ReadLine()) is not null)
        if (line.Trim() == "quit") { cts.Cancel(); return; }
});
try { await Task.Delay(Timeout.Infinite, cts.Token); }
catch (OperationCanceledException) { }

internal sealed class LoggingInjector(TextWriter log) : IInputInjector
{
    public void MoveBy(int dx, int dy) => log.WriteLine($"INPUT move {dx},{dy}");
    public void Scroll(int horizontal, int vertical) => log.WriteLine($"INPUT scroll {horizontal},{vertical}");
    public void Button(MouseButton button, bool down) => log.WriteLine($"INPUT btn {button} {(down ? "down" : "up")}");
    public void Key(KeyStroke key) => log.WriteLine($"INPUT key {key.Code:X}{(key.Extended ? "e" : "")}{(key.Virtual ? "v" : "")} {(key.Up ? "up" : "down")}");
    public void Text(string text) => log.WriteLine($"INPUT text {text}");
    public void Media(MediaKey key) => log.WriteLine($"INPUT media {key}");
}
