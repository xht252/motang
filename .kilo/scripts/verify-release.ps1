# 墨唐 M6 · release 产物验收
#
# 校验项：
#   1) APK 已签名，且证书 SHA-256 与基线一致（签名一致性是覆盖安装的前提）
#   2) versionCode 严格大于基线（自签直装必须逐版递增）
#   3) release 仅包含 arm64-v8a
#   4) 16KB 对齐（M6 起为警告项，不阻断）
#
# 用法：
#   powershell -ExecutionPolicy Bypass -File .kilo/scripts/verify-release.ps1
#   powershell -ExecutionPolicy Bypass -File .kilo/scripts/verify-release.ps1 -ApkPath .\dist\motang.apk
#   powershell -ExecutionPolicy Bypass -File .kilo/scripts/verify-release.ps1 -AllowSameVersion
#   powershell -ExecutionPolicy Bypass -File .kilo/scripts/verify-release.ps1 -UpdateBaseline
#
# 首次使用：确认签名指纹正确后执行 -UpdateBaseline 建立基线；
# 之后每次发版必须不带 -AllowSameVersion，且 versionCode 必须已递增。
#
# 退出码：0 全部 PASS；1 有 FAIL；2 环境缺失。

[CmdletBinding()]
param(
    [string]$RepoRoot,
    [string]$ApkPath,
    [string]$BaselinePath,
    [string]$ExpectedCertSha256,
    [switch]$AllowSameVersion,
    [switch]$UpdateBaseline,
    [switch]$Skip16k
)

$ErrorActionPreference = "Stop"

if (-not $RepoRoot) { $RepoRoot = (Resolve-Path (Join-Path $PSScriptRoot "..\..")).Path }
if (-not $ApkPath) {
    $ApkPath = Join-Path $RepoRoot "app\build\outputs\apk\release\app-release.apk"
}
if (-not $BaselinePath) {
    $BaselinePath = Join-Path $RepoRoot "docs\RELEASE-BASELINE.json"
}

$results = [System.Collections.Generic.List[object]]::new()
function Add-Result {
    param([string]$Id, [string]$Name, [string]$State, [string]$Detail)
    $results.Add([pscustomobject]@{ Id = $Id; Name = $Name; State = $State; Detail = $Detail })
    $color = switch ($State) { "PASS" { "Green" } "FAIL" { "Red" } "WARN" { "Yellow" } default { "Gray" } }
    Write-Host ("[{0}] {1} {2} — {3}" -f $State, $Id, $Name, $Detail) -ForegroundColor $color
}

function Resolve-SdkDir {
    $local = Join-Path $RepoRoot "local.properties"
    if (Test-Path -LiteralPath $local) {
        $line = Get-Content -LiteralPath $local |
            Where-Object { $_ -match '^sdk\.dir=' } |
            Select-Object -First 1
        if ($line) {
            # Java properties 转义：\\ -> \，\: -> :
            $p = $line.Substring(8).Trim()
            $p = $p -replace '\\\\', '\'
            $p = $p -replace '\\:', ':'
            if (Test-Path -LiteralPath $p) { return $p }
        }
    }
    if ($env:ANDROID_HOME -and (Test-Path -LiteralPath $env:ANDROID_HOME)) { return $env:ANDROID_HOME }
    if ($env:ANDROID_SDK_ROOT -and (Test-Path -LiteralPath $env:ANDROID_SDK_ROOT)) { return $env:ANDROID_SDK_ROOT }
    return $null
}

function Resolve-BuildTools {
    param([string]$SdkDir)
    $dir = Join-Path $SdkDir "build-tools"
    if (-not (Test-Path -LiteralPath $dir)) { return $null }
    return Get-ChildItem -LiteralPath $dir -Directory |
        Sort-Object -Property { try { [version]$_.Name } catch { [version]"0.0.0" } } -Descending |
        Select-Object -First 1
}

Write-Host ""
Write-Host "==== 墨唐 M6 · release 产物验收 ====" -ForegroundColor Cyan
Write-Host "仓库：$RepoRoot"
Write-Host "APK ：$ApkPath"
Write-Host ""

if (-not (Test-Path -LiteralPath $ApkPath)) {
    Add-Result "R0" "APK 存在" "FAIL" "未找到 $ApkPath（先执行 .\gradlew.bat :app:assembleRelease）"
    $results | Format-Table -AutoSize | Out-Host
    exit 1
}
Add-Result "R0" "APK 存在" "PASS" ("{0:N1} MB" -f ((Get-Item -LiteralPath $ApkPath).Length / 1MB))

$sdk = Resolve-SdkDir
$buildTools = if ($sdk) { Resolve-BuildTools $sdk } else { $null }
if (-not $buildTools) {
    Add-Result "R1" "Android build-tools" "FAIL" "未找到 build-tools；请检查 local.properties / ANDROID_HOME"
    $results | Format-Table -AutoSize | Out-Host
    exit 2
}
$apksigner = Join-Path $buildTools.FullName "apksigner.bat"
$aapt2 = Join-Path $buildTools.FullName "aapt2.exe"
if (-not (Test-Path -LiteralPath $apksigner) -or -not (Test-Path -LiteralPath $aapt2)) {
    Add-Result "R1" "Android build-tools" "FAIL" "缺少 apksigner.bat / aapt2.exe（$($buildTools.FullName)）"
    $results | Format-Table -AutoSize | Out-Host
    exit 2
}
Add-Result "R1" "Android build-tools" "PASS" $buildTools.Name

# apksigner 依赖 java；bootstrap 的默认 JDK 不在 PATH。
if (-not $env:JAVA_HOME -and (Test-Path -LiteralPath "D:\jdk21")) {
    $env:JAVA_HOME = "D:\jdk21"
}
if ($env:JAVA_HOME) {
    $env:Path = "$(Join-Path $env:JAVA_HOME 'bin');$env:Path"
}

# ---------------------------------------------------------------------------
# 1. 签名
# ---------------------------------------------------------------------------
$signerOut = (& $apksigner verify --print-certs $ApkPath 2>&1 | Out-String)
$signerExit = $LASTEXITCODE
if ($signerExit -ne 0) {
    Add-Result "S1" "APK 签名" "FAIL" (($signerOut -split "`n" | Select-Object -First 3) -join " ")
} else {
    Add-Result "S1" "APK 签名" "PASS" "apksigner verify 通过"
}

$certMatch = [regex]::Match($signerOut, 'SHA-256 digest:\s*([0-9a-fA-F]{64})')
$certSha256 = if ($certMatch.Success) { $certMatch.Groups[1].Value.ToLowerInvariant() } else { "" }
Add-Result "S2" "证书 SHA-256" $(if ($certSha256) { "PASS" } else { "FAIL" }) $(if ($certSha256) { $certSha256 } else { "未解析到指纹" })

$baseline = $null
if (Test-Path -LiteralPath $BaselinePath) {
    $baseline = Get-Content -LiteralPath $BaselinePath -Raw -Encoding UTF8 | ConvertFrom-Json
}
$expected = if ($ExpectedCertSha256) {
    $ExpectedCertSha256.ToLowerInvariant()
} elseif ($baseline -and $baseline.certSha256) {
    ([string]$baseline.certSha256).ToLowerInvariant()
} else {
    ""
}
if (-not $expected) {
    Add-Result "S3" "签名基线" "FAIL" "无期望指纹：确认无误后执行 -UpdateBaseline 建立基线"
} elseif ($certSha256 -eq $expected) {
    Add-Result "S3" "签名基线" "PASS" "与基线一致"
} else {
    Add-Result "S3" "签名基线" "FAIL" "当前 $certSha256 ≠ 基线 $expected（换签名会导致无法覆盖安装）"
}

# ---------------------------------------------------------------------------
# 2. 版本与 ABI
# ---------------------------------------------------------------------------
$badging = (& $aapt2 dump badging $ApkPath 2>&1 | Out-String)
$pkgMatch = [regex]::Match($badging, "package: name='([^']+)' versionCode='(\d+)' versionName='([^']*)'")
if (-not $pkgMatch.Success) {
    Add-Result "V1" "读取版本" "FAIL" "aapt2 未解析到 package 行"
    $versionCode = 0L
    $versionName = ""
    $packageName = ""
} else {
    $packageName = $pkgMatch.Groups[1].Value
    $versionCode = [int64]$pkgMatch.Groups[2].Value
    $versionName = $pkgMatch.Groups[3].Value
    Add-Result "V1" "包名" $(if ($packageName -eq "io.github.xht252.motang") { "PASS" } else { "FAIL" }) "$packageName / $versionCode / $versionName"
}

$baselineCode = if ($baseline -and $baseline.versionCode) { [int64]$baseline.versionCode } else { 0L }
if ($AllowSameVersion -or $UpdateBaseline) {
    Add-Result "V2" "versionCode 递增" "PASS" "跳过（-AllowSameVersion/-UpdateBaseline）：$versionCode，基线 $baselineCode"
} elseif ($versionCode -gt $baselineCode) {
    Add-Result "V2" "versionCode 递增" "PASS" "$baselineCode → $versionCode"
} else {
    Add-Result "V2" "versionCode 递增" "FAIL" "$versionCode 未大于基线 $baselineCode；请提升 versionCode"
}

$abiMatches = [regex]::Matches($badging, "native-code:\s*'([^']+)'")
$abis = @()
foreach ($m in $abiMatches) {
    $abis += ($m.Groups[1].Value -split '\s+') | Where-Object { $_ }
}
$abis = @($abis | Select-Object -Unique)
$abiOk = ($abis.Count -eq 1 -and $abis[0] -eq "arm64-v8a")
Add-Result "V3" "release ABI" $(if ($abiOk) { "PASS" } else { "FAIL" }) ($abis -join ", ")

# ---------------------------------------------------------------------------
# 3. 16KB 对齐（警告项，不阻断）
# ---------------------------------------------------------------------------
if ($Skip16k) {
    Add-Result "A1" "16KB 对齐" "WARN" "-Skip16k"
} else {
    $check = Join-Path $PSScriptRoot "check-16k-pagesize.ps1"
    if (-not (Test-Path -LiteralPath $check)) {
        Add-Result "A1" "16KB 对齐" "WARN" "缺少 check-16k-pagesize.ps1"
    } else {
        $soOut = (& powershell -ExecutionPolicy Bypass -File $check -ApkPath $ApkPath -WarnOnly 2>&1 | Out-String)
        $aligned = $soOut -match "PASS|OK|0x4000" -and $soOut -notmatch "未对齐|FAIL"
        Add-Result "A1" "16KB 对齐" $(if ($aligned) { "PASS" } else { "WARN" }) (($soOut -split "`n" | Where-Object { $_.Trim() } | Select-Object -Last 1))
    }
}

# ---------------------------------------------------------------------------
# 4. 基线更新（仅在显式要求时）
# ---------------------------------------------------------------------------
if ($UpdateBaseline) {
    $artifactSha256 = (Get-FileHash -LiteralPath $ApkPath -Algorithm SHA256).Hash.ToLowerInvariant()
    $data = [ordered]@{
        versionCode = [int64]$versionCode
        versionName = $versionName
        certSha256  = $certSha256
        apkSha256   = $artifactSha256
        updatedAt   = (Get-Date).ToString("yyyy-MM-dd")
        updatedBy   = "verify-release.ps1"
    }
    $data | ConvertTo-Json | Set-Content -LiteralPath $BaselinePath -Encoding UTF8
    Add-Result "B1" "更新基线" "PASS" $BaselinePath
}

# ---------------------------------------------------------------------------
# 汇总
# ---------------------------------------------------------------------------
Write-Host ""
Write-Host "==== 汇总 ====" -ForegroundColor Cyan
$results | ForEach-Object {
    "{0,-4} {1,-18} {2,-5} {3}" -f $_.Id, $_.Name, $_.State, $_.Detail
} | Out-Host

$failed = @($results | Where-Object { $_.State -eq "FAIL" })
Write-Host ""
if ($failed.Count -gt 0) {
    Write-Host "FAIL 项：$($failed.Count)" -ForegroundColor Red
    exit 1
}
Write-Host "全部 PASS。可以分发。" -ForegroundColor Green
exit 0
