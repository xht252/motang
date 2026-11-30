# 墨唐 motang · 架构决策记录

> 采用本文件记录「与原始方案不一致」或「方案未覆盖但必须拍板」的决策。
> 修改硬约束时必须同步本文件。
> 构建/验收类问题的排查记录另见 `BUILD-TROUBLESHOOTING.md`。

---

## 1. 配置目录统一为 `.kilo/`

**决策**：rules / skills / agents / scripts 全部放 `.kilo/`，不使用方案原文的 `.kilocode/`。

**理由**：本仓库环境约定 `.kilo/` 为规范目录（`.kilocode/` 仅作 legacy 兼容）。
两套并存会造成规则重复加载与优先级混淆。

**补充**：Kilo 只自动加载 `AGENTS.md` 与 `kilo.json` 里 `instructions` 通配的文件，
`.kilo/rules/*.md` **不会**自动生效。因此已在 `kilo.json` 中显式声明：
```json
"instructions": ["AGENTS.md", ".kilo/rules/project.md"]
```

---

## 2. compileSdk / targetSdk 暂锁 35

**决策**：M0 使用 compileSdk 35 / targetSdk 35，而非方案要求的 36。

**理由**：初次实施时本机仅有 `platforms/android-35`。

**现状更新（2026-11-25）**：`platforms;android-36` 与 `ndk;28.2.13676358`
已通过 `bootstrap.ps1` 安装完成，**升 36 的技术前提已具备**，只是尚未执行。

**升级清单（执行时）**：
1. `app/build.gradle.kts` 的 `compileSdk` / `targetSdk` → 36
2. Compose BOM → 更新版本，material3-adaptive 评估 1.3.x
3. 重新验证：`assembleDebug`、16KB 对齐、targetSdk 36 行为（边到边、FGS 类型、通知）
4. 更新本文件与 `MILESTONES.md` 版本矩阵

---

## 3. release `panic = "unwind"`（而非方案要求的 `abort`）

**决策**：整个 workspace 的 release profile 使用 `panic = "unwind"`。

**理由**：
- uniffi 依赖 panic unwind 才能把 Rust panic 包装成 `UniffiRustCallStatus`
  并转成 Kotlin 侧的 `InternalException`；`abort` 会让进程直接终止。
- 方案建议「`motang-ffi` 用 unwind、bin 用 abort」，但 Cargo 明确不支持：
  > Overrides cannot specify the `panic`, `lto`, or `rpath` settings.
  （Cargo Book · Profiles · Overrides）

**补偿措施**：
- 所有 `#[uniffi::export]` 函数返回 `Result<_, MotangError>`，避免 panic 逃逸。
- 禁止在生产路径使用 `unwrap()` / `expect()`。

---

## 4. 唐诗三百首无注释/译文/赏析 → 解释全走 LLM

**决策**：M1 schema 保留 `notes` / `translation` / `appreciation` 字段但恒为 `null`；
M5 解释统一由端侧 LLM 生成并缓存。

**理由**：实测 `chinese-poetry` 的 `全唐诗/唐诗三百首.json` 每条只有
`author` / `title` / `paragraphs` / `tags` / `id` 五个字段，**不含任何注释译文**。

**影响**：
- 规则措辞改为「预置注释**若存在**则优先」，保留该分支。
- M5 的免责标注压力更大：所有解释均为 AI 生成。

---

## 5. Gradle wrapper 由 bootstrap 脚本生成

**决策**：`gradlew` / `gradlew.bat` / `gradle-wrapper.jar` 由
`bootstrap.ps1` 的 A5 段生成后入库。

**理由**：初次实施时本机无任何 Gradle 安装，无法离线生成 wrapper jar，
且 wrapper jar 是二进制、不应手写。

**实现要点**：在**空目录**里跑 `gradle wrapper` 再拷回仓库——
直接在本仓库跑会先配置构建脚本，一旦插件下载失败就形成
「没有 wrapper 就无法构建」的死锁。

**现状**：已生成并入库（Gradle 8.14.3）。

---

## 6. 绑定从 debug 产物生成

**决策**：`generateUniffiBindings` 依赖 `cargoBuildDebug`，从
`build/rustJniLibs/debug/x86_64/libmotang_ffi.so` 读取 uniffi 元数据。

**理由**：debug 产物未 strip，符号表与元数据必然完整；绑定内容由源码决定，
与 profile 无关，对 release 同样有效。

---

## 7. JNA 必须用 `@aar` 变体

**决策**：`implementation("net.java.dev.jna:jna:5.19.1@aar")`，并在 ProGuard 中 keep。

**理由**：uniffi 0.32 的 Kotlin 绑定使用 JNA **direct mapping**
（`Native.register`、`com.sun.jna.Callback`、`Structure.ByValue`）。
Maven Central 同时发布 `jna.jar`（无 Android native）与 `jna.aar`
（含 `jni/<abi>/libjnidispatch.so`）；默认会解析到 jar，
运行期找不到 jnidispatch 直接崩。

**实测确认**：release APK 内已包含 `lib/arm64-v8a/libjnidispatch.so`。

---

## 8. M0 关闭 R8

**决策**：M0 `release` 的 `isMinifyEnabled = false`。

**理由**：JNA + uniffi 绑定在 M0 尚未验证混淆安全性；先保证能装机验证。
`proguard-rules.pro` 已预置 keep 规则，M6 可直接启用。

---

## 9. 签名一致性是第一风险（实测命中）

**决策**：
- release keystore 自 M0 固定；`keystore/`、`keystore.properties` 全部 gitignore。
- 签名配置来源优先级：Gradle 属性 > 环境变量 > 仓库根 `keystore.properties`。

**理由**：自签直装下签名不一致会导致 `INSTALL_FAILED_UPDATE_INCOMPATIBLE`，
只能卸载重装，Room 中的打卡与统计随之丢失。

**实测**：M0 验收时确实命中了该错误（先用 debug 默认密钥装过，后改 release 密钥）。

**给用户的明确警告**：
- `keystore/motang-release.jks`（口令 `motangdev`）**只是验证用临时密钥**。
- 正式长期使用前应重新生成一个强口令密钥，并从此永不更换。
- 首次正式装机必须用最终密钥，不要先用临时密钥装完再换。

---

## 10. 数据量口径以实测为准

**决策**：M1 必须实测入库条数并写入 `MILESTONES.md`，验收指标按实测值重设。

**理由**：方案写「5.7 万首」，上游 `chinese-poetry` README 称「5.5 万首唐诗」。

---

## 11. release `strip = "debuginfo"`（不剥离符号表）

**决策**：`[profile.release] strip = "debuginfo"`，而非方案要求的 `strip = true`。

**理由**：
- `strip = true` 等价于 `strip = "symbols"`，会连 `.symtab` 一起移除。
- uniffi 的 `--library` 模式通过静态符号表提取接口元数据，剥掉后
  「从 release 产物生成绑定」这条兜底路径失效。
- `"debuginfo"` 只移除 DWARF，减体积效果接近，且不影响 dlsym 与元数据提取。

---

## 12. 版本目录别名统一 camelCase

**决策**：`gradle/libs.versions.toml` 的 library/plugin 别名全部用 camelCase。

**理由**：Gradle 按 `-`/`_` 分段生成嵌套访问器。若同时存在 `compose-ui` 与
`compose-ui-graphics`，两者都要占用 `libs.compose.ui` 前缀，构建直接失败。
官方文档「Avoiding subgroup accessors」明确建议 camelCase。

---

## 13. 中文脚本必须 UTF-8 with BOM

**决策**：所有 `.kilo/scripts/*.ps1` 都必须保存为 **UTF-8 with BOM**。

**理由**：Windows PowerShell 5.1 对无 BOM 文件按 ANSI（本机 GBK）解码，
中文注释会变成乱码并被当作代码解析，导致语法错误。

**新增脚本时务必保持**；`verify-m0.ps1` 已通过写入 BOM 修复过一次。

---

## 14. 验收脚本必须自解析工具绝对路径

**决策**：`bootstrap.ps1` / `verify-m0.ps1` 不用裸 `cargo` / `adb` / `java`。

**理由**：本机这些工具都不在 PATH（Rust 在 `%USERPROFILE%\.cargo\bin`，
adb 在 `$ANDROID_HOME\platform-tools`，JDK 在 `D:\jdk21`），
而 Gradle 守护进程也不会继承 bootstrap 会话的 PATH。
裸命令名会让脚本在任意新终端里直接失败。

**实现**：`Resolve-Tool` 按候选绝对路径 → `Get-Command` 顺序解析；
Gradle 侧用 `resolveCargo()`。
---

## 15. 繁简转换改用 `zhhz`（Apache-2.0），禁用 `zhconv`

**决策**：繁简转换用 `zhhz 0.8.2`（纯 Rust、词典内嵌、Apache-2.0）。

**理由**：`zhconv` 功能更全，但许可证是 **GPL-2.0-or-later**——打进分发的 APK
会强制整个 App 变为 GPL，与 MIT 仓库冲突。`opencc-rust` / `opencc-sys` 是
C++ OpenCC 的 FFI 绑定，会给 Android 交叉编译引入额外原生依赖。

**实测**：`zhhz::Converter::new(zhhz::Config::T2s).convert("靜夜思") == "静夜思"`。

---

## 16. 语料是《静夜思》的**原始版本**，与流行版本不同

**决策**：忠实保留上游原文，不做「流行版替换」。

**事实**：`chinese-poetry` 全唐诗里的《静夜思》是
「床前**看**月光……举头望**山**月」，而大众熟悉的是
「床前**明**月光……举头望**明**月」。

**影响**：用户按记忆搜「床前明月光」会 **0 命中**（实测确认，属正确行为）。
M2 可考虑加同义/异文提示，M5 可让 LLM 说明异文。当前不特殊处理，避免引入
无法溯源的改写数据。

---

## 17. 拼音派生字段不落盘

**决策**：assets 只存 `pinyin_full`（逐段、带空格）；首字母与紧凑全拼在
**建索引时**由它派生。

**理由**：三个字段内容高度冗余。实测把 `pinyin_initials` / `pinyin_compact`
从 JSONL 去掉后，`poems.jsonl.zst` 从 22.5 MB 降到 **15.05 MB**，
而检索能力完全不变（`jys`、`jingyesi`、`chuangqiankanyueguang` 均有命中）。

---

## 18. 索引在首次启动时构建（模拟器耗时待真机复核）

**决策**：assets 只带语料，不带预建索引；首次启动解压 15 MB 并建索引，
之后复用 `filesDir/index`。

**体积收益**：APT 内不放索引，避免 APK 再涨十几 MB。

**实测**：桌面 3.1–4.4 s；x86_64 模拟器 **65–75 s**，**超出 30 s 目标**。
模拟器无硬件加速与真实 CPU，指标须以 vivo X Fold5 真机复核；若真机仍超标，
则改为「预建索引随 assets 分发」或「后台建索引 + 首页先用作者/标题快速通道」。

---

## 19. 压缩 assets 不能用 `openFd()` 取长度

**决策**：语料展开的「是否需要重新解压」判断，用
`filesDir/corpus/.asset_version` 标记文件（内容为 `versionCode:assetName`）。

**理由**：APK 内 assets 默认压缩，`AssetManager.openFd()` 会抛
`FileNotFoundException: probably compressed`（设备实测崩溃）。
标记文件既能避免每次启动重拷 15 MB，又不依赖 asset 的随机访问能力。
---

## 20. 语料改为全量 `data/Poetry`（简体），废止「APK ≤ 40 MB」

**决策**：数据源从 `chinese-poetry`（繁体）换成用户提供的 `data/Poetry`
（MIT，Copyright 2018 Werner，简体），并**全量内置 853,349 首**，不联网下载。

**理由**：用户明确要求「这个文件夹的所有诗歌」，且不要繁体。

**代价（实测）**：
| 项 | 数值 |
|---|---|
| 语料产物 `poems.jsonl.zst` | 111.51 MB |
| release APK | **129.02 MB**（原规则 40 MB） |
| 作者数 | 28,424 |

**因此**：`.kilo/rules/project.md` 的「APK ≤ 40 MB」已正式废止，改为按实测登记。

---

## 21. 全量语料用「轻索引 + 正文扫描」，不做全量全文倒排

**决策**：索引只覆盖 标题 / 作者 / 拼音；正文检索改为对语料文件流式扫描。

**理由（实测）**：全量 85 万首若建正文倒排：
- 49k 首时索引已 77 MB → 全量约 **1.3 GB**
- 设备建索引 49k 用 67 s → 全量约 **15–20 分钟**

对比当前方案：
| 指标 | 轻索引方案 | 全量倒排 |
|---|---|---|
| 索引体积 | 105.9 MB | ~1.3 GB |
| 建索引（桌面） | 6.4 s | — |
| 建索引（模拟器） | 117.9 s | ~15-20 min |
| 标题/作者/拼音 P95 | 0.3–2.8 ms | — |
| 正文检索 | 0–739 ms（流式扫描） | 快但代价不可接受 |

**影响**：
- 正文检索是「补充通道」，命中后与索引结果合并去重。
- 常用诗句命中早，扫描可提前终止（如「明月」0 ms）；
  生僻长句需扫完语料（实测 739 ms），UI 需有加载态。
- `Basic` 索引（无位置）会让「静夜思」这类多词中文 0 命中
  （QueryParser 生成 PhraseQuery），故保留 `WithFreqsAndPositions`。

---

## 22. 拼音只覆盖标题与作者

**决策**：`--no-pinyin` / 默认（标题+作者）/ `--full-pinyin`（含正文）三档。
全量语料用默认档。

**理由**：正文拼音会让产物从 102.24 MB 涨到约 170 MB；
而拼音检索的主要价值是「按标题/作者快速定位」。
实测默认档产物 111.51 MB（正文拼音只多 9 MB，但正文拼音检索价值低且扫描通道已覆盖正文）。

> 实测数据：`--no-pinyin` 全量 102.24 MB；默认档（标题+作者拼音）全量 **111.51 MB**，
> 即标题/作者拼音只增 9.27 MB。`--full-pinyin` 未跑全量，
> 按 49k 首实测（含正文拼音 9.86 MB / 无正文拼音）外推约 170 MB。
---

## 23. M2 列表/详情用「宽度驱动 Row」，暂未用 NavigableListDetailPaneScaffold

**决策**：顶层导航用 `NavigationSuiteScaffold`（Compact 底部栏 / Medium+ Rail），
但列表↔详情**双栏用宽度驱动的 Row**（列表 360dp + 详情余量），
未使用 `NavigableListDetailPaneScaffold`。

**理由**：
- 该 API 在 adaptive 1.1.0 仍属 Experimental，签名随版本变动（navigator 泛型、
  `ScaffoldPredictiveBackHandler` 参数），在无法快速迭代的环境里是主要编译风险源。
- 我们需要的两个行为（列表固定 360dp、详情正文限宽 600dp）用 Row 几行即可，
  且完全受 WindowSizeClass 驱动，不违反「布局只看窗口尺寸」的硬规则。

**何时回退到官方组件**：升级 material3-adaptive 到 1.3+ 后，若需
predictive back / pane 动画，应改用 `NavigableListDetailPaneScaffold`，
届时本决策作废并更新 skill。

**已验证**：838dp（Medium）出双栏、360dp 单栏；
2440dp 宽下详情 pane < 560dp 时竖排按钮不出现（符合「竖排需 pane ≥ 560dp」）。
---

## 24. M5 模型选型：Qwen2.5-1.5B-Instruct（≤1.5B 约束）

**决策**：T1 主用 `Qwen2.5-1.5B-Instruct Q4_K_M`（≈1.0GB），
T0 兜底 `Qwen3-0.6B Q4_K_M`（≈0.4GB）。
**不采用 Qwen3-1.7B**——参数量超出 1.5B 约束。

**理由**：同量级里中文指令跟随最稳，适合「逐句、限字数、不许编典故」的强约束输出；
Qwen3-0.6B 作为低内存兜底。备选（Gemma-3-1B / Llama-3.2-1B / R1-Distill-1.5B）
可由 `model_catalog.json` 切换，不改代码。

**完整契约**见 `docs/M5-LLM-CONTRACT.md`（逐句解析数据结构、缓存键、Prompt v1、
生命周期降级、验收指标）。

---

## 25. M6 模型管理：目录数据驱动 + 运行时档位探测

**决策**：模型信息全部放 `app/src/main/assets/model_catalog.json`，
代码只负责解析/下载/校验，不写死机型或模型白名单。当前目录（14 个）：
Qwen2.5 0.5B/1.5B(Q4/Q8)/3B、Qwen3 0.6B/1.7B/4B/8B、DeepSeek-R1-Distill-Qwen-1.5B、
MiniCPM5-2B、MiniCPM3-4B、InternLM2.5-1.8B、GLM-Edge 1.5B/4B。

**下载源改为 ModelScope（魔搭）**：国内网络无法稳定访问 Hugging Face；
目录使用 `https://modelscope.cn/models/{repo}/resolve/master/{file}`，边下边算
SHA-256（哈希取自 ModelScope 仓库 API 的 `Sha256`）。2026-11-27 在模拟器实测
0.5B 模型完整下载、杀进程后 Range 续传、校验落盘并自动切换运行。

**档位探测**：`MemTotal` 是硬门槛（≥7 GB Full / ≥4 GB Balanced / 否则 Lite），
首跑浮点微基准只做降档；`Build.SOC_MODEL` 仅记录在设备信息里并用于识别模拟器，
**不**参与白名单判断。测量结果写回 DataStore，后续启动不再重复跑。

**下载策略**：ModelScope 的 resolve 地址会 302 到 CDN；客户端手动跟随重定向并
保留 `Range`，边下边算 SHA-256，校验通过才 rename。网络中断保留 `.part`，
只有校验失败才删除。下载完成后自动设为当前模型（无需再点“启用”）。
设备内存不足（`minRamMb > nominalRamMb`）的模型禁用下载。
模型文件不参与备份。

---

## 26. M6 备份格式 v1 与事务性恢复

**格式**：zip 内 `manifest.json` + `study_session.json` + `explanation.json` +
`preferences.json`。manifest 记录 `format=motang-backup`、`dbVersion`
（当前 3）、app versionCode/Name、每个条目的数量与 SHA-256。

**导入顺序**：读 zip → 校验格式/版本/每个条目 SHA-256 → 解析 JSON →
`Room.withTransaction { 清两张表 → 批量插入 }` → 恢复 DataStore。
任何校验失败都在写库之前返回，避免半套数据。

**排除项**：
- 模型文件（体积大，可从目录重建）；
- `ongoing_*` 偏好（进程被杀后的待结算会话，跨设备恢复会重复计时）。

**版本策略**：`dbVersion != MotangDatabase.SCHEMA_VERSION` 直接拒绝。
改 Room schema 时必须同时提升 `SCHEMA_VERSION` 并在此处登记。

---

## 27. M6 发布验收：签名基线 + versionCode 递增

**决策**：新增 `.kilo/scripts/verify-release.ps1`，以
`docs/RELEASE-BASELINE.json` 为上一版基线，校验：

1. `apksigner verify` 通过，证书 SHA-256 与基线一致；
2. `versionCode` 严格大于基线（`-AllowSameVersion` 只用于复验同一构建）；
3. release 仅 `arm64-v8a`；
4. 16KB 对齐只告警不阻断（`check-16k-pagesize.ps1 -WarnOnly`）。

**基线**：上一版 `10000 / 1.0.0`，证书 SHA-256
`81b9bd1ae143fadb59e9156da82ea5cf54f406de804a3a4b0c17ceca4a7b52b3`。
M6 提升到 `10011 / 1.0.11`，脚本实测全部 PASS。

**理由**：自签直装最致命的失败是「换签名 → 无法覆盖安装 → 用户卸载 → Room 数据丢失」，
版本不递增则系统直接拒绝覆盖。两项都必须在分发前自动检查，不能靠记忆。

---

## 28. 模型下载：断点续传 + 进度通知 + 档位手动覆盖

- `.part` 保留已下载字节，重启后发 `Range`；服务端返回 200/416 时回退为从头下载。
- SHA-256 校验覆盖「续传前缀 + 新增字节」：续传前先读 `.part` 喂 digest。
- 只有校验失败才删除 `.part`；网络中断保留，下次继续。
- 下载中发静默进度通知（渠道 `model_download`），点击直达 `DESTINATION_MODEL`。
- 档位自动探测结果与手动覆盖分开存储（`tier_override`），UI 同时显示两者；
  手动覆盖只影响推荐与展示，不改变已安装模型。

## 29. P1 行为约定

- **会话恢复**：冷启动只恢复为「暂停」状态（保留 activeMs），不自动继续计时，
  避免把离线时间算进去。切换到另一首诗时先结算旧会话再开始新会话。
- **深链**：`MainActivity` 读取 `destination` extra（`checkin` / `model` / `about`），
  通知与 adb 验收共用；默认仍为检索页。
- **每日一诗**：优先从诗库随机取首句并带出处；语料未展开或异常时回退内置名句。
- **OriginOS**：只调用标准 `ACTION_APPLICATION_DETAILS_SETTINGS` /
  `ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS`，失败显示手动步骤；
  不猜厂商私有组件名（无真机验证的隐式 Intent 很容易静默失败）。
- **作者筛选**：`list_authors` 是作者名前缀匹配，不是拼音前缀；UI 文案按实际行为写。
- **AI 结果**：流式回调按目标 poemId 过滤，切诗后不再污染新页面；结束后自动滚到结果区。

## 30. 字体子集化（P2 提前落地）

**流程**：`motang-etl` 新增 `charset` bin，扫描 `data/Poetry` 与
`app/src/main/{kotlin,res}`，输出唯一字符（排除 BOM 与控制字符），
再由 `pyftsubset` 生成子集。

**结果**：24.7 MB → 7.3 MB（请求 13,447 字符，字体覆盖 13,335；
缺失 113 个全是 U+202A 与私用区，属于语料噪声，UI 字符无缺失）。
release APK 141.7 → 134.2 MB。

**约定**：
- 完整字库放 `font-src/LXGWWenKai-Regular.ttf`（gitignored），子集写回 assets；
- 改字体后自增 `WENKAI_ASSET_REV`，否则同 versionCode 的开发包不会重拷缓存字体；
- `subset-font.ps1` 依赖 `pyftsubset`（fonttools），仅是开发者工具，不是 App 运行时依赖；
- 语料/UI 文案新增生僻字时重新跑脚本，避免 tofu。

---

## 31. `.gitignore` 的 `data/` 必须写 `/data/`

**事故**：原规则 `data/` 意图忽略根目录语料（`data/Poetry`），但 Git 会匹配任意层级
的 `data` 目录，导致 Kotlin 包 `app/src/main/kotlin/io/github/xht252/motang/data/`
整体被忽略。结果是 `SearchRepository` / `SettingsRepository` / `StudyDb` 等核心源文件
从未进入提交，克隆仓库无法构建；新加的 `ModelRepository` / `MigrationRepository`
同样被静默忽略。

**修复**：改为 `/data/`（仅根目录）；`model/` 同样改为 `/model/`；保留
`.kilo/skills/ui-ux-pro-max/data/` 的显式忽略。

**纪律**：新增顶层忽略规则时用 `git check-ignore -v <path>` 验证不会误伤源码；
提交前用 `git status --untracked-files=all` 检查未跟踪文件。

---

## 32. 思考链（CoT）展示：keepThink 贯通 JNI → Messenger → Compose

**协议**：`MSG_GENERATE` 增加 `keep_think`；`LlmNative.generateStream` 增加 `Boolean`
参数。默认 false 保持原有行为（system prompt 带 `/no_think`，ThinkFilter 过滤思考段）。

**开启时**：
- system prompt 去掉 `/no_think`，让支持思考的模型自行输出 `<think>…</think>`；
- 跳过 ThinkFilter，`<think>` 段原样流给 UI；
- native 末尾不再剥离思考块；UI 侧 `thinkingText/answerText` 拆成「折叠的思考过程」与答案。

**UI**：对话页「显示思考」FilterChip；思考块默认收起，显示字数。
思考占满 token 未闭合时，答案区提示「可关闭显示思考后重试」，避免空白。

**验证**：模拟器（x86_64 debug）MiniCPM 产出 563 字思考段并折叠显示；
Qwen3 思考闭合后的答案展示待真机确认。

---

## 34. 1.0.4 交互修复：时间选择、解析预生成、对话历史、统计同步

**提醒时间**：改用 Material3 `TimePicker` 对话框，可自由选择时/分；
不再用 ± 逐小时步进。24 小时制。

**逐句解析**：
- 抽到诗后立即预生成解析（与背诵时间重叠），背完切换解析页时通常已有内容。
- 小模型整首结构化输出会漏句/复读，改为逐句短请求（few-shot 翻译+关键词），
  每句完成即回调；4 线程、`maxTokens=80`，模拟器 0.5B 约 4.4~4.9 秒/句。
- 解析页显示 `已完成 X/Y` 与「先完成打卡」，避免用户被长诗卡住。
- 解析缓存仍按「诗题+作者+首句+模型+Prompt 版本」；PROMPT_VER=7。

**对话历史**：
- 状态从 ChatScreen `remember` 提升为 Activity 级 `ChatViewModel`；
  切 tab、旋转、进程重启都不丢。
- 历史落盘 `files/chat_history.json`（最多 30 会话 / 每会话 200 条），
  对话页顶部「历史 / 新对话」可选会话；不提升 Room schema，避免迁移丢数据。

**统计同步**：打卡学习完成会 `statsVersion++`，统计页与「已背会」立即刷新；
每日学习从抽到诗开始计时，`activeMs` 写入 Room（上限 2 小时），
修复「打卡天数仍为 0」的问题。

**密度**：按 ui-ux-pro-max 的 Minimalism/Swiss + density 8 指引，
打卡页增加 3 个摘要卡与流程步骤胶囊，解析/诗文改为浅纸色卡片；
外页边距 16/12 → 12/8、间距 12 → 8，宽屏内容居中，减少空白。

---

## 35. 1.0.5 提醒可靠性 + 初版应用图标

**提醒不显示的根因与修复**：
1. 旧渠道 `daily_reminder_v2` 为 `IMPORTANCE_LOW` + `.setSilent(true)`，
   部分 ROM 会直接折叠/静默；改为新渠道 `daily_reminder_v3`：
   `IMPORTANCE_HIGH`、渠道无声音/无震动、锁屏可见，builder 不再 `setSilent`。
2. 13+ 若用户拒绝 `POST_NOTIFICATIONS`，通知会被静默跳过；
   设置页新增「提醒状态」：通知权限、精确闹钟、下次提醒时间、
   「开启通知 / 通知设置 / 发送测试提醒」。
3. WorkManager 降级原先固定 `setInitialDelay(1h)`，与用户选择时间错位；
   改为 `nextTriggerMillis - now`，并记录首次延迟。
4. 通知小图标改用应用内单色 `ic_notification`，避免系统图标在部分 ROM 不显示。

**验证**：模拟器把时间设为 14:25，14:25:00 收到 `闹钟触发`，
14:25:02 `通知已发送`；`dumpsys notification` 可见：
`channel=daily_reminder_v3 importance=4 icon=RESOURCE pkg=io.github.xht252.motang`。

**图标**：新增自适应矢量图标（墨底 `#1B1B1B` + 弯月/三行诗/印章红 `#B23A2B`），
v26 只含 background/foreground，v33 额外提供 monochrome；通知用单色剪影。
AI 出图提示词与接入步骤写在 `docs/APP-ICON-PROMPT.md`。

---

## 37. 最终应用图标：直接采用用户提供的 1.png（不重绘）

**源文件**：`E:\github\1.png`，1626×1641，四角 `#FFFBF5` 不透明。
用户明确要求「用这个图标，不要变」，因此不再使用矢量重绘方案。

**处理**：
- 右侧/底部补 `#FFFBF5` 成 1641×1641 正方形（不裁切原图）。
- 高质量双三次缩放到 mdpi 48 / hdpi 72 / xhdpi 96 / xxhdpi 144 / xxxhdpi 192，
  同时生成 `ic_launcher_round.png`。
- `AndroidManifest` 的 `icon`/`roundIcon` 指向 mipmap PNG。
- 删除 `mipmap-anydpi-v26|v33` 与 `ic_launcher_foreground/monochrome`，
  防止自适应层覆盖原图；通知小图标仍保留单色 `ic_notification.xml`。

**验证**：`aapt2 dump badging` 显示 application-icon-160/240/320/480/640
均为 PNG；`verify-release.ps1 -AllowSameVersion` 全部 PASS；基线更新到 10006。

---

## 38. 1.0.7 导航精简与「打卡内搜索」

**导航**：顶层 `navigationDestinations` 移除检索，仅保留
打卡 / 统计 / 问诗 / 已背会 / 设置（5 项，Compact 底部栏不再拥挤）；
默认目的地改为打卡。`Destination.Search` 的页面代码暂时保留但无入口，
便于后续复用；检索 ViewModel 继续负责索引准备与查询。

**打卡内搜索**：Idle 页新增搜索框与结果列表（标题/作者/诗句/拼音）。
选中结果后通过 `DailyActions.startWith(PoemDetail)` 直接进入背诵，
与随机抽诗共用同一套预生成、计时、解析与打卡逻辑。
搜索结果最多展示 8 条，超出提示缩小关键词；索引未就绪时仍可随机抽诗。

**状态栏遮挡**：`NavigationSuiteScaffold` 内容层增加 `statusBarsPadding()`，
边到边绘制时「每日打卡」标题与状态栏时间不再重叠。

**验证（模拟器）**：
- 任务栏仅 打卡/统计/问诗/已背会/设置，无检索；
- 「每日打卡」bounds y=95–202，位于状态栏下方；
- 打卡搜索 `libai` 返回 1179 首，选《九日龙山饮》后进入背诵页。

---

## 39. 1.0.8 作者检索下沉到 Rust

**问题**：打卡页只有关键词搜索，作者筛选没有独立入口；把作者名当普通关键词
会混入标题/正文同字结果，且作者候选来自 `list_authors` 后没有专用的作者检索。

**Rust**：
- `SearchEngine::search_author(author, page, page_size)` 只查
  `author`（中文 QueryParser）或 `author_pinyin` / `author_initials`
  （ASCII 前缀正则），不扫描正文。
- FFI 新增 `search_by_author`；Kotlin 绑定为 `searchByAuthor`。
- 单测 `author_filter_matches_name_and_pinyin`：中文「李白」与拼音「libai」均命中。

**Kotlin/UI**：
- `SearchViewModel` 增加 `authorFilter`；`selectAuthor` 走 Rust 作者检索，
  普通搜索会清空作者过滤；分页沿用当前过滤条件。
- 打卡页「按作者」弹窗：前缀输入 + 常用作者快捷项；
  选择后显示「作者：李白 · 共 N 首」，结果全部来自 Rust 作者过滤。
- 作者前缀候选仍由 Rust `list_authors` 提供。

**验证（模拟器）**：选李白返回 **1107 首**，日志
`author search author=李白 total=1107 first=九日龙山饮`；选择《九日龙山饮》进入背诵。

---

## 40. 1.0.9 「继续学习」回到搜索页 + 检索分页

**继续学习**：`DailyActions.next` 只把状态重置到 `Idle`（poem=null、lines 清空、
startedAt=0），**不再调用 pick()**。用户回到打卡首页，可自己搜索/按作者选诗，
或主动点「随机一首」；不会被动随机抽诗。

**检索分页**：打卡搜索列表改为展示当前页全部 hits（不再只取前 8），
底部在 `hits.size < total` 时显示「加载更多」，调用 Rust 的同一查询/作者过滤
追加下一页；移除「共 X 首，输入更精确关键词」提示。

**验证（模拟器）**：`libai` 首次 20 条，点「加载更多」后
`loadMore page=2 added=20 shown=40/1179`；完成一次打卡后点「继续学习」，
页面回到 Idle（有搜索框/随机一首），没有自动出现诗文。

---

## 41. 1.0.11 选诗可返回 + 解析与诗文同屏

**返回选诗**：`DailyActions` 增加 `backToPicker()`；在背诵页顶部提供「返回选诗」，
点击取消预生成 Job、清空 poem/lines、回到 Idle（保留搜索关键词和结果）。
不会写学习记录，也不算打卡。

**解析同屏**：取消「我背完了，看解析」这一步。选中/抽到诗后立即显示
诗文 + 逐句解析区域，解析随预生成流式填充（X/Y、进度条、占位「解析生成中…」），
用户可直接「学习完毕 / 学习完毕 · 已背会」；`Analyzing` 阶段保留但不再作为入口。

**验证（模拟器）**：随机抽《和安止登山》后同屏出现诗文、`逐句解析 · 2/2` 与
「返回选诗」；点击返回后回到 Idle（有「随机一首」与搜索框），无诗文、无打卡记录。

---

## 42. 1.0.11 README 与应用内 About

**README.md**：补齐产品定位、功能、架构图、目录、构建/测试/发布验收、
ModelScope 模型说明、隐私与权限、已知限制、文档索引、数据/字体/第三方许可、
版本与产物规则。明确 APK 在 `dist/` 且不入库。

**应用内 About**：新增应用图标、版本与包名；补充「你可以做什么」、权限说明、
数据/字体/推理/开源组件出处、备份说明；提供项目主页入口。
隐私口径与 README 一致：本地存储、仅模型下载联网、无广告/统计/GMS。

**验证**：`assembleDebug` / `assembleRelease` / `verify-release.ps1` 通过；
版本 1.0.11 / 10011。
