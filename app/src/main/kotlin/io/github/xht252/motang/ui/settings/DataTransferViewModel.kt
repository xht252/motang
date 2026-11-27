package io.github.xht252.motang.ui.settings

import android.app.Application
import android.net.Uri
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import io.github.xht252.motang.data.MigrationRepository
import io.github.xht252.motang.data.MigrationResult
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter

data class DataTransferUi(
    val busy: Boolean = false,
    val message: String? = null,
    val isError: Boolean = false,
)

/**
 * 备份导出/导入。协程放在 ViewModel 里，SAF 返回后即使用户旋转屏幕也能继续。
 */
class DataTransferViewModel(application: Application) : AndroidViewModel(application) {

    private val repository = MigrationRepository(application)

    private val _state = MutableStateFlow(DataTransferUi())
    val state = _state.asStateFlow()

    fun export(uri: Uri) = run(prefix = "已导出") { repository.export(uri) }

    fun import(uri: Uri) = run(prefix = "已导入") { repository.import(uri) }

    fun clearMessage() {
        _state.update { it.copy(message = null, isError = false) }
    }

    private fun run(prefix: String, block: suspend () -> MigrationResult) {
        if (_state.value.busy) return
        viewModelScope.launch {
            _state.update { it.copy(busy = true, message = null, isError = false) }
            try {
                val result = block()
                _state.update {
                    it.copy(busy = false, message = describe(prefix, result), isError = false)
                }
            } catch (c: CancellationException) {
                throw c
            } catch (t: Throwable) {
                _state.update {
                    it.copy(busy = false, message = t.message ?: "操作失败", isError = true)
                }
            }
        }
    }

    private fun describe(prefix: String, result: MigrationResult): String {
        val time = Instant.ofEpochMilli(result.createdAt)
            .atZone(ZoneId.systemDefault())
            .format(DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm"))
        return "$prefix ${result.sessions} 条会话、${result.explanations} 条解析、" +
            "${result.preferences} 项设置（备份时间 $time，版本 ${result.appVersionName}）"
    }

    companion object {
        fun factory(application: Application): ViewModelProvider.Factory =
            object : ViewModelProvider.Factory {
                @Suppress("UNCHECKED_CAST")
                override fun <T : ViewModel> create(modelClass: Class<T>): T =
                    DataTransferViewModel(application) as T
            }
    }
}
