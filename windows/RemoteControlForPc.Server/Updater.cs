using System.Diagnostics;
using System.Net.Http.Headers;
using System.Reflection;
using System.Security.Cryptography;
using RemoteControlForPc.Core.Update;

namespace RemoteControlForPc.Server;

/// <summary>Looks for a newer GitHub release, downloads its MSI and hands it to Windows Installer.</summary>
public sealed class Updater : IDisposable
{
    public const string Repo = "cavallimarko/remote-control-for-pc";
    private const string MsiName = "RemoteControlForPc-Setup.msi";

    private readonly HttpClient _http = new() { Timeout = TimeSpan.FromMinutes(5) };

    public Updater()
    {
        _http.DefaultRequestHeaders.UserAgent.Add(new ProductInfoHeaderValue("RemoteControlForPc-Updater", CurrentVersion));
        _http.DefaultRequestHeaders.Accept.Add(new MediaTypeWithQualityHeaderValue("application/vnd.github+json"));
    }

    public static string CurrentVersion =>
        Assembly.GetExecutingAssembly().GetCustomAttribute<AssemblyInformationalVersionAttribute>()?.InformationalVersion ?? "0.0.0";

    /// <returns>The newer release (with an MSI), or null when up to date or GitHub cannot be reached.</returns>
    public async Task<ReleaseInfo?> CheckAsync(CancellationToken ct = default)
    {
        try
        {
            var json = await _http.GetStringAsync($"https://api.github.com/repos/{Repo}/releases/latest", ct).ConfigureAwait(false);
            var release = Releases.Parse(json);
            return release is not null && release.Find(MsiName) is not null && Releases.IsNewer(CurrentVersion, release.Tag) ? release : null;
        }
        catch (Exception e) when (e is HttpRequestException or TaskCanceledException or OperationCanceledException) { return null; }
    }

    /// <summary>
    /// Downloads the MSI, checks its SHA-256 when GitHub published one, then starts a helper script that waits for this
    /// app to exit, runs the installer (Windows asks for administrator approval) and starts the app again.
    /// The caller must quit right after this returns true.
    /// </summary>
    public async Task<bool> DownloadAndInstallAsync(ReleaseInfo release, CancellationToken ct = default)
    {
        var asset = release.Find(MsiName);
        if (asset is null) return false;

        var dir = Path.Combine(Path.GetTempPath(), "RemoteControlForPc-update-" + Guid.NewGuid().ToString("N"));
        Directory.CreateDirectory(dir);
        var msi = Path.Combine(dir, MsiName);
        await using (var src = await _http.GetStreamAsync(asset.Url, ct).ConfigureAwait(false))
        await using (var dst = File.Create(msi))
            await src.CopyToAsync(dst, ct).ConfigureAwait(false);

        if (asset.Sha256 is not null)
        {
            await using var f = File.OpenRead(msi);
            var actual = Convert.ToHexString(await SHA256.HashDataAsync(f, ct).ConfigureAwait(false)).ToLowerInvariant();
            if (actual != asset.Sha256) { Directory.Delete(dir, true); throw new InvalidDataException("The downloaded update does not match its checksum."); }
        }

        var exe = Environment.ProcessPath!;
        var script = Path.Combine(dir, "update.ps1");
        File.WriteAllText(script,
            $"""
            $ErrorActionPreference = 'Continue'
            Wait-Process -Id {Environment.ProcessId} -Timeout 30 -ErrorAction SilentlyContinue
            Start-Process msiexec.exe -ArgumentList '/i', '"{msi}"', '/passive', '/norestart' -Verb RunAs -Wait
            Start-Process -FilePath '{exe.Replace("'", "''")}'
            """);
        Process.Start(new ProcessStartInfo("powershell.exe", $"-NoProfile -ExecutionPolicy Bypass -WindowStyle Hidden -File \"{script}\"")
        {
            UseShellExecute = false,
            CreateNoWindow = true,
        });
        return true;
    }

    public void Dispose() => _http.Dispose();
}
