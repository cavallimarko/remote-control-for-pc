using System.Security.Cryptography;
using RemoteControlForPc.Core.Security;

namespace RemoteControlForPc.Server;

/// <summary>Encrypts secrets at rest so they only open for the same Windows user on this PC.</summary>
public sealed class DpapiProtector : IDataProtector
{
    public byte[] Protect(byte[] data) => ProtectedData.Protect(data, null, DataProtectionScope.CurrentUser);
    public byte[] Unprotect(byte[] data) => ProtectedData.Unprotect(data, null, DataProtectionScope.CurrentUser);
}
