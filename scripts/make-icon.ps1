# Generates windows/RemoteControlForPc.Server/app.ico (16, 32, 48 and 256 px, PNG inside) in the same style as the Android icon.
Add-Type -AssemblyName System.Drawing
$root = Split-Path -Parent $PSScriptRoot
$out = Join-Path $root 'windows\RemoteControlForPc.Server\app.ico'

function New-Png([int]$size) {
    $bmp = New-Object Drawing.Bitmap $size, $size
    $g = [Drawing.Graphics]::FromImage($bmp)
    $g.SmoothingMode = 'AntiAlias'
    $g.Clear([Drawing.Color]::Transparent)
    $plum = [Drawing.Color]::FromArgb(255, 0x2A, 0x1D, 0x33)
    $rose = [Drawing.Color]::FromArgb(255, 0xFF, 0x8F, 0xA3)

    # rounded square background
    $r = $size * 0.22
    $bg = New-Object Drawing.Drawing2D.GraphicsPath
    $bg.AddArc(0, 0, 2 * $r, 2 * $r, 180, 90); $bg.AddArc($size - 2 * $r, 0, 2 * $r, 2 * $r, 270, 90)
    $bg.AddArc($size - 2 * $r, $size - 2 * $r, 2 * $r, 2 * $r, 0, 90); $bg.AddArc(0, $size - 2 * $r, 2 * $r, 2 * $r, 90, 90)
    $bg.CloseFigure()
    $g.FillPath((New-Object Drawing.SolidBrush $plum), $bg)

    # mouse body, 108-unit design scaled to the icon (body spans x 37..71, y 29..79)
    $s = $size / 108.0 * 1.25; $ox = $size / 2 - 54 * $s; $oy = $size / 2 - 54 * $s
    $body = New-Object Drawing.Drawing2D.GraphicsPath
    $body.AddArc((37 * $s + $ox), (29 * $s + $oy), 34 * $s, 34 * $s, 180, 180)
    $body.AddArc((37 * $s + $ox), (45 * $s + $oy), 34 * $s, 34 * $s, 0, 180)
    $body.CloseFigure()
    $g.FillPath((New-Object Drawing.SolidBrush $rose), $body)
    $pen = New-Object Drawing.Pen $plum, ([Math]::Max(1.0, 2.6 * $s))
    $g.DrawLine($pen, (37 * $s + $ox), (49 * $s + $oy), (71 * $s + $ox), (49 * $s + $oy))
    $g.DrawLine($pen, (54 * $s + $ox), (31 * $s + $oy), (54 * $s + $ox), (49 * $s + $oy))
    $g.Dispose()
    $ms = New-Object IO.MemoryStream
    $bmp.Save($ms, [Drawing.Imaging.ImageFormat]::Png)
    $bmp.Dispose()
    return , $ms.ToArray()
}

$sizes = 16, 32, 48, 256
$images = $sizes | ForEach-Object { , (New-Png $_) }
$ms = New-Object IO.MemoryStream
$w = New-Object IO.BinaryWriter $ms
$w.Write([uint16]0); $w.Write([uint16]1); $w.Write([uint16]$sizes.Count)
$offset = 6 + 16 * $sizes.Count
for ($i = 0; $i -lt $sizes.Count; $i++) {
    $d = if ($sizes[$i] -ge 256) { 0 } else { $sizes[$i] }
    $w.Write([byte]$d); $w.Write([byte]$d); $w.Write([byte]0); $w.Write([byte]0)
    $w.Write([uint16]1); $w.Write([uint16]32)
    $w.Write([uint32]$images[$i].Length); $w.Write([uint32]$offset)
    $offset += $images[$i].Length
}
foreach ($img in $images) { $w.Write($img) }
[IO.File]::WriteAllBytes($out, $ms.ToArray())
Write-Host "wrote $out ($($ms.Length) bytes)"
