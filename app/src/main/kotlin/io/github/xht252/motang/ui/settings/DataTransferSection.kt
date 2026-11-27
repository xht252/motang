package io.github.xht252.motang.ui.settings

import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.lifecycle.viewmodel.compose.viewModel
import io.github.xht252.motang.MotangApplication
import io.github.xht252.motang.ui.theme.LocalInkTokens
import java.time.LocalDate

/**
 * 设置页内的「导出备份 / 导入备份」区块。
 *
 * 通过 SAF 读写，不需要存储权限；模型文件不打包。
 * 预览等没有 [MotangApplication] 的场景直接不渲染，避免创建真实仓库。
 */
@Composable
fun DataTransferSection(modifier: Modifier = Modifier) {
    val context = LocalContext.current
    val app = context.applicationContext as? MotangApplication ?: return
    val vm: DataTransferViewModel = viewModel(factory = DataTransferViewModel.factory(app))
    val ui by vm.state.collectAsState()

    var pendingImport by rememberSaveable { mutableStateOf<Uri?>(null) }

    val exportLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.CreateDocument("application/zip"),
    ) { uri ->
        if (uri != null) vm.export(uri)
    }
    val importLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.OpenDocument(),
    ) { uri ->
        if (uri != null) pendingImport = uri
    }

    val tokens = LocalInkTokens.current

    Column(
        modifier = modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Text("数据迁移", style = MaterialTheme.typography.titleMedium, color = tokens.ink)
        Text(
            "备份学习记录、解析缓存与设置；模型文件不在备份内。",
            style = MaterialTheme.typography.bodySmall,
            color = tokens.pencil,
        )

        Row(
            horizontalArrangement = Arrangement.spacedBy(12.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Button(
                onClick = {
                    vm.clearMessage()
                    exportLauncher.launch("motang-backup-${LocalDate.now()}.zip")
                },
                enabled = !ui.busy,
            ) { Text("导出备份") }

            OutlinedButton(
                onClick = {
                    vm.clearMessage()
                    importLauncher.launch(arrayOf("application/zip", "application/octet-stream"))
                },
                enabled = !ui.busy,
            ) { Text("导入备份") }
        }

        if (ui.busy) {
            LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
            Text("处理中…", style = MaterialTheme.typography.bodySmall, color = tokens.pencil)
        }

        ui.message?.let { message ->
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    text = message,
                    style = MaterialTheme.typography.bodySmall,
                    color = if (ui.isError) MaterialTheme.colorScheme.error else tokens.seal,
                    modifier = Modifier.weight(1f),
                )
                TextButton(onClick = vm::clearMessage) { Text("知道了") }
            }
        }
    }

    pendingImport?.let { uri ->
        AlertDialog(
            onDismissRequest = { pendingImport = null },
            title = { Text("覆盖导入？") },
            text = {
                Text(
                    "导入会清空当前的学习记录、解析缓存与相关设置，然后写入备份内容。" +
                        "模型文件不受影响。此操作不可撤销。",
                )
            },
            confirmButton = {
                TextButton(onClick = {
                    pendingImport = null
                    vm.import(uri)
                }) { Text("覆盖导入") }
            },
            dismissButton = {
                TextButton(onClick = { pendingImport = null }) { Text("取消") }
            },
        )
    }
}
