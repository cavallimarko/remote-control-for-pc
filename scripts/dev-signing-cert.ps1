# DEVELOPMENT ONLY. Creates a self-signed code-signing certificate and trusts it on THIS PC (Trusted Root and Trusted Publishers),
# so that a uiAccess build signed with it will start. Anything signed with this certificate is then trusted on this machine, so keep
# the private key to yourself and remove the certificate when you are done (the script prints the command). Run from an elevated PowerShell.
# For a build you give to other people, sign with a real code-signing certificate instead.

$ErrorActionPreference = 'Stop'
if (-not ([Security.Principal.WindowsPrincipal][Security.Principal.WindowsIdentity]::GetCurrent()).IsInRole('Administrator')) {
    throw 'Run this from an elevated (administrator) PowerShell.'
}
$cert = New-SelfSignedCertificate -Type CodeSigningCert -Subject 'CN=Remote Control for PC (development)' -CertStoreLocation Cert:\CurrentUser\My -NotAfter (Get-Date).AddYears(2)
foreach ($store in 'Root', 'TrustedPublisher') {
    $s = New-Object Security.Cryptography.X509Certificates.X509Store $store, 'LocalMachine'
    $s.Open('ReadWrite'); $s.Add($cert); $s.Close()
}
Write-Host "Created and trusted: $($cert.Thumbprint)"
Write-Host "Build with:   scripts\build-installer.ps1 -UiAccess -CertThumbprint $($cert.Thumbprint)"
Write-Host "Remove with:  Get-ChildItem Cert:\LocalMachine\Root, Cert:\LocalMachine\TrustedPublisher, Cert:\CurrentUser\My | Where-Object Thumbprint -eq '$($cert.Thumbprint)' | Remove-Item"
