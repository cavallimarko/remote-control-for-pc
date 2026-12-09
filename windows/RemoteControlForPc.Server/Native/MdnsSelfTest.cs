using System.Net;
using System.Net.Sockets;
using System.Text;

namespace RemoteControlForPc.Server.Native;

/// <summary>
/// `RemoteControlForPc.Server.exe --selftest-mdns` registers the service, asks the network for it with a real multicast DNS query
/// and checks that the answer carries our name and TXT records. Result goes to %TEMP%\remotecontrolforpc-mdns-selftest.txt.
/// </summary>
internal static class MdnsSelfTest
{
    public static void Run()
    {
        var lines = new List<string>();
        using var ad = new MdnsAdvertiser("SELFTEST", 47800, "0123456789abcdef0123456789abcdef");
        ad.Log = m => lines.Add("log: " + m);
        bool started = ad.Start();
        lines.Add($"registered: {started} as {ad.InstanceName}");
        bool found = false;

        if (started)
        {
            Thread.Sleep(2000);                                           // let the responder probe and announce
            // Behave like a real mDNS client: share port 5353, join the group on the real LAN adapter, and listen to everything there.
            var lan = LanAddress.Primary() ?? IPAddress.Any;
            lines.Add($"probing on {lan}");
            using var udp = new UdpClient(AddressFamily.InterNetwork);
            udp.Client.SetSocketOption(SocketOptionLevel.Socket, SocketOptionName.ReuseAddress, true);
            udp.Client.Bind(new IPEndPoint(IPAddress.Any, 5353));
            udp.JoinMulticastGroup(IPAddress.Parse("224.0.0.251"), lan);
            udp.Client.SetSocketOption(SocketOptionLevel.IP, SocketOptionName.MulticastInterface, lan.GetAddressBytes());
            udp.Client.ReceiveTimeout = 1500;
            var query = BuildQuery($"{MdnsAdvertiser.ServiceType}.local");
            for (int attempt = 0; attempt < 3 && !found; attempt++)
            {
                udp.Send(query, query.Length, new IPEndPoint(IPAddress.Parse("224.0.0.251"), 5353));
                try
                {
                    for (int i = 0; i < 10 && !found; i++)
                    {
                        var from = new IPEndPoint(IPAddress.Any, 0);
                        var data = udp.Receive(ref from);
                        var text = Encoding.ASCII.GetString(data.Select(b => b is >= 32 and < 127 ? b : (byte)'.').ToArray());
                        if (text.Contains("RemoteControlForPc-SELFTEST") && text.Contains("fp=0123456789abcdef"))
                        {
                            found = true;
                            lines.Add($"answer from {from.Address}: instance and TXT records present ({data.Length} bytes)");
                        }
                    }
                }
                catch (SocketException) { lines.Add($"attempt {attempt + 1}: no answer within 1.5 s"); }
            }
        }

        ad.Stop();
        lines.Add(found ? "RESULT: pass" : "RESULT: fail");
        File.WriteAllLines(Path.Combine(Path.GetTempPath(), "remotecontrolforpc-mdns-selftest.txt"), lines);
    }

    /// <summary>A standard one-question mDNS query for PTR records of <paramref name="name"/>.</summary>
    private static byte[] BuildQuery(string name)
    {
        var bytes = new List<byte> { 0, 0, 0, 0, 0, 1, 0, 0, 0, 0, 0, 0 };           // id 0, flags 0, 1 question
        foreach (var label in name.Split('.'))
        {
            bytes.Add((byte)label.Length);
            bytes.AddRange(Encoding.ASCII.GetBytes(label));
        }
        bytes.Add(0);
        bytes.AddRange([0, 12, 0, 1]);                                               // type PTR, class IN
        return [.. bytes];
    }
}
