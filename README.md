# 墨唐 MoTang

> 离线唐诗背诵 App：Compose UI + Rust 检索 + 端侧 LLM。自签名 APK 直装，不上架应用商店。

当前版本 **1.0.11（10011）** · `minSdk 26` / `targetSdk 35` · release 仅 `arm64-v8a`。

墨唐把「抽诗 / 搜诗 → 背诵 → 逐句解析 → 打卡」做成一个闭环，全部数据与模型都在本机。
内置 85 万余首唐诗，检索由 Rust（tantivy + jieba + 拼音）承担，解析与问诗由
llama.cpp 在独立 `:llm` 进程运行。

---

## 功能

- **每日打卡**：随机抽诗，或按标题 / 作者 / 诗句 / 拼音搜索；支持按作者筛选。
  选中后诗文与逐句解析同屏，可随时「返回选诗」，不写学习记录。
- **逐句解析**：选诗即开始预生成，逐句流式填充；可标记「已背会」。
- **问诗**：多轮对话、历史会话、思考过程折叠展示。
- **统计**：周时长、月热力图、活跃天数、作者分布、已背会管理。
- **备份迁移**：Room + DataStore 打包为 zip（带 SHA-256 清单），导入时先校验再事务恢复；
  模型文件不参与备份。
- **模型管理**：ModelScope（魔搭）国内源 14 个 GGUF；断点续传、SHA-256 校验、
  下载完成自动启用；按设备标称内存禁用过大模型。
- **自适应布局**：只看窗口宽度（Compact / Medium / Expanded），
  320dp 分屏/小窗下功能完整；折叠悬停只用于姿态与铰链避让。
- **字体子集化**：霞鹜文楷按「语料 + UI 文案」裁剪，24.7 → 7.3 MB。

---

## 架构

```mermaid
flowchart LR
  UI["Compose UI<br/>Material3 Adaptive"] --> VM["ViewModels + StateFlow"]
  VM --> DB[("Room / DataStore")]
  VM --> FFI["uniffi 绑定"]
  FFI --> SEARCH["Rust motang-search<br/>tantivy + jieba + 拼音"]
  SEARCH --> CORPUS[("语料 / 索引<br/>assets + filesDir")]
  VM --> LLM[":llm 独立进程<br/>llama.cpp"]
  LLM --> MODEL[("GGUF 模型<br/>ModelScope 下载")]
  VM --> SAF["SAF 导出 / 导入"]
```

- **UI**：Kotlin 2.x、Jetpack Compose、material3-adaptive。
- **检索**：`core-rs/motang-search`，正文不进倒排，按需流式扫描语料。
- **FFI**：`core-rs/motang-ffi`，uniffi 生成 Kotlin 绑定，禁止手写 JNI。
- **ETL**：`core-rs/motang-etl`，清洗 chinese-poetry、生成拼音/作者清单/压缩语料。
- **模型**：llama.cpp 在 `:llm` 进程；主进程不加载模型。

---

## 目录

```text
app/                     Compose UI + Kotlin 业务（单 Activity）
core-rs/
  motang-etl/            离线语料 ETL（bin）
  motang-search/         检索核心（tantivy + jieba + pinyin）
  motang-ffi/            uniffi 绑定层（cdylib + bindgen bin）
llm/                     llama.cpp 的 Kotlin/Native 桥接模块
docs/                    发布、设计、剩余工作等文档
.kilo/                   规则 / 记忆 / Skills / 验收脚本
dist/                    本地生成的 APK（gitignored，不入库）
```

---

## 构建

Windows PowerShell（项目当前以 Windows 工具链验证）：

```powershell
# 1. 安装工具链（只需一次）
powershell -ExecutionPolicy Bypass -File .kilo/scripts/bootstrap.ps1

# 2. 环境（按本机路径调整）
$env:JAVA_HOME="D:\jdk21"
$env:ANDROID_HOME="D:\SDK"
$env:ANDROID_NDK_HOME="D:\SDK\ndk\28.2.13676358"

# 3. Debug / Release
.\gradlew.bat :app:assembleDebug
.\gradlew.bat :app:assembleRelease
```

依赖版本以 `gradle/libs.versions.toml` 为唯一来源。
Rust 交叉编译由 Gradle 调用 `cargo-ndk`；绑定由 debug 未 strip 的 `.so` 生成。

### Rust 测试

```powershell
cd core-rs
cargo test --workspace
```

### 发布验收

```powershell
powershell -ExecutionPolicy Bypass -File .kilo/scripts/verify-release.ps1
```

校验：APK 签名指纹、versionCode 递增、仅 arm64-v8a、16KB 对齐（警告项）。
基线在 [`docs/RELEASE-BASELINE.json`](docs/RELEASE-BASELINE.json)。

其他脚本：

| 脚本 | 用途 |
|---|---|
| `.kilo/scripts/verify-m0.ps1` | M0 工具链/构建/16KB 验收 |
| `.kilo/scripts/verify-m1.ps1` | 语料与检索验收 |
| `.kilo/scripts/verify-llm-models.ps1` | 模型可加载性（host） |
| `.kilo/scripts/check-16k-pagesize.ps1` | 单独检查 16KB 对齐 |
| `.kilo/scripts/subset-font.ps1` | 字体子集化（可选） |

---

## 模型

应用内：**设置 → 模型管理 → ModelScope 列表**。下载完成后自动切换为当前模型。

- 14 个 GGUF：Qwen2.5 / Qwen3 / DeepSeek-R1-Distill / MiniCPM5 / MiniCPM3 /
  InternLM2.5 / GLM-Edge。
- 下载走 ModelScope 国内源；支持 Range 续传、SHA-256 校验、静默进度通知。
- 设备内存不足的模型显示「内存不足」并禁止下载。
- 手动放置（仅特殊场景）：

```powershell
adb push model\xxx.gguf `
  /sdcard/Android/data/io.github.xht252.motang/files/models/
```

模型权重遵循各自发布页许可；应用不代为声明或再分发。

---

## 数据与隐私

- 学习记录、解析缓存、设置、对话历史只保存在本机。
- 不包含统计 SDK、广告 SDK 或 GMS 依赖。
- 仅在你主动下载模型时访问 ModelScope。
- 权限：
  - `POST_NOTIFICATIONS`：每日提醒。
  - `USE_EXACT_ALARM` / `SCHEDULE_EXACT_ALARM`：按时提醒；失败降级 WorkManager。
  - `INTERNET`：仅模型下载。
  - 导出/导入使用 SAF，不申请存储权限。
- 备份不含模型文件；换机后需重新下载或手动拷贝。

---

## 已知限制

- 语料为简体；繁体查询暂未做转换。
- 拼音按单读音生成，多音字可能漏检。
- 0.5B / 1.5B 小模型的古文解析质量有限；8 GB+ 设备建议切 3B/4B 模型。
- Baseline Profile、Macrobenchmark、截图与开合连续性测试仍待真机补齐。
- R8 release 运行期目前只在 debug/x86_64 与构建层面验证，arm64 真机冒烟待做。

详细清单：[`docs/REMAINING-WORK.md`](docs/REMAINING-WORK.md)。

---

## 文档索引

| 文档 | 内容 |
|---|---|
| [`ABOUT.md`](ABOUT.md) | 产品介绍、隐私与出处 |
| [`AGENTS.md`](AGENTS.md) | 项目现状、工具链、目录 |
| [`.kilo/rules/project.md`](.kilo/rules/project.md) | 硬性约束 |
| [`.kilo/memory/DECISIONS.md`](.kilo/memory/DECISIONS.md) | 架构决策与事实纠偏 |
| [`.kilo/memory/MILESTONES.md`](.kilo/memory/MILESTONES.md) | 里程碑与版本矩阵 |
| [`.kilo/memory/BUILD-TROUBLESHOOTING.md`](.kilo/memory/BUILD-TROUBLESHOOTING.md) | 构建/验收踩坑 |
| [`docs/REMAINING-WORK.md`](docs/REMAINING-WORK.md) | 未完成事项 |
| [`docs/APP-ICON-PROMPT.md`](docs/APP-ICON-PROMPT.md) | 图标设计与出图提示词 |

---

## 许可与出处

- 语料：chinese-poetry（MIT，Copyright 2018 Werner），数据为简体，
  不含注释、译文与赏析。
- 字体：霞鹜文楷 LXGW WenKai（SIL Open Font License 1.1）。
- 推理：llama.cpp（MIT）；检索：Tantivy（MIT）；中文分词：jieba-rs。
- 绑定：uniffi。
- 应用代码目前未附独立 LICENSE 文件；第三方组件遵循各自许可证。

---

## 版本与产物

版本号在 `app/build.gradle.kts` 中维护；自签直装要求 `versionCode` 逐版递增。
发布 APK 在本地 `dist/` 生成（如 `墨唐-1.0.11.apk`），该目录被 `.gitignore` 排除，
不随仓库分发。
