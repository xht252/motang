# 墨唐 MoTang · 未完成事项清单

> 状态基线：2026-11-27（M6 收尾）。M0–M6 P0 已落地；
> `assembleDebug` / `assembleRelease` / `cargo test` / `verify-release.ps1` 均绿。
> 本文只列**没做完的**：未实现、半实现、以及已实现但未验证的部分。
>
> **仓库完整性提醒**：`.gitignore` 原 `data/` 误伤了 Kotlin `data` 包，导致
> `SearchRepository` / `SettingsRepository` / `StudyDb` / `ModelRepository` /
> `MigrationRepository` / `ModelDownloadNotifier` 从未提交。已改为 `/data/`，
> 提交时务必把这 6 个文件一起加入（`git status --untracked-files=all`）。

---

## 一、已完成（本轮补齐，留档）

| 项 | 结果 |
|---|---|
| 导出 / 导入迁移 | zip（`manifest.json` + Room 两表 + 可迁移 DataStore 偏好），条目 SHA-256；导入先校验再 Room 事务恢复；不含模型与 `ongoing_*` |
| 模型管理页 | ModelScope 国内源 14 个 GGUF；下载/断点续传、SHA-256、进度通知、删除/切换；下载完成自动启用 |
| 档位探测 | MemTotal + 首跑微基准；SOC_MODEL 仅记录/识别模拟器；支持手动覆盖并显示依据 |
| 签名 / versionCode | `verify-release.ps1` + `docs/RELEASE-BASELINE.json`；证书指纹、递增、arm64-only、16KB |
| 作者筛选 UI | Rust `list_authors` 接入；按作者名前缀筛选（非拼音前缀） |
| 命中高亮 | 标题/摘要按查询词字面高亮；拼音查询不标汉字（预期） |
| 已背会管理 | 支持取消标记、删除单条会话 |
| 会话恢复 | 冷启动恢复上次未结算会话（保留 activeMs、保持暂停，由用户继续） |
| 通知深链 | 点击通知直达打卡页；`adb … -e destination checkin` 可复现 |
| OriginOS 跳转 | 标准「应用设置 / 电池优化」入口 + 失败回退文案（不猜厂商私有组件名） |
| 每日一诗来源 | 优先从诗库随机取句并带出处，失败回退内置名句 |
| 许可与出处页 | 「设置 → 关于与许可」，含数据、字体、llama.cpp、隐私与 AI 声明 |
| 搜索历史 | 最近 8 条，随备份迁移；空查询时展示 |
| AI 缓存清理 | 设置页按钮；换 Prompt/模型也会自动失效 |
| AI 结果定位 | 生成结束后自动滚到结果区；切换诗文不再串用上一首结果 |
| 检索分页 | 已接线 `loadMore`；模拟器实测 `page=2 added=20 shown=40/1179` |
| 字体子集化 | 24.7 MB → 7.3 MB；release APK 141.7 → **134.2 MB**（唯一字符 13,447） |
| 思考链（CoT）展示 | 对话页可开关「显示思考」；`<think>` 段折叠显示，答案单独渲染；JNI 增加 keepThink |
| 可安装产物 | `dist/墨唐-1.0.10.apk`（手机）/ `dist/墨唐-1.0.10-模拟器版.apk`（模拟器） |
| 提醒可靠性 | 通知渠道 v3（HIGH、无声/无震动、锁屏可见）；设置页显示权限/精确闹钟/下次时间，可发测试提醒；WorkManager 降级对齐用户时间 |
| 应用图标 | 使用用户提供的 `E:\github\1.png` 生成 48–192px mipmap PNG（不重绘）；通知小图标仍为单色矢量 |
| 提醒时间 | Material3 TimePicker，自由选择时/分（24h） |
| 逐句解析 | 抽诗即预生成 + 逐句 few-shot 短请求；模拟器 0.5B 约 4.5 秒/句，背完即可见；支持「先完成打卡」 |
| 对话历史 | ViewModel + `chat_history.json` 持久化；多会话选择、切 tab/重启不丢 |
| 打卡统计 | 学习完成 `statsVersion++`；activeMs 从抽诗起算，统计/已背会即时刷新 |
| 页面密度 | 打卡摘要卡/流程胶囊/诗文卡片；边距 12/8、间距 8；宽屏居中 |
| 导航与打卡搜索 | 任务栏移除检索（5 项）；检索迁入打卡 Idle，选中诗直接进入背诵；状态栏增加 `statusBarsPadding` |
| 作者检索 | Rust `search_author` / FFI `search_by_author`；打卡「按作者」前缀候选 + 常用作者；实测李白 1107 首 |
| 继续学习/分页 | 「继续学习」回到 Idle 不再自动抽诗；搜索结果支持「加载更多」并移除多余提示 |
| 选诗返回/解析同屏 | 背诵页顶部「返回选诗」取消当前诗回到搜索；选诗即显示诗文+逐句解析，无需先点「我背完了」 |

---

## 二、完全未实现

### P1 · 需要设备/额外模块

| 项 | 说明 |
|---|---|
| **Baseline Profile** | 尚未用真机生成并commit；当前 release 只有 AGP 合并依赖产生的空壳 profile |
| **Macrobenchmark 模块** | 冷启动、检索延迟、列表 jank、开合 resize 帧指标均无实测数据 |
| **截图测试** | Paparazzi / Roborazzi 未接入；六态（360/420/820/940 + Tabletop/Book）无基线 |
| **开合/分屏连续性 Instrumented test** | 滚动位置、会话计时、流式缓冲三类状态的自动断言未写 |

### P2 · 优化项

| 项 | 说明 |
|---|---|
| **繁简查询兼容** | 语料全简体；用户输入繁体（如「靜夜思」）搜不到 |
| **多音字拼音策略** | 首字母取单读音（`pinyin` crate 首个候选），长/重/行等会漏检；未做多读音兜底索引 |
| **Gradle / Cargo / AVD 缓存位置** | 均在 C 盘；可用 `GRADLE_USER_HOME` / `CARGO_HOME` / `ANDROID_AVD_HOME` 迁到 E 盘，未写入 `bootstrap.ps1` |
| **长文分析拆分** | 640 tokens 上限下九章节 Prompt 会截断；待改为两次调用（前 5 节 / 后 4 节） |

---

## 三、已实现但**未验证**（缺设备）

| 项 | 现状 | 需要什么 |
|---|---|---|
| **R8 full mode 运行期** | release 构建通过；本机模拟器为 x86_64，release 仅 arm64，装不上 | arm64 真机安装 release，验证 uniffi/JNA 调用不 `ClassNotFoundException` |
| **KleidiAI 加速收益** | arm64 已启用，x86_64 自动关闭 | arm64 真机 A/B 吞吐对比 |
| **Tabletop / Book 悬停布局** | 代码已实现 | 折叠真机；模拟器不一定产生 HALF_OPENED |
| **OriginOS 提醒到达率** | 模拟器已验证静默通知/重启重注册 | vivo 真机完成白名单后，锁屏/后台/清任务三场景 < 1 min |
| **打卡逐句解析的分块解析** | 正则已编译，模拟器热约束下未跑完 | 空闲设备确认 `note` 回填；为空则改 JSON 数组输出 |
| **模型下载 / 断点续传** | 模拟器已实测 0.5B：225 MB 时杀进程，重启后从 `.part` 续传到完成，SHA-256 通过并自动切换运行 | 真机验证大文件（1–5 GB）与弱网切换 |
| **导出 / 导入** | 编译与格式校验完成；模拟器无实际数据可导 | 真机导出→卸载→重装→导入，核对会话/统计/设置 |
| **会话恢复** | 代码完成；模拟器无未结算会话样本 | 真机计时中杀进程，重启确认 paused 恢复 |
| **作者筛选** | 对话已开、列表能出；未输入中文前缀实测 | 真机输入「李」确认候选与检索 |
| **检索分页** | 模拟器已验证追加与页码 | 真机确认滚动性能与去重 |
| **思考链（CoT）** | JNI/UI 已通；模拟器 MiniCPM 产出 563 字思考段并折叠显示 | Qwen3 真机确认思考闭合后答案正常；若思考耗尽 token 会提示重试 |
| **多轮「继续学习」累计** | 之前实测到 5 首 | 新增解析后复测 |
| **PDF 导出** | 用户已确认可导出、样式满意 | — |

---

## 四、已知缺陷（不是缺功能，是质量问题）

| 缺陷 | 原因 | 缓解 |
|---|---|---|
| **低端机解析质量有限** | 0.5B 只能给出短句意，难做深层意象分析 | 已改为逐句 few-shot；8 GB+ 设备切换 Qwen3-4B / MiniCPM3-4B |
| **长文被截断** | 生成上限 640 tokens；模拟器 ~8 tok/s | 拆成两次调用（前 5 节 / 后 4 节） |
| **首次启动建索引约 2 分钟** | 85 万首建索引（模拟器） | 真机应更快；考虑预建索引随 assets 分发 |
| **push 未完成** | 本机到 GitHub 频繁 `Connection reset` | 网络恢复后 `git push origin main` |

---

## 五、按要求**主动不做**的

| 项 | 说明 |
|---|---|
| 语音输入（ASR） | 用户明确表示「没有意义」，已连同 `mtmd`、`RECORD_AUDIO`、`VoiceRecorder` 全部移除 |
| 联网 / 云端 LLM | 用户明确要求端侧、不联网；模型下载仅在用户主动点击时发生 |
| 多模态 / omni | 评估后否决：MiniCPM-o ≈9B、Qwen-Omni ≈7B，超出手机可行范围 |
| 上架应用商店 | 自签直装；不需要 Play 政策适配、GMS 依赖 |

---

## 六、建议的收尾顺序

1. **arm64 真机 R8 release 冒烟** —— 构建通过 ≠ 运行可用
2. **Baseline Profile + Macrobenchmark** —— 把验收指标从文档变成数字
3. **截图测试 + 连续性 Instrumented test** —— 防止后续回归
4. **真机验证迁移 / 下载续传 / 会话恢复** —— 数据安全相关
5. 繁简查询、多音字、长文拆分、缓存位置迁移

---

## 七、当前可复现的验证命令

```powershell
# 构建
$env:JAVA_HOME="D:\jdk21"; $env:ANDROID_HOME="D:\SDK"
$env:ANDROID_NDK_HOME="D:\SDK\ndk\28.2.13676358"
.\gradlew.bat :app:assembleDebug
.\gradlew.bat :app:assembleRelease

# Rust 单测
cd core-rs; cargo test --workspace

# 发布验收（签名指纹 / versionCode / ABI / 16KB）
powershell -ExecutionPolicy Bypass -File .kilo/scripts/verify-release.ps1

# 16KB 单独校验
powershell -ExecutionPolicy Bypass -File .kilo/scripts/check-16k-pagesize.ps1 `
  -ApkPath app\build\outputs\apk\release\app-release.apk

# 字体子集化（完整字库放 font-src/，产物写回 assets）
powershell -ExecutionPolicy Bypass -File .kilo/scripts/subset-font.ps1

# M1 语料/检索验收
powershell -ExecutionPolicy Bypass -File .kilo/scripts/verify-m1.ps1

# 模型可加载性（host）
powershell -ExecutionPolicy Bypass -File .kilo/scripts/verify-llm-models.ps1 -SkipBuild

# 深链烟测
adb shell am start -n io.github.xht252.motang/.MainActivity -e destination checkin
adb shell am start -n io.github.xht252.motang/.MainActivity -e destination model
adb shell am start -n io.github.xht252.motang/.MainActivity -e query libai
```

**模型下载**：设置 → 模型管理 → ModelScope 列表，点击下载即可；完成后自动启用。
仅在无网络/特殊模型时手工放置：

```powershell
adb push model\MiniCPM5-2B-Q4_K_M.gguf `
  /sdcard/Android/data/io.github.xht252.motang/files/models/
```
