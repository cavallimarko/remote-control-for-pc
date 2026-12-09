using RemoteControlForPc.Server.Native;

namespace RemoteControlForPc.Server;

internal static class Program
{
    [STAThread]
    private static void Main(string[] args)
    {
        ApplicationConfiguration.Initialize();

        if (args.Contains("--selftest"))
        {
            SelfTest.Run();
            return;
        }

        if (args.Contains("--selftest-mdns"))
        {
            MdnsSelfTest.Run();
            return;
        }

        using var mutex = new Mutex(true, @"Local\RemoteControlForPc.Server.SingleInstance", out bool first);
        if (!first) return;                                          // already running in the tray

        Application.Run(new TrayApp());
    }
}
