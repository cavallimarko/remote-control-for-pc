using System.Text.Json;

namespace RemoteControlForPc.Core.Update;

public sealed record ReleaseAsset(string Name, string Url, string? Sha256);

public sealed record ReleaseInfo(string Tag, Version Version, string Notes, IReadOnlyList<ReleaseAsset> Assets)
{
    public ReleaseAsset? Find(string suffix) =>
        Assets.FirstOrDefault(a => a.Name.EndsWith(suffix, StringComparison.OrdinalIgnoreCase));
}

/// <summary>Reads the GitHub "latest release" JSON and compares version numbers. No network access here, so it is testable.</summary>
public static class Releases
{
    /// <summary>Accepts "v1.2.3", "1.2", "1.2.3-beta" and "1.2.3+abc"; the suffix is ignored. Returns false for anything else.</summary>
    public static bool TryParseVersion(string? text, out Version version)
    {
        version = new Version(0, 0);
        if (string.IsNullOrWhiteSpace(text)) return false;
        var s = text.Trim();
        if (s.StartsWith('v') || s.StartsWith('V')) s = s[1..];
        int cut = s.IndexOfAny(['-', '+']);
        if (cut >= 0) s = s[..cut];
        var parts = s.Split('.');
        if (parts.Length is < 2 or > 4 || parts.Any(p => p.Length is 0 or > 9 || !p.All(char.IsAsciiDigit))) return false;
        return Version.TryParse(s, out version!);
    }

    public static bool IsNewer(string current, string candidate) =>
        TryParseVersion(current, out var c) && TryParseVersion(candidate, out var n) && n > c;

    /// <returns>Null for a draft, a prerelease, or JSON that does not look like a release.</returns>
    public static ReleaseInfo? Parse(string json)
    {
        try
        {
            using var doc = JsonDocument.Parse(json);
            var root = doc.RootElement;
            if (root.ValueKind != JsonValueKind.Object) return null;
            if (Flag(root, "draft") || Flag(root, "prerelease")) return null;
            var tag = Text(root, "tag_name");
            if (!TryParseVersion(tag, out var version)) return null;

            var assets = new List<ReleaseAsset>();
            if (root.TryGetProperty("assets", out var arr) && arr.ValueKind == JsonValueKind.Array)
            {
                foreach (var a in arr.EnumerateArray())
                {
                    var name = Text(a, "name");
                    var url = Text(a, "browser_download_url");
                    if (name.Length == 0 || !IsGitHubUrl(url)) continue;
                    var digest = Text(a, "digest");
                    string? sha = digest.StartsWith("sha256:", StringComparison.OrdinalIgnoreCase) ? digest[7..].ToLowerInvariant() : null;
                    assets.Add(new ReleaseAsset(name, url, sha));
                }
            }
            return new ReleaseInfo(tag, version, Text(root, "body"), assets);
        }
        catch (JsonException) { return null; }
    }

    private static bool IsGitHubUrl(string url) =>
        Uri.TryCreate(url, UriKind.Absolute, out var u) && u.Scheme == Uri.UriSchemeHttps && u.Host.Equals("github.com", StringComparison.OrdinalIgnoreCase);

    private static string Text(JsonElement e, string name) =>
        e.TryGetProperty(name, out var v) && v.ValueKind == JsonValueKind.String ? v.GetString() ?? "" : "";

    private static bool Flag(JsonElement e, string name) => e.TryGetProperty(name, out var v) && v.ValueKind == JsonValueKind.True;
}
