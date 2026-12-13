using RemoteControlForPc.Core.Update;
using Xunit;

namespace RemoteControlForPc.Core.Tests;

public class ReleasesTests
{
    [Theory]
    [InlineData("0.1.0", "v0.2.0", true)]
    [InlineData("0.1.0", "0.1.0", false)]
    [InlineData("1.2.3", "v1.2.2", false)]
    [InlineData("0.9.0", "v0.10.0", true)]
    [InlineData("0.1.0+abc123", "v0.1.1", true)]
    [InlineData("0.1.0", "latest", false)]
    [InlineData("0.1.0", "v1.0.0-beta", true)]
    [InlineData("junk", "v1.0.0", false)]
    public void IsNewer(string current, string candidate, bool expected) => Assert.Equal(expected, Releases.IsNewer(current, candidate));

    private const string Json = """
    {"tag_name":"v0.3.0","draft":false,"prerelease":false,"body":"notes","assets":[
      {"name":"RemoteControlForPc-Setup.msi","browser_download_url":"https://github.com/o/r/releases/download/v0.3.0/RemoteControlForPc-Setup.msi","digest":"sha256:ABCD"},
      {"name":"evil.msi","browser_download_url":"https://evil.example/evil.msi"}]}
    """;

    [Fact]
    public void Parse_reads_assets_and_drops_foreign_hosts()
    {
        var r = Releases.Parse(Json)!;
        Assert.Equal(new Version(0, 3, 0), r.Version);
        Assert.Single(r.Assets);
        Assert.Equal("abcd", r.Find(".msi")!.Sha256);
    }

    [Theory]
    [InlineData("""{"tag_name":"v1.0.0","prerelease":true}""")]
    [InlineData("""{"tag_name":"v1.0.0","draft":true}""")]
    [InlineData("""{"tag_name":"nightly"}""")]
    [InlineData("[]")]
    [InlineData("not json")]
    public void Parse_rejects(string json) => Assert.Null(Releases.Parse(json));
}
