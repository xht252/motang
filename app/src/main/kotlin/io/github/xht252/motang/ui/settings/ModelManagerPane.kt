package io.github.xht252.motang.ui.settings

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import io.github.xht252.motang.data.DeviceProfile
import io.github.xht252.motang.data.ModelEntry
import io.github.xht252.motang.data.ModelTier
import io.github.xht252.motang.ui.InkBackground
import io.github.xht252.motang.ui.theme.LocalInkTokens
import io.github.xht252.motang.ui.theme.MotangTheme

/**
 * 模型管理页。
 *
 * 只展示目录里的模型；下载/删除/激活全部走 [ModelManagerViewModel]。
 * 文案明确「模型不参与备份」，避免用户误以为换机能带走。
 */
@Composable
fun ModelManagerPane(
    ui: ModelManagerUi,
    onRefresh: () -> Unit,
    onDownload: (ModelEntry) -> Unit,
    onActivate: (ModelEntry) -> Unit,
    onDelete: (ModelEntry) -> Unit,
    onTierOverride: (ModelTier?) -> Unit,
    onClearMessage: () -> Unit,
    onBack: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val tokens = LocalInkTokens.current

    Column(
        modifier = modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 12.dp, vertical = 8.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text("模型管理", style = MaterialTheme.typography.displaySmall, color = tokens.ink)
            androidx.compose.foundation.layout.Spacer(Modifier.weight(1f))
            TextButton(onClick = onBack) { Text("返回") }
        }

        DeviceSummary(
            profile = ui.profile,
            detectedTier = ui.detectedTier,
        )
        TierOverrideRow(
            detectedTier = ui.detectedTier,
            overrideTier = ui.overrideTier,
            onSelect = onTierOverride,
        )

        if (ui.activePath.isNullOrBlank()) {
            Text(
                "尚未安装可用模型：解析与问诗功能不可用。",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.error,
            )
        } else {
            Text(
                "当前模型：${ui.activePath}",
                style = MaterialTheme.typography.bodySmall,
                color = tokens.pencil,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
        }

        ui.message?.let { message ->
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    text = message,
                    style = MaterialTheme.typography.bodySmall,
                    color = tokens.seal,
                    modifier = Modifier.weight(1f),
                )
                TextButton(onClick = onClearMessage) { Text("知道了") }
            }
        }

        if (ui.profile != null) {
            val recommended = ui.rows.firstOrNull { it.entry.id == ui.recommendedId }
            if (recommended != null) {
                Text(
                    "为当前设备推荐：${recommended.entry.displayName}",
                    style = MaterialTheme.typography.bodySmall,
                    color = tokens.pencil,
                )
            }
        }

        HorizontalDivider(color = tokens.hairline)

        ui.rows.forEach { row ->
            ModelCard(
                row = row,
                recommended = row.entry.id == ui.recommendedId,
                tooBig = ui.profile?.let { row.entry.minRamMb > it.nominalRamMb } == true,
                busy = ui.busy,
                onDownload = { onDownload(row.entry) },
                onActivate = { onActivate(row.entry) },
                onDelete = { onDelete(row.entry) },
            )
            HorizontalDivider(color = tokens.hairline)
        }

        Text(
            "模型从 ModelScope（魔搭）国内源下载；完成后自动启用，无需手动配置路径。",
            style = MaterialTheme.typography.bodySmall,
            color = tokens.pencil,
        )
        Text(
            "模型目录：${ui.modelDir}",
            style = MaterialTheme.typography.labelSmall,
            color = tokens.pencil,
            maxLines = 3,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

@Composable
private fun DeviceSummary(profile: DeviceProfile?, detectedTier: ModelTier?) {
    val tokens = LocalInkTokens.current
    if (profile == null) {
        Text("正在探测设备档位…", style = MaterialTheme.typography.bodySmall, color = tokens.pencil)
        return
    }
    Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
        Text(
            "设备档位：${profile.tier.label}",
            style = MaterialTheme.typography.titleMedium,
            color = tokens.ink,
        )
        Text(
            "自动探测：${detectedTier?.label ?: "…"} · 内存 ${profile.totalRamMb / 1024} GB · " +
                "微基准 ${profile.benchmarkMs} ms" + if (profile.emulator) " · 模拟器" else "",
            style = MaterialTheme.typography.bodySmall,
            color = tokens.pencil,
        )
        Text(
            "SoC：${profile.socModel}（仅记录，不参与机型白名单）",
            style = MaterialTheme.typography.labelSmall,
            color = tokens.pencil,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

@Composable
private fun TierOverrideRow(
    detectedTier: ModelTier?,
    overrideTier: ModelTier?,
    onSelect: (ModelTier?) -> Unit,
) {
    val tokens = LocalInkTokens.current
    Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
        Text(
            "档位选择",
            style = MaterialTheme.typography.labelMedium,
            color = tokens.pencil,
        )
        Row(
            modifier = Modifier.horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            FilterChip(
                selected = overrideTier == null,
                onClick = { onSelect(null) },
                label = { Text("自动（${detectedTier?.label ?: "探测中"}）") },
            )
            ModelTier.entries.forEach { tier ->
                FilterChip(
                    selected = overrideTier == tier,
                    onClick = { onSelect(tier) },
                    label = { Text(tier.label) },
                )
            }
        }
    }
}

@Composable
private fun ModelCard(
    row: ModelRowState,
    recommended: Boolean,
    tooBig: Boolean,
    busy: Boolean,
    onDownload: () -> Unit,
    onActivate: () -> Unit,
    onDelete: () -> Unit,
) {
    val tokens = LocalInkTokens.current
    val entry = row.entry

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .widthIn(max = tokens.maxReadingWidth)
            .padding(vertical = 6.dp),
        verticalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(
                text = entry.displayName,
                style = MaterialTheme.typography.titleMedium,
                color = tokens.ink,
                modifier = Modifier.weight(1f),
            )
            if (row.active) {
                Text("使用中", style = MaterialTheme.typography.labelMedium, color = tokens.seal)
            } else if (recommended) {
                Text("推荐", style = MaterialTheme.typography.labelMedium, color = tokens.pencil)
            }
        }

        val spec = listOf(entry.family, entry.params, entry.quant)
            .filter { it.isNotBlank() }
            .joinToString(" · ")
        if (spec.isNotBlank()) {
            Text(
                text = spec,
                style = MaterialTheme.typography.labelMedium,
                color = tokens.pencil,
            )
        }
        Text(
            "要求 ${entry.tier.label}档 · 最低内存 ${entry.minRamMb / 1024} GB · " +
                "${formatSize(entry.sizeBytes)} · ModelScope",
            style = MaterialTheme.typography.bodySmall,
            color = if (tooBig) MaterialTheme.colorScheme.error else tokens.pencil,
        )
        if (entry.note.isNotBlank()) {
            Text(entry.note, style = MaterialTheme.typography.bodySmall, color = tokens.pencil)
        }

        if (row.downloading) {
            val progress = row.progress
            if (progress != null) {
                LinearProgressIndicator(
                    progress = { progress },
                    modifier = Modifier.fillMaxWidth(),
                )
                Text(
                    "${(progress * 100).toInt()}% · ${formatSize(row.downloadedBytes)} / ${formatSize(row.totalBytes)}",
                    style = MaterialTheme.typography.labelSmall,
                    color = tokens.pencil,
                )
            } else {
                LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
                Text(
                    "已下载 ${formatSize(row.downloadedBytes)}",
                    style = MaterialTheme.typography.labelSmall,
                    color = tokens.pencil,
                )
            }
        } else {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                when {
                    row.installed && row.active -> {
                        OutlinedButton(onClick = onDelete, enabled = !busy) { Text("删除") }
                    }
                    row.installed -> {
                        Button(onClick = onActivate, enabled = !busy) { Text("启用") }
                        OutlinedButton(onClick = onDelete, enabled = !busy) { Text("删除") }
                    }
                    entry.downloadUrl.isNotBlank() -> {
                        Button(onClick = onDownload, enabled = !busy && !tooBig) {
                            Text(if (tooBig) "内存不足" else "下载")
                        }
                    }
                    else -> {
                        Text(
                            "未配置下载地址，请手动放入模型目录。",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.error,
                        )
                    }
                }
            }
        }
    }
}

private fun formatSize(bytes: Long): String = when {
    bytes <= 0 -> "大小未知"
    bytes >= 1L shl 30 -> "%.1f GB".format(bytes / 1073741824.0)
    else -> "%d MB".format(bytes / 1048576)
}

@Preview(name = "模型管理-360dp", widthDp = 360, heightDp = 900)
@Composable
private fun ModelManagerPanePreview() {
    val entry = ModelEntry(
        id = "qwen2.5-1.5b-instruct-q4km",
        displayName = "Qwen2.5-1.5B Instruct（Q4_K_M）",
        family = "Qwen2.5",
        params = "1.5B",
        quant = "Q4_K_M",
        fileName = "qwen2.5-1.5b-instruct-q4_k_m.gguf",
        repo = "Qwen/Qwen2.5-1.5B-Instruct-GGUF",
        downloadUrl = "https://modelscope.cn/models/Qwen/Qwen2.5-1.5B-Instruct-GGUF/resolve/master/qwen2.5-1.5b-instruct-q4_k_m.gguf",
        sizeBytes = 1117320736,
        sha256 = "",
        minRamMb = 4096,
        tier = ModelTier.Balanced,
        legacy = false,
        note = "T1 主用模型。",
    )
    MotangTheme {
        InkBackground(modifier = Modifier.fillMaxSize()) {
            ModelManagerPane(
                ui = ModelManagerUi(
                    profile = DeviceProfile(8192, "SM8550", 320, ModelTier.Full, false),
                    rows = listOf(ModelRowState(entry, installed = false, active = false)),
                    recommendedId = entry.id,
                    modelDir = "/storage/emulated/0/Android/data/.../models",
                ),
                onRefresh = {},
                onDownload = {},
                onActivate = {},
                onDelete = {},
                onTierOverride = {},
                onClearMessage = {},
                onBack = {},
            )
        }
    }
}
