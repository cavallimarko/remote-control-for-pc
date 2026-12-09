using System.Net;
using Microsoft.Win32;
using RemoteControlForPc.Core.Input;
using RemoteControlForPc.Core.Net;
using RemoteControlForPc.Core.Security;
using RemoteControlForPc.Server.Native;

namespace RemoteControlForPc.Server;

/// <summary>The whole app lives here: a tray icon with a menu, the server, and the pairing and device windows.</summary>
public sealed class TrayApp : ApplicationContext
{
    private const string RunKeyPath = @"Software\Microsoft\Windows\CurrentVersion\Run";
    private const string RunValueName = "RemoteControlForPc";

    private readonly string _dataDir = Path.Combine(Environment.GetFolderPath(Environment.SpecialFolder.ApplicationData), "RemoteControlForPc");
    private readonly NotifyIcon _tray;
    private readonly RemoteControlServer _server;
    private readonly PairingManager _pairing = new();
    private readonly DeviceStore _devices;
    private readonly System.Security.Cryptography.X509Certificates.X509Certificate2 _cert;
    private readonly SynchronizationContext _ui;
    private readonly ToolStripMenuItem _status = new() { Enabled = false };
    private readonly ToolStripMenuItem _pause = new("Pause control") { CheckOnClick = true };
    private readonly ToolStripMenuItem _autostart = new("Start with Windows") { CheckOnClick = true };
    private readonly Icon _idle = TrayIcons.Idle(), _connected = TrayIcons.Connected(), _paused = TrayIcons.Paused();
    private MdnsAdvertiser? _mdns;
    private PairForm? _pairForm;
    private DevicesForm? _devicesForm;

    public TrayApp()
    {
        _ui = SynchronizationContext.Current ?? new WindowsFormsSynchronizationContext();
        _cert = CertificateStore.LoadOrCreate(Path.Combine(_dataDir, "server.cert"), new DpapiProtector());
        _devices = new DeviceStore(Path.Combine(_dataDir, "devices.json"));

        _server = new RemoteControlServer(_cert, _devices, _pairing, new InputDispatcher(new SendInputInjector()),
            new IPEndPoint(IPAddress.Any, RemoteControlServer.DefaultTcpPort),
            new IPEndPoint(IPAddress.Any, RemoteControlServer.DefaultUdpPort));
        _server.ActiveChanged += () => _ui.Post(_ => OnActiveChanged(), null);

        var menu = new ContextMenuStrip();
        menu.Items.Add(_status);
        menu.Items.Add(new ToolStripSeparator());
        menu.Items.Add("Add a phone…", null, (_, _) => ShowPairForm());
        menu.Items.Add(_pause);
        menu.Items.Add("Paired devices…", null, (_, _) => ShowDevices());
        menu.Items.Add(new ToolStripSeparator());
        menu.Items.Add(_autostart);
        menu.Items.Add("Quit", null, (_, _) => Quit());
        _pause.CheckedChanged += (_, _) => { _server.Paused = _pause.Checked; Refresh(); };
        _autostart.Checked = IsAutostart();
        _autostart.CheckedChanged += (_, _) => SetAutostart(_autostart.Checked);

        _tray = new NotifyIcon { ContextMenuStrip = menu, Visible = true, Icon = _idle };
        _tray.DoubleClick += (_, _) => ShowPairForm();

        try
        {
            _server.Start();
        }
        catch (Exception e) when (e is System.Net.Sockets.SocketException or InvalidOperationException)
        {
            MessageBox.Show($"Could not start listening on port {RemoteControlServer.DefaultTcpPort} or {RemoteControlServer.DefaultUdpPort}. " +
                            $"Is another copy running?\n\n{e.Message}", "Remote Control for PC", MessageBoxButtons.OK, MessageBoxIcon.Error);
            Quit();
            return;
        }
        // Let phones on the network find this PC by name. If Windows refuses, the QR code and typed address still work.
        _mdns = new MdnsAdvertiser(Environment.MachineName, RemoteControlServer.DefaultTcpPort, CertificateStore.Fingerprint(_cert));
        _mdns.Start();

        Refresh();
        if (_devices.List().Count == 0) ShowPairForm();              // first run: go straight to pairing
    }

    private void OnActiveChanged()
    {
        Refresh();
        if (_server.ActiveDeviceName is { } name)
            _tray.ShowBalloonTip(2500, "Remote Control for PC", $"{name} is controlling this PC", ToolTipIcon.Info);
    }

    private void Refresh()
    {
        var name = _server.ActiveDeviceName;
        _status.Text = _server.Paused ? "Paused" : name is null ? "Waiting for a phone" : $"Connected: {name}";
        _tray.Icon = _server.Paused ? _paused : name is null ? _idle : _connected;
        _tray.Text = Truncate($"Remote Control for PC · {_status.Text}", 63);
    }

    private void ShowPairForm()
    {
        if (_pairForm is { IsDisposed: false }) { _pairForm.Activate(); return; }
        _pairForm = new PairForm(_pairing, _devices, _cert);
        _pairForm.Show();
        _pairForm.Activate();
    }

    private void ShowDevices()
    {
        if (_devicesForm is { IsDisposed: false }) { _devicesForm.Activate(); return; }
        _devicesForm = new DevicesForm(_devices, _server);
        _devicesForm.Show();
        _devicesForm.Activate();
    }

    private void Quit()
    {
        _tray.Visible = false;
        _mdns?.Dispose();
        _server.Dispose();
        _tray.Dispose();
        ExitThread();
    }

    private static bool IsAutostart()
    {
        using var key = Registry.CurrentUser.OpenSubKey(RunKeyPath);
        return key?.GetValue(RunValueName) is string;
    }

    private static void SetAutostart(bool on)
    {
        using var key = Registry.CurrentUser.OpenSubKey(RunKeyPath, writable: true);
        if (key is null) return;
        if (on) key.SetValue(RunValueName, $"\"{Environment.ProcessPath}\"");
        else key.DeleteValue(RunValueName, throwOnMissingValue: false);
    }

    private static string Truncate(string s, int max) => s.Length <= max ? s : s[..max];
}
