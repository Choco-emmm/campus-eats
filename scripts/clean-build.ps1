#requires -Version 7.2
# Preview by default. See docs/agents/android-dev.md for scope and retirement.
[CmdletBinding(DefaultParameterSetName='Current')]
param(
    [switch]$Apply,
    [switch]$IncludeCaches,
    [Parameter(ParameterSetName='Current')][ValidateRange(0,2147483647)][int]$KeepApk,
    [Parameter(ParameterSetName='One',Mandatory)][ValidatePattern('^[^\\/:*?"<>|]+$')][string]$Worktree,
    [Parameter(ParameterSetName='One')][switch]$RemoveWorktree,
    [Parameter(ParameterSetName='One')][string]$MergedInto = 'HEAD',
    [Parameter(ParameterSetName='All',Mandatory)][switch]$AllWorktrees
)
$ErrorActionPreference = 'Stop'
$root = Split-Path -Parent $PSScriptRoot
$pool = Join-Path (Split-Path -Parent $root) 'campus-eats-worktrees'
$codexPool = Join-Path $env:USERPROFILE '.codex/worktrees'
. "$PSScriptRoot/build-lock.ps1"
function Invoke-CheckedGit([string]$At, [string[]]$Arguments) {
    $result = & git -C $At -c core.quotePath=false @Arguments
    if ($LASTEXITCODE) { throw "Git failed in $At ($Arguments)" }
    $result
}
function Assert-NoLink([string]$Path) {
    for ($dir = [IO.DirectoryInfo]::new($Path); $dir; $dir = $dir.Parent) {
        if ($dir.Attributes -band [IO.FileAttributes]::ReparsePoint) { throw "Missing path or link: $dir" }
    }
}
function Assert-Clean([string]$Path) {
    if (Invoke-CheckedGit $Path @('status','--porcelain','--untracked-files=all')) {
        throw "Dirty worktree, refusing removal: $Path"
    }
    $ignored = Invoke-CheckedGit $Path @('ls-files','--others','--ignored','--exclude-standard')
    foreach ($file in $ignored) {
        if ($file -notmatch '^(?:(?:app/|release-tools/)?build|\.gradle|\.kotlin)/') {
            throw "Ignored personal file or directory, refusing removal: $file"
        }
    }
    $commit = Invoke-CheckedGit $root @('rev-parse','--verify','--end-of-options',"$MergedInto^{commit}")
    git -C $Path merge-base --is-ancestor HEAD $commit
    if ($LASTEXITCODE) { throw "Worktree is not merged into $MergedInto" }
}
Assert-NoLink $root
$directory = Get-BuildDirectory $root
$handle = Enter-BuildLock $directory -NoWait
try {
Set-Content -LiteralPath (Join-Path $directory 'owner.txt') -Value "Cleanup $root pid=$PID"
$records = (Invoke-CheckedGit $root @('worktree','list','--porcelain')) -join [Environment]::NewLine
$trees = foreach ($record in ($records -split '\r?\n\r?\n')) {
    if ($record -match '^worktree ([^\r\n]+)') {
        [pscustomobject]@{ Path = [IO.Path]::GetFullPath($Matches[1]); Locked = $record -match '(?m)^locked\b' }
    }
}
$trees = @($trees)
$targets = @($trees | Where-Object Path -eq $root)
if ($targets.Count -ne 1) { throw 'Run from a registered checkout' }
if ($AllWorktrees -or $Worktree) {
    if ($trees[0].Path -ne $root) { throw 'Use the main checkout for worktree operations' }
    $managed = @(foreach ($candidate in $trees) {
        if ($candidate.Path -eq $root) { continue }
        $parent = Split-Path -Parent $candidate.Path
        if ($parent -eq $pool) {
            $name = Split-Path -Leaf $candidate.Path
        } elseif ((Split-Path -Parent $parent) -eq $codexPool -and
                  (Split-Path -Leaf $candidate.Path) -eq (Split-Path -Leaf $root)) {
            $name = Split-Path -Leaf $parent
        } else { continue }
        $candidate | Add-Member -NotePropertyName ManagedName -NotePropertyValue $name -PassThru
    })
    if ($AllWorktrees) { $targets += $managed }
    else {
        $targets = @($managed | Where-Object ManagedName -eq $Worktree)
        if (!$targets.Count) { throw "Unknown managed worktree: $Worktree" }
        if ($targets.Count -ne 1) { throw "Ambiguous worktree: $Worktree" }
    }
}
if (-not ('BuildCleanup' -as [type])) { Add-Type -Path (Join-Path $PSScriptRoot 'BuildCleanup.cs') }
$names = @('build','app/build','release-tools/build')
if ($IncludeCaches) { $names += '.gradle','.kotlin' }
$plan = [Collections.Generic.List[IO.FileSystemInfo]]::new()
foreach ($tree in $targets) {
    $path = $tree.Path
    if ($tree.Locked) {
        if ($AllWorktrees) { Write-Warning "Skipping locked $path"; continue }
        throw "Locked worktree: $path"
    }
    Assert-NoLink $path
    $top = Invoke-CheckedGit $path @('rev-parse','--show-toplevel')
    if ([IO.Path]::GetFullPath($top) -ne $path) { throw "Unexpected repository: $path" }
    $common = Invoke-CheckedGit $path @('rev-parse','--path-format=absolute','--git-common-dir')
    if ($common -ne (Invoke-CheckedGit $root @('rev-parse','--path-format=absolute','--git-common-dir'))) {
        throw "Foreign checkout: $path"
    }
    if ($RemoveWorktree) {
        Assert-Clean $path
        [void][BuildCleanup]::Walk([IO.DirectoryInfo]::new($path), $false)
    }
    if (Invoke-CheckedGit $path (@('ls-files','--') + $names)) { throw "Tracked build files in $path" }
    foreach ($name in $names) {
        $candidate = Join-Path $path $name
        if (Test-Path -LiteralPath $candidate -PathType Container) {
            Assert-NoLink $candidate
            $plan.Add([IO.DirectoryInfo]::new($candidate))
        }
    }
}
if ($PSBoundParameters.ContainsKey('KeepApk')) {
    $apkDir = Join-Path $root 'dist/apk'
    if (Test-Path -LiteralPath $apkDir -PathType Container) {
        Assert-NoLink $apkDir
        if (Invoke-CheckedGit $root @('ls-files','--','dist/apk')) { throw 'Tracked APK directory' }
        Get-ChildItem -LiteralPath $apkDir -File -Filter '*.apk' |
            Where-Object { $_.Name -notlike 'jinchi-v*' -and $_.BaseName -match 'debug' } |
            Sort-Object LastWriteTime -Descending | Select-Object -Skip $KeepApk |
            ForEach-Object { $plan.Add($_) }
    }
}
$total = 0L
foreach ($item in $plan) {
    $bytes = [BuildCleanup]::Walk($item, $false)
    $total += $bytes
    '{0:N2} MiB  {1}' -f ($bytes / 1MB), $item.FullName
}
'Planned: {0:N2} MiB' -f ($total / 1MB)
if ($RemoveWorktree) { Write-Warning "Remove checkout including ignored files: $($targets[0].Path)" }
if (!$Apply) { Write-Output 'Preview only. Use -Apply to proceed.'; return }
foreach ($item in $plan) {
    $deleted = [BuildCleanup]::Walk($item, $true)
    if (Test-Path -LiteralPath $item.FullName) { throw "Still present: $item" }
    'Deleted {0:N2} MiB  {1}' -f ($deleted / 1MB), $item.FullName
}
if ($RemoveWorktree) {
    $target = $targets[0].Path
    Assert-Clean $target
    Invoke-CheckedGit $root @('worktree','remove','--',$target)
    "Removed checkout: $target"
}
} finally { Exit-BuildLock $handle $directory }
