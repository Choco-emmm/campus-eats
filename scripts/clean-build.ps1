<#
.SYNOPSIS
    Reclaim disk space from Campus Eats build outputs (dry-run by default).
.DESCRIPTION
    The Android build tree and the per-spec APKs are the two things this repo grows
    without bound: every worktree keeps its own `app\build` (several hundred MB), and
    every merged spec leaves a ~110 MB debug APK behind.

    Deletes nothing unless -Apply is passed. Only regenerable outputs are targeted:
      * `build`, `app\build`, `release-tools\build` in the main checkout and in every
        worktree under ..\campus-eats-worktrees
      * debug APKs in `dist\apk` beyond the newest -KeepApk (release APKs matching
        `jinchi-v*.apk` are never touched)

    Never touches source, git metadata, screenshots, or user files.
.EXAMPLE
    .\scripts\clean-build.ps1
    .\scripts\clean-build.ps1 -Apply
    .\scripts\clean-build.ps1 -Apply -KeepApk 1
#>
[CmdletBinding()]
param(
    [switch]$Apply,
    [int]$KeepApk = 2,
    [switch]$IncludeWorktreeSources
)

$ErrorActionPreference = "Stop"
$repoRoot = (Resolve-Path (Join-Path $PSScriptRoot "..")).Path
$worktreeRoot = Join-Path (Split-Path $repoRoot -Parent) "campus-eats-worktrees"

function Get-DirSize([string]$path) {
    if (-not (Test-Path $path)) { return 0 }
    (Get-ChildItem $path -Recurse -File -Force -ErrorAction SilentlyContinue |
        Measure-Object Length -Sum).Sum
}

$targets = @()
foreach ($name in @("build", "app\build", "release-tools\build")) {
    $targets += (Join-Path $repoRoot $name)
}
if (Test-Path $worktreeRoot) {
    Get-ChildItem $worktreeRoot -Directory -ErrorAction SilentlyContinue | ForEach-Object {
        foreach ($name in @("build", "app\build", "release-tools\build")) {
            $targets += (Join-Path $_.FullName $name)
        }
    }
}

Write-Host "=== Build outputs ==="
$totalBuild = 0
foreach ($target in ($targets | Where-Object { Test-Path $_ })) {
    $size = Get-DirSize $target
    $totalBuild += $size
    "{0,-70} {1,8:N0} MB" -f ([System.IO.Path]::GetRelativePath($repoRoot, $target)), ($size / 1MB)
    if ($Apply) { Remove-Item $target -Recurse -Force -ErrorAction SilentlyContinue }
}

Write-Host "`n=== Debug APKs in dist\apk ==="
$apkDir = Join-Path $repoRoot "dist\apk"
$totalApk = 0
if (Test-Path $apkDir) {
    $debugApks = Get-ChildItem $apkDir -Filter "*.apk" -File |
        Where-Object { $_.Name -notlike "jinchi-v*" } |
        Sort-Object LastWriteTime -Descending
    $stale = $debugApks | Select-Object -Skip $KeepApk
    $debugApks | Select-Object -First $KeepApk | ForEach-Object {
        "keep   {0,-52} {1,7:N1} MB" -f $_.Name, ($_.Length / 1MB)
    }
    foreach ($apk in $stale) {
        $totalApk += $apk.Length
        "delete {0,-52} {1,7:N1} MB" -f $apk.Name, ($apk.Length / 1MB)
        if ($Apply) { Remove-Item $apk.FullName -Force }
    }
}

$freed = ($totalBuild + $totalApk) / 1GB
Write-Host ""
if ($Apply) {
    Write-Host ("已释放约 {0:N2} GB（下次构建会重新生成）。" -f $freed) -ForegroundColor Green
} else {
    Write-Host ("可释放约 {0:N2} GB。确认后加 -Apply 再执行一次。" -f $freed) -ForegroundColor Yellow
}
Write-Host "回收站与 D:\tmp 等与本仓库无关的内容不在本脚本范围内，需手动处理。"
