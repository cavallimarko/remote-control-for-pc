using System.Security.Cryptography;
using System.Security.Cryptography.X509Certificates;

namespace RemoteControlForPc.Core.Security;

/// <summary>Wraps and unwraps secrets at rest. The Windows app uses DPAPI; tests use a no-op.</summary>
public interface IDataProtector
{
    byte[] Protect(byte[] data);
    byte[] Unprotect(byte[] data);
}

public sealed class NoProtection : IDataProtector
{
    public byte[] Protect(byte[] data) => data;
    public byte[] Unprotect(byte[] data) => data;
}

/// <summary>The server's identity: a self-signed certificate created once. Phones pin its SHA-256 fingerprint.</summary>
public static class CertificateStore
{
    public static X509Certificate2 LoadOrCreate(string path, IDataProtector protector)
    {
        if (File.Exists(path))
        {
            try
            {
                var pfx = protector.Unprotect(File.ReadAllBytes(path));
                return X509CertificateLoader.LoadPkcs12(pfx, null, X509KeyStorageFlags.Exportable);
            }
            catch (CryptographicException)
            {
                // Unreadable (for example copied from another Windows account): make a new identity.
                // Phones will have to pair again, which is the safe outcome.
            }
        }

        var created = CreateSelfSigned(Environment.MachineName);
        Directory.CreateDirectory(Path.GetDirectoryName(path)!);
        File.WriteAllBytes(path, protector.Protect(created.Export(X509ContentType.Pfx)));
        return created;
    }

    public static X509Certificate2 CreateSelfSigned(string machineName)
    {
        using var rsa = RSA.Create(2048);
        var request = new CertificateRequest($"CN=RemoteControlForPc {machineName}", rsa, HashAlgorithmName.SHA256, RSASignaturePadding.Pkcs1);
        request.CertificateExtensions.Add(new X509KeyUsageExtension(X509KeyUsageFlags.DigitalSignature | X509KeyUsageFlags.KeyEncipherment, true));
        request.CertificateExtensions.Add(new X509EnhancedKeyUsageExtension([new Oid("1.3.6.1.5.5.7.3.1")], false));
        using var inMemory = request.CreateSelfSigned(DateTimeOffset.UtcNow.AddDays(-1), DateTimeOffset.UtcNow.AddYears(10));

        // Windows' TLS stack (SChannel) refuses certificates whose key only exists in memory,
        // so hand back a copy that went through PFX and has a regular key handle.
        return X509CertificateLoader.LoadPkcs12(inMemory.Export(X509ContentType.Pfx), null, X509KeyStorageFlags.Exportable);
    }

    public static string Fingerprint(X509Certificate certificate) =>
        Convert.ToHexString(SHA256.HashData(certificate.GetRawCertData()));
}
