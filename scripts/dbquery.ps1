# Read-only Room inspection for a debuggable build.
# Usage:
#   .\scripts\dbquery.ps1 -What activities
#   .\scripts\dbquery.ps1 -Serial 10.126.126.3:39537 -What leads -Limit 50
param(
    [string]$Serial,
    [string]$Package = 'com.campuseats',
    [ValidateSet('sources', 'leads', 'activities', 'audit', 'usage', 'all')]
    [string]$What = 'all',
    [int]$Limit = 20
)

$ErrorActionPreference = 'Stop'

function Resolve-Adb {
    $cmd = Get-Command adb -ErrorAction SilentlyContinue
    if ($cmd) { return $cmd.Source }
    $fallback = 'D:\dev\platform-tools\platform-tools\adb.exe'
    if (Test-Path $fallback) { return $fallback }
    throw 'adb not found. Put platform-tools on PATH or set ANDROID_HOME.'
}

$adb = Resolve-Adb
$adbArgs = @()
if ($Serial) { $adbArgs += @('-s', $Serial) }
& $adb @adbArgs get-state | Out-Null
if ($LASTEXITCODE -ne 0) { throw "adb device not ready (serial='$Serial')." }

$tmp = Join-Path ([System.IO.Path]::GetTempPath()) ("campus-eats-db-" + [guid]::NewGuid().ToString('N'))
New-Item -ItemType Directory -Path $tmp | Out-Null

try {
    foreach ($suffix in @('', '-wal', '-shm')) {
        $remote = "databases/campus_eats.db$suffix"
        $local = Join-Path $tmp "campus_eats.db$suffix"
        $p = Start-Process -FilePath $adb -ArgumentList ($adbArgs + @('exec-out', 'run-as', $Package, 'cat', $remote)) `
            -RedirectStandardOutput $local -NoNewWindow -PassThru -Wait
        if ($p.ExitCode -ne 0 -or -not (Test-Path $local) -or (Get-Item $local).Length -eq 0) {
            if ($suffix -eq '') { throw "Cannot read $remote. Is $Package installed as a debuggable build?" }
            Remove-Item $local -ErrorAction SilentlyContinue
        }
    }

    $py = Join-Path $tmp 'query.py'
    @'
import sqlite3, sys
db, what, limit = sys.argv[1], sys.argv[2], int(sys.argv[3])
tables = {
    "sources": ["watch_sources"],
    "leads": ["capture_leads"],
    "activities": ["group_buy_activities"],
    "audit": ["capture_audit_logs", "ai_egress_audit_logs"],
    "usage": ["ai_token_usage_records"],
}
selected = sum(tables.values(), []) if what == "all" else tables[what]
con = sqlite3.connect(f"file:{db}?mode=ro", uri=True)
con.row_factory = sqlite3.Row
existing = {r[0] for r in con.execute("SELECT name FROM sqlite_master WHERE type='table'")}
for table in selected:
    print(f"\n=== {table} ===")
    if table not in existing:
        print("(table missing)")
        continue
    rows = con.execute(f'SELECT * FROM "{table}" ORDER BY rowid DESC LIMIT ?', (limit,)).fetchall()
    if not rows:
        print("(empty)")
        continue
    for i, row in enumerate(rows, 1):
        values = []
        for key in row.keys():
            value = row[key]
            text = "" if value is None else str(value)
            if len(text) > 160:
                text = text[:157] + "..."
            values.append(f"{key}={text}")
        print(f"[{i}] " + " | ".join(values))
'@ | Set-Content -LiteralPath $py -Encoding UTF8

    & python $py (Join-Path $tmp 'campus_eats.db') $What $Limit
    exit $LASTEXITCODE
} finally {
    Remove-Item $tmp -Recurse -Force -ErrorAction SilentlyContinue
}
