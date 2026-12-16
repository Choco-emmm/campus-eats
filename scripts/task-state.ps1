#requires -Version 7.2
# Read-only reconciliation by default. -Record snapshots committed work; never replays external actions.
[CmdletBinding()]
param(
    [Parameter(Mandatory)][ValidatePattern('^[a-zA-Z0-9_-]{1,80}$')][string]$Task,
    [switch]$Record,
    [string]$Base,
    [string]$Integration,
    [int]$Issue,
    [string]$Branch,
    [ValidatePattern('^run-\d{8}-\d{6}-\d{3}-\d+\.log$')][string]$BuildLog,
    [ValidateSet('merge','push','comment','close','device','done')][string[]]$Pending,
    [switch]$Remote
)
$ErrorActionPreference = 'Stop'
. "$PSScriptRoot/build-lock.ps1"
$root = Split-Path -Parent $PSScriptRoot
$dir = Get-BuildDirectory $root
$file = Join-Path $dir "task-$Task.json"

function Resolve-Commit([string]$Ref) {
    $sha = git -C $root rev-parse --verify --quiet --end-of-options "$Ref^{commit}"
    if (!$LASTEXITCODE) { return $sha }
}
function Confirm-Branch([string]$Name) {
    if (!$Name -or $Name.StartsWith('-') -or $Name -match '[^a-zA-Z0-9_./-]') { throw 'Invalid branch name' }
    git check-ref-format "refs/heads/$Name"
    if ($LASTEXITCODE -or !(Resolve-Commit "refs/heads/$Name")) { throw "Missing branch $Name" }
}
function Read-GitHub([string[]]$Arguments) {
    $value = gh @Arguments
    if ($LASTEXITCODE) { throw 'Cannot reconcile remote state. Do not replay pending actions.' }
    $value | ConvertFrom-Json
}

$guard = [IO.File]::Open("$file.lock",'OpenOrCreate','ReadWrite','None')
try {
    if (Test-Path -LiteralPath $file) {
        $state = Get-Content -LiteralPath $file -Raw | ConvertFrom-Json -AsHashtable
        if ($state.version -ne 1 -or $state.tickets -isnot [Collections.IDictionary] -or
            !$state.integration -or $state.base -notmatch '^[a-f0-9]{40,64}$' -or
            $state.head -notmatch '^[a-f0-9]{40,64}$') { throw "Invalid state: $file" }
        foreach ($key in $state.tickets.Keys) {
            $entry = $state.tickets[$key]
            if ($key -notmatch '^\d+$' -or !$entry.branch -or !$entry.pending -or
                $entry.commit -notmatch '^[a-f0-9]{40,64}$') { throw "Invalid ticket in $file" }
        }
    } else {
        if (!$Record -or !$Base -or !$Integration) {
            throw 'No snapshot. Inspect git worktree list, git log and gh issue view before initializing with -Record -Base REF -Integration BRANCH.'
        }
        $state = @{version=1; base=Resolve-Commit $Base; integration=$Integration; tickets=@{}}
        if (!$state.base) { throw 'Unknown base' }
    }
    $ref = $state.integration
    Confirm-Branch $ref
    $head = Resolve-Commit "refs/heads/$ref"
    if ($Record) {
        if (($Integration -and $Integration -ne $ref) -or ($Base -and (Resolve-Commit $Base) -ne $state.base)) {
            throw 'Task identity differs. Choose a new task name.'
        }
        if ($Issue -or $Branch -or $Pending) {
            if ($Issue -lt 1 -or !$Pending) { throw 'Supply -Issue and -Pending' }
            $key = [string]$Issue
            if (!$Branch) { $Branch = $state.tickets[$key].branch }
            Confirm-Branch $Branch
            $state.tickets[$key] = @{branch=$Branch; commit=Resolve-Commit "refs/heads/$Branch"; pending=$Pending}
        }
        if ($BuildLog) {
            if (!(Test-Path -LiteralPath (Join-Path $dir $BuildLog) -PathType Leaf)) { throw 'Unknown build log' }
            $state.log = $BuildLog
        }
        $state.head = $head
        $temp = "$file.$PID.tmp"
        $state | ConvertTo-Json -Depth 6 | Set-Content -LiteralPath $temp -Encoding utf8
        [IO.File]::Move($temp,$file,$true)
    }
} finally { $guard.Dispose() }

$build = 'unverified'
if ($state.log -match '^run-\d{8}-\d{6}-\d{3}-\d+\.log$') {
    $path = Join-Path $dir $state.log
    if (Test-Path -LiteralPath $path) {
        $lines = @(Get-Content -LiteralPath $path -Encoding UTF8)
        $build = if ($lines[0] -notmatch " head=$head " -or $state.head -ne $head) { 'stale' }
            elseif ($lines[-1] -notmatch '^ended=') { 'unfinished' }
            elseif ($lines[-1] -notmatch " head=$head exit=0$") { 'failed or changed' }
            elseif (($lines -match ' :verifyCampus executed$') -and
                    !(@(':app:testDebugUnitTest',':release-tools:test',':app:lintDebug',':app:assembleDebug') |
                      Where-Object { !($lines -match " $_ (executed|UP-TO-DATE|FROM-CACHE)$") })) { 'verifyCampus succeeded' }
            else { 'partial or cached; inspect log' }
    }
}
$remoteHead = 'unchecked'
if ($Remote) {
    $repo = (Read-GitHub @('repo','view','--json','nameWithOwner')).nameWithOwner
    if ($repo -ne 'Choco-emmm/jinchi') { throw 'Unexpected GitHub repository' }
    $refs = Read-GitHub @('api',"repos/$repo/git/matching-refs/heads/$ref")
    $remoteHead = ($refs | Where-Object ref -CEQ "refs/heads/$ref").object.sha
    if (!$remoteHead) { $remoteHead = 'missing' }
}
$checks = foreach ($key in $state.tickets.Keys) {
    $ticket = $state.tickets[$key]
    $tip = Resolve-Commit "refs/heads/$($ticket.branch)"
    $merged = $false
    if ($tip) {
        git -C $root merge-base --is-ancestor $tip $head
        $merged = $LASTEXITCODE -eq 0
    }
    $row = [ordered]@{issue=$key; branch=$ticket.branch; recorded=$ticket.commit; actual=$tip
        merged=$merged; recordedPending=$ticket.pending}
    if ($Remote) {
        $item = Read-GitHub @('issue','view',$key,'--repo',$repo,'--json','state,comments')
        $row.issueState = $item.state
        $row.possibleResolution = @($item.comments | Where-Object {
            $_.body.Contains($ticket.commit.Substring(0,7)) -or $_.body.Contains($state.head.Substring(0,7))
        } | Select-Object -ExpandProperty url)
    }
    $row
}
[ordered]@{file=$file; base=$state.base; integration=$ref; recorded=$state.head; actual=$head
    remote=$remoteHead; build=$build; log=$state.log; tickets=@($checks)} | ConvertTo-Json -Depth 6
