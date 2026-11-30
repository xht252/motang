package io.github.xht252.motang.ui.checkin

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import io.github.xht252.motang.data.SearchRepository
import io.github.xht252.motang.data.StudyRepository
import io.github.xht252.motang.ui.search.PoemDetail
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch

/** 每日学习阶段。 */
enum class DailyPhase {
    /** 未开始：显示「开始今日背诵」。 */
    Idle,

    /** 背诵中：只显示诗文与出处。 */
    Reciting,

    /** 背诵完成：逐句解析。 */
    Analyzing,

    /** 今日已学完。 */
    Done,
}

/** 逐句解析条目。M5 前 note 为空，由 UI 显示占位。 */
data class LineAnalysis(val line: String, val note: String? = null)

data class DailyState(
    val phase: DailyPhase = DailyPhase.Idle,
    val poem: PoemDetail? = null,
    val lines: List<LineAnalysis> = emptyList(),
    val todayPoems: Int = 0,
    val todayMs: Long = 0,
    val loading: Boolean = false,
    val error: String? = null,
)

class DailyActions(
    private val draw: () -> Unit,
    private val reciteDone: () -> Unit,
    private val learnDone: (Boolean) -> Unit,
    private val next: () -> Unit,
    private val start: (PoemDetail) -> Unit = {},
    private val cancelSelection: () -> Unit = {},
) {
    fun draw() = draw.invoke()
    fun finishReciting() = reciteDone.invoke()
    fun finishLearning(mastered: Boolean) = learnDone.invoke(mastered)
    fun continueLearning() = next.invoke()

    /** 从检索引擎选择一首诗，直接进入背诵。 */
    fun startWith(poem: PoemDetail) = start.invoke(poem)

    /** 放弃当前选中的诗，回到选诗/搜索页。 */
    fun backToPicker() = cancelSelection.invoke()
}

/**
 * 每日打卡流程（对齐背单词类应用）。
 *
 * Idle → 抽诗 → Reciting →「我背完了」→ Analyzing（逐句解析）
 *      →「学习完毕」→ Done（今日打卡完成）
 * Done 可「继续学习」再来一首。
 *
 * 口径：只有走完 Analyzing 才打卡；中途退出不计。
 */
@Composable
fun rememberDailyStudy(
    search: SearchRepository,
    study: StudyRepository,
    onCheckIn: suspend () -> Unit,
    // 逐句解析：支持流式回调，每完成一句就刷新 UI。
    explainLines: suspend (
        title: String,
        author: String,
        lines: List<String>,
        onNotes: (List<String>) -> Unit,
    ) -> List<String>,
): Pair<DailyState, DailyActions> {
    val scope = rememberCoroutineScope()
    var state by remember { mutableStateOf(DailyState()) }
    var version by remember { mutableIntStateOf(0) }
    // 从抽到诗开始计时，学习完毕时写入 activeMs，统计页才会出现时长与打卡天数。
    var startedAt by remember { mutableLongStateOf(0L) }
    // 背诵期间就预生成解析：用户背完时往往已有若干句可用。
    var analysisJob by remember { mutableStateOf<Job?>(null) }
    var analysisPoemId by remember { mutableStateOf<String?>(null) }
    var analysisCompletedPoemId by remember { mutableStateOf<String?>(null) }

    LaunchedEffect(version) {
        state = state.copy(
            todayPoems = study.todayPoems(),
            todayMs = study.todayMs(),
        )
    }

    fun applyNotes(poemId: String, notes: List<String>) {
        // 背诵阶段也接收结果（预生成），但完成打卡后不再改状态。
        if (state.poem?.poemId != poemId || state.phase == DailyPhase.Done) return
        state = state.copy(
            lines = state.lines.mapIndexed { index, item ->
                item.copy(note = notes.getOrNull(index)?.takeIf { it.isNotBlank() })
            },
        )
    }

    fun startAnalysis(poem: PoemDetail) {
        if (analysisPoemId == poem.poemId &&
            (analysisJob?.isActive == true || analysisCompletedPoemId == poem.poemId)
        ) {
            return
        }
        analysisJob?.cancel()
        analysisPoemId = poem.poemId
        analysisJob = scope.launch {
            runCatching {
                explainLines(poem.title, poem.author, poem.paragraphs) { notes ->
                    applyNotes(poem.poemId, notes)
                }
            }.onSuccess { notes ->
                applyNotes(poem.poemId, notes)
                analysisCompletedPoemId = poem.poemId
            }
        }
    }

    fun pick() {
        scope.launch {
            state = state.copy(loading = true, error = null, phase = DailyPhase.Idle)
            runCatching { search.randomPoem() }
                .onSuccess { poem ->
                    if (poem != null) startedAt = System.currentTimeMillis()
                    state = if (poem == null) {
                        state.copy(loading = false, error = "抽诗失败：语料为空")
                    } else {
                        val detail = PoemDetail(
                            poemId = poem.id,
                            title = poem.title,
                            author = poem.author,
                            paragraphs = poem.paragraphs,
                            notes = poem.notes,
                        )
                        state.copy(
                            loading = false,
                            phase = DailyPhase.Reciting,
                            poem = detail,
                            lines = detail.paragraphs.map { LineAnalysis(it) },
                        )
                    }
                    // 一抽到诗就开始预生成；背诵时间与解析时间重叠。
                    state.poem?.let { startAnalysis(it) }
                }
                .onFailure { e ->
                    state = state.copy(loading = false, error = e.message ?: "抽诗失败")
                }
        }
    }

    val actions = DailyActions(
        draw = { pick() },
        reciteDone = {
            val poem = state.poem
            if (poem != null) {
                state = state.copy(phase = DailyPhase.Analyzing)
                // 预生成通常已在进行/完成；若无则此时补启。
                startAnalysis(poem)
            }
        },
        learnDone = { mastered ->
            val poem = state.poem
            if (poem != null) {
                analysisJob?.cancel()
                analysisJob = null
                scope.launch {
                    val now = System.currentTimeMillis()
                    val start = startedAt.takeIf { it > 0L } ?: now
                    // 上限 2 小时，避免用户中途离开把整晚都算成学习。
                    val activeMs = (now - start).coerceIn(1_000L, 2 * 60 * 60 * 1_000L)
                    study.record(
                        poemId = poem.poemId,
                        title = poem.title,
                        author = poem.author,
                        startedAt = start,
                        endedAt = now,
                        activeMs = activeMs,
                        mastered = mastered,
                    )
                    if (mastered) study.markMastered(poem.poemId)
                    onCheckIn()
                    version++
                    state = state.copy(phase = DailyPhase.Done)
                }
            }
        },
        next = {
            analysisJob?.cancel()
            analysisJob = null
            analysisPoemId = null
            analysisCompletedPoemId = null
            startedAt = 0L
            // 回到 Idle，让用户自己搜索/按作者选诗，不再自动随机抽一首。
            state = state.copy(
                phase = DailyPhase.Idle,
                poem = null,
                lines = emptyList(),
                error = null,
            )
        },
        start = { poem ->
            analysisJob?.cancel()
            analysisJob = null
            analysisPoemId = poem.poemId
            analysisCompletedPoemId = null
            startedAt = System.currentTimeMillis()
            state = state.copy(
                phase = DailyPhase.Reciting,
                poem = poem,
                lines = poem.paragraphs.map { LineAnalysis(it) },
                loading = false,
                error = null,
            )
            startAnalysis(poem)
        },
        cancelSelection = {
            analysisJob?.cancel()
            analysisJob = null
            analysisPoemId = null
            analysisCompletedPoemId = null
            startedAt = 0L
            state = state.copy(
                phase = DailyPhase.Idle,
                poem = null,
                lines = emptyList(),
                loading = false,
                error = null,
            )
        },
    )

    return state to actions
}
