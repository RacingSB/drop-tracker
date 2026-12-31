# Builds build\drop-tracker-1.7.1+26.3.jar using files already installed by the Modrinth app and Minecraft Launcher.
param(
    [string]$Profile = "$env:APPDATA\ModrinthApp\profiles\Fabulously Optimized",
    [string]$Jdk = "$env:LOCALAPPDATA\Packages\Microsoft.4297127D64EC6_8wekyb3d8bbwe\LocalCache\Local\runtime\java-runtime-epsilon\windows-x64\java-runtime-epsilon"
)
$ErrorActionPreference = 'Stop'
$root = $PSScriptRoot
$meta = "$env:APPDATA\ModrinthApp\meta"
$out = "$root\build"
if (Test-Path "$out\classes") { Remove-Item -Recurse -Force "$out\classes" }
New-Item -ItemType Directory -Force "$out\classes", "$out\test", "$out\libs" | Out-Null

# Fabric API is a jar of jars; unpack the inner ones once per version.
$api = Get-ChildItem "$Profile\mods\fabric-api-*26.3.jar" | Select-Object -First 1
$apiDir = "$out\libs\$($api.BaseName)"
if (-not (Test-Path $apiDir)) {
    New-Item -ItemType Directory $apiDir | Out-Null
    Push-Location $apiDir
    try { & "$Jdk\bin\jar.exe" xf $api.FullName META-INF/jars } finally { Pop-Location }
}

$libs = @("$meta\versions\26.3-0.20.1\26.3-0.20.1.jar")
$libs += (Get-ChildItem "$apiDir\META-INF\jars\*.jar").FullName
$libs += (Get-ChildItem "$Profile\mods\modmenu-*.jar").FullName
$libs += (Get-ChildItem "$meta\libraries" -Recurse -Filter *.jar | Where-Object { $_.Name -notmatch 'natives|intermediary' }).FullName
$cp = ($libs | ForEach-Object { $_ -replace '\\', '/' }) -join ';'

function Invoke-Javac($dest, $classpath, $sources) {
    $lines = @('-encoding UTF-8', '--release 25', '-proc:none', '-Xlint:deprecation', "-d `"$($dest -replace '\\','/')`"", "-cp `"$classpath`"")
    $lines += $sources | ForEach-Object { "`"$($_ -replace '\\','/')`"" }
    [IO.File]::WriteAllLines("$out\javac.args", $lines)
    & "$Jdk\bin\javac.exe" "@$out\javac.args"
    if ($LASTEXITCODE -ne 0) { throw 'Compile failed' }
}
Invoke-Javac "$out\classes" $cp (Get-ChildItem "$root\src\main\java" -Recurse -Filter *.java).FullName
Invoke-Javac "$out\test" "$($out -replace '\\','/')/classes;$cp" (Get-ChildItem "$root\src\test\java" -Recurse -Filter *.java).FullName

[IO.File]::WriteAllText("$out\java.args", "-cp `"$($out -replace '\\','/')/test;$($out -replace '\\','/')/classes;$cp`"")
& "$Jdk\bin\java.exe" "@$out\java.args" dev.droptracker.RulesTest
if ($LASTEXITCODE -ne 0) { throw 'Checks failed' }

$jar = "$out\drop-tracker-1.7.1+26.3.jar"
& "$Jdk\bin\jar.exe" cf $jar -C "$out\classes" . -C "$root\src\main\resources" .
if ($LASTEXITCODE -ne 0) { throw 'Packaging failed' }
Write-Output "Built $jar"
