# 墨唐 · 霞鹜文楷字体子集化
#
# 目标：把 24.7 MB 的完整字库裁成「语料 + UI 文案」实际用到的字符集，
# 通常可省 10–16 MB。字体文件与子集产物均不入库（见 .gitignore）。
#
# 用法：
#   powershell -ExecutionPolicy Bypass -File .kilo/scripts/subset-font.ps1
#   ... -SourceFont D:\fonts\LXGWWenKai-Regular.ttf
#   ... -SkipExtract          # 复用已有字符集文件
#
# 依赖：
#   - Rust/cargo（提取字符集，项目内 bin，无需 Python）
#   - pyftsubset（fonttools，开发者机器安装；不是 App 运行时依赖）
#
# 退出码：0 成功；1 失败；2 环境缺失。

[CmdletBinding()]
param(
    [string]$RepoRoot,
    [string]$SourceFont,
    [string]$OutputFont,
    [string]$CharsetFile,
    [switch]$SkipExtract,
    [int]$MinSavedMb = 1
)

$ErrorActionPreference = "Stop"

if (-not $RepoRoot) { $RepoRoot = (Resolve-Path (Join-Path $PSScriptRoot "..\..")).Path }
if (-not $SourceFont) { $SourceFont = Join-Path $RepoRoot "font-src\LXGWWenKai-Regular.ttf" }
if (-not $OutputFont) {
    $OutputFont = Join-Path $RepoRoot "app\src\main\assets\fonts\LXGWWenKai-Regular.ttf"
}
if (-not $CharsetFile) { $CharsetFile = Join-Path $RepoRoot "core-rs\out\font-chars.txt" }

Write-Host ""
Write-Host "==== 霞鹜文楷字体子集化 ====" -ForegroundColor Cyan
Write-Host "源字体：$SourceFont"
Write-Host "目标  ：$OutputFont"
Write-Host ""

# 第一次运行时把当前完整字体备份到 font-src/，之后都以它为源，避免重复子集化。
if (-not (Test-Path -LiteralPath $SourceFont)) {
    if (-not (Test-Path -LiteralPath $OutputFont)) {
        Write-Host "找不到完整字体：$SourceFont" -ForegroundColor Red
        Write-Host "请先放置 LXGWWenKai-Regular.ttf（OFL）后重试。" -ForegroundColor Yellow
        exit 1
    }
    $parent = Split-Path -Parent $SourceFont
    New-Item -ItemType Directory -Path $parent -Force | Out-Null
    Copy-Item -LiteralPath $OutputFont -Destination $SourceFont -Force
    Write-Host "已备份完整字体到 $SourceFont" -ForegroundColor Yellow
}

$pyftsubset = Get-Command pyftsubset -ErrorAction SilentlyContinue
if (-not $pyftsubset) {
    Write-Host "缺少 pyftsubset。请安装 fonttools（pip install fonttools）后重试。" -ForegroundColor Red
    exit 2
}

if (-not $SkipExtract) {
    $cargo = if ($env:CARGO_HOME -and (Test-Path -LiteralPath (Join-Path $env:CARGO_HOME "bin\cargo.exe"))) {
        Join-Path $env:CARGO_HOME "bin\cargo.exe"
    } elseif (Test-Path -LiteralPath (Join-Path $env:USERPROFILE ".cargo\bin\cargo.exe")) {
        Join-Path $env:USERPROFILE ".cargo\bin\cargo.exe"
    } else {
        "cargo"
    }
    Write-Host "提取字符集（语料 + UI 源码）…" -ForegroundColor Cyan
    & $cargo run --release -q --manifest-path (Join-Path $RepoRoot "core-rs\Cargo.toml") `
        -p motang-etl --bin charset -- `
        --input (Join-Path $RepoRoot "data\Poetry") `
        --source (Join-Path $RepoRoot "app\src\main\kotlin") `
        --source (Join-Path $RepoRoot "app\src\main\res") `
        --output $CharsetFile
    if ($LASTEXITCODE -ne 0) {
        Write-Host "字符集提取失败（exit=$LASTEXITCODE）" -ForegroundColor Red
        exit 1
    }
}

$charsetChars = (Get-Content -LiteralPath $CharsetFile -Raw -Encoding UTF8).Length
Write-Host "字符集：$charsetChars 个字符" -ForegroundColor Gray

$tempOut = Join-Path $env:TEMP ("motang-wenkai-subset-" + [guid]::NewGuid().ToString("N") + ".ttf")
try {
    Write-Host "运行 pyftsubset…" -ForegroundColor Cyan
    & $pyftsubset.Source $SourceFont `
        "--text-file=$CharsetFile" `
        "--output-file=$tempOut" `
        "--layout-features=*" `
        "--glyph-names" `
        "--symbol-cmap" `
        "--legacy-cmap" `
        "--notdef-glyph" `
        "--recommended-glyphs"
    if ($LASTEXITCODE -ne 0 -or -not (Test-Path -LiteralPath $tempOut)) {
        Write-Host "pyftsubset 失败（exit=$LASTEXITCODE）" -ForegroundColor Red
        exit 1
    }

    $srcMb = (Get-Item -LiteralPath $SourceFont).Length / 1MB
    $outMb = (Get-Item -LiteralPath $tempOut).Length / 1MB
    $saved = $srcMb - $outMb
    Write-Host ("字体：{0:N1} MB → {1:N1} MB（省 {2:N1} MB）" -f $srcMb, $outMb, $saved) -ForegroundColor Green

    if ($saved -lt $MinSavedMb) {
        Write-Host "收益低于 $MinSavedMb MB，未替换产物（可用 -MinSavedMb 0 强制替换）。" -ForegroundColor Yellow
        exit 0
    }

    New-Item -ItemType Directory -Path (Split-Path -Parent $OutputFont) -Force | Out-Null
    Move-Item -LiteralPath $tempOut -Destination $OutputFont -Force
    Write-Host "已写入 $OutputFont" -ForegroundColor Green
    Write-Host "下一步：.\gradlew.bat :app:assembleRelease，再跑 verify-release.ps1 核对体积与对齐。" -ForegroundColor Cyan
} finally {
    if (Test-Path -LiteralPath $tempOut) { Remove-Item -LiteralPath $tempOut -Force -ErrorAction SilentlyContinue }
}
