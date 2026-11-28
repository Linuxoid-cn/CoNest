# CoNest clean-publish check
# Scans every git-tracked file for personal / test data that must not ship.
# ASCII-only on purpose: Windows PowerShell 5.1 reads BOM-less .ps1 as ANSI.
#
# Usage:  pwsh -File tools/check-clean.ps1        (or: powershell -File tools/check-clean.ps1)
# Exit:   0 = clean, 1 = findings
param([switch]$Quiet)

$ErrorActionPreference = 'Stop'
$repo = Split-Path -Parent $PSScriptRoot
Push-Location $repo
try {
    $files = & git ls-files
} finally {
    Pop-Location
}

# [regex, human reason]
$rules = @(
    @('10\.96\.229\.191',                        'personal LAN IP of the dev machine'),
    @('\b(?:10|172|192)\.\d{1,3}\.\d{1,3}\.\d{1,3}\b', 'LAN / private IP (allow-list below)'),
    @('[A-Za-z0-9._%+-]+@(?:qq|163|126|gmail|outlook|hotmail|icloud|foxmail)\.com', 'personal email address'),
    @('conest123',                               'test account password'),
    @('Docker\uFF0DDo\uFF0Drm512',               'test dorm name'),
    @('86BEWP',                                  'test invite code'),
    @('[A-Za-z]:\\\\?(?:Users|Project|dev|src)', 'absolute local path'),
    @('BEGIN [A-Z ]*PRIVATE KEY',                 'private key material'),
    @('(?:password|passwd|secret|apiKey|api_key|accessToken|refreshToken)\s*[:=]\s*"[^"]{6,}"', 'quoted credential literal'),
    @('(?:password|passwd|secret|apiKey|api_key)\s*[:=]\s*''[^'']{6,}''', 'quoted credential literal')
)

# Values that are fine to keep: documentation placeholders and protocol constants.
$allow = @(
    '\b127\.0\.0\.1\b', '\b0\.0\.0\.0\b', '\b10\.0\.2\.2\b', '\b169\.254\.169\.254\b',
    '\b192\.168\.1\.20\b', '\b192\.168\.x\.x\b', '\b10\.0\.2\..*emulator',
    '@conest\.local', '@example\.(?:com|org)', 'admin@conest\.local',
    '\$RunId', '\$TOKEN_PREFIX', 'USER_PASSWORD', '_PREFIX', '_KEY"',
    '<your', 'YOUR_', 'xxxx', 'placeholder'
)

$findings = New-Object System.Collections.Generic.List[string]
foreach ($rel in $files) {
    $path = Join-Path $repo $rel
    if (-not (Test-Path -LiteralPath $path -PathType Leaf)) { continue }
    if ((Get-Item -LiteralPath $path).Length -gt 2MB) { continue }   # assets/*.json school lists
    if ($rel -match '\.(png|jpg|jpeg|webp|ttf|otf|jar|apk|keystore|jks)$') { continue }
    # The rule list below must literally contain the forbidden strings, so skip this file itself.
    if ($rel -eq 'tools/check-clean.ps1') { continue }

    $lines = Get-Content -LiteralPath $path -Encoding UTF8 -ErrorAction SilentlyContinue
    for ($i = 0; $i -lt $lines.Count; $i++) {
        $line = $lines[$i]
        if ([string]::IsNullOrWhiteSpace($line)) { continue }
        foreach ($rule in $rules) {
            $rx = $rule[0]; $why = $rule[1]
            if ($line -notmatch $rx) { continue }
            $ok = $false
            foreach ($a in $allow) { if ($line -match $a) { $ok = $true; break } }
            if ($ok) { continue }
            $findings.Add(("{0}:{1}  [{2}]  {3}" -f $rel, ($i + 1), $why, $line.Trim()))
        }
    }
}

if ($findings.Count -eq 0) {
    if (-not $Quiet) { Write-Host "clean: no personal/test data found in $($files.Count) tracked files" }
    exit 0
}

Write-Host ("found {0} suspicious line(s):" -f $findings.Count)
$findings | ForEach-Object { Write-Host "  $_" }
Write-Host ''
Write-Host 'Fix: replace the value with a placeholder, or add it to .gitignore if it is a local file.'
exit 1
