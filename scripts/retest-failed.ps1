# Reruns only the test classes that failed in the last :app:testDebugUnitTest run.
# Usage: .\scripts\retest-failed.ps1
param(
    [string[]]$Tests
)

$ErrorActionPreference = 'Stop'
$root = Split-Path $PSScriptRoot -Parent
$resultsDir = Join-Path $root 'app\build\test-results\testDebugUnitTest'

if (-not $Tests -or $Tests.Count -eq 0) {
    if (-not (Test-Path $resultsDir)) {
        Write-Host "No test results under $resultsDir. Run .\scripts\gradle.ps1 first." -ForegroundColor Yellow
        exit 1
    }

    . "$PSScriptRoot/test-evidence.ps1"
    $failed = Get-TestResults $resultsDir | Where-Object Result -eq 'Failed' |
        Select-Object -ExpandProperty Class | Sort-Object -Unique
    if (-not $failed -or $failed.Count -eq 0) {
        Write-Host 'Last test run is green; nothing to retry.' -ForegroundColor Green
        exit 0
    }
    $Tests = @($failed)
}

$arguments = @('testDebugUnitTest')
foreach ($class in $Tests) {
    $arguments += '--tests'
    $arguments += $class
}

Write-Host "Rerunning $($Tests.Count) failed class(es):" -ForegroundColor Cyan
$Tests | ForEach-Object { Write-Host "  $_" }
& (Join-Path $PSScriptRoot 'gradle.ps1') @arguments
exit $LASTEXITCODE
