# Builds windows\Installer\bin\Release\RemoteControlForPc-Setup.msi: a self-contained build of the tray app (no .NET install needed on the PC)
# plus Windows Firewall rules for the Private profile and local subnet only (TCP 47800, UDP 47801), and a Start menu shortcut.
# Needs the .NET SDK and NuGet access (WiX is a NuGet package).
#
#   -CertThumbprint <sha1>   sign the exe with that code-signing certificate from the current user's store
#   -UiAccess                also let the app control windows that run as administrator. Requires -CertThumbprint, and the
#                            certificate must be trusted on the PC (scripts\dev-signing-cert.ps1 does that for development).

param(
    [string]$CertThumbprint,
    [switch]$UiAccess,
    [string]$Version = '0.1.0'      # 1.2.3, from the release tag
)

$ErrorActionPreference = 'Stop'
if ($UiAccess -and -not $CertThumbprint) {
    throw 'A uiAccess build only starts when signed with a certificate the PC trusts. Pass -CertThumbprint (see scripts\dev-signing-cert.ps1).'
}
$root = Split-Path -Parent $PSScriptRoot
$publish = Join-Path $root 'windows\artifacts\publish\'
Remove-Item $publish -Recurse -Force -ErrorAction SilentlyContinue

dotnet publish "$root\windows\RemoteControlForPc.Server" -c Release -r win-x64 --self-contained true -o $publish `
    -p:PublishSingleFile=true -p:IncludeNativeLibrariesForSelfExtract=true -p:EnableCompressionInSingleFile=true -p:DebugType=None `
    -p:UiAccess=$($UiAccess.IsPresent.ToString().ToLower()) -p:Version=$Version --nologo -v quiet
if ($LASTEXITCODE -ne 0) { throw 'publish failed' }

if ($CertThumbprint) {
    $cert = Get-ChildItem Cert:\CurrentUser\My | Where-Object Thumbprint -eq $CertThumbprint
    if (-not $cert) { throw "certificate $CertThumbprint not found in the current user's personal store" }
    $sig = Set-AuthenticodeSignature -FilePath "$publish\RemoteControlForPc.Server.exe" -Certificate $cert -HashAlgorithm SHA256 -TimestampServer 'http://timestamp.digicert.com'
    if ($sig.Status -notin 'Valid', 'UnknownError') { Write-Warning "signature status: $($sig.Status) $($sig.StatusMessage)" }
    "signed: $($sig.SignerCertificate.Subject)"
}

dotnet build "$root\windows\Installer" -c Release -p:PublishDir=$publish -p:AppVersion=$Version --nologo -v quiet
if ($LASTEXITCODE -ne 0) { throw 'installer build failed' }

$msi = Get-ChildItem "$root\windows\Installer\bin" -Recurse -Filter 'RemoteControlForPc-Setup.msi' | Select-Object -First 1
"{0} ({1:N1} MB)" -f $msi.FullName, ($msi.Length / 1MB)
