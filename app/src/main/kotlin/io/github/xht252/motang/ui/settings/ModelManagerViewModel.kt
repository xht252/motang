package io.github.xht252.motang.ui.settings

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import io.github.xht252.motang.MotangApplication
import io.github.xht252.motang.data.DeviceProfile
import io.github.xht252.motang.data.ModelDownloadNotifier
import io.github.xht252.motang.data.ModelEntry
import io.github.xht252.motang.data.ModelRepository
import io.github.xht252.motang.data.ModelTier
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
    /** 已应用手动覆盖后的档位。 */
    val profile: DeviceProfile? = null,
    /** 自动探测得到的档位（用于展示依据）。 */
    val detectedTier: ModelTier? = null,
    /** 用户手动覆盖；null 表示自动。 */
    val overrideTier: ModelTier? = null,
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
    private val appContext = application.applicationContext

    private val _state = MutableStateFlow(
        ModelManagerUi(modelDir = repository.modelsDir.absolutePath),
    )
    val state = _state.asStateFlow()

    init {
        refresh(detect = true)
    }

    fun refresh(detect: Boolean = false) {
        viewModelScope.launch {
            val detected = if (detect || _state.value.detectedTier == null) {
                runCatching { repository.detectProfile(settings) }.getOrNull()
            } else {
                _state.value.profile?.copy(tier = _state.value.detectedTier ?: ModelTier.Balanced)
            }
            val override = settings.tierOverrideNow()
            val effective = detected?.let { if (override != null) it.copy(tier = override) else it }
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
                    profile = effective,
                    detectedTier = detected?.tier,
                    overrideTier = override,
                    rows = rows,
                    activeId = activeEntry?.id,
                    activePath = repository.resolveActivePath(preferredId),
                    recommendedId = effective?.let(repository::recommend)?.id,
                    modelDir = repository.modelsDir.absolutePath,
                )
            }
        }
    }

    fun setTierOverride(tier: ModelTier?) {
        viewModelScope.launch {
            settings.setTierOverride(tier)
            refresh()
            _state.update {
                it.copy(message = if (tier == null) "档位已恢复自动探测" else "档位已手动设为${tier.label}")
            }
        }
    }

    fun download(entry: ModelEntry) {
        if (_state.value.rows.firstOrNull { it.entry.id == entry.id }?.downloading == true) return
        val profile = _state.value.profile
        if (profile != null && entry.minRamMb > profile.nominalRamMb) {
            _state.update {
                it.copy(
                    message = "该模型需要约 ${entry.minRamMb / 1024} GB 内存，" +
                        "本机约 ${profile.nominalRamMb / 1024} GB，已取消下载。",
                )
            }
            return
        }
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
                    ModelDownloadNotifier.progress(appContext, entry.displayName, downloaded, total)
                }
                // 用户主动下载的目标模型即当前模型：下载完成自动切换，无需再点“启用”。
                settings.setModelId(entry.id)
                ModelDownloadNotifier.done(appContext, entry.displayName)
                refresh()
                _state.update { it.copy(message = "已安装 ${entry.displayName}") }
            } catch (c: CancellationException) {
                throw c
            } catch (t: Throwable) {
                val reason = t.message ?: "下载失败"
                ModelDownloadNotifier.failed(appContext, entry.displayName, reason)
                _state.update { it.copy(message = reason) }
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
