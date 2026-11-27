package io.github.xht252.motang.ui.about

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import io.github.xht252.motang.ui.theme.LocalInkTokens

/**
 * 关于与开源许可。
 *
 * 只列能够确认的许可与出处；模型权重各有发布页许可，App 不代为声明。
 */
@Composable
fun AboutPane(
    onBack: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val tokens = LocalInkTokens.current
    val context = LocalContext.current
    val version = rememberVersion(context)

    Column(
        modifier = modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 12.dp, vertical = 8.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        androidx.compose.foundation.layout.Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text("关于墨唐", style = MaterialTheme.typography.displaySmall, color = tokens.ink)
            androidx.compose.foundation.layout.Spacer(Modifier.weight(1f))
            TextButton(onClick = onBack) { Text("返回") }
        }
        Text(
            "版本 $version · 自签名直装，不上架应用商店。",
            style = MaterialTheme.typography.bodySmall,
            color = tokens.pencil,
        )

        HorizontalDivider(color = tokens.hairline)

        Section(
            title = "数据来源",
            body = "诗文语料来自 Poetry（chinese-poetry 数据集），MIT License，" +
                "Copyright 2018 Werner。数据为简体，不含注释、译文与赏析。",
        )

        Section(
            title = "字体",
            body = "霞鹜文楷（LXGW WenKai），SIL Open Font License 1.1。" +
                "未内置字体文件时回退系统衬线体。",
        )

        Section(
            title = "端侧推理",
            body = "llama.cpp（MIT License）+ uniffi 绑定；模型在设备本地运行，" +
                "不上传诗文或提问。模型从 ModelScope（魔搭）国内源下载，" +
                "遵循各模型发布页的许可。",
        )

        Section(
            title = "AI 生成内容",
            body = "解析与问诗结果由端侧小模型生成，可能存在错误或套话，" +
                "统一标注「AI 生成，仅供参考」；不确定处应显示「待考」。",
        )

        Section(
            title = "隐私",
            body = "学习记录、解析缓存与设置仅保存在本机。App 仅在你主动下载模型时" +
                "访问 ModelScope；不包含统计 SDK、广告 SDK 或 GMS 依赖。",
        )

        HorizontalDivider(color = tokens.hairline)
        Text(
            "应用内「导出备份」会打包学习记录与设置；模型文件体积较大，不参与备份。",
            style = MaterialTheme.typography.bodySmall,
            color = tokens.pencil,
        )
    }
}

@Composable
private fun Section(title: String, body: String) {
    val tokens = LocalInkTokens.current
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .widthIn(max = tokens.maxReadingWidth),
        verticalArrangement = Arrangement.spacedBy(2.dp),
    ) {
        Text(title, style = MaterialTheme.typography.titleMedium, color = tokens.ink)
        Text(body, style = MaterialTheme.typography.bodySmall, color = tokens.pencil)
    }
}

@Composable
private fun rememberVersion(context: android.content.Context): String = remember(context) {
    val info = runCatching {
        context.packageManager.getPackageInfo(context.packageName, 0)
    }.getOrNull()
    if (info == null) {
        "未知"
    } else {
        val code = if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.P) {
            info.longVersionCode
        } else {
            @Suppress("DEPRECATION")
            info.versionCode.toLong()
        }
        "${info.versionName ?: "?"} ($code)"
    }
}
