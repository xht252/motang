package io.github.xht252.motang.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.lifecycle.viewmodel.compose.viewModel
import io.github.xht252.motang.MotangApplication
import io.github.xht252.motang.data.FontScale
import io.github.xht252.motang.ui.search.IndexState
import io.github.xht252.motang.ui.search.SearchUiState
import io.github.xht252.motang.ui.search.SearchViewModel
import io.github.xht252.motang.ui.theme.MotangTheme
import kotlinx.coroutines.launch

/**
 * 应用根界面（M2）。
 *
 * 布局决策唯一依据 = 当前窗口宽度（[LocalConfiguration.screenWidthDp] → [WidthClass]），
 * 不看折叠状态、不看机型。
 */
@Composable
fun MotangApp(initialQuery: String? = null, initialDestination: String? = null) {
    val configuration = LocalConfiguration.current
    val widthDp = configuration.screenWidthDp
    val application = LocalContext.current.applicationContext as? MotangApplication

    if (application == null) {
        MotangTheme {
            InkBackground(modifier = Modifier.fillMaxSize()) {
                PlaceholderPane("墨唐", "预览模式：无 native 库")
            }
        }
        return
    }

    val viewModel: SearchViewModel = viewModel(
        factory = SearchViewModel.factory(application.repository, application.settings),
    )
    val state by viewModel.state.collectAsState()

    val fontScale by application.settings.fontScale.collectAsState(initial = FontScale.Normal)
    val reminder by application.settings.reminder.collectAsState(
        initial = io.github.xht252.motang.data.ReminderSettings(),
    )
    val streak by application.settings.streak.collectAsState(initial = 0)
    val lastCheckIn by application.settings.lastCheckIn.collectAsState(initial = null)
    val today = java.time.LocalDate.now().toString()


    val scope = rememberCoroutineScope()
    val context = LocalContext.current

    // ---- M4：会话计时与统计 ----
    val tracker = remember { io.github.xht252.motang.domain.SessionTracker() }
    val session by tracker.state.collectAsState()
    // 每秒刷新一次，仅用于显示；真实时长由 tracker 内部按 wall clock 计算。
    var tick by remember { mutableIntStateOf(0) }
    LaunchedEffect(session.running) {
        while (session.running) {
            kotlinx.coroutines.delay(1000)
            tick++
        }
    }
    val liveMs = remember(session, tick) { tracker.snapshotMs() }

    val study = remember(application) { io.github.xht252.motang.data.StudyRepository(context) }
    val exportPdf = io.github.xht252.motang.ui.checkin.rememberPdfExporter(study, streak)

    // ---- M5：端侧 LLM（独立进程 :llm） ----
    val llmClient = remember(application) { io.github.xht252.motang.llm.LlmClient(context) }
    androidx.compose.runtime.DisposableEffect(llmClient) {
        llmClient.bind()
        onDispose { llmClient.unbind() }
    }
    var aiText by remember { mutableStateOf("") }
    var aiBusy by remember { mutableStateOf(false) }
    val explanations = remember(application) {
        io.github.xht252.motang.data.ExplanationRepository(context)
    }
    // M6：激活模型由设置里的 model_id 决定，未设置时回退到任一已安装模型。
    val modelRepository = remember(application) {
        io.github.xht252.motang.data.ModelRepository(context)
    }
    val selectedModelId by application.settings.modelId.collectAsState(initial = null)
    val modelPath by produceState(initialValue = "", selectedModelId) {
        value = modelRepository.resolveActivePath(selectedModelId) ?: ""
    }
    // 缓存键随模型文件变化：换模型自动失效，避免读到上一个模型的解析。
    val activeModelId = remember(modelPath) {
        modelPath.substringAfterLast('/').removeSuffix(".gguf").ifBlank { MODEL_ID }
    }
    var statsVersion by remember { mutableIntStateOf(0) }
    val (daily, dailyActions) = io.github.xht252.motang.ui.checkin.rememberDailyStudy(
        search = application.repository,
        study = study,
        onCheckIn = {
            application.settings.checkInToday()
            // 打卡页记录后，统计页与「已背会」列表要立刻刷新。
            statsVersion++
        },
        explainLines = { title, author, poemLines, onNotes ->
            if (modelPath.isBlank()) {
                val notes = poemLines.map { "未安装端侧模型，请到「设置 → 模型管理」下载。" }
                onNotes(notes)
                notes
            } else {
                val key = "daily|$title|$author|${poemLines.firstOrNull().orEmpty()}"
                val cached = explanations.get(key, PROMPT_VER, activeModelId)
                if (cached != null) {
                    val notes = parseLineBlocks(cached, poemLines.size)
                    onNotes(notes)
                    notes
                } else {
                    // 小模型做整首结构化输出容易漏句/复读；改为逐句短请求：
                    // 每句生成完立刻回调，首句约 5~10 秒可见，且不会整页卡住。
                    llmClient.loadModel(modelPath, 4, 2048)
                    val notes = MutableList(poemLines.size) { "" }
                    poemLines.forEachIndexed { index, line ->
                        val raw = runCatching {
                            llmClient.generate(
                                prompt = buildSingleLinePrompt(title, author, poemLines, index),
                                maxTokens = 80,
                                temperature = 0.2f,
                            )
                        }.getOrDefault("")
                        notes[index] = cleanLineNote(raw, line)
                        onNotes(notes.toList())
                    }
                    val combined = notes.mapIndexed { index, note ->
                        "【S${index + 1}】$note"
                    }.joinToString("\n")
                    if (combined.isNotBlank()) {
                        explanations.put(key, PROMPT_VER, activeModelId, combined)
                    }
                    notes
                }
            }
        },
    )


    val masteredList = androidx.compose.runtime.produceState(
        emptyList<io.github.xht252.motang.data.StudySession>(),
        statsVersion,
    ) { value = study.masteredSessionsOnce() }.value
    val stats = androidx.compose.runtime.produceState(
        initialValue = io.github.xht252.motang.ui.stats.StatsUi(),
        statsVersion,
    ) {
        val week = study.last7Days()
        value = io.github.xht252.motang.ui.stats.StatsUi(
            week = week,
            totalMs = week.sumOf { it.activeMs },
            activeDays = week.count { it.activeMs > 0 },
            newPoems = week.sumOf { it.poems },
            month = study.monthDays(),
            authors = study.topAuthorsThisMonth(),
            mastered = study.masteredCount(),
        )
    }.value

    val recordFinished: suspend (io.github.xht252.motang.domain.FinishedSession) -> Unit = { done ->
        study.record(
            poemId = done.poemId,
            title = done.title,
            author = done.author,
            startedAt = done.startedAt,
            endedAt = done.endedAt,
            activeMs = done.activeMs,
            mastered = false,
            day = done.day,
        )
        // 有会话即视为当日打卡。
        application.settings.checkInToday()
        application.settings.clearOngoing()
        statsVersion++
    }

    // 启动时恢复上次未结算的会话：保留已累计时长，但保持暂停，由用户决定是否继续。
    LaunchedEffect(Unit) {
        application.settings.loadOngoing()?.let { left ->
            tracker.restore(left.poemId, left.title, left.author, left.activeMs)
            viewModel.openPoem(left.poemId)
        }
    }

    val onToggleSession: () -> Unit = {
        val current = tracker.state.value
        val selected = state.selected
        val finished = if (selected != null &&
            current.poemId != null &&
            current.poemId != selected.poemId
        ) {
            // 暂停着 A 却打开 B 点开始：先结算 A，再为 B 计时。
            tracker.switchTo(selected.poemId, selected.title, selected.author)
        } else {
            when {
                current.poemId == null -> selected?.let {
                    tracker.start(it.poemId, it.title, it.author)
                }
                current.running -> tracker.pause()
                else -> tracker.resume()
            }
            null
        }

        // 持久化未结算会话：进程被杀后下次启动可恢复。
        tracker.state.value.poemId?.let { id ->
            val s = tracker.state.value
            val snapshot = tracker.snapshotMs()
            scope.launch {
                finished?.let { recordFinished(it) }
                application.settings.saveOngoing(
                    io.github.xht252.motang.data.OngoingSession(
                        poemId = id,
                        title = s.title,
                        author = s.author,
                        activeMs = snapshot,
                        startedAt = System.currentTimeMillis() - snapshot,
                    ),
                )
            }
        }
    }

    val finishSession: () -> Unit = {
        tracker.finish()?.let { done ->
            scope.launch { recordFinished(done) }
        }
    }

    // 提醒设置变化即重排闹钟（精确优先，失败降级 WorkManager）。
    LaunchedEffect(reminder) {
        io.github.xht252.motang.reminder.ReminderScheduler.apply(
            context,
            reminder.enabled,
            reminder.hour,
            reminder.minute,
        )
    }

    AutoQuery(initialQuery, state, viewModel)

    MotangTheme(fontScale = fontScale.multiplier) {
        MotangScaffold(
            widthDp = widthDp,
            initialDestination = initialDestination,
            state = state,
            fontScale = fontScale,
            onFontScaleChange = { scale ->
                scope.launch { application.settings.setFontScale(scale) }
            },
            reminder = reminder,
            onReminderChange = { next ->
                scope.launch {
                    application.settings.setReminder(next)
                    // 开启时顺带申请通知权限（13+ 必需）。
                    if (next.enabled) ensureNotificationPermission(context)
                }
            },
            streak = streak,
            daily = daily,
            dailyActions = dailyActions,
            onExportPdf = exportPdf,
            mastered = masteredList,
            stats = stats,
            session = session.copy(activeMs = liveMs),
            onToggleSession = onToggleSession,
            onMarkMastered = {
                state.selected?.let { sel ->
                    scope.launch {
                        study.markMastered(sel.poemId)
                        statsVersion++
                    }
                }
            },
            onUnmarkMastered = { poemId ->
                scope.launch {
                    study.unmarkMastered(poemId)
                    statsVersion++
                }
            },
            onDeleteMastered = { id ->
                scope.launch {
                    study.deleteSession(id)
                    statsVersion++
                }
            },
            onFinishSession = finishSession,
            aiText = aiText,
            aiBusy = aiBusy,

            llmClient = llmClient,
            modelPath = modelPath,
            onExplain = {
                val sel = state.selected
                if (sel != null && !aiBusy) {
                    val targetId = sel.poemId
                    scope.launch {
                        if (modelPath.isBlank()) {
                            aiText = "尚未安装端侧模型，请到「设置 → 模型管理」下载后再试。"
                            return@launch
                        }
                        aiBusy = true
                        aiText = ""
                        // 1) 先查缓存：命中即 0 等待返回。
                        val cached = explanations.get(targetId, PROMPT_VER, activeModelId)
                        if (cached != null) {
                            if (state.selected?.poemId == targetId) aiText = cached
                            aiBusy = false
                            return@launch
                        }
                        val error = runCatching {
                            llmClient.loadModel(modelPath, 6, 2048)
                        }.getOrElse { it.message ?: "加载失败" }
                        val result = if (error.isNotEmpty()) {
                            "模型加载失败：$error"
                        } else {
                            runCatching {
                                llmClient.generateStream(
                                    prompt = buildMacroPrompt(sel.title, sel.author, sel.paragraphs),
                                    maxTokens = 640,
                                    temperature = 0.3f,
                                ) { delta ->
                                    // 流式追加：首个 token 即可见，避免 25s 空白。
                                    // 用户切到别的诗后不再污染新页面。
                                    if (state.selected?.poemId == targetId) aiText += delta
                                }
                            }.getOrElse { "生成失败：${it.message}" }
                        }
                        // 2) 成功后写缓存，二次进入零等待。
                        if (result.isNotBlank() &&
                            !result.startsWith("生成失败") &&
                            !result.startsWith("模型加载失败")
                        ) {
                            explanations.put(targetId, PROMPT_VER, activeModelId, result)
                        }
                        // 生成结束：仅在仍停留在同一首诗时一次性补齐（也覆盖无流式回调的情况）。
                        if (state.selected?.poemId == targetId) aiText = result
                        aiBusy = false
                    }
                }
            },
            onQueryChange = viewModel::onQueryChange,
            onSubmit = viewModel::submitSearch,
            onLoadMore = viewModel::loadMore,
            onLoadAuthors = viewModel::loadAuthors,
            onAuthorSelected = viewModel::selectAuthor,
            onUseRecent = viewModel::selectRecent,
            onOpenPoem = { poemId ->
                // 切换诗文时清掉上一首的 AI 结果，避免张冠李戴。
                if (state.selected?.poemId != poemId) {
                    aiText = ""
                }
                viewModel.openPoem(poemId)
            },
            onClosePoem = {
                finishSession()
                viewModel.closePoem()
            },
            onChoosePoem = { poemId ->
                scope.launch {
                    runCatching { application.repository.getPoem(poemId) }
                        .getOrNull()
                        ?.let { poem ->
                            dailyActions.startWith(
                                io.github.xht252.motang.ui.search.PoemDetail(
                                    poemId = poem.id,
                                    title = poem.title,
                                    author = poem.author,
                                    paragraphs = poem.paragraphs,
                                    notes = poem.notes,
                                ),
                            )
                        }
                }
            },
        )
    }
}

/**
 * 13+ 需要 POST_NOTIFICATIONS 才能显示提醒。
 *
 * 这里只做「检查 + 引导」，不强制申请：权限申请需要 Activity 上下文，
 * 实际弹窗由 MainActivity 在启动时统一处理，避免在 Composable 里持有 Activity。
 */
private fun ensureNotificationPermission(context: android.content.Context) {
    if (android.os.Build.VERSION.SDK_INT < android.os.Build.VERSION_CODES.TIRAMISU) return
    val granted = androidx.core.content.ContextCompat.checkSelfPermission(
        context,
        android.Manifest.permission.POST_NOTIFICATIONS,
    ) == android.content.pm.PackageManager.PERMISSION_GRANTED
    if (!granted) {
        android.util.Log.i("MotangReminder", "通知权限未授予，提醒可能不显示")
    }
}

/** 顶部/占位用的小块（也用于预览兜底）。 */
@Composable
internal fun PlaceholderPane(title: String, subtitle: String) {
    Column(
        modifier = Modifier
            .fillMaxSize()
            .padding(24.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Text(title, style = MaterialTheme.typography.headlineSmall)
        Text(
            subtitle,
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

@Composable
private fun AutoQuery(
    initialQuery: String?,
    state: SearchUiState,
    viewModel: SearchViewModel,
) {
    var autoRan by remember { mutableStateOf(false) }
    LaunchedEffect(state.index, initialQuery) {
        if (!autoRan && !initialQuery.isNullOrBlank() && state.index is IndexState.Ready) {
            autoRan = true
            viewModel.onQueryChange(initialQuery)
            viewModel.submitSearch()
        }
    }
}

@androidx.compose.ui.tooling.preview.Preview(name = "360dp", widthDp = 360, heightDp = 800)
@androidx.compose.ui.tooling.preview.Preview(name = "820dp", widthDp = 820, heightDp = 1180)
@androidx.compose.ui.tooling.preview.Preview(name = "940dp", widthDp = 940, heightDp = 860)
@Composable
private fun MotangAppPreview() {
    MotangTheme {
        MotangScaffold(
            widthDp = 940,
            state = SearchUiState(index = IndexState.Ready(853349, 6400)),
            fontScale = FontScale.Normal,
            onFontScaleChange = {},
            reminder = io.github.xht252.motang.data.ReminderSettings(),
            onReminderChange = {},
            streak = 0,
            daily = io.github.xht252.motang.ui.checkin.DailyState(),
            dailyActions = io.github.xht252.motang.ui.checkin.DailyActions({}, {}, {}, {}),
            onExportPdf = {},
            mastered = emptyList(),
            stats = io.github.xht252.motang.ui.stats.StatsUi(),
            session = io.github.xht252.motang.domain.SessionState(),
            onToggleSession = {},
            onMarkMastered = {},
            onFinishSession = {},
            aiText = "",
            aiBusy = false,
            onExplain = {},
            llmClient = io.github.xht252.motang.llm.LlmClient(
                androidx.compose.ui.platform.LocalContext.current,
            ),
            modelPath = "",
            onQueryChange = {},
            onSubmit = {},
            onOpenPoem = {},
            onClosePoem = {},
        )
    }
}
/** 构造逐句解析 prompt（v1）。 */
// ---------------------------------------------------------------------------
// Prompt（v4）
// ---------------------------------------------------------------------------
// 设计要点：
// - 「整篇」与「逐句」是两个独立任务，混在一起小模型会漏句、宏观微观互相挤占。
// - 不要求翻译：解析的是诗句的表达与结构，不是白话对译。
// - 抑制编造：明确要求「待考/不确定」，并以原文为证据。

/** 整篇宏观分析（详情页）。 */
private fun buildMacroPrompt(title: String, author: String, lines: List<String>): String =
    buildString {
        append("请对下面这首诗做整篇详细分析。不要逐句翻译。\n")
        append("诗题：").append(title).append('\n')
        append("作者：").append(author).append('\n')
        append("诗歌全文：\n").append(lines.joinToString("\n")).append('\n')
        append(
            """
            严格按以下结构输出，不要增删章节：
            1. 基本信息与体裁判断（句数、字数、押韵、对仗等形式证据；不足则写不确定）
            2. 全篇结构层次（按起承转合或联划分；每层写包含句子、层意、作用）
            3. 意象与意境（3~6 个核心意象，各引用原文，并说明共同营造的意境）
            4. 情感脉络（起点→转折→落点，说明文本如何推出情感）
            5. 艺术手法（至少 3 条，每条：手法名称／原文例证／表达效果）
            6. 语言风格（3~5 个关键词，各附一句原文证据）
            7. 主旨与深层意蕴（先一句主旨，再展开 3~5 句）
            8. 待考与不确定点（没有则写「无明显待考点」）
            9. 一句话总评（不超过 40 字）

            要求：仅依据给定原文与可靠文学常识；不得编造作者生平、创作年代、典故出处；
            每条观点尽量引用原文词句作证据；不确定处标注「待考」。
            """.trimIndent(),
        )
    }

/** 逐句微观分析（每日打卡）。 */
/**
 * 单句解析 prompt。
 *
 * 小模型对「解释/格式」类指令容易复读原句；用两个 few-shot 示例把任务
 * 收敛成「一句现代汉语 + 一个关键词」。
 */
private fun buildSingleLinePrompt(
    title: String,
    author: String,
    lines: List<String>,
    index: Int,
): String = buildString {
    append("把唐诗句子翻译成通顺的现代汉语，并指出一个关键词。不要复述原句。\n")
    append("例1：句：床前明月光\n答：明亮的月光洒在床前。「明月光」指皎洁的月光。\n")
    append("例2：句：疑是地上霜\n答：好像地上铺了一层白霜。「疑是」表示仿佛、好像。\n")
    append("诗：").append(title).append("（").append(author).append("）\n")
    append("句：").append(lines[index]).append('\n')
    append("答：")
}

/** 清理小模型常见的退化输出：提示词回显、标记前缀、连续重复短语。 */
private fun cleanLineNote(raw: String, originalLine: String): String {
    var text = raw.trim()
        .replace(Regex("^【S?\\d+】"), "")
        .replace(Regex("^(答|关键词|句意|画面/手法)[:：]"), "")
        .replace(Regex("^本句（第\\s*\\d+\\s*句）[:：]"), "")
        .replace(Regex("^句[:：]"), "")
        .trim()
    // 模型把原句复读出来时，去掉重复部分。
    if (text.startsWith(originalLine)) {
        text = text.removePrefix(originalLine).trimStart(' ', '：', ':', '，', ',')
    }
    text = text.replace(Regex("(画面/手法[:：]){2,}"), "画面/手法：")
    // 简单折叠：同一短语连续重复 3 次以上只保留一次。
    text = text.replace(Regex("(.{2,12}?)\\1{2,}"), "\$1")
    text = text.take(180).trim()
    return if (text.length < 4) "（模型未给出解析，可换更大的模型重试）" else text
}

/**
 * 解析「【S1】… 【S2】…」形式的逐句输出。
 *
 * 每块的正文（去掉标题行）合并为该句的解析文本。
 */
private fun parseLineBlocks(text: String, count: Int): List<String> {
    val out = MutableList(count) { "" }
    if (text.isBlank()) return out

    val marker = Regex("""【S(\d+)】""")
    val matches = marker.findAll(text).toList()
    if (matches.isEmpty()) {
        // 退化：按行均分，保证不漏展示
        val parts = text.lines().filter { it.isNotBlank() }
        for (i in 0 until count) if (i < parts.size) out[i] = parts[i].trim()
        return out
    }

    matches.forEachIndexed { i, m ->
        val index = m.groupValues[1].toIntOrNull()?.minus(1) ?: return@forEachIndexed
        val start = m.range.last + 1
        val end = if (i + 1 < matches.size) matches[i + 1].range.first else text.length
        val block = text.substring(start, end)
            .lines()
            .filter { it.isNotBlank() }
            .joinToString(" ") { it.trim() }
            .trim()
        if (index in 0 until count) out[index] = block
    }
    return out
}
/** prompt 版本：改 Prompt 结构时自增，缓存自动失效。 */
private const val PROMPT_VER = 7

/** 模型标识：换模型时修改，缓存自动失效。 */
private const val MODEL_ID = "minicpm5-2b-q4km"
