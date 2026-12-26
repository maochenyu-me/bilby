param(
    [ValidateSet('debug', 'release')]
    [string]$BuildType,
    [string]$Version,
    # 二改新增：默认只构建 arm64-v8a 单包；all = 全架构（三 ABI 拆包 + universal）
    [ValidateSet('arm64-v8a', 'all')]
    [string]$Abi = 'arm64-v8a'
)

$ErrorActionPreference = 'Stop'
$repoRoot = Split-Path -Parent $PSScriptRoot
$gradlew = Join-Path $repoRoot 'gradlew.bat'

function Select-BuildType {
    Write-Host ''
    Write-Host '请选择要构建的包型:'
    Write-Host '  [1] debug   调试包  (dev.bilby.debug)'
    Write-Host '  [2] release 正式包  (dev.bilby.fork)'
    Write-Host '  [0] 退出'
    $selection = Read-Host '输入 1 / 2 / 0'
    switch ($selection.Trim()) {
        '1' { return 'debug' }
        '2' { return 'release' }
        '0' { return 'exit' }
        default { return '' }
    }
}

if (-not $BuildType) {
    do {
        $BuildType = Select-BuildType
    } while ($BuildType -eq '')
    if ($BuildType -eq 'exit') { exit 0 }
}

$gradleArgs = @()
if ($BuildType -eq 'debug') {
    $gradleArgs += ':app:assembleDebug'
    $apkDir = Join-Path $repoRoot 'app\build\outputs\apk\debug'
} else {
    # 二改新增：若需要全架构传 -Abi all；下面统一追加 -Pbilby.abis
    $signingFile = Join-Path $repoRoot 'gradle-local.properties'
    if (-not (Test-Path -LiteralPath $signingFile)) {
        throw '缺少 gradle-local.properties：正式包需要本机签名配置，否则会回落到 debug 密钥。请先配置该文件。'
    }
    if (-not $Version) {
        $Version = (Read-Host '输入版本号（例如 1.0.0；直接回车用默认 0.0.0-dev）').Trim()
    }
    $gradleArgs += ':app:assembleRelease'
    if ($Version) { $gradleArgs += "-PbilbyVersion=$Version" }
    $apkDir = Join-Path $repoRoot 'app\build\outputs\apk\release'
}
$gradleArgs += "-Pbilby.abis=$Abi" # 二改新增：默认 arm64-v8a，all 为全架构

Write-Host ''
Write-Host "构建类型: $BuildType"
Write-Host "目标架构: $Abi"
if ($Version) { Write-Host "版本号: $Version" }
Write-Host ("执行: gradlew.bat " + ($gradleArgs -join ' '))

Push-Location -LiteralPath $repoRoot
try {
    & $gradlew @gradleArgs
    if ($LASTEXITCODE -ne 0) { exit $LASTEXITCODE }
} finally {
    Pop-Location
}

Write-Host ''
Write-Host "产物目录: $apkDir"
$apks = @(Get-ChildItem -LiteralPath $apkDir -Filter '*.apk' -ErrorAction SilentlyContinue | Sort-Object Name)
if ($apks.Count -eq 0) {
    throw "没有在 $apkDir 找到 APK"
}
foreach ($apk in $apks) {
    Write-Host ("  {0}  {1:N1} MB" -f $apk.Name, ($apk.Length / 1MB))
}
Write-Host '构建完成。'
