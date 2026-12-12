# Inspect the vision capability state stored by the app (debuggable builds only).
# Usage:
#   .\scripts\vision-diag.ps1
#   .\scripts\vision-diag.ps1 -Serial 10.126.126.3:39537
#   .\scripts\vision-diag.ps1 -Serial 10.126.126.3:39537 -ClearOverride
param(
    [string]$Serial,
    [string]$Package = 'com.campuseats',
    [switch]$ClearOverride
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

$prefsRemote = 'files/datastore/campus_eats_user_preferences.preferences_pb'
$tmp = Join-Path ([System.IO.Path]::GetTempPath()) ("campus-eats-vision-" + [guid]::NewGuid().ToString('N'))
New-Item -ItemType Directory -Path $tmp | Out-Null
$localPrefs = Join-Path $tmp 'prefs.pb'

function Get-Prefs {
    param([string]$Destination)
    $p = Start-Process -FilePath $adb -ArgumentList ($adbArgs + @('exec-out', 'run-as', $Package, 'cat', $prefsRemote)) `
        -RedirectStandardOutput $Destination -NoNewWindow -PassThru -Wait
    if ($p.ExitCode -ne 0 -or -not (Test-Path $Destination) -or (Get-Item $Destination).Length -eq 0) {
        throw "Cannot read $prefsRemote. Is $Package installed as a debuggable build?"
    }
}

try {
    if ($ClearOverride) {
        Write-Host "Stopping $Package to release DataStore..." -ForegroundColor Yellow
        & $adb @adbArgs shell am force-stop $Package | Out-Null
    }

    Get-Prefs -Destination $localPrefs

    $helper = Join-Path $tmp 'vision.py'
    @'
import json, sys

MODE_READ = "read"
MODE_CLEAR = "clear"

def read_varint(buf, i):
    shift = 0
    value = 0
    while True:
        if i >= len(buf):
            raise ValueError("truncated varint")
        b = buf[i]
        i += 1
        value |= (b & 0x7F) << shift
        if not (b & 0x80):
            return value, i
        shift += 7
        if shift > 63:
            raise ValueError("varint too long")

def encode_varint(value):
    out = bytearray()
    while True:
        b = value & 0x7F
        value >>= 7
        if value:
            out.append(b | 0x80)
        else:
            out.append(b)
            return bytes(out)

def parse_fields(buf):
    i = 0
    while i < len(buf):
        tag, i = read_varint(buf, i)
        number, wire = tag >> 3, tag & 7
        if wire == 0:
            value, i = read_varint(buf, i)
        elif wire == 2:
            length, i = read_varint(buf, i)
            value = buf[i:i + length]
            if len(value) != length:
                raise ValueError("truncated length-delimited field")
            i += length
        elif wire == 5:
            value = buf[i:i + 4]
            i += 4
        elif wire == 1:
            value = buf[i:i + 8]
            i += 8
        else:
            raise ValueError(f"unsupported wire type {wire}")
        yield number, wire, value

def encode_field(number, wire, value):
    tag = encode_varint((number << 3) | wire)
    if wire == 0:
        return tag + encode_varint(value)
    if wire == 2:
        return tag + encode_varint(len(value)) + value
    return tag + value

def split(data):
    entries = []
    for number, wire, value in parse_fields(data):
        entries.append((number, wire, value))
    return entries

def entry_key(entry):
    for number, wire, value in parse_fields(entry):
        if number == 1 and wire == 2:
            return bytes(value).decode("utf-8")
    return None

def entry_string_value(entry):
    for number, wire, value in parse_fields(entry):
        if number == 2 and wire == 2:
            for vn, vw, vv in parse_fields(value):
                if vn == 5 and vw == 2:
                    return bytes(vv).decode("utf-8")
    return None

def rewrite_clear(data):
    out = bytearray()
    for number, wire, value in split(data):
        if number == 1 and wire == 2 and entry_key(value) == "vision_override":
            parts = list(parse_fields(value))
            rebuilt = bytearray()
            for en, ew, ev in parts:
                if en == 1:
                    rebuilt += encode_field(1, 2, ev)
                elif en == 2:
                    value_msg = bytearray()
                    replaced = False
                    for vn, vw, vv in parse_fields(ev):
                        if vn == 5 and vw == 2:
                            value_msg += encode_field(5, 2, b"{}")
                            replaced = True
                        else:
                            value_msg += encode_field(vn, vw, vv)
                    if not replaced:
                        value_msg += encode_field(5, 2, b"{}")
                    rebuilt += encode_field(2, 2, bytes(value_msg))
                else:
                    rebuilt += encode_field(en, ew, ev)
            out += encode_field(1, 2, bytes(rebuilt))
        else:
            out += encode_field(number, wire, value)
    return bytes(out)

path, mode = sys.argv[1], sys.argv[2]
data = open(path, "rb").read()
wanted = {
    "l2_base_url": "base_url",
    "l2_model_name": "model",
    "vision_mode": "mode",
    "vision_override": "override",
    "vision_probe_cache": "probe_cache",
}
found = {}
for number, wire, value in split(data):
    if number == 1 and wire == 2:
        key = entry_key(value)
        if key in wanted:
            found[wanted[key]] = entry_string_value(value)

if mode == MODE_CLEAR:
    if "override" not in found:
        print("NO_OVERRIDE")
    else:
        open(path, "wb").write(rewrite_clear(data))
        print("CLEARED")
else:
    print("base_url=" + (found.get("base_url") or "(unset)"))
    print("model=" + (found.get("model") or "(unset)"))
    print("vision_mode=" + (found.get("mode") or "AUTO (default)"))
    for label, raw in (("override", found.get("override")), ("probe_cache", found.get("probe_cache"))):
        print(f"{label}=" + (raw if raw else "(empty)"))
        if raw:
            try:
                for key, value in json.loads(raw).items():
                    print(f"  {key} -> {value}")
            except Exception:
                print("  (not valid JSON)")
'@ | Set-Content -LiteralPath $helper -Encoding UTF8

    if ($ClearOverride) {
        $backup = Join-Path ([System.IO.Path]::GetTempPath()) ("campus_eats_user_preferences.preferences_pb.bak-" + (Get-Date -Format 'yyyyMMdd-HHmmss'))
        Copy-Item -LiteralPath $localPrefs -Destination $backup
        $result = & python $helper $localPrefs clear
        Write-Host "Backup: $backup" -ForegroundColor DarkGray
        if ($result -eq 'NO_OVERRIDE') {
            Write-Host 'No vision_override entry; nothing to clear.' -ForegroundColor Green
        } elseif ($result -eq 'CLEARED') {
            $remoteTmp = '/data/local/tmp/campus-eats-vision-prefs.pb'
            & $adb @adbArgs push $localPrefs $remoteTmp | Out-Null
            if ($LASTEXITCODE -ne 0) { throw 'adb push failed.' }
            & $adb @adbArgs shell run-as $Package cp $remoteTmp files/datastore/campus_eats_user_preferences.preferences_pb
            if ($LASTEXITCODE -ne 0) { throw 'run-as cp failed; DataStore was not replaced.' }
            & $adb @adbArgs shell rm -f $remoteTmp | Out-Null
            Write-Host 'vision_override cleared. Reopen the app and tap "测试识图" once.' -ForegroundColor Green
        } else {
            throw "Unexpected helper result: $result"
        }
    } else {
        Write-Host "Vision state for $Package" -ForegroundColor Cyan
        & python $helper $localPrefs read
    }
} finally {
    Remove-Item $tmp -Recurse -Force -ErrorAction SilentlyContinue
}
