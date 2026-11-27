# 墨唐 MoTang · 未完成事项清单

> 状态基线：2026-11-27。M0–M5 功能已落地并可构建（`assembleDebug` / `assembleRelease` 均绿）。
> 本文只列**没做完的**：未实现、半实现、以及已实现但未验证的部分。

---

## 一、完全未实现

### P0 · 阻断「可交付」

| 项 | 说明 | 影响 |
|---|---|---|
| **导出 / 导入迁移** | Room 全表 + DataStore 偏好 → zip（含 `manifest.json`：schema 版本 / app 版本 / 校验和），经 SAF 写入；导入做版本校验与事务性恢复 | 换机、卸载、`pm clear` 即丢全部打卡与统计；无任何备份手段 |
| **模型管理页** | 下载（断点续传 + SHA256 + 进度通知 + 可删除）、档位选择、`model_catalog.json` 数据驱动 | 普通用户无法使用 AI 功能——模型必须手工 `adb push` 1.5 GB |
| **模型档位探测** | `SOC_MODEL` + `MemTotal` + 首跑 64-token 微基准 → T0/T1/T2；设置页可手动覆盖并显示依据 | 低内存机型无降级路径，只能硬扛 2B 模型 |
| **签名指纹核对 + versionCode 校验** | release checklist 脚本：比对 `docs/RELEASE-BASELINE.json` 指纹、校验 versionCode 单调递增 | 换签名会导致覆盖安装失败（`INSTALL_FAILED_UPDATE_INCOMPATIBLE`）且丢数据 |

### P1 · 功能缺口

| 项 | 说明 |
|---|---|
| **Baseline Profile** | 覆盖启动 / 检索 / 详情 / 统计四条路径，完全未生成 |
| **Macrobenchmark 模块** | 冷启动、检索延迟、列表 jank、开合 resize 帧指标，均无实测数据 |
| **截图测试** | Paparazzi / Roborazzi 未接入；六态（360/420/820/940 + Tabletop/Book）无基线 |
| **开合/分屏连续性 Instrumented test** | 滚动位置、会话计时、流式缓冲三类状态的自动断言未写 |
| **作者筛选 UI** | Rust 侧 `list_authors` 已实现并导出，Kotlin 侧无入口 |
| **命中高亮** | `snippet` 是纯文本，未按查询词渲染强调 |
| **已背会管理** | 只有列表；不能取消标记、不能删除单条记录 |
| **会话恢复** | 冷启动只做「安全结算」；无法「继续上次未结束的计时」 |
| **思考链（CoT）展示** | 对话页当前用 `/no_think` 关闭思考，只显示答案；原生层也没有「保留 think」开关 |
| **通知深链** | 通知点击只打开 `MainActivity` 默认页，未直达打卡页 |
| **OriginOS 一键跳转** | 只做了文案引导；`Intent` 跳转 i管家 / 电池白名单未实现，失败回退文案也未做 |
| **每日一诗来源** | 通知里的名句是硬编码 8 条，未从诗库随机抽取 |
| **许可与出处页面** | 霞鹜文楷 OFL、chinese-poetry/Poetry 的 MIT 声明只写在 `docs/`，App 内无「关于 / 开源许可」入口 |
| **搜索历史 / 建议** | 无 |

### P2 · 优化项

| 项 | 说明 |
|---|---|
| **字体子集化** | 霞鹜文楷完整版 24.7 MB，占 APK 17%；按语料字符集子集化可省约 15 MB |
| **繁简查询兼容** | 语料全简体；用户输入繁体（如「靜夜思」）搜不到 |
| **多音字拼音策略** | 首字母取单读音（`pinyin` crate 首个候选），长/重/行等会漏检；未做多读音兜底索引 |
| **Gradle / Cargo / AVD 缓存位置** | 均在 C 盘（`~/.gradle` ~1–2 GB、`~/.cargo`、`~/.android/avd` 数 GB）；可用 `GRADLE_USER_HOME` / `CARGO_HOME` / `ANDROID_AVD_HOME` 迁到 E 盘，未写入 `bootstrap.ps1` |

---

## 二、已实现但**未验证**

| 项 | 现状 | 需要什么 |
|---|---|---|
| **R8 full mode 运行期** | `assembleRelease` 通过，keep 规则未在设备上跑过 | 真机/模拟器安装 release 包，验证 uniffi 调用不 `ClassNotFoundException` |
| **KleidiAI 加速收益** | arm64 已启用，x86_64 自动关闭 | 仅在 arm64 真机可见收益（模拟器测不出）；未做 A/B 吞吐对比 |
| **Tabletop / Book 悬停布局** | 代码已实现（`FoldPosture` + `FoldedDetailPane`） | 需要折叠真机；模拟器 `device_state` 未必产生 HALF_OPENED |
| **OriginOS 提醒到达率** | 模拟器（非 vivo）已验证静默通知与重启重注册 | vivo 真机 + 完成 i管家白名单后，验证锁屏/后台/清任务三场景 < 1 min |
| **打卡逐句解析的分块解析** | `【S1】…【Sn】` 正则解析已编译，模拟器因热约束超时未跑完 | 空闲设备上确认 `note` 正确回填到对应句；若为空需改「输出 JSON 数组」方案 |
| **PDF 导出** | 用户已确认可导出、样式满意 | — |
| **检索分页** | 本轮新增，仅编译通过 | 点「加载更多」验证追加去重、页码递增 |
| **对话页滚动修复** | 已改 `scrollToItem` + 仅按消息数触发 | 语音/长回答场景下确认不再掉帧 |
| **多轮「继续学习」累计** | 之前实测到 5 首 | 新增解析后未复测 |

---

## 三、已知缺陷（不是缺功能，是质量问题）

| 缺陷 | 原因 | 缓解 |
|---|---|---|
| **AI 解析质量偏弱** | MiniCPM5-2B 在古文语义上的能力上限；「注释」与「意境」容易写成套话 | 加 few-shot 示例；或改用更大模型（受 ≤2B 约束暂无更好选择） |
| **长文被截断** | 生成上限 640 tokens；模拟器 ~8 tok/s，九章节 Prompt 写不完；热约束还会减半 | 把「整篇分析」拆成两次调用（前 5 节 / 后 4 节） |
| **首次启动建索引约 2 分钟** | 85 万首建索引（模拟器） | 真机应更快；考虑预建索引随 assets 分发 |
| **AI 结果需手动滚动** | 详情页整页滚动，生成完成后不自动定位 | 生成结束自动滚到结果区 |
| **缓存只能靠版本号失效** | `PROMPT_VER` 手工自增 | 增加设置页「清空解释缓存」按钮 |
| **模型只能手工放入** | 无模型管理页 | 见 P0 |
| **push 未完成** | 本机到 GitHub 频繁 `Connection reset` | 网络恢复后 `git push origin main`（本地领先 5 个提交） |

---

## 四、按要求**主动不做**的

| 项 | 说明 |
|---|---|
| 语音输入（ASR） | 用户明确表示「没有意义」，已连同 `mtmd`、`RECORD_AUDIO`、`VoiceRecorder` 全部移除 |
| 联网 / 云端 LLM | 用户明确要求端侧、不联网；模型下载也不做 App 内实现，改为手工放置 |
| 多模态 / omni | 评估后否决：MiniCPM-o ≈9B、Qwen-Omni ≈7B，超出手机可行范围 |
| 上架应用商店 | 自签直装；不需要 Play 政策适配、GMS 依赖 |

---

## 五、建议的收尾顺序

1. **导出 / 导入** —— 唯一会「永久丢数据」的风险点
2. **模型管理页 + 档位探测** —— 决定普通用户能否使用 AI
3. **R8 release 设备验证** —— 构建通过 ≠ 运行可用
4. **Baseline Profile + Macrobenchmark** —— 把验收指标从文档变成数字
5. **截图测试 + 连续性 Instrumented test** —— 防止后续回归
6. 字体子集化、作者筛选、高亮、各种已知缺陷

---

## 六、当前可复现的验证命令

```powershell
# 构建
$env:JAVA_HOME="D:\jdk21"; $env:ANDROID_HOME="D:\SDK"
$env:ANDROID_NDK_HOME="D:\SDK\ndk\28.2.13676358"
.\gradlew.bat :app:assembleDebug
.\gradlew.bat :app:assembleRelease

# Rust 单测（21 个）
cd core-rs; cargo test --workspace

# 16KB 对齐
powershell -ExecutionPolicy Bypass -File .kilo/scripts/check-16k-pagesize.ps1 `
  -ApkPath app\build\outputs\apk\release\app-release.apk

# M1 语料/检索验收
powershell -ExecutionPolicy Bypass -File .kilo/scripts/verify-m1.ps1

# 模型可加载性（host）
powershell -ExecutionPolicy Bypass -File .kilo/scripts/verify-llm-models.ps1 -SkipBuild
```

**模型放置（手工）**：

```powershell
adb push model\MiniCPM5-2B-Q4_K_M.gguf `
  /sdcard/Android/data/io.github.xht252.motang/files/models/
```
