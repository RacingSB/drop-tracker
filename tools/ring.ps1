# Draws the white energy ring (40 fill steps) and its font file. Only needed again if the ring's look changes.
# Each step is 154x28 pixels, shown at half size: the same box as the server's ring, so the two line up.
$ErrorActionPreference = 'Stop'
Add-Type -AssemblyName System.Drawing
$assets = "$PSScriptRoot\..\src\main\resources\assets\droptracker"
New-Item -ItemType Directory -Force "$assets\font", "$assets\textures\font" | Out-Null

$frames = 40; $w = 154; $h = 28
$cx = 76.5; $outer = 168.5; $cy = 1 + $outer; $thick = 9.5
$maxAngle = [Math]::Asin(70 / $outer)
$bmp = New-Object System.Drawing.Bitmap ($frames * $w), $h
for ($k = 1; $k -le $frames; $k++) {
    $limit = $maxAngle * $k / $frames
    $ox = ($k - 1) * $w
    for ($x = 0; $x -lt $w; $x++) {
        $dx = $x - $cx
        $a = [Math]::Abs([Math]::Atan2($dx, $cy))
        if ($a -gt $limit + 0.02) { continue }
        for ($y = 0; $y -lt $h; $y++) {
            $dy = $cy - $y
            $angle = [Math]::Abs([Math]::Atan2($dx, $dy))
            $depth = $outer - [Math]::Sqrt($dx * $dx + $dy * $dy)
            if ($angle -gt $limit -or $depth -lt -0.5 -or $depth -gt $thick) { continue }
            # Dark rim, bright middle, softer lower half, and the same seven segments as the server's ring.
            $v = if ($depth -lt 1.2 -or $depth -gt $thick - 1.2) { 60 } elseif ($depth -lt 5.5) { 255 } else { 205 }
            foreach ($s in 0.077, 0.197, 0.307) { if ([Math]::Abs($angle - $s) -lt 0.004 -and $v -gt 60) { $v = 140 } }
            if ($k -eq $frames -and $angle -gt $limit - 0.008) { $v = 60 }
            $bmp.SetPixel($ox + $x, $y, [System.Drawing.Color]::FromArgb(255, $v, $v, $v))
        }
    }
    # An invisible corner pixel keeps every step the same width.
    $bmp.SetPixel($ox + $w - 1, 0, [System.Drawing.Color]::FromArgb(1, 255, 255, 255))
}
$bmp.Save("$assets\textures\font\ring.png", [System.Drawing.Imaging.ImageFormat]::Png)
$bmp.Dispose()

$chars = -join (1..$frames | ForEach-Object { '\u{0:x4}' -f (0xE000 + $_) })
$json = '{"providers":[{"type":"bitmap","file":"droptracker:font/ring.png","height":14,"ascent":7,"chars":["' + $chars + '"]}]}'
[IO.File]::WriteAllText("$assets\font\ring.json", $json + "`n")
