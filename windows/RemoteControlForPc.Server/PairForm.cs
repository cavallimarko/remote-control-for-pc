using System.Security.Cryptography.X509Certificates;
using QRCoder;
using RemoteControlForPc.Core.Net;
using RemoteControlForPc.Core.Security;

namespace RemoteControlForPc.Server;

/// <summary>"Add a phone": shows the QR code, and the 6-digit code with Allow/Deny when a phone pairs by code. Pairing is only open while this window is.</summary>
public sealed class PairForm : Form
{
    private static readonly TimeSpan Lifetime = TimeSpan.FromMinutes(5);

    private readonly PairingManager _pairing;
    private readonly DeviceStore _devices;
    private readonly Label _status = new() { AutoSize = false, Height = 44, Dock = DockStyle.Top, TextAlign = ContentAlignment.MiddleCenter };
    private readonly Label _code = new() { AutoSize = false, Height = 52, Dock = DockStyle.Top, TextAlign = ContentAlignment.MiddleCenter, Font = new Font("Segoe UI", 26f), Visible = false };
    private readonly FlowLayoutPanel _buttons = new() { Height = 48, Dock = DockStyle.Top, Visible = false, FlowDirection = FlowDirection.LeftToRight, Padding = new Padding(60, 4, 0, 0) };
    private TaskCompletionSource<bool>? _decision;
    private int _devicesAtOpen;

    public PairForm(PairingManager pairing, DeviceStore devices, X509Certificate2 cert)
    {
        _pairing = pairing;
        _devices = devices;
        Text = "Remote Control for PC · Add a phone";
        FormBorderStyle = FormBorderStyle.FixedDialog;
        MaximizeBox = false;
        StartPosition = FormStartPosition.CenterScreen;
        ClientSize = new Size(360, 520);
        Font = new Font("Segoe UI", 10f);

        var ip = LanAddress.Primary();
        var token = pairing.Open(Lifetime);
        var fingerprint = CertificateStore.Fingerprint(cert);
        var host = ip?.ToString() ?? "<this PC's address>";
        var uri = $"pcremote://{host}:{RemoteControlServer.DefaultTcpPort}?fp={fingerprint}&t={token}";

        var qr = new PictureBox { Height = 300, Dock = DockStyle.Top, SizeMode = PictureBoxSizeMode.Zoom, BackColor = Color.White };
        using (var gen = new QRCodeGenerator())
        using (var data = gen.CreateQrCode(uri, QRCodeGenerator.ECCLevel.M))
        using (var ms = new MemoryStream(new PngByteQRCode(data).GetGraphic(8)))
            qr.Image = new Bitmap(ms);

        var title = new Label { Text = "Scan with the phone app", Font = new Font("Segoe UI", 13f, FontStyle.Bold), Height = 38, Dock = DockStyle.Top, TextAlign = ContentAlignment.MiddleCenter };
        var address = new Label
        {
            Text = ip is null ? "No network address found. Connect to Wi-Fi or Ethernet first." : $"Or choose this PC in the app, or enter {ip}",
            Height = 44, Dock = DockStyle.Top, TextAlign = ContentAlignment.MiddleCenter, ForeColor = Color.DimGray,
        };
        _status.Text = "Waiting for a phone…";

        var allow = new Button { Text = "Allow", Width = 110, Height = 36, DialogResult = DialogResult.None };
        var deny = new Button { Text = "Deny", Width = 110, Height = 36 };
        allow.Click += (_, _) => Decide(true);
        deny.Click += (_, _) => Decide(false);
        _buttons.Controls.AddRange([allow, deny]);

        // Docked top to bottom: the last control added sits at the top.
        Controls.Add(_buttons);
        Controls.Add(_code);
        Controls.Add(_status);
        Controls.Add(address);
        Controls.Add(qr);
        Controls.Add(title);

        _devicesAtOpen = devices.List().Count;
        pairing.ApprovalHandler = ShowRequest;
        devices.Changed += OnDevicesChanged;
        FormClosed += (_, _) =>
        {
            devices.Changed -= OnDevicesChanged;
            pairing.ApprovalHandler = null;
            pairing.Close();
            _decision?.TrySetResult(false);
        };
    }

    private Task<bool> ShowRequest(PairingRequestInfo info)
    {
        var tcs = new TaskCompletionSource<bool>(TaskCreationOptions.RunContinuationsAsynchronously);
        if (IsDisposed || !IsHandleCreated) return Task.FromResult(false);
        BeginInvoke(() =>
        {
            _decision = tcs;
            _status.Text = $"“{info.DeviceName}” wants to pair. Check that the phone shows this code:";
            _code.Text = $"{info.Code[..3]} {info.Code[3..]}";
            _code.Visible = _buttons.Visible = true;
        });
        return tcs.Task;
    }

    private void Decide(bool allowed)
    {
        _code.Visible = _buttons.Visible = false;
        _status.Text = allowed ? "Pairing…" : "Denied. Waiting for a phone…";
        _decision?.TrySetResult(allowed);
    }

    private void OnDevicesChanged()
    {
        if (IsDisposed || !IsHandleCreated) return;
        int count = _devices.List().Count;
        if (count < _devicesAtOpen) { _devicesAtOpen = count; return; }       // a phone was revoked, not added
        BeginInvoke(async () =>
        {
            _status.Text = "Phone paired. You can close this window.";
            await Task.Delay(1500);
            if (!IsDisposed) Close();
        });
    }
}
