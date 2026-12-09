# Builds windows\Installer\bin\RemoteMouse-Setup.msi: a self-contained build of the tray app (no .NET install needed on the PC)
# plus Windows Firewall rules for the Private profile and local subnet only (TCP 47800, UDP 47801), and a Start menu shortcut.
# Needs the .NET SDK and NuGet access (WiX is a NuGet package).

$ErrorActionPreference = 'Stop'
$root = Split-Path -Parent $PSScriptRoot
$publish = Join-Path $root 'windows\artifacts\publish\'
Remove-Item $publish -Recurse -Force -ErrorAction SilentlyContinue

dotnet publish "$root\windows\RemoteMouse.Server" -c Release -r win-x64 --self-contained true -o $publish `
    -p:PublishSingleFile=true -p:IncludeNativeLibrariesForSelfExtract=true -p:EnableCompressionInSingleFile=true -p:DebugType=None --nologo -v quiet
if ($LASTEXITCODE -ne 0) { throw 'publish failed' }

dotnet build "$root\windows\Installer" -c Release -p:PublishDir=$publish --nologo -v quiet
if ($LASTEXITCODE -ne 0) { throw 'installer build failed' }

$msi = Get-ChildItem "$root\windows\Installer\bin" -Recurse -Filter 'RemoteMouse-Setup.msi' | Select-Object -First 1
"{0} ({1:N1} MB)" -f $msi.FullName, ($msi.Length / 1MB)
