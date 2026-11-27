---
name: perf-release
description: 当任务涉及 Baseline Profile、Macrobenchmark、R8、体积、16KB 校验、直装发布或导出/导入迁移时使用。M6 必读。
---

# 验证矩阵

- Baseline Profile 覆盖：启动 / 检索 / 详情 / 统计。
- Macrobenchmark：冷启动、检索延迟、列表 jank，外加窗口 resize/开合帧指标
  （Resizable AVD `device_state` + 真机开合 Perfetto 各一轮）。
- 连续性 Instrumented test：开合/旋转/分屏矩阵下滚动位置、会话计时、流式缓冲零丢失。

# 发布（自签直装）

- release 仅 `arm64-v8a`；`:llm` 直接打进 APK；产物命名 `motang-v{versionName}-{versionCode}.apk`；
  APK（不含模型）≤ 40MB。
- 16KB 对齐校验输出警告但不阻断（`check-16k-pagesize.ps1 -WarnOnly`）。
- 签名指纹与上一版一致；versionCode 递增。
- 换机迁移：Room 全表 + DataStore → zip（含 `manifest.json`：schema 版本 + app 版本 + 校验和），
  SAF 写入；导入做版本校验与事务性恢复。模型文件不打包。

# M6 已落地

- **R8 full mode**：`isMinifyEnabled/isShrinkResources = true`；JNA/uniffi keep 规则见
  `app/proguard-rules.pro`，release 构建与 16KB 校验均通过。
- **导出格式 v1**：zip（`manifest.json` + Room 两张表 + 可迁移 DataStore 偏好），
  条目带 SHA-256；`dbVersion` 必须等于 `MotangDatabase.SCHEMA_VERSION`（当前 3）。
  模型文件与 `ongoing_*` 不迁移。
- **发布验收**：`powershell -File .kilo/scripts/verify-release.ps1`
  校验签名指纹、versionCode 递增、arm64-only、16KB（警告）。
  基线在 `docs/RELEASE-BASELINE.json`；发版前 `-UpdateBaseline` 仅在确认后使用。
- **模型管理**：`assets/model_catalog.json` 数据驱动，支持断点续传、SHA-256、
  进度通知；档位由 MemTotal + 首跑微基准决定，SOC_MODEL 仅记录/识别模拟器。
- **字体子集化**：`.kilo/scripts/subset-font.ps1` 用 Rust `charset` bin 提取
  「语料 + UI 源码」字符集，再调 `pyftsubset`；24.7→7.3 MB，APK 141.7→134.0 MB。
  完整字库放 `font-src/`（gitignored），改字体后自增 `WENKAI_ASSET_REV`。

# 待补充（P1）

Baseline Profile 生成流程、Macrobenchmark（冷启动/检索 P95/jank）、
截图与开合连续性 Instrumented test。
