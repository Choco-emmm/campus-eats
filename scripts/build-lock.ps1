# Keep coordination outside each checkout, including when Git worktrees span drives.
function Get-BuildDirectory([string]$Root) {
    $common = git -C $Root rev-parse --path-format=absolute --git-common-dir
    if ($LASTEXITCODE -or !$common) { throw "Cannot locate common Git directory for $Root" }
    $dir = Join-Path $common 'campus-builds'
    [IO.Directory]::CreateDirectory($dir).FullName
}

function Enter-BuildLock([string]$Directory, [switch]$NoWait) {
    $timer = [Diagnostics.Stopwatch]::StartNew()
    $next = 0
    while ($true) {
        try {
            return [IO.File]::Open((Join-Path $Directory 'build.lock'), 'OpenOrCreate','ReadWrite','None')
        } catch [IO.IOException] {
            if (($_.Exception.HResult -band 65535) -notin 32,33,11) { throw }
            if ($NoWait) { throw 'Build or cleanup active. Retry after it finishes.' }
            if ($timer.Elapsed.TotalSeconds -ge $next) {
                $owner = Get-Content -LiteralPath (Join-Path $Directory 'owner.txt') -Encoding UTF8 -ErrorAction SilentlyContinue
                Write-Host ("Waiting {0}s for repository lock: {1}" -f [int]$timer.Elapsed.TotalSeconds,$owner)
                $next += 15
            }
            Start-Sleep -Milliseconds 500
        }
    }
}

function Exit-BuildLock($Handle, [string]$Directory) {
    try { Remove-Item -LiteralPath (Join-Path $Directory 'owner.txt') -ErrorAction SilentlyContinue }
    finally { $Handle.Dispose() }
}
