param(
    [string]$Name = "snap",
    [string]$Serial = "",
    [string]$OutDir = "dist\adb-snap",
    [string]$Filter = ""
)

$ErrorActionPreference = "Stop"

$adb = (Get-Command adb -ErrorAction SilentlyContinue).Source
if (-not $adb -and (Test-Path "D:\dev\platform-tools\platform-tools\adb.exe")) {
    $adb = "D:\dev\platform-tools\platform-tools\adb.exe"
}
if (-not $adb -and $env:ANDROID_HOME -and (Test-Path "$env:ANDROID_HOME\platform-tools\adb.exe")) {
    $adb = "$env:ANDROID_HOME\platform-tools\adb.exe"
}
if (-not $adb) { throw "adb not found on PATH or standard SDK locations." }

if (-not $Serial) {
    $devices = & $adb devices | Select-String -Pattern "\tdevice$" | ForEach-Object { ($_ -split "\t")[0].Trim() }
    if ($devices.Count -eq 0) { throw "No connected ADB device found." }
    if ($devices.Count -gt 1) { throw "Multiple ADB devices connected ($($devices -join ', ')); pass -Serial explicitly." }
    $Serial = $devices[0]
}

New-Item -ItemType Directory -Force -Path $OutDir | Out-Null
$pngLocal = Join-Path $OutDir "$Name.png"
$xmlLocal = Join-Path $OutDir "$Name.xml"

& $adb -s $Serial shell screencap -p "/sdcard/$Name.png" | Out-Null
& $adb -s $Serial pull "/sdcard/$Name.png" $pngLocal | Out-Null
& $adb -s $Serial shell uiautomator dump "/sdcard/$Name.xml" | Out-Null
& $adb -s $Serial pull "/sdcard/$Name.xml" $xmlLocal | Out-Null

Write-Host "PNG: $pngLocal"
Write-Host "XML: $xmlLocal"

[xml]$doc = Get-Content -Path $xmlLocal -Encoding UTF8
$nodes = $doc.SelectNodes("//node")
foreach ($n in $nodes) {
    $rid = $n.GetAttribute("resource-id")
    $txt = $n.GetAttribute("text")
    $desc = $n.GetAttribute("content-desc")
    $bounds = $n.GetAttribute("bounds")
    if ($Filter -and ($rid -notlike "*$Filter*") -and ($txt -notlike "*$Filter*") -and ($desc -notlike "*$Filter*")) {
        continue
    }
    if (-not $rid -and -not $txt -and -not $desc) { continue }
    if ($bounds -match '\[(\d+),(\d+)\]\[(\d+),(\d+)\]') {
        $cx = [int](([int]$Matches[1] + [int]$Matches[3]) / 2)
        $cy = [int](([int]$Matches[2] + [int]$Matches[4]) / 2)
        "{0,-38} | ({1,4},{2,4}) {3,-22} | txt='{4}' desc='{5}'" -f $rid, $cx, $cy, $bounds, $txt, $desc
    }
}
