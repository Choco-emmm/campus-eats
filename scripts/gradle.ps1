<#
.SYNOPSIS
    Portable PowerShell wrapper around gradlew.bat for Campus Eats.
.DESCRIPTION
    Ensures a Gradle 8.13-compatible JDK (17 or 21, skipping JDK 25+) and ANDROID_HOME
    are set for this process, forwards all arguments to gradlew.bat, and prints concise
    JUnit failure summaries when a test run fails.
.EXAMPLE
    .\scripts\gradle.ps1 testDebugUnitTest
    .\scripts\gradle.ps1 testDebugUnitTest --tests "com.campuseats.ui.MealCaptureUiTest"
    .\scripts\gradle.ps1 testDebugUnitTest lintDebug assembleDebug
#>
[CmdletBinding()]
param(
    [Parameter(ValueFromRemainingArguments = $true)]
    [string[]]$GradleArgs
)

$ErrorActionPreference = "Stop"
$repoRoot = (Resolve-Path (Join-Path $PSScriptRoot "..")).Path

function Get-JavaMajorVersion([string]$javaHome) {
    $javaExe = Join-Path $javaHome "bin\java.exe"
    if (-not (Test-Path $javaExe)) { return $null }
    $psi = New-Object System.Diagnostics.ProcessStartInfo
    $psi.FileName = $javaExe
    $psi.Arguments = "-version"
    $psi.RedirectStandardError = $true
    $psi.RedirectStandardOutput = $true
    $psi.UseShellExecute = $false
    $psi.CreateNoWindow = $true
    $proc = [System.Diagnostics.Process]::Start($psi)
    $verOut = $proc.StandardError.ReadToEnd() + "`n" + $proc.StandardOutput.ReadToEnd()
    $proc.WaitForExit()
    if ($verOut -match 'version "(\d+)') {
        return [int]$Matches[1]
    }
    return $null
}

# 1. Resolve a Gradle 8.13-compatible JDK (17..21)
$currentJavaMajor = if ($env:JAVA_HOME) { Get-JavaMajorVersion $env:JAVA_HOME } else { $null }
if (-not $currentJavaMajor -or $currentJavaMajor -lt 17 -or $currentJavaMajor -gt 21) {
    $jdkCandidates = @()
    $userJdks = Join-Path $env:USERPROFILE ".jdks"
    if (Test-Path $userJdks) {
        $jdkCandidates += Get-ChildItem $userJdks -Directory -ErrorAction SilentlyContinue |
            Where-Object { $_.Name -match '17|21' } |
            Sort-Object Name |
            ForEach-Object { $_.FullName }
    }
    $jdkCandidates += @(
        "D:\coding\jdk-21",
        "D:\coding\jdk-17",
        "C:\Program Files\Eclipse Adoptium\jdk-17*",
        "C:\Program Files\Microsoft\jdk-17*"
    ) | ForEach-Object { Resolve-Path $_ -ErrorAction SilentlyContinue | Select-Object -ExpandProperty Path }

    $resolvedJdk = $null
    foreach ($candidate in ($jdkCandidates | Select-Object -Unique)) {
        $major = Get-JavaMajorVersion $candidate
        if ($major -ge 17 -and $major -le 21) {
            $resolvedJdk = $candidate
            break
        }
    }
    if (-not $resolvedJdk) {
        throw "No compatible JDK (17 or 21) found. Set JAVA_HOME to a JDK 17/21 installation."
    }
    $env:JAVA_HOME = $resolvedJdk
    $env:Path = "$resolvedJdk\bin;$env:Path"
}

# 2. Resolve Android SDK
if (-not $env:ANDROID_HOME -or -not (Test-Path $env:ANDROID_HOME)) {
    $sdkCandidates = @()
    if ($env:ANDROID_SDK_ROOT) { $sdkCandidates += $env:ANDROID_SDK_ROOT }
    $localProps = Join-Path $repoRoot "local.properties"
    if (Test-Path $localProps) {
        $sdkLine = Get-Content $localProps | Where-Object { $_ -match '^sdk\.dir=' } | Select-Object -First 1
        if ($sdkLine) {
            $raw = ($sdkLine -replace '^sdk\.dir=', '').Replace('\:', ':').Replace('\\', '\')
            $sdkCandidates += $raw
        }
    }
    $sdkCandidates += @(
        "D:\dev\android-sdk",
        (Join-Path $env:LOCALAPPDATA "Android\Sdk")
    )
    foreach ($candidate in ($sdkCandidates | Select-Object -Unique)) {
        if ($candidate -and (Test-Path $candidate)) {
            $env:ANDROID_HOME = $candidate
            $env:ANDROID_SDK_ROOT = $candidate
            break
        }
    }
}

if (-not $GradleArgs -or $GradleArgs.Count -eq 0) {
    $GradleArgs = @("testDebugUnitTest", ":release-tools:test", "lintDebug", "assembleDebug")
}
if ($GradleArgs -notcontains "--console=plain") {
    $GradleArgs += "--console=plain"
}

# 调用前记录启动时间：成功分支据此判断测试结果是否真的在本次运行中重新生成。
$startTime = Get-Date
# 仅当参数里确实含测试任务（任务名含 test，如 testDebugUnitTest、:release-tools:test）才做测试统计。
$isTestRun = $GradleArgs | Where-Object { $_ -notlike "-*" -and $_ -match "test" }

Push-Location $repoRoot
$prevEap = $ErrorActionPreference
$ErrorActionPreference = "Continue"
try {
    & (Join-Path $repoRoot "gradlew.bat") @GradleArgs
    $exitCode = $LASTEXITCODE
} finally {
    $ErrorActionPreference = $prevEap
    Pop-Location
}

# 2. On success, surface aggregated test evidence when the run includes a test task.
if ($exitCode -eq 0) {
    if ($isTestRun) {
        $resultsDir = Join-Path $repoRoot "app\build\test-results\testDebugUnitTest"
        Write-Host "`n=== Gradle 测试证据 ==="
        Write-Host ("命令启动时间: {0}" -f $startTime.ToString("yyyy-MM-dd HH:mm:ss"))

        $xmlFiles = @()
        if (Test-Path $resultsDir) {
            $xmlFiles = Get-ChildItem $resultsDir -Filter "TEST-*.xml" -ErrorAction SilentlyContinue
        }
        $tests = 0; $failCount = 0; $errCount = 0; $skipCount = 0
        foreach ($xmlFile in $xmlFiles) {
            try {
                [xml]$doc = Get-Content $xmlFile.FullName -Raw -Encoding UTF8
                $suite = $doc.testsuite
                $tests += [int]$suite.tests
                $failCount += [int]$suite.failures
                $errCount += [int]$suite.errors
                $skipCount += [int]$suite.skipped
            } catch {
                # 忽略无法解析的临时 XML
            }
        }
        Write-Host ("用例合计: {0} | 失败: {1} | 错误: {2} | 跳过: {3}" -f $tests, $failCount, $errCount, $skipCount)

        $latest = $xmlFiles | Sort-Object LastWriteTime -Descending | Select-Object -First 1
        if ($null -ne $latest -and $latest.LastWriteTime -lt $startTime) {
            Write-Host "警告: 测试结果早于本次启动时间，测试未真正重跑，建议加 --rerun-tasks" -ForegroundColor Red
        }
    } else {
        Write-Host "Gradle 任务成功完成（未包含测试任务）"
    }
}

# 3. On failure, surface concise JUnit failure details automatically
if ($exitCode -ne 0) {
    $resultsDir = Join-Path $repoRoot "app\build\test-results\testDebugUnitTest"
    if (Test-Path $resultsDir) {
        $xmlFiles = Get-ChildItem $resultsDir -Filter "TEST-*.xml" -ErrorAction SilentlyContinue |
            Sort-Object LastWriteTime -Descending
        $failures = @()
        foreach ($xmlFile in $xmlFiles) {
            try {
                [xml]$doc = Get-Content $xmlFile.FullName -Raw -Encoding UTF8
                $suite = $doc.testsuite
                if ([int]$suite.failures -gt 0 -or [int]$suite.errors -gt 0) {
                    foreach ($tc in $suite.testcase) {
                        $failNode = if ($tc.failure) { $tc.failure } elseif ($tc.error) { $tc.error } else { $null }
                        if ($failNode) {
                            $body = if ($failNode.'#text') { $failNode.'#text' } else { [string]$failNode.message }
                            $excerpt = ($body -split "`r?`n" | Select-Object -First 12) -join "`n"
                            $failures += [PSCustomObject]@{
                                Test = "$($tc.classname)#$($tc.name)"
                                Excerpt = $excerpt
                            }
                        }
                    }
                }
            } catch {
                # Ignore malformed or partial XML
            }
        }
        if ($failures.Count -gt 0) {
            Write-Host "`n=== JUnit Failure Summary ($($failures.Count)) ===" -ForegroundColor Red
            foreach ($f in $failures) {
                Write-Host "`n--- $($f.Test) ---" -ForegroundColor Yellow
                Write-Host $f.Excerpt
            }
        }
    }
}

exit $exitCode
