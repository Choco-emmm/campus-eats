function Get-TestResults([string]$Directory) {
    # The retry plugin emits one testcase per attempt in order, including parameter suffixes.
    $cases = [Collections.Generic.Dictionary[string,object]]::new([StringComparer]::Ordinal)
    foreach ($file in Get-ChildItem -LiteralPath $Directory -Filter 'TEST-*.xml' -File) {
        $xml = [xml](Get-Content -LiteralPath $file.FullName -Raw -Encoding UTF8)
        foreach ($tc in $xml.SelectNodes('//testcase')) {
            $key = "$($tc.classname)#$($tc.name)"
            if (!$cases.ContainsKey($key)) {
                $cases[$key] = [pscustomobject]@{Name=$key; Class=$tc.classname; Attempts=0; Result=''; Failure=$null}
            }
            $case = $cases[$key]
            $case.Attempts++
            $case.Failure = $tc.SelectSingleNode('failure|error')
            $case.Result = if ($case.Failure) { 'Failed' }
                elseif ($tc.SelectSingleNode('skipped')) { 'Skipped' }
                elseif ($case.Attempts -gt 1) { 'Recovered' }
                else { 'Passed' }
        }
    }
    $cases.Values
}

function Show-TestEvidence([string]$Root, [hashtable]$Tasks, [datetime]$Started) {
    foreach ($task in ':app:testDebugUnitTest', ':release-tools:test') {
        $status = $Tasks[$task]
        if (!$status -or $status -in 'SKIPPED','NO-SOURCE','FROM-CACHE','UP-TO-DATE') {
            if (!$status) { $status = 'not executed' }
            Write-Host "$task $status (no fresh results)"
            continue
        }
        $module, $name = $task.TrimStart(':').Split(':')
        $dir = Join-Path $Root "$module/build/test-results/$name"
        $files = @(Get-ChildItem -LiteralPath $dir -Filter 'TEST-*.xml' -ErrorAction SilentlyContinue)
        if (!$files.Count -or ($files | Where-Object { $_.LastWriteTime -lt $Started })) {
            Write-Warning "$task missing or stale reports; no verified totals"
            continue
        }
        $cases = @(Get-TestResults $dir)
        $counts = @{Passed=0; Recovered=0; Failed=0; Skipped=0}
        foreach ($case in $cases) {
            $counts[$case.Result]++
            if ($case.Attempts -gt 1) { Write-Host "Retry $($case.Name) x$($case.Attempts) -> $($case.Result)" }
            if ($case.Failure) {
                Write-Host "FAIL $($case.Name)" -ForegroundColor Red
                Write-Host (($case.Failure.InnerText -split "\r?\n" | Select-Object -First 12) -join [Environment]::NewLine)
            }
        }
        Write-Host "$task unique=$($cases.Count) first-pass=$($counts.Passed) retry-pass=$($counts.Recovered) failed=$($counts.Failed) skipped=$($counts.Skipped)"
    }
}
