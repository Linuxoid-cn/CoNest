<#
.SYNOPSIS
  CoNest 服务端本机一键启动（Windows）：等价于 `.\gradlew.bat :server:run`，额外打印仪表盘地址。

.DESCRIPTION
  1) 没设 JAVA_HOME 时自动用 Android Studio 自带的 JBR（JDK 17+ 就够）；
  2) 从 server/config/application.properties 读端口，先把仪表盘地址打出来；
  3) 前台运行 :server:run，Ctrl+C 停止（会触发 shutdown hook 优雅收尾）。

.EXAMPLE
  .\server\run.ps1

.EXAMPLE
  # 想换端口就先改 server/config/application.properties 的 port，或用 java -cp 手动指定 -Dconest.port
  .\server\run.ps1
#>
$ErrorActionPreference = 'Stop'

$repoRoot = Split-Path -Parent $PSScriptRoot
$gradlew = Join-Path $repoRoot 'gradlew.bat'
if (-not (Test-Path $gradlew)) { throw "找不到 gradlew.bat：$gradlew" }

# 没设 JAVA_HOME 时回落到 Android Studio 的 JBR（和 README 里的构建命令一致）
if (-not $env:JAVA_HOME) {
    $jbr = Join-Path $env:LOCALAPPDATA 'android-toolchain\android-studio\jbr'
    if (Test-Path (Join-Path $jbr 'bin\java.exe')) {
        $env:JAVA_HOME = $jbr
        Write-Host "JAVA_HOME 未设置，使用 Android Studio JBR：$jbr" -ForegroundColor DarkGray
    }
}

# 从配置文件读端口（读不到就用 8080）
$port = 8080
$configFile = Join-Path $PSScriptRoot 'config\application.properties'
if (Test-Path $configFile) {
    $line = Get-Content $configFile | Where-Object { $_ -match '^\s*port\s*=' } | Select-Object -First 1
    if ($line) { $port = [int](($line -split '=', 2)[1].Trim()) }
}

Write-Host ""
Write-Host "CoNest 服务端（本机）" -ForegroundColor Cyan
Write-Host "  仪表盘    http://127.0.0.1:$port/    （浏览器打开，10 秒自动刷新）"
Write-Host "  概览 JSON http://127.0.0.1:$port/api/v1/admin/overview"
Write-Host "  接口前缀  http://127.0.0.1:$port/api/v1"
Write-Host "  数据目录  $(Join-Path $repoRoot 'server\data')"
Write-Host "  停止      Ctrl+C"
Write-Host ""

& $gradlew ':server:run'
