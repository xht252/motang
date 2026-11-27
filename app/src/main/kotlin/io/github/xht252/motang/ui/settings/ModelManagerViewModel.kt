package io.github.xht252.motang.ui.settings

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import io.github.xht252.motang.MotangApplication
import io.github.xht252.motang.data.DeviceProfile
import io.github.xht252.motang.data.ModelEntry
import io.github.xht252.motang.data.ModelRepository
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

data class ModelRowState(
    val entry: ModelEntry,
    val installed: Boolean,
    val active: Boolean,
    val downloading: Boolean = false,
    val downloadedBytes: Long = 0,
    val totalBytes: Long = 0,
) {
    val progress: Float? get() =
        if (totalBytes > 0) (downloadedBytes.toFloat() / totalBytes).coerceIn(0f, 1f) else null
}

data class ModelManagerUi(
    val profile: DeviceProfile? = null,
    val rows: List<ModelRowState> = emptyList(),
    val activeId: String? = null,
    val activePath: String? = null,
    val recommendedId: String? = null,
    val modelDir: String = "",
    val busy: Boolean = false,
    val message: String? = null,
)

/**
 * 模型管理状态机。
 *
 * 下载放在 ViewModel 的协程里：离开设置页再回来不会中断/丢进度。
 */
class ModelManagerViewModel(application: Application) : AndroidViewModel(application) {

    private val repository = ModelRepository(application)
    private val settings = (application as MotangApplication).settings

    private val _state = MutableStateFlow(
        ModelManagerUi(modelDir = repository.modelsDir.absolutePath),
    )
    val state = _state.asStateFlow()

    init {
        refresh(detect = true)
    }

    fun refresh(detect: Boolean = false) {
        viewModelScope.launch {
            val profile = if (detect || _state.value.profile == null) {
                runCatching { repository.detectProfile(settings) }.getOrNull()
            } else {
                _state.value.profile
            }
            val preferredId = settings.modelIdNow()
            val activeEntry = repository.activeEntry(preferredId)
            val previous = _state.value
            val rows = repository.catalog.entries.map { entry ->
                val installed = repository.isInstalled(entry)
                val old = previous.rows.firstOrNull { it.entry.id == entry.id }
                ModelRowState(
                    entry = entry,
                    installed = installed,
                    active = installed && activeEntry?.id == entry.id,
                    downloading = old?.downloading == true,
                    downloadedBytes = old?.downloadedBytes ?: 0,
                    totalBytes = old?.totalBytes ?: 0,
                )
            }
            _state.update {
                it.copy(
                    profile = profile,
                    rows = rows,
                    activeId = activeEntry?.id,
                    activePath = repository.resolveActivePath(preferredId),
                    recommendedId = profile?.let(repository::recommend)?.id,
                    modelDir = repository.modelsDir.absolutePath,
                )
            }
        }
    }

    fun download(entry: ModelEntry) {
        if (_state.value.rows.firstOrNull { it.entry.id == entry.id }?.downloading == true) return
        viewModelScope.launch {
            _state.update { ui ->
                ui.copy(
                    busy = true,
                    message = "开始下载 ${entry.displayName}",
                    rows = ui.rows.map {
                        if (it.entry.id == entry.id) {
                            it.copy(downloading = true, downloadedBytes = 0, totalBytes = entry.sizeBytes)
                        } else {
                            it
                        }
                    },
                )
            }
            try {
                repository.download(entry) { downloaded, total ->
                    _state.update { ui ->
                        ui.copy(
                            rows = ui.rows.map {
                                if (it.entry.id == entry.id) {
                                    it.copy(
                                        downloadedBytes = downloaded,
                                        totalBytes = if (total > 0) total else it.totalBytes,
                                    )
                                } else {
                                    it
                                }
                            },
                        )
                    }
                }
                // 没有激活模型时，下载完成即启用，减少一步操作。
                if (repository.activeEntry(settings.modelIdNow()) == null) {
                    settings.setModelId(entry.id)
                }
                refresh()
                _state.update { it.copy(message = "已安装 ${entry.displayName}") }
            } catch (c: CancellationException) {
                throw c
            } catch (t: Throwable) {
                _state.update { it.copy(message = t.message ?: "下载失败") }
            } finally {
                _state.update { ui ->
                    ui.copy(
                        busy = false,
                        rows = ui.rows.map {
                            if (it.entry.id == entry.id) it.copy(downloading = false) else it
                        },
                    )
                }
            }
        }
    }

    fun activate(entry: ModelEntry) {
        viewModelScope.launch {
            settings.setModelId(entry.id)
            refresh()
            _state.update { it.copy(message = "已切换到 ${entry.displayName}") }
        }
    }

    fun delete(entry: ModelEntry) {
        viewModelScope.launch {
            val wasActive = repository.activeEntry(settings.modelIdNow())?.id == entry.id
            val ok = repository.delete(entry)
            if (wasActive) settings.setModelId(null)
            refresh()
            _state.update {
                it.copy(message = if (ok) "已删除 ${entry.displayName}" else "删除失败")
            }
        }
    }

    fun clearMessage() {
        _state.update { it.copy(message = null) }
    }

    companion object {
        fun factory(application: Application): ViewModelProvider.Factory =
            object : ViewModelProvider.Factory {
                @Suppress("UNCHECKED_CAST")
                override fun <T : ViewModel> create(modelClass: Class<T>): T =
                    ModelManagerViewModel(application) as T
            }
    }
}
