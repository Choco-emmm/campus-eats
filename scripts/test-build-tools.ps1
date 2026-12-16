#requires -Version 7.2
# Offline, isolated Git fixture. Never invokes the project's Gradle daemon.
$ErrorActionPreference = 'Stop'
. "$PSScriptRoot/test-evidence.ps1"
. "$PSScriptRoot/build-lock.ps1"
$base = [IO.Path]::Combine([IO.Path]::GetTempPath(), 'jinchi-test-' + [guid]::NewGuid().ToString('N'))
$repo = Join-Path $base 'repo'
$linked = Join-Path $base 'linked'
function Assert-True($Condition,[string]$Reason) { if (!$Condition) { throw $Reason } }
function Assert-VerificationEntryPoints {
    $root = Split-Path -Parent $PSScriptRoot
    $workflow = Get-Content -Raw -LiteralPath "$root/.github/workflows/ci.yml"
    $hook = Get-Content -Raw -LiteralPath "$root/.githooks/pre-push"
    Assert-True ($workflow -match '(?m)^\s*run: ./gradlew verifyCampus --console=plain\s*$') 'CI lost verifyCampus'
    Assert-True ($hook -match '(?m)^\s*./gradlew verifyCampus --console=plain\s*$' -and
        $hook -match '(?m)-File "\./scripts/gradle\.ps1"\s*$') 'Hook must use verifyCampus and the wrapper default'
}
function Invoke-FixtureGit {
    git -C $repo -c user.name=Example -c user.email=test@example.invalid @args
    if ($LASTEXITCODE) { throw "git failed: $args" }
}
function Await-File($Path) {
    for ($i=0; $i -lt 150; $i++) {
        if (Test-Path -LiteralPath $Path) { return }
        Start-Sleep -Milliseconds 200
    }
    throw "Timed out: $Path"
}
function Start-FixtureBuild($Root,$Task) {
    Start-Process pwsh -WindowStyle Hidden -PassThru -ArgumentList @(
        '-NoProfile','-File',('"{0}/scripts/gradle.ps1"' -f $Root),$Task,'-Pprivate=neverPersist'
    ) -RedirectStandardOutput "$base/$Task.out" -RedirectStandardError "$base/$Task.err"
}
function Assert-Exit($Process,$Code) {
    Assert-True ($Process.WaitForExit(60000)) "Process stuck: $($Process.Id)"
    Assert-True ($Process.ExitCode -eq $Code) "Exit $($Process.ExitCode), expected $Code"
}
New-Item -ItemType Directory -Path "$repo/scripts" | Out-Null
try {
    Assert-VerificationEntryPoints
    $report = "$base/TEST-a.xml"
    $samples = 1..2100 | ForEach-Object { '<testcase classname="C" name="case['+$_+']"/>' }
    $samples += '<testcase classname="C" name="retry"><failure/></testcase><testcase classname="C" name="retry"/>'
    $samples += 1..4 | ForEach-Object { '<testcase classname="C" name="manual'+$_+'"><skipped/></testcase>' }
    Set-Content $report ('<testsuite>'+($samples -join '')+'</testsuite>')
    $cases = @(Get-TestResults $base)
    Assert-True ($cases.Count -eq 2105 -and @($cases.Where({$_.Result -eq 'Recovered'})).Count -eq 1 -and
        $cases.Where({$_.Result -eq 'Passed'}).Count -eq 2100 -and $cases.Where({$_.Result -eq 'Skipped'}).Count -eq 4) 'Retry counts'
    Set-Content $report '<testsuite><testcase classname="C" name="a"><error/></testcase><testcase classname="C" name="a"><failure/></testcase></testsuite>'
    Assert-True ((Get-TestResults $base).Result -eq 'Failed') 'Repeated failure was hidden'
    foreach ($module in 'app/build/test-results/testDebugUnitTest','release-tools/build/test-results/test') {
        New-Item -ItemType Directory -Path "$base/$module" | Out-Null
        Copy-Item $report "$base/$module/TEST-same.xml"
    }
    $both = @{':app:testDebugUnitTest'='executed'; ':release-tools:test'='executed'}
    $summary = Show-TestEvidence $base $both ([datetime]::MinValue) 6>&1
    Assert-True (@($summary -match 'unique=1 .*failed=1').Count -eq 2) 'Same-name module cases merged'
    $summary = Show-TestEvidence $base @{':app:testDebugUnitTest'='FROM-CACHE'} (Get-Date) 6>&1
    Assert-True (($summary -match 'FROM-CACHE') -and ($summary -match 'not executed') -and !($summary -match 'unique=')) 'Cache/filter status'
    $summary = Show-TestEvidence $base $both (Get-Date).AddMinutes(1) 3>&1
    Assert-True (@($summary -match 'stale').Count -eq 2) 'Stale reports counted'

    foreach ($name in 'gradle','test-evidence','build-lock','task-state') {
        Copy-Item "$PSScriptRoot/$name.ps1" "$repo/scripts"
    }
    Set-Content "$repo/gradlew.bat" -Encoding ascii -Value @(
        '@echo off','echo started > %1.started',
        'if "%1"=="verifyCampus" for %%t in (:app:testDebugUnitTest :release-tools:test :app:lintDebug :app:assembleDebug) do echo ^> Task %%t',
        'echo ^> Task :%1',
        'if "%1"=="hold" powershell -NoProfile -Command "while (!(Test-Path release.flag)) { Start-Sleep -Milliseconds 200 }"',
        'if "%1"=="fail" exit /b 17','exit /b 0'
    )
    Invoke-FixtureGit init -q -b main
    Invoke-FixtureGit add .
    Invoke-FixtureGit commit -qm base
    Invoke-FixtureGit worktree add -q -b second $linked
    $dir = Get-BuildDirectory $repo
    Assert-True ($dir -eq (Get-BuildDirectory $linked)) 'Lock must be shared'
    Invoke-FixtureGit init -q "$base/another"
    $first = Start-FixtureBuild $repo hold
    try {
        Await-File "$repo/hold.started"
        $otherDir = Get-BuildDirectory "$base/another"
        $separate = Enter-BuildLock $otherDir -NoWait
        Exit-BuildLock $separate $otherDir
        $second = Start-FixtureBuild $linked fail
        for ($i=0; $i -lt 100 -and !(Select-String -LiteralPath "$base/fail.out" -Pattern 'Waiting' -Quiet -ErrorAction SilentlyContinue); $i++) {
            Start-Sleep -Milliseconds 200
        }
        Assert-True (Select-String -LiteralPath "$base/fail.out" -Pattern 'Waiting' -Quiet) 'Missing waiting status'
        Assert-True (!(Test-Path "$linked/fail.started")) 'Overlapping builds'
        Invoke-FixtureGit commit -qm changed --allow-empty
    } finally { Set-Content "$repo/release.flag" 'done' }
    Assert-Exit $first 2
    Assert-Exit $second 17
    Assert-True (!(Select-String -Path "$dir/run-*.log" -Pattern 'neverPersist')) 'Private arguments logged'

    # A process exiting without Dispose must not strand the next runner.
    Set-Content "$repo/crash.ps1" -Value @(
        '. "$PSScriptRoot/scripts/build-lock.ps1"',
        '$h = Enter-BuildLock (Get-BuildDirectory $PSScriptRoot)',
        '[Environment]::Exit(9)'
    )
    pwsh -NoProfile -File "$repo/crash.ps1"
    Assert-True ($LASTEXITCODE -eq 9) 'Crash fixture failed'
    powershell.exe -NoProfile -ExecutionPolicy Bypass -File "$repo/scripts/gradle.ps1"
    Assert-True ($LASTEXITCODE -eq 0 -and (Test-Path "$repo/verifyCampus.started")) 'Hook wrapper default drift'
    $log = (Get-ChildItem "$dir/run-*.log" | Sort-Object Name -Descending | Select-Object -First 1).Name
    $state = "$repo/scripts/task-state.ps1"
    $snapshot = & $state -Task demo -Record -Base HEAD -Integration main -Issue 12 -Branch second -Pending push,comment -BuildLog $log | ConvertFrom-Json
    Assert-True ($snapshot.tickets[0].merged -and $snapshot.build -eq 'verifyCampus succeeded') 'Bad snapshot'
    function gh {
        $global:LASTEXITCODE = 0
        switch ($args[0]) {
            'repo' { '{"nameWithOwner":"Choco-emmm/jinchi"}' }
            'api' { @(@{ref='refs/heads/main';object=@{sha=$snapshot.actual}}) | ConvertTo-Json -Depth 4 }
            'issue' {
                Assert-True ($args[1] -eq 'view') 'Recovery must be read only'
                @{state='OPEN';comments=@(@{body="Resolved by $($snapshot.actual)";url='link'})} | ConvertTo-Json -Depth 4
            }
            default { throw 'Unexpected gh call' }
        }
    }
    $remote = & $state -Task demo -Remote | ConvertFrom-Json
    Assert-True ($remote.remote -eq $snapshot.actual -and $remote.tickets[0].issueState -eq 'OPEN' -and
        $remote.tickets[0].possibleResolution[0] -eq 'link') 'Lost push or comment during resume'
    Invoke-FixtureGit commit -qm next --allow-empty
    $resume = & $state -Task demo | ConvertFrom-Json
    Assert-True ($resume.build -eq 'stale') 'Stale verification accepted'
    Set-Content -LiteralPath $resume.file -Value '{broken'
    foreach ($task in 'demo','missing') {
        $failed = $false
        try { & $state -Task $task } catch { $failed = $true }
        Assert-True $failed 'Damaged or absent snapshot accepted'
    }
    'Build tooling tests passed'
} finally {
    $resolved = (Resolve-Path -LiteralPath $base).Path
    if ((Split-Path -Leaf $resolved) -match '^jinchi-test-[0-9a-f]{32}$' -and
        (Split-Path -Parent $resolved) -eq [IO.Path]::GetTempPath().TrimEnd('\','/')) {
        Remove-Item -LiteralPath $resolved -Recurse -Force
    }
}
