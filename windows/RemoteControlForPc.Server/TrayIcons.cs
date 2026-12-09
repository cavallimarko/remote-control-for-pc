using System.Drawing.Drawing2D;
using System.Runtime.InteropServices;

namespace RemoteControlForPc.Server;

/// <summary>Tray icons drawn in code: a mouse outline whose fill shows the state.</summary>
public static class TrayIcons
{
    public static Icon Idle() => Make(Color.FromArgb(150, 150, 160));
    public static Icon Connected() => Make(Color.FromArgb(40, 170, 90));
    public static Icon Paused() => Make(Color.FromArgb(210, 60, 70));

    private static Icon Make(Color fill)
    {
        using var bmp = new Bitmap(32, 32);
        using (var g = Graphics.FromImage(bmp))
        {
            g.SmoothingMode = SmoothingMode.AntiAlias;
            using var body = new GraphicsPath();
            body.AddArc(8, 3, 16, 14, 180, 180);
            body.AddArc(8, 15, 16, 14, 0, 180);
            body.CloseFigure();
            using var brush = new SolidBrush(fill);
            using var pen = new Pen(Color.White, 2f);
            g.FillPath(brush, body);
            g.DrawPath(pen, body);
            g.DrawLine(pen, 16, 4, 16, 13);
            g.DrawLine(pen, 9, 13, 23, 13);
        }
        var handle = bmp.GetHicon();
        try { return (Icon)Icon.FromHandle(handle).Clone(); }
        finally { DestroyIcon(handle); }
    }

    [DllImport("user32.dll")]
    private static extern bool DestroyIcon(IntPtr handle);
}
