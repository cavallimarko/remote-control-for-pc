using System.Security.Cryptography;
using System.Text.Json;

namespace RemoteControlForPc.Core.Security;

public sealed record PairedDevice(string Id, string Name, string TokenHash, DateTimeOffset PairedAt);

/// <summary>Paired phones. Only a SHA-256 hash of each device token is stored, never the token itself.</summary>
public sealed class DeviceStore
{
    private readonly string? _path;
    private readonly object _gate = new();
    private List<PairedDevice> _devices = [];

    public event Action? Changed;

    /// <param name="path">JSON file to persist to, or null to keep everything in memory (tests).</param>
    public DeviceStore(string? path)
    {
        _path = path;
        if (path is not null && File.Exists(path))
        {
            try { _devices = JsonSerializer.Deserialize<List<PairedDevice>>(File.ReadAllText(path)) ?? []; }
            catch (JsonException) { _devices = []; }
        }
    }

    public IReadOnlyList<PairedDevice> List()
    {
        lock (_gate) return _devices.ToArray();
    }

    /// <summary>Registers (or re-registers) a phone and returns its new secret token.</summary>
    public byte[] Add(byte[] deviceId, string name)
    {
        var token = RandomNumberGenerator.GetBytes(32);
        var id = Convert.ToHexString(deviceId);
        lock (_gate)
        {
            _devices.RemoveAll(d => d.Id == id);
            _devices.Add(new PairedDevice(id, name, Convert.ToBase64String(SHA256.HashData(token)), DateTimeOffset.UtcNow));
            Save();
        }
        Changed?.Invoke();
        return token;
    }

    public PairedDevice? Validate(byte[] deviceId, byte[] token)
    {
        var id = Convert.ToHexString(deviceId);
        var hash = SHA256.HashData(token);
        lock (_gate)
        {
            var device = _devices.FirstOrDefault(d => d.Id == id);
            // Compare against a dummy when the device is unknown so timing does not reveal which ids exist.
            var stored = device is null ? new byte[32] : Convert.FromBase64String(device.TokenHash);
            return CryptographicOperations.FixedTimeEquals(hash, stored) && device is not null ? device : null;
        }
    }

    public bool Revoke(string id)
    {
        bool removed;
        lock (_gate)
        {
            removed = _devices.RemoveAll(d => d.Id == id) > 0;
            if (removed) Save();
        }
        if (removed) Changed?.Invoke();
        return removed;
    }

    private void Save()
    {
        if (_path is null) return;
        Directory.CreateDirectory(Path.GetDirectoryName(_path)!);
        var tmp = _path + ".tmp";
        File.WriteAllText(tmp, JsonSerializer.Serialize(_devices));
        File.Move(tmp, _path, overwrite: true);
    }
}
