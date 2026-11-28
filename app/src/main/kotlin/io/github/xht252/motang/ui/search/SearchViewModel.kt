package io.github.xht252.motang.ui.search

import android.util.Log
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import io.github.xht252.motang.data.SearchHitUi
import io.github.xht252.motang.data.SearchRepository
import io.github.xht252.motang.data.SettingsRepository
import io.github.xht252.motang.data.toUi
import io.github.xht252.motang.core.MotangException
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

/** 索引准备阶段。 */
sealed interface IndexState {
    data object Preparing : IndexState
    data class Building(val message: String) : IndexState
    data class Ready(val poems: Int, val elapsedMs: Long) : IndexState
    data class Failed(val reason: String) : IndexState
}

data class SearchUiState(
    val index: IndexState = IndexState.Preparing,
    val query: String = "",
    val hits: List<SearchHitUi> = emptyList(),
    val total: Int = 0,
    val page: Int = 1,
    val loading: Boolean = false,
    /** 正在追加下一页（与首次检索区分，避免整列表闪烁）。 */
    val loadingMore: Boolean = false,
    val error: String? = null,
    val selected: PoemDetail? = null,
    /** 本次结果是否包含正文扫描匹配。 */
    val fromBodyScan: Boolean = false,
    /** 作者筛选候选（按前缀查询）。 */
    val authors: List<String> = emptyList(),
    val authorsLoading: Boolean = false,
    /** 最近检索词。 */
    val recent: List<String> = emptyList(),
    /** 非空表示当前结果是「按作者」过滤，而不是普通关键词检索。 */
    val authorFilter: String? = null,
)

data class PoemDetail(
    val poemId: String,
    val title: String,
    val author: String,
    val paragraphs: List<String>,
    val notes: String?,
)

/**
 * 检索页 ViewModel。
 *
 * 索引准备是一次性重活（解压 15MB + 建 5.7 万首索引），放在独立状态里，
 * 与检索状态解耦，避免 UI 在准备期间误发查询。
 */
class SearchViewModel(
    private val repository: SearchRepository,
    private val settings: SettingsRepository,
) : ViewModel() {

    private val _state = MutableStateFlow(SearchUiState())
    val state: StateFlow<SearchUiState> = _state.asStateFlow()

    /** 作者候选请求序号，用于丢弃过期响应。 */
    private var authorRequestId = 0

    init {
        prepareIndex()
        viewModelScope.launch {
            settings.recentQueries.collect { recent ->
                _state.update { it.copy(recent = recent) }
            }
        }
    }

    /** 按前缀加载作者候选（作者筛选 UI）。 */
    fun loadAuthors(prefix: String) {
        val request = ++authorRequestId
        viewModelScope.launch {
            _state.update { it.copy(authorsLoading = true) }
            runCatching { repository.listAuthors(prefix.trim(), limit = 50) }
                .onSuccess { authors ->
                    // 快速输入时只接受最后一次请求，避免旧结果覆盖新结果。
                    if (request == authorRequestId) {
                        _state.update { it.copy(authors = authors, authorsLoading = false) }
                    }
                }
                .onFailure {
                    if (request == authorRequestId) {
                        _state.update { it.copy(authors = emptyList(), authorsLoading = false) }
                    }
                }
        }
    }

    /** 选中作者：调用 Rust 的作者过滤，而不是把名字当普通关键词。 */
    fun selectAuthor(author: String) {
        val trimmed = author.trim()
        if (trimmed.isEmpty()) return
        _state.update { it.copy(query = trimmed, authorFilter = trimmed) }
        submitAuthorSearch(trimmed)
    }

    fun selectRecent(query: String) {
        _state.update { it.copy(query = query) }
        submitSearch()
    }

    private fun prepareIndex() {
        viewModelScope.launch {
            try {
                _state.update { it.copy(index = IndexState.Building("正在展开语料…")) }
                repository.ensureCorpus { message ->
                    _state.update { it.copy(index = IndexState.Building(message)) }
                }

                if (repository.hasIndex()) {
                    repository.openIndex()
                    _state.update {
                        it.copy(index = IndexState.Ready(poems = 0, elapsedMs = 0))
                    }
                } else {
                    _state.update {
                        it.copy(index = IndexState.Building("正在建立索引（首次启动约需数十秒）…"))
                    }
                    val stats = repository.buildIndex()
                    _state.update {
                        it.copy(
                            index = IndexState.Ready(
                                poems = stats.poems.toInt(),
                                elapsedMs = stats.elapsedMs.toLong(),
                            ),
                        )
                    }
                    // 设备侧证据：建索引条数与耗时，供 verify 脚本从 logcat 断言。
                    Log.i(TAG, "index built: poems=${stats.poems} elapsedMs=${stats.elapsedMs}")
                }
            } catch (error: MotangException) {
                _state.update { it.copy(index = IndexState.Failed(error.message ?: "索引失败")) }
            }
        }
    }

    fun onQueryChange(value: String) {
        // 手动改关键词后退出「按作者」模式，下次搜索走普通检索。
        _state.update { it.copy(query = value, authorFilter = null) }
    }

    fun submitSearch() {
        val current = _state.value
        if (current.index !is IndexState.Ready) return
        val query = current.query.trim()
        if (query.isEmpty()) {
            _state.update { it.copy(hits = emptyList(), total = 0, page = 1, error = null) }
            return
        }

        viewModelScope.launch {
            settings.addRecentQuery(query)
            _state.update {
                it.copy(loading = true, error = null, page = 1, authorFilter = null)
            }
            runCatching { repository.search(query, page = 1, pageSize = PAGE_SIZE) }
                .onSuccess { page ->
                    _state.update {
                        it.copy(
                            loading = false,
                            hits = page.hits.map { hit -> hit.toUi() },
                            total = page.total.toInt(),
                            fromBodyScan = page.fromBodyScan,
                        )
                    }
                    Log.i(
                        TAG,
                        "search query=$query total=${page.total} first=${page.hits.firstOrNull()?.title}",
                    )
                }
                .onFailure { error ->
                    _state.update {
                        it.copy(loading = false, error = error.message ?: "检索失败")
                    }
                }
        }
    }

    /** Rust 侧按作者过滤；与普通关键词检索分开，避免同字标题/正文混入。 */
    private fun submitAuthorSearch(author: String) {
        if (_state.value.index !is IndexState.Ready) return
        viewModelScope.launch {
            settings.addRecentQuery(author)
            _state.update {
                it.copy(
                    loading = true,
                    error = null,
                    page = 1,
                    authorFilter = author,
                    fromBodyScan = false,
                )
            }
            runCatching { repository.searchByAuthor(author, page = 1, pageSize = PAGE_SIZE) }
                .onSuccess { page ->
                    _state.update {
                        it.copy(
                            loading = false,
                            hits = page.hits.map { hit -> hit.toUi() },
                            total = page.total.toInt(),
                            authorFilter = author,
                            fromBodyScan = false,
                        )
                    }
                    Log.i(
                        TAG,
                        "author search author=$author total=${page.total} " +
                            "first=${page.hits.firstOrNull()?.title}",
                    )
                }
                .onFailure { error ->
                    _state.update {
                        it.copy(loading = false, error = error.message ?: "作者检索失败")
                    }
                }
        }
    }

    /** 加载下一页并追加到现有结果。 */
    fun loadMore() {
        val current = _state.value
        if (current.loading || current.loadingMore) return
        if (current.hits.size >= current.total) return
        val query = current.query.trim()
        if (query.isEmpty()) return
        val author = current.authorFilter

        viewModelScope.launch {
            _state.update { it.copy(loadingMore = true) }
            val nextPage = current.page + 1
            runCatching {
                if (author != null) {
                    repository.searchByAuthor(author, page = nextPage, pageSize = PAGE_SIZE)
                } else {
                    repository.search(query, page = nextPage, pageSize = PAGE_SIZE)
                }
            }
                .onSuccess { page ->
                    _state.update { state ->
                        state.copy(
                            loadingMore = false,
                            page = nextPage,
                            hits = (state.hits + page.hits.map { hit -> hit.toUi() })
                                .distinctBy { it.poemId },
                            total = page.total.toInt(),
                        )
                    }
                    Log.i(
                        TAG,
                        "loadMore page=$nextPage added=${page.hits.size} " +
                            "shown=${_state.value.hits.size}/${_state.value.total}",
                    )
                }
                .onFailure { error ->
                    _state.update {
                        it.copy(loadingMore = false, error = error.message ?: "加载失败")
                    }
                }
        }
    }

    fun openPoem(poemId: String) {
        viewModelScope.launch {
            runCatching { repository.getPoem(poemId) }
                .onSuccess { poem ->
                    if (poem == null) return@onSuccess
                    _state.update {
                        it.copy(
                            selected = PoemDetail(
                                poemId = poem.id,
                                title = poem.title,
                                author = poem.author,
                                paragraphs = poem.paragraphs,
                                notes = poem.notes,
                            ),
                        )
                    }
                }
                .onFailure { error ->
                    _state.update { it.copy(error = error.message ?: "打开失败") }
                }
        }
    }

    fun closePoem() {
        _state.update { it.copy(selected = null) }
    }

    companion object {
        private const val PAGE_SIZE = 20
        private const val TAG = "MotangM1"

        fun factory(
            repository: SearchRepository,
            settings: SettingsRepository,
        ): ViewModelProvider.Factory =
            object : ViewModelProvider.Factory {
                @Suppress("UNCHECKED_CAST")
                override fun <T : ViewModel> create(modelClass: Class<T>): T {
                    require(modelClass.isAssignableFrom(SearchViewModel::class.java)) {
                        "未知 ViewModel：$modelClass"
                    }
                    return SearchViewModel(repository, settings) as T
                }
            }
    }
}
