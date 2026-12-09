using System.Runtime.InteropServices;

namespace RemoteControlForPc.Server.Native;

/// <summary>
/// Announces "_pcremote._tcp" on the local network with Windows' own mDNS responder (DnsServiceRegister, Windows 10 1809+),
/// so the phone can list this PC without typing an address. TXT records: v=1, name=&lt;PC name&gt;, fp=&lt;first 16 hex of the certificate fingerprint&gt;.
/// </summary>
public sealed class MdnsAdvertiser : IDisposable
{
    public const string ServiceType = "_pcremote._tcp";
    private const uint DnsRequestPending = 9506;

    private readonly string _instance;
    private readonly string _host;
    private readonly ushort _port;
    private readonly string[] _keys;
    private readonly string[] _values;
    private readonly List<IntPtr> _allocations = [];
    private readonly RegisterComplete _callback;     // kept as a field so the GC cannot free it while Windows holds the pointer
    private IntPtr _requestPtr;
    private bool _registered;

    public Action<string>? Log { get; set; }

    public MdnsAdvertiser(string pcName, int port, string fingerprint)
    {
        var label = Sanitize(pcName);
        _instance = $"{label}.{ServiceType}.local";
        _host = $"{label}.local";
        _port = (ushort)port;
        _keys = ["v", "name", "fp"];
        _values = ["1", pcName, fingerprint[..Math.Min(16, fingerprint.Length)].ToLowerInvariant()];
        _callback = OnComplete;
    }

    public string InstanceName => _instance;

    /// <returns>False when Windows refuses (older than 1809, or mDNS blocked); the app still works, only discovery is off.</returns>
    public bool Start()
    {
        if (_registered) return true;
        try
        {
            var instance = new ServiceInstance
            {
                InstanceName = Alloc(_instance),
                HostName = Alloc(_host),
                Port = _port,
                PropertyCount = (uint)_keys.Length,
                Keys = AllocStrings(_keys),
                Values = AllocStrings(_values),
            };
            var instancePtr = Marshal.AllocHGlobal(Marshal.SizeOf<ServiceInstance>());
            _allocations.Add(instancePtr);
            Marshal.StructureToPtr(instance, instancePtr, false);

            var request = new RegisterRequest
            {
                Version = 1,
                ServiceInstance = instancePtr,
                Callback = Marshal.GetFunctionPointerForDelegate(_callback),
            };
            _requestPtr = Marshal.AllocHGlobal(Marshal.SizeOf<RegisterRequest>());
            Marshal.StructureToPtr(request, _requestPtr, false);

            uint result = DnsServiceRegister(_requestPtr, IntPtr.Zero);
            _registered = result == DnsRequestPending || result == 0;
            if (!_registered) Log?.Invoke($"mDNS registration failed: error {result}");
            return _registered;
        }
        catch (Exception e) when (e is DllNotFoundException or EntryPointNotFoundException)
        {
            Log?.Invoke("mDNS is not available on this Windows version");
            return false;
        }
    }

    public void Stop()
    {
        if (_registered && _requestPtr != IntPtr.Zero)
        {
            try { DnsServiceDeRegister(_requestPtr, IntPtr.Zero); } catch (Exception e) when (e is DllNotFoundException or EntryPointNotFoundException) { }
            _registered = false;
        }
    }

    public void Dispose()
    {
        Stop();
        // The responder may still be finishing the deregistration; leaking a few hundred bytes at exit is safer than freeing early.
    }

    private void OnComplete(uint status, IntPtr context, IntPtr instance) => Log?.Invoke($"mDNS registration status {status}");

    private IntPtr Alloc(string s)
    {
        var p = Marshal.StringToHGlobalUni(s);
        _allocations.Add(p);
        return p;
    }

    private IntPtr AllocStrings(string[] items)
    {
        var array = Marshal.AllocHGlobal(items.Length * IntPtr.Size);
        _allocations.Add(array);
        for (int i = 0; i < items.Length; i++) Marshal.WriteIntPtr(array, i * IntPtr.Size, Alloc(items[i]));
        return array;
    }

    /// <summary>A DNS label: letters, digits and hyphens, at most 63 characters.</summary>
    internal static string Sanitize(string name)
    {
        var chars = name.Where(c => char.IsAsciiLetterOrDigit(c) || c == '-').ToArray();
        var s = new string(chars).Trim('-');
        if (s.Length == 0) s = "PC";
        return "RemoteControlForPc-" + (s.Length > 40 ? s[..40] : s);
    }

    private delegate void RegisterComplete(uint status, IntPtr context, IntPtr instance);

    [StructLayout(LayoutKind.Sequential)]
    private struct ServiceInstance
    {
        public IntPtr InstanceName;
        public IntPtr HostName;
        public IntPtr Ip4Address;
        public IntPtr Ip6Address;
        public ushort Port;
        public ushort Priority;
        public ushort Weight;
        public uint PropertyCount;
        public IntPtr Keys;
        public IntPtr Values;
        public uint InterfaceIndex;
    }

    [StructLayout(LayoutKind.Sequential)]
    private struct RegisterRequest
    {
        public uint Version;
        public uint InterfaceIndex;
        public IntPtr ServiceInstance;
        public IntPtr Callback;
        public IntPtr QueryContext;
        public IntPtr Credentials;
        public int UnicastEnabled;
    }

    [DllImport("dnsapi.dll", ExactSpelling = true)]
    private static extern uint DnsServiceRegister(IntPtr request, IntPtr cancel);

    [DllImport("dnsapi.dll", ExactSpelling = true)]
    private static extern uint DnsServiceDeRegister(IntPtr request, IntPtr cancel);
}
