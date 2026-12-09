using RemoteControlForPc.Core.Net;
using RemoteControlForPc.Core.Security;

namespace RemoteControlForPc.Server;

/// <summary>Lists paired phones and lets the user revoke one.</summary>
public sealed class DevicesForm : Form
{
    private readonly DeviceStore _devices;
    private readonly RemoteControlServer _server;
    private readonly ListView _list = new() { View = View.Details, FullRowSelect = true, MultiSelect = false, Dock = DockStyle.Fill, HideSelection = false };
    private readonly Button _revoke = new() { Text = "Revoke", Width = 110, Height = 34, Enabled = false };

    public DevicesForm(DeviceStore devices, RemoteControlServer server)
    {
        _devices = devices;
        _server = server;
        Text = "Remote Control for PC · Paired devices";
        StartPosition = FormStartPosition.CenterScreen;
        ClientSize = new Size(480, 300);
        Font = new Font("Segoe UI", 10f);

        _list.Columns.Add("Phone", 220);
        _list.Columns.Add("Paired on", 200);
        var bar = new FlowLayoutPanel { Dock = DockStyle.Bottom, Height = 48, FlowDirection = FlowDirection.RightToLeft, Padding = new Padding(8) };
        bar.Controls.Add(_revoke);
        Controls.Add(_list);
        Controls.Add(bar);

        _list.SelectedIndexChanged += (_, _) => _revoke.Enabled = _list.SelectedItems.Count > 0;
        _revoke.Click += (_, _) => RevokeSelected();
        Fill();
    }

    private void Fill()
    {
        _list.Items.Clear();
        foreach (var d in _devices.List())
            _list.Items.Add(new ListViewItem([d.Name, d.PairedAt.ToLocalTime().ToString("g")]) { Tag = d.Id });
        _revoke.Enabled = false;
    }

    private void RevokeSelected()
    {
        if (_list.SelectedItems.Count == 0) return;
        var item = _list.SelectedItems[0];
        var answer = MessageBox.Show(this, $"Revoke “{item.Text}”? It will have to pair again.", "Remote Control for PC",
            MessageBoxButtons.OKCancel, MessageBoxIcon.Question);
        if (answer != DialogResult.OK) return;

        _devices.Revoke((string)item.Tag!);
        if (_server.ActiveDeviceName == item.Text) _server.DisconnectActive();
        Fill();
    }
}
