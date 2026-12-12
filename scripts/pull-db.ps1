<#
.SYNOPSIS
    Pull the debug app's Room database (plus WAL/SHM) off a device for forensics.
.DESCRIPTION
    Room runs in WAL mode: `campus_eats.db` alone is a stale snapshot — rows written
    since the last checkpoint live in `-wal`. Pulling only the .db file silently shows
    "the data was never persisted", which is the single most common false negative when
    verifying a feature on a real device.

    This script pulls db + wal + shm together into one folder so `sqlite3`/Python picks
    up the unflushed writes. It still recommends force-stopping the app when you need a
    canonical on-disk state.

    Uses a binary-safe redirect (Start-Process -RedirectStandardOutput); plain PowerShell
    `>` would decode the stream as text and corrupt the file.
.EXAMPLE
    .\scripts\pull-db.ps1
    .\scripts\pull-db.ps1 -Serial 8f12be90 -OutDir dist\db\after-fix
#>
[CmdletBinding()]
param(
    [string]$Serial,
    [string]$Package = "com.campuseats",
    [string]$OutDir = "dist\db",
    [switch]$SkipForceStop
)

$ErrorActionPreference = "Stop"
$repoRoot = (Resolve-Path (Join-Path $PSScriptRoot "..")).Path

# 1. Resolve adb (same candidate order as scripts\gradle.ps1 does for the SDK).
$adbCandidates = @()
if ($env:ANDROID_HOME) { $adbCandidates += (Join-Path $env:ANDROID_HOME "platform-tools\adb.exe") }
$localProps = Join-Path $repoRoot "local.properties"
if (Test-Path $localProps) {
    $sdkLine = Get-Content $localProps | Where-Object { $_ -match '^sdk\.dir=' } | Select-Object -First 1
    if ($sdkLine) {
        $sdkDir = ($sdkLine -replace '^sdk\.dir=', '').Replace('\:', ':').Replace('\\', '\')
        $adbCandidates += (Join-Path $sdkDir "platform-tools\adb.exe")
    }
}
$adbCandidates += @(
    "D:\dev\android-sdk\platform-tools\adb.exe",
    "D:\dev\platform-tools\platform-tools\adb.exe"
)
$adb = $adbCandidates | Where-Object { $_ -and (Test-Path $_) } | Select-Object -First 1
if (-not $adb) { throw "adb.exe not found. Set ANDROID_HOME or pass a machine with platform-tools installed." }

$adbArgs = @()
if ($Serial) { $adbArgs += @("-s", $Serial) }

if (-not $SkipForceStop) {
    & $adb @adbArgs shell am force-stop $Package | Out-Null
    Start-Sleep -Seconds 1
}

# 2. Pull db / -wal / -shm with binary-safe redirection.
$target = Join-Path $repoRoot $OutDir
New-Item -ItemType Directory -Force -Path $target | Out-Null

$files = @("campus_eats.db", "campus_eats.db-wal", "campus_eats.db-shm")
$pullFailures = @()
foreach ($name in $files) {
    $remote = "databases/$name"
    $local = Join-Path $target $name
    if (Test-Path $local) { Remove-Item $local -Force }
    $proc = Start-Process -FilePath $adb `
        -ArgumentList ($adbArgs + @("exec-out", "run-as", $Package, "cat", $remote)) `
        -RedirectStandardOutput $local `
        -RedirectStandardError (Join-Path $target "$name.err") `
        -NoNewWindow -PassThru -Wait
    if ($proc.ExitCode -ne 0 -or -not (Test-Path $local) -or (Get-Item $local).Length -eq 0) {
        # 缺 -wal / -shm 很常见（已 checkpoint），只有主库缺失才算失败。
        if ($name -eq "campus_eats.db") {
            $pullFailures += $name
        } elseif (Test-Path $local) {
            Remove-Item $local -Force
        }
    }
    $errFile = Join-Path $target "$name.err"
    if (Test-Path $errFile) { Remove-Item $errFile -Force }
}

if ($pullFailures.Count -gt 0) {
    throw "Failed to pull $($pullFailures -join ', ') from $Package. Is the installed build debuggable and the device authorised?"
}

# 3. Report what landed, so the reader knows whether the data is checkpointed.
Write-Host "`n=== Pulled into $OutDir ==="
Get-ChildItem $target -File | Sort-Object Name | ForEach-Object {
    "{0,-24} {1,10:N0} bytes" -f $_.Name, $_.Length
}

$wal = Join-Path $target "campus_eats.db-wal"
if (Test-Path $wal) {
    Write-Host "`n注意: 存在 -wal，说明还有未 checkpoint 的写入。读取时请让 sqlite3/Python 打开同一目录下的 .db（会自动合入 -wal），" -ForegroundColor Yellow
    Write-Host "      不要单独把 .db 复制到别处再读。" -ForegroundColor Yellow
} else {
    Write-Host "`n没有 -wal：写入已 checkpoint（或刚 force-stop 过），单文件即可读。"
}

Write-Host "`n示例: python -c `"import sqlite3;print(sqlite3.connect(r'$target\campus_eats.db').execute('select name from sqlite_master').fetchall())`""
