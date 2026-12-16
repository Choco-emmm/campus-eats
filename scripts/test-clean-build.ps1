#requires -Version 7.2
# Run from a scratch directory. Uses an isolated repository and no network.
param([string]$ProfileScratch)
$ErrorActionPreference = 'Stop'
$base = Join-Path $PWD ('cleanup-test-' + [guid]::NewGuid().ToString('N'))
$repo = Join-Path $base 'demo'
$tree = Join-Path $base 'campus-eats-worktrees/ticket 1'
$script = Join-Path $repo 'scripts/clean-build.ps1'
$previousProfile = $env:USERPROFILE
$env:USERPROFILE = if ($ProfileScratch) {
    $scratch = (Resolve-Path -LiteralPath $ProfileScratch).Path
    Join-Path $scratch ('cleanup-profile-' + [guid]::NewGuid().ToString('N'))
} else { $base }
$profileRoot = $env:USERPROFILE
function Assert-Test($Condition, $Message) { if (!$Condition) { throw $Message } }
function Expect-Failure([scriptblock]$Action, $Pattern) {
    try { & $Action } catch {
        if ($_.Exception.Message -notmatch $Pattern) { throw }
        return
    }
    throw "Expected failure: $Pattern"
}
function Invoke-TestGit {
    git -C $repo @args
    if ($LASTEXITCODE) { throw "git failed: $args" }
}
New-Item -ItemType Directory -Path "$repo/scripts" | Out-Null
try {
    Copy-Item -LiteralPath "$PSScriptRoot/clean-build.ps1","$PSScriptRoot/BuildCleanup.cs","$PSScriptRoot/build-lock.ps1" -Destination "$repo/scripts"
    Set-Content -LiteralPath "$repo/.gitignore" -Value 'build/','.gradle/','dist/','local.properties'
    Invoke-TestGit init -q
    Invoke-TestGit add .
    Invoke-TestGit -c user.name=Test -c user.email=test@example.invalid commit -qm init
    Invoke-TestGit worktree add -q --detach $tree
    New-Item -ItemType Directory -Path "$tree/app/build","$repo/build","$repo/.gradle","$repo/dist/apk" | Out-Null
    $file = "$tree/app/build/sample.class"
    Set-Content -LiteralPath $file -Value 'sample'
    Set-Content -LiteralPath "$repo/dist/apk/app-debug.apk","$repo/dist/apk/jinchi-v1.apk" -Value 'sample'
    & $script -AllWorktrees
    Assert-Test (Test-Path -LiteralPath $file) 'Preview deleted a file'
    Expect-Failure { & $script -Worktree 'unknown' -Apply } 'Unknown managed'
    Invoke-TestGit worktree lock $tree
    Expect-Failure { & $script -Worktree 'ticket 1' -Apply } 'Locked worktree'
    Invoke-TestGit worktree unlock $tree
    if ($IsWindows) {
        $link = "$repo/build/escape"
        New-Item -ItemType Junction -Path $link -Target "$tree/app/build" | Out-Null
        Expect-Failure { & $script -Apply } 'link'
        [IO.Directory]::Delete($link)
        $stream = [IO.File]::Open($file,'Open','Read','None')
        try { Expect-Failure { & $script -Worktree 'ticket 1' -Apply } "PID $PID\b" }
        finally { $stream.Dispose() }
    }
    & $script -Apply -KeepApk 0
    Assert-Test (Test-Path -LiteralPath "$repo/.gradle") 'Cache removed'
    Assert-Test (Test-Path -LiteralPath "$repo/dist/apk/jinchi-v1.apk") 'Release removed'
    Assert-Test (!(Test-Path -LiteralPath "$repo/dist/apk/app-debug.apk")) 'Debug APK retained'
    Assert-Test (Test-Path -LiteralPath $file) 'Other checkout changed'
    Add-Content -LiteralPath "$tree/.gitignore" -Value 'dirty'
    Expect-Failure { & $script -Worktree 'ticket 1' -RemoveWorktree -Apply } 'Dirty worktree'
    Assert-Test (Test-Path -LiteralPath $file) 'Dirty checkout changed'
    Invoke-TestGit -C $tree restore .gitignore
    $codex = Join-Path $profileRoot '.codex/worktrees/ticket 1/demo'
    Invoke-TestGit worktree add -q --detach $codex
    Expect-Failure { & $script -Worktree 'ticket 1' -RemoveWorktree -Apply } 'Ambiguous'
    $unique = Join-Path $profileRoot '.codex/worktrees/review/demo'
    New-Item -ItemType Directory -Path (Split-Path -Parent $unique) | Out-Null
    Invoke-TestGit worktree move $codex $unique
    Set-Content -LiteralPath "$unique/local.properties" -Value 'private'
    Expect-Failure { & $script -Worktree review -RemoveWorktree -Apply } 'Ignored personal'
    Remove-Item -LiteralPath "$unique/local.properties"
    Invoke-TestGit -C $unique -c user.name=Test -c user.email=test@example.invalid commit -qm ahead --allow-empty
    Expect-Failure { & $script -Worktree review -RemoveWorktree -Apply } 'not merged'
    Invoke-TestGit -C $unique branch integrated
    $guard = [IO.File]::Open("$repo/.git/campus-builds/build.lock",'Open','ReadWrite','None')
    try { Expect-Failure { & $script -Worktree review -Apply } 'active' }
    finally { $guard.Dispose() }
    & $script -Worktree review -MergedInto integrated -RemoveWorktree
    Assert-Test (Test-Path -LiteralPath $unique) 'Preview removed checkout'
    & $script -Worktree review -MergedInto integrated -RemoveWorktree -Apply
    Assert-Test (!(Test-Path -LiteralPath $unique)) 'Codex checkout remains'
    & $script -Worktree 'ticket 1' -RemoveWorktree -Apply
    Assert-Test (!(Test-Path -LiteralPath $tree)) 'Checkout remains'
    'Cleanup tests passed'
} finally {
    $env:USERPROFILE = $previousProfile
    if ($ProfileScratch -and (Test-Path -LiteralPath $profileRoot)) {
        $resolved = (Resolve-Path -LiteralPath $profileRoot).Path
        if ((Split-Path -Parent $resolved) -eq $scratch -and (Split-Path -Leaf $resolved) -match '^cleanup-profile-[a-f0-9]{32}$') {
            Remove-Item -LiteralPath $resolved -Recurse -Force
        }
    }
    $resolved = (Resolve-Path -LiteralPath $base).Path
    if ((Split-Path -Parent $resolved) -eq $PWD.Path -and (Split-Path -Leaf $resolved) -match '^cleanup-test-[a-f0-9]{32}$') {
        Remove-Item -LiteralPath $resolved -Recurse -Force
    }
}
