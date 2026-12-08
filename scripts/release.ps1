<#
.SYNOPSIS
    一键发版：校验、递增版本号、提交并推送 v<versionName> 标签。
.DESCRIPTION
    发版前需要先把本次更新写进根目录 CHANGELOG.md 顶部
    （`## [版本名] - YYYY-MM-DD`），本脚本只负责把版本配置推到该版本、
    提交、打标签并推送；剩余打包、校验、同步由 .github/workflows/release.yml 完成。
.EXAMPLE
    .\scripts\release.ps1 0.2.0
    .\scripts\release.ps1 0.2.0 -DryRun
#>
[CmdletBinding()]
param(
    [Parameter(Mandatory = $true, Position = 0)]
    [string]$VersionName,
    [switch]$DryRun
)

$ErrorActionPreference = "Stop"
$repoRoot = (Resolve-Path (Join-Path $PSScriptRoot "..")).Path
$versionFile = Join-Path $repoRoot "app\version.properties"
$changelogFile = Join-Path $repoRoot "CHANGELOG.md"

function Fail([string]$Message) {
    Write-Host "发版中止：$Message" -ForegroundColor Red
    exit 1
}

if ($VersionName -notmatch '^\d+\.\d+\.\d+$') {
    Fail "版本名需为语义化 x.y.z，例如 0.2.0（收到 $VersionName）"
}

# 1. 工作区必须干净，避免把半成品代码打进 Release。
Push-Location $repoRoot
try {
    $dirty = git status --porcelain
    if ($dirty) {
        Write-Host $dirty
        Fail "工作区存在未提交改动，请先提交或暂存"
    }

    $branch = (git rev-parse --abbrev-ref HEAD).Trim()
    if ($branch -ne "master") {
        Fail "发版应在 master 分支进行（当前 $branch）"
    }

    # 2. 更新日志顶部必须是本次版本，保证清单与 Release 说明同源。
    $changelog = Get-Content $changelogFile -Raw -Encoding UTF8
    $headerMatch = [regex]::Match($changelog, '(?m)^##\s*\[([^\]]+)\]\s*-\s*(\d{4}-\d{2}-\d{2})\s*$')
    if (-not $headerMatch.Success) {
        Fail "CHANGELOG.md 缺少 `## [版本名] - YYYY-MM-DD` 格式的版本段"
    }
    $changelogVersion = $headerMatch.Groups[1].Value.Trim()
    if ($changelogVersion -ne $VersionName) {
        Fail "更新日志顶部版本为 $changelogVersion，与要发布的 $VersionName 不一致"
    }
    $publishedAt = $headerMatch.Groups[2].Value

    # 3. 读取当前版本，拒绝重复版本名与非递增版本号。
    $config = @{}
    foreach ($line in Get-Content $versionFile -Encoding UTF8) {
        $trimmed = $line.Trim()
        if (-not $trimmed -or $trimmed.StartsWith("#")) { continue }
        $separator = $trimmed.IndexOf("=")
        if ($separator -lt 1) { Fail "app/version.properties 行格式应为 KEY=VALUE：$line" }
        $config[$trimmed.Substring(0, $separator).Trim()] = $trimmed.Substring($separator + 1).Trim()
    }
    $currentCode = [int]$config["VERSION_CODE"]
    $currentName = $config["VERSION_NAME"]
    if (-not $currentName) { Fail "app/version.properties 缺少 VERSION_NAME" }

    $existingTag = git tag --list "v$VersionName"
    if ($existingTag) { Fail "标签 v$VersionName 已存在，不能重复发版" }
    if ($currentName -eq $VersionName) { Fail "当前版本已是 $VersionName，请先在 CHANGELOG.md 写新版本段" }

    $nextCode = $currentCode + 1
    Write-Host "即将发布：v$VersionName（versionCode $currentCode → $nextCode，日期 $publishedAt）"

    if ($DryRun) {
        Write-Host "DryRun：未修改文件、未提交、未打标签。" -ForegroundColor Yellow
        exit 0
    }

    # 4. 写回版本配置（保留注释，只替换两行值）。
    $lines = Get-Content $versionFile -Encoding UTF8
    $rewritten = foreach ($line in $lines) {
        if ($line -match '^\s*VERSION_CODE\s*=') { "VERSION_CODE=$nextCode" }
        elseif ($line -match '^\s*VERSION_NAME\s*=') { "VERSION_NAME=$VersionName" }
        else { $line }
    }
    Set-Content -LiteralPath $versionFile -Value $rewritten -Encoding UTF8

    # 5. 提交、打注释标签并推送，随后由 CI 完成构建、校验与分发。
    git add $versionFile
    git commit -m "chore(release): v$VersionName" | Out-Null
    git tag -a "v$VersionName" -m "v$VersionName"
    git -c http.sslBackend=openssl push origin master
    git -c http.sslBackend=openssl push origin "v$VersionName"

    Write-Host "已推送 v$VersionName，Release 流水线会自动打包、校验签名、生成清单并同步到服务器。" -ForegroundColor Green
} finally {
    Pop-Location
}
