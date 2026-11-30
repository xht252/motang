package io.github.xht252.motang.ui.about

import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.unit.dp
import io.github.xht252.motang.R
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
    val uriHandler = LocalUriHandler.current

    Column(
        modifier = modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 12.dp, vertical = 8.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Image(
                painter = painterResource(R.mipmap.ic_launcher),
                contentDescription = "墨唐图标",
                modifier = Modifier
                    .size(56.dp)
                    .clip(RoundedCornerShape(14.dp)),
            )
            Spacer(Modifier.width(10.dp))
            Column(modifier = Modifier.weight(1f)) {
                Text("墨唐", style = MaterialTheme.typography.headlineMedium, color = tokens.ink)
                Text(
                    "离线唐诗背诵 · 端侧 AI 解析",
                    style = MaterialTheme.typography.bodySmall,
                    color = tokens.pencil,
                )
                Text(
                    "版本 $version · ${context.packageName}",
                    style = MaterialTheme.typography.labelSmall,
                    color = tokens.pencil,
                )
            }
            TextButton(onClick = onBack) { Text("返回") }
        }

        HorizontalDivider(color = tokens.hairline)

        Section(
            title = "关于墨唐",
            body = "每天一首唐诗：先读、再背，最后用端侧 AI 把每一句讲清楚。" +
                "诗文、提问、学习记录都在本机处理，不登录、不上传。",
        )

        Section(
            title = "你可以做什么",
            body = "· 随机抽诗，或按标题 / 作者 / 诗句 / 拼音搜索\n" +
                "· 选中后诗文与逐句解析同屏；选错可「返回选诗」\n" +
                "· 背完打卡，自动更新统计与「已背会」\n" +
                "· 「问诗」保留历史会话，可折叠查看思考过程\n" +
                "· 导出 / 导入学习数据；模型文件不参与备份",
        )

        Section(
            title = "数据来源",
            body = "诗文来自 chinese-poetry 数据集（MIT License，Copyright 2018 Werner）。" +
                "当前为简体语料，不含注释、译文与赏析。内置 85 万余首唐诗。",
        )

        Section(
            title = "字体与图标",
            body = "字体为霞鹜文楷（LXGW WenKai，SIL Open Font License 1.1），" +
                "按语料与界面字符做了子集化；应用图标使用项目指定的 1.png。",
        )

        Section(
            title = "端侧推理与隐私",
            body = "llama.cpp（MIT License）+ uniffi 绑定；模型在设备本地运行，" +
                "不上传诗文或提问。仅在你主动下载模型时访问 ModelScope（魔搭）。" +
                "不含统计 SDK、广告 SDK 或 GMS 依赖。",
        )

        Section(
            title = "权限说明",
            body = "通知：每日提醒；精确闹钟：按时提醒，失败时降级 WorkManager；" +
                "网络：仅模型下载。导出 / 导入使用系统文件选择器，不申请存储权限。",
        )

        Section(
            title = "AI 生成内容",
            body = "逐句解析与问诗由端侧小模型生成，可能存在错误、套话或漏句，" +
                "统一标注「AI 生成，仅供参考」；不确定处应显示「待考」。" +
                "预置人工注释（如有）优先于生成结果。",
        )

        Section(
            title = "开源与出处",
            body = "· llama.cpp（MIT）\n" +
                "· Tantivy（MIT）\n" +
                "· jieba-rs\n" +
                "· uniffi\n" +
                "· 霞鹜文楷（OFL 1.1）\n" +
                "· chinese-poetry（MIT）\n" +
                "模型权重遵循各发布页许可，应用不重新分发。",
        )

        Section(
            title = "备份",
            body = "「导出备份」打包学习记录、解析缓存与设置（zip + SHA-256 清单）；" +
                "导入前先校验再事务恢复。模型体积较大，不包含在备份内。",
        )

        HorizontalDivider(color = tokens.hairline)

        Row(
            modifier = Modifier
                .fillMaxWidth()
                .widthIn(max = tokens.maxReadingWidth),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            TextButton(
                onClick = {
                    runCatching {
                        uriHandler.openUri("https://github.com/xht252/motang")
                    }
                },
            ) { Text("项目主页") }
            Spacer(Modifier.weight(1f))
            Text(
                "自签名直装 · 不上架应用商店",
                style = MaterialTheme.typography.labelSmall,
                color = tokens.pencil,
            )
        }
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
