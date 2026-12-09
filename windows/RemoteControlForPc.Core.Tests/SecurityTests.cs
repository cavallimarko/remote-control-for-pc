using System.Security.Cryptography;
using RemoteControlForPc.Core.Security;
using Xunit;

namespace RemoteControlForPc.Core.Tests;

public class SecurityTests
{
    [Fact]
    public void Pairing_code_is_six_digits_and_depends_on_cert_and_nonce()
    {
        var cert = new byte[] { 1, 2, 3 };
        var nonce = new byte[16];
        var code = PairingManager.Code(cert, nonce);
        Assert.Matches("^[0-9]{6}$", code);
        Assert.NotEqual(code, PairingManager.Code([1, 2, 4], nonce));
        Assert.NotEqual(code, PairingManager.Code(cert, new byte[16] { 1, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0 }));
    }

    [Fact]
    public void Pairing_code_known_vector()
    {
        // SHA-256 of 01 02 03 followed by 16 zero bytes, first three bytes mod 1,000,000.
        var hash = SHA256.HashData([1, 2, 3, .. new byte[16]]);
        int expected = (hash[0] << 16 | hash[1] << 8 | hash[2]) % 1_000_000;
        Assert.Equal(expected.ToString("D6"), PairingManager.Code([1, 2, 3], new byte[16]));
    }

    [Fact]
    public async Task Pairing_window_expires()
    {
        var now = DateTimeOffset.UnixEpoch;
        var pairing = new PairingManager(() => now);
        var token = pairing.Open(TimeSpan.FromMinutes(5));
        Assert.True(pairing.IsOpen);

        now += TimeSpan.FromMinutes(5.1);
        Assert.False(pairing.IsOpen);
        Assert.Equal(PairingOutcome.Closed,
            await pairing.AuthorizeAsync("x", new byte[16], System.Text.Encoding.UTF8.GetBytes(token), []));
    }

    [Fact]
    public void Device_store_only_keeps_a_hash_and_validates_the_right_token()
    {
        var dir = Directory.CreateTempSubdirectory();
        try
        {
            var path = Path.Combine(dir.FullName, "devices.json");
            var store = new DeviceStore(path);
            var id = RandomNumberGenerator.GetBytes(16);
            var token = store.Add(id, "Pixel");

            Assert.DoesNotContain(Convert.ToBase64String(token), File.ReadAllText(path));
            Assert.NotNull(store.Validate(id, token));
            Assert.Null(store.Validate(id, new byte[32]));
            Assert.Null(store.Validate(RandomNumberGenerator.GetBytes(16), token));

            var reloaded = new DeviceStore(path);                       // survives a restart
            Assert.NotNull(reloaded.Validate(id, token));
            Assert.True(reloaded.Revoke(Convert.ToHexString(id)));
            Assert.Null(reloaded.Validate(id, token));
        }
        finally { dir.Delete(true); }
    }

    [Fact]
    public void Certificate_is_created_once_and_reloaded()
    {
        var dir = Directory.CreateTempSubdirectory();
        try
        {
            var path = Path.Combine(dir.FullName, "server.pfx");
            using var a = CertificateStore.LoadOrCreate(path, new NoProtection());
            using var b = CertificateStore.LoadOrCreate(path, new NoProtection());
            Assert.True(a.HasPrivateKey && b.HasPrivateKey);
            Assert.Equal(CertificateStore.Fingerprint(a), CertificateStore.Fingerprint(b));
            Assert.Equal(64, CertificateStore.Fingerprint(a).Length);
        }
        finally { dir.Delete(true); }
    }
}
