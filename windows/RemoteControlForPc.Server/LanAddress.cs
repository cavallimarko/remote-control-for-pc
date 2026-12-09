using System.Net;
using System.Net.NetworkInformation;
using System.Net.Sockets;

namespace RemoteControlForPc.Server;

public static class LanAddress
{
    /// <summary>The IPv4 address on the adapter that has a default gateway (the real LAN), skipping virtual adapters.</summary>
    public static IPAddress? Primary() => Candidates().FirstOrDefault();

    public static IEnumerable<IPAddress> Candidates()
    {
        string[] virtualHints = ["virtual", "vmware", "hyper-v", "vethernet", "virtualbox", "loopback", "tailscale", "wsl"];
        return NetworkInterface.GetAllNetworkInterfaces()
            .Where(n => n.OperationalStatus == OperationalStatus.Up
                        && n.NetworkInterfaceType is NetworkInterfaceType.Ethernet or NetworkInterfaceType.Wireless80211
                        && !virtualHints.Any(h => n.Description.Contains(h, StringComparison.OrdinalIgnoreCase) || n.Name.Contains(h, StringComparison.OrdinalIgnoreCase)))
            .OrderByDescending(n => n.GetIPProperties().GatewayAddresses.Any(g => g.Address.AddressFamily == AddressFamily.InterNetwork && !g.Address.Equals(IPAddress.Any)))
            .SelectMany(n => n.GetIPProperties().UnicastAddresses)
            .Select(u => u.Address)
            .Where(a => a.AddressFamily == AddressFamily.InterNetwork && !IPAddress.IsLoopback(a) && !a.ToString().StartsWith("169.254"));
    }
}
