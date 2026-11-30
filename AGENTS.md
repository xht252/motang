# 墨唐 MoTang（motang）

唐诗背诵 App。Kotlin + Jetpack Compose（UI）+ Rust（检索核心/ETL，uniffi 绑定）+
端侧 LLM（llama.cpp，M5 引入）。自签名 APK 直装，不上架 Google Play。

## 快速入口

| 内容 | 位置 |
|---|---|
| 硬性约束（必读） | `.kilo/rules/project.md` |
| 架构决策与事实纠偏 | `.kilo/memory/DECISIONS.md` |
| 构建/验收踩坑 | `.kilo/memory/BUILD-TROUBLESHOOTING.md` |
| 里程碑状态 / 版本矩阵 / 接口契约 | `.kilo/memory/MILESTONES.md` |
| 九个专项 Skill | `.kilo/skills/*/SKILL.md` |
| 子代理（架构 / 排障） | `.kilo/agent/*.md` |
| 工具链引导 | `.kilo/scripts/bootstrap.ps1` |
| M0 验收 | `.kilo/scripts/verify-m0.ps1` |
| M1 验收 | `.kilo/scripts/verify-m1.ps1` |
| 语料下载 | `.kilo/scripts/fetch-corpus.ps1` |
| 依赖配对实测 | `.kilo/memory/M1-DEPENDENCY-SPIKE.md` |
| 16KB 对齐校验 | `.kilo/scripts/check-16k-pagesize.ps1` |
| release 验收（签名/版本/ABI） | `.kilo/scripts/verify-release.ps1` |
| 字体子集化（可选） | `.kilo/scripts/subset-font.ps1` |
| 可安装 APK（本地产物） | `dist/墨唐-1.0.10.apk`（手机）/ `dist/墨唐-1.0.10-模拟器版.apk` |

## 首次构建

```powershell
# 1. 安装工具链（需你执行；Agent 不代跑）
powershell -ExecutionPolicy Bypass -File .kilo/scripts/bootstrap.ps1

# 2. 构建
.\gradlew.bat :app:assembleDebug

# 3. 验收
powershell -ExecutionPolicy Bypass -File .kilo/scripts/verify-m0.ps1
```

## 当前环境注意

- **compileSdk / targetSdk = 35**（本机仅有 platform-35；升 36 的清单见 DECISIONS 第 2 条）。
- 本机原无 Rust / Gradle / NDK / cmdline-tools，需先跑 bootstrap。
- 目前只能**模拟器**验证；真机项（OriginOS、折叠悬停、T1/T2 档位）为外部依赖。

## 目录

```
app/                     Compose UI + Kotlin 业务（单 Activity）
core-rs/                 Rust workspace
  motang-etl/            离线语料 ETL（bin）
  motang-search/         检索核心（lib）
  motang-ffi/            uniffi 绑定层（cdylib + bindgen bin）
.kilo/                   rules / skills / agent / memory / scripts
```

## 已知事实（2026-11-27，M6 实测）

- M0–M4 已验收；M5 解析/对话已落地；M6 P0 与 P1 快赢项（模型管理 / 数据迁移 / 发布验收 / 检索与管理增强）已完成。
- release APK **134.2 MB**（`versionCode 10010 / versionName 1.0.10`，字体已子集化 24.7→7.3 MB），仅 arm64-v8a。
- 应用图标使用用户提供的 `E:\github\1.png` 生成 mipmap PNG（不再重绘）；AI 出图提示词仅作备选，见 `docs/APP-ICON-PROMPT.md`。
- 模型下载只用 **ModelScope（魔搭）国内源**，目录 14 个 GGUF；HF 地址已全部移除。
- release 签名已固定：证书 SHA-256 `81b9bd1ae143fadb59e9156da82ea5cf54f406de804a3a4b0c17ceca4a7b52b3`；
  基线见 `docs/RELEASE-BASELINE.json`。**换签名会导致无法覆盖安装并丢数据**（DECISIONS 第 9/27 条）。
- 本机 toolchain 不在 PATH（Rust 在 `%USERPROFILE%\.cargo\bin`，adb 在 `\platform-tools`，JDK 在 `D:\jdk21`）。
  **Gradle 任务与脚本必须用绝对路径**，见 .kilo/memory/BUILD-TROUBLESHOOTING.md 第 2 条。
- .ps1 必须 UTF-8 **with BOM**（PS 5.1 否则按 GBK 解码，中文注释会把脚本解析坏）。
- 提交前必须 `git status --untracked-files=all`；`.gitignore` 的语料规则是 `/data/`
  （写成 `data/` 会误伤 Kotlin data 包，见 DECISIONS 第 31 条）。