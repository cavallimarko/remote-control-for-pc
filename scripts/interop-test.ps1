# Runs the Android client (real RemoteClient on the JVM) against the real .NET server over loopback.
# Needs the .NET SDK, and JAVA_HOME or Android Studio's bundled JDK. Moves no real pointer and opens no firewall port.

$ErrorActionPreference = 'Stop'
$root = Split-Path -Parent $PSScriptRoot
$work = Join-Path ([IO.Path]::GetTempPath()) ("rm-interop-" + [Guid]::NewGuid().ToString('N'))
New-Item -ItemType Directory -Path $work | Out-Null
$serverLog = Join-Path $work 'server.log'
$clientLog = Join-Path $work 'client.log'
Set-Content $clientLog ''

if (-not $env:JAVA_HOME) { $env:JAVA_HOME = 'C:\Program Files\Android\Android Studio\jbr' }

dotnet build "$root\windows\RemoteControlForPc.DevServer" --nologo -v quiet -o "$work\server" | Out-Null
if ($LASTEXITCODE -ne 0) { throw 'dev server build failed' }

# Compile first: a cold Gradle build can take minutes, and the dev server stops itself after 10.
Push-Location "$root\android"
try { & .\gradlew.bat compileDebugUnitTestKotlin --console=plain -q; if ($LASTEXITCODE -ne 0) { throw 'android compile failed' } }
finally { Pop-Location }

# The dev server stops itself after 10 minutes; we also stop it when the client is done.
$server = Start-Process -FilePath "$work\server\RemoteControlForPc.DevServer.exe" -RedirectStandardOutput $serverLog `
    -WindowStyle Hidden -PassThru

try {
    $link = $null
    for ($i = 0; $i -lt 100 -and -not $link; $i++) {
        Start-Sleep -Milliseconds 100
        $m = Select-String -Path $serverLog -Pattern '^LINK (pcremote://\S+)' -ErrorAction SilentlyContinue | Select-Object -First 1
        if ($m) { $link = $m.Matches[0].Groups[1].Value }
    }
    if (-not $link) { throw 'server did not print a pairing link' }

    $env:RM_LINK = $link
    $env:RM_OUT = $clientLog
    Push-Location "$root\android"
    try { & .\gradlew.bat cleanTestDebugUnitTest testDebugUnitTest --tests 'app.remotecontrolforpc.interop.ServerInteropTest' --console=plain -q; $gradle = $LASTEXITCODE }
    finally { Pop-Location }
    Start-Sleep -Milliseconds 500
}
finally {
    if (-not $server.HasExited) { Stop-Process -Id $server.Id -Force }
    Start-Sleep -Milliseconds 300
}

$srv = Get-Content $serverLog -Encoding UTF8
$cli = Get-Content $clientLog -Encoding UTF8
Write-Host '--- client notes'; $cli | ForEach-Object { Write-Host $_ }
Write-Host '--- server log'; $srv | Where-Object { $_ -match '^(INPUT|APPROVAL|LOG)' } | ForEach-Object { Write-Host $_ }

$failures = @()
function Expect($cond, $what) { if (-not $cond) { $script:failures += $what } }
Expect ($gradle -eq 0) 'gradle interop test failed'
Expect ($cli -contains 'DONE') 'client did not finish all steps'
Expect ($srv -contains 'INPUT move 2,1') 'server never moved the pointer by 2,1 over UDP'
Expect ($srv -contains 'INPUT scroll 0,120') 'server never scrolled one notch'
Expect ($srv -contains 'INPUT move 3,4') 'motion did not arrive over the TCP fallback'
Expect ($srv -contains 'INPUT scroll 0,240') 'scroll did not arrive over the TCP fallback'
Expect ($cli -contains 'TRANSPORT_UDP ok') 'UDP was not detected as working'
Expect ($srv -contains 'INPUT btn Left down') 'no left button down'
Expect ($srv -contains 'INPUT key 1D down') 'no Ctrl down for the chord'
Expect ($srv -contains 'INPUT key 5Av down') 'Ctrl+Z letter was not sent as a virtual key'
# "Zdravo " plus s-caron, d-stroke, c-caron, c-acute, z-caron, built from code points so this file stays ASCII.
$unicode = 'Zdravo ' + (-join ([char[]](0x161, 0x111, 0x10D, 0x107, 0x17E)))
Expect ($srv -contains "INPUT text $unicode") 'unicode text did not arrive intact'
Expect ($srv -contains 'INPUT key 1 down') 'no Esc'
# The button the phone left held must be released when it disconnects.
$downs = @($srv | Where-Object { $_ -eq 'INPUT btn Left down' }).Count
$ups = @($srv | Where-Object { $_ -eq 'INPUT btn Left up' }).Count
Expect ($ups -ge $downs) "left button left held on the PC (down=$downs up=$ups)"
$phoneCode = ($cli | Where-Object { $_ -like 'CODE *' } | Select-Object -First 1) -replace '^CODE ', ''
$pcCode = (($srv | Where-Object { $_ -like 'APPROVAL *' } | Select-Object -First 1) -split ' ')[1]
Expect ($phoneCode -and $phoneCode -eq $pcCode) "pairing codes differ: phone=$phoneCode pc=$pcCode"

if ($failures) { Write-Host "`nINTEROP FAILED"; $failures | ForEach-Object { Write-Host " - $_" }; exit 1 }
Write-Host "`nINTEROP PASSED"
