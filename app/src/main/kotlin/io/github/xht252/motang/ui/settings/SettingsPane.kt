package io.github.xht252.motang.ui.settings

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.verticalScroll
import android.Manifest
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.provider.Settings
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Switch
import androidx.compose.material3.TextButton
import androidx.compose.material3.Text
import androidx.compose.material3.TimePicker
import androidx.compose.material3.rememberTimePickerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.tooling.preview.Preview
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import io.github.xht252.motang.MotangApplication
import io.github.xht252.motang.data.ExplanationRepository
import io.github.xht252.motang.data.FontScale
import io.github.xht252.motang.data.ReminderSettings
import io.github.xht252.motang.reminder.ReminderNotifier
import io.github.xht252.motang.reminder.ReminderScheduler
import io.github.xht252.motang.ui.theme.LocalInkTokens
import io.github.xht252.motang.ui.theme.MotangTheme
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlinx.coroutines.launch

/**
 * 设置页（M2 起提供字号）。
 *
 * 交互遵循 ui-ux-pro-max 的 UX 指引：
 * - 44/48dp 触控目标（整行可点，不只有小圆点）
 * - 选择项带 `selectableGroup` 与 `Role.RadioButton`，供无障碍服务识别
 * - 实时预览：改字号立刻看到效果，不用返回
 */
@Composable
fun SettingsPane(
    fontScale: FontScale,
    onFontScaleChange: (FontScale) -> Unit,
    reminder: io.github.xht252.motang.data.ReminderSettings,
    onReminderChange: (io.github.xht252.motang.data.ReminderSettings) -> Unit,
    onOpenModelManager: () -> Unit,
    onOpenAbout: () -> Unit = {},
    modifier: Modifier = Modifier,
) {
    val tokens = LocalInkTokens.current
    val context = LocalContext.current
    // 仅在 vivo 设备展示 OriginOS 白名单引导（Build.MANUFACTURER 只用于展示文案，不参与布局）。
    val isVivo = android.os.Build.MANUFACTURER.equals("vivo", ignoreCase = true)
    var jumpFailed by remember { mutableStateOf(false) }
    var showTimePicker by rememberSaveable { mutableStateOf(false) }

    Column(
        modifier = modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 12.dp, vertical = 8.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Text(
            text = "设置",
            style = MaterialTheme.typography.displaySmall,
            color = tokens.ink,
        )

        Text(
            text = "阅读字号",
            style = MaterialTheme.typography.titleMedium,
            color = tokens.ink,
        )
        Text(
            text = "影响正文与检索结果的文字大小，立即生效",
            style = MaterialTheme.typography.bodySmall,
            color = tokens.pencil,
        )

        Column(
            modifier = Modifier.selectableGroup(),
            verticalArrangement = Arrangement.spacedBy(2.dp),
        ) {
            FontScale.entries.forEach { scale ->
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        // 整行可点：触控目标高度 48dp
                        .selectable(
                            selected = fontScale == scale,
                            onClick = { onFontScaleChange(scale) },
                            role = Role.RadioButton,
                        )
                        .padding(vertical = 10.dp, horizontal = 4.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    RadioButton(
                        selected = fontScale == scale,
                        // 点击交给整行，避免无障碍下出现两个可点目标
                        onClick = null,
                    )
                    Text(
                        text = scale.label,
                        style = MaterialTheme.typography.bodyMedium,
                        color = tokens.ink,
                        modifier = Modifier.weight(1f),
                    )
                    Text(
                        text = "${(scale.multiplier * 100).toInt()}%",
                        style = MaterialTheme.typography.bodySmall,
                        color = tokens.pencil,
                    )
                }
            }
        }

        HorizontalDivider(color = tokens.hairline)

        // ---------------- 每日提醒（M3） ----------------
        Text(
            text = "每日提醒",
            style = MaterialTheme.typography.titleMedium,
            color = tokens.ink,
        )

        Row(
            modifier = Modifier
                .fillMaxWidth()
                .selectable(
                    selected = reminder.enabled,
                    onClick = { onReminderChange(reminder.copy(enabled = !reminder.enabled)) },
                    role = Role.Switch,
                )
                .padding(vertical = 10.dp, horizontal = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                text = "开启每日提醒",
                style = MaterialTheme.typography.bodyMedium,
                color = tokens.ink,
                modifier = Modifier.weight(1f),
            )
            Switch(checked = reminder.enabled, onCheckedChange = null)
        }

        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp),
            modifier = Modifier.padding(horizontal = 4.dp),
        ) {
            Text(
                text = "提醒时间",
                style = MaterialTheme.typography.bodyMedium,
                color = tokens.ink,
                modifier = Modifier.weight(1f),
            )
            // 自由选择时间，不用 ± 逐小时点按。
            TextButton(onClick = { showTimePicker = true }) {
                Text(
                    text = "%02d:%02d".format(reminder.hour, reminder.minute),
                    style = MaterialTheme.typography.titleMedium,
                    color = tokens.seal,
                )
                Text("  修改", style = MaterialTheme.typography.labelMedium, color = tokens.pencil)
            }
        }

        if (showTimePicker) {
            ReminderTimeDialog(
                initialHour = reminder.hour,
                initialMinute = reminder.minute,
                onConfirm = { hour, minute ->
                    showTimePicker = false
                    onReminderChange(reminder.copy(hour = hour, minute = minute))
                },
                onDismiss = { showTimePicker = false },
            )
        }

        ReminderStatusBlock(reminder)

        if (isVivo) {
            Text(
                text = "vivo / OriginOS 需额外放行，否则提醒可能不到：\n" +
                    "1. i管家 → 应用启动管理 → 允许自启动与后台运行\n" +
                    "2. 设置 → 电池 → 后台高耗电 → 允许墨唐\n" +
                    "3. 设置 → 通知 → 墨唐 → 允许锁屏显示",
                style = MaterialTheme.typography.bodySmall,
                color = tokens.pencil,
            )
            // 只使用标准系统入口；跳不过去时回退上方文案，不猜测厂商私有组件名。
            Row(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                OutlinedButton(
                    onClick = {
                        val ok = runCatching {
                            context.startActivity(
                                android.content.Intent(
                                    android.provider.Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
                                    android.net.Uri.parse("package:${context.packageName}"),
                                ).addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK),
                            )
                        }.isSuccess
                        jumpFailed = !ok
                    },
                ) { Text("打开应用设置") }
                OutlinedButton(
                    onClick = {
                        val ok = runCatching {
                            context.startActivity(
                                android.content.Intent(
                                    android.provider.Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS,
                                ).addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK),
                            )
                        }.isSuccess
                        jumpFailed = !ok
                    },
                ) { Text("电池优化") }
            }
            if (jumpFailed) {
                Text(
                    "无法自动跳转，请按上面步骤手动设置。",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.error,
                )
            }
        }

        HorizontalDivider(color = tokens.hairline)

        // ---------------- 端侧模型（M6） ----------------
        Text(
            text = "端侧模型",
            style = MaterialTheme.typography.titleMedium,
            color = tokens.ink,
        )
        Text(
            text = "解析与问诗使用当前激活的本地模型；可在这里下载、切换或删除。",
            style = MaterialTheme.typography.bodySmall,
            color = tokens.pencil,
        )
        OutlinedButton(onClick = onOpenModelManager) { Text("模型管理") }

        HorizontalDivider(color = tokens.hairline)

        // ---------------- AI 缓存（M6） ----------------
        ExplanationCacheSection()

        HorizontalDivider(color = tokens.hairline)

        // ---------------- 数据迁移（M6） ----------------
        DataTransferSection()

        HorizontalDivider(color = tokens.hairline)

        // ---------------- 关于与许可 ----------------
        Text("关于", style = MaterialTheme.typography.titleMedium, color = tokens.ink)
        Text(
            "数据与字体许可、AI 生成说明。",
            style = MaterialTheme.typography.bodySmall,
            color = tokens.pencil,
        )
        OutlinedButton(onClick = onOpenAbout) { Text("关于与许可") }

        HorizontalDivider(color = tokens.hairline)

        Text(
            text = "预览",
            style = MaterialTheme.typography.labelMedium,
            color = tokens.pencil,
        )
        Column(
            modifier = Modifier
                .widthIn(max = tokens.maxReadingWidth)
                .fillMaxWidth(),
            verticalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            detailBody("床前明月光，疑是地上霜。", fontScale)
            detailBody("举头望山月，低头思故乡。", fontScale)
        }

        HorizontalDivider(color = tokens.hairline)
        Text(
            text = "字体：霞鹜文楷（OFL）。未内置时回退系统衬线体。",
            style = MaterialTheme.typography.bodySmall,
            color = tokens.pencil,
        )
    }
}

@Composable
private fun ReminderStatusBlock(reminder: ReminderSettings) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var tick by remember { mutableIntStateOf(0) }
    var message by remember { mutableStateOf<String?>(null) }

    val notificationsEnabled = remember(tick) {
        NotificationManagerCompat.from(context).areNotificationsEnabled()
    }
    val channelBlocked = remember(tick) {
        context.getSystemService(android.app.NotificationManager::class.java)
            ?.getNotificationChannel(ReminderNotifier.CHANNEL_ID)
            ?.importance == android.app.NotificationManager.IMPORTANCE_NONE
    }
    val usable = notificationsEnabled && !channelBlocked
    val exactAllowed = remember(tick) { ReminderScheduler.canScheduleExact(context) }
    val nextAt = remember(reminder.hour, reminder.minute, tick) {
        ReminderScheduler.nextTriggerMillis(reminder.hour, reminder.minute)
    }
    val formatter = remember { SimpleDateFormat("MM-dd HH:mm", Locale.getDefault()) }
    val permissionLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission(),
    ) { tick++ }
    val tokens = LocalInkTokens.current

    Column(verticalArrangement = Arrangement.spacedBy(3.dp)) {
        Text("提醒状态", style = MaterialTheme.typography.labelMedium, color = tokens.pencil)
        Text(
            "通知权限：${if (usable) "已开启" else "未开启/被关闭"}",
            style = MaterialTheme.typography.bodySmall,
            color = if (usable) tokens.seal else MaterialTheme.colorScheme.error,
        )
        Text(
            "精确闹钟：${if (exactAllowed) "已授权" else "降级 WorkManager（可能延后）"}",
            style = MaterialTheme.typography.bodySmall,
            color = if (exactAllowed) tokens.pencil else MaterialTheme.colorScheme.error,
        )
        Text(
            "下次提醒：${formatter.format(Date(nextAt))}",
            style = MaterialTheme.typography.bodySmall,
            color = tokens.pencil,
        )

        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            OutlinedButton(
                onClick = {
                    if (!usable &&
                        Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
                        ContextCompat.checkSelfPermission(
                            context,
                            Manifest.permission.POST_NOTIFICATIONS,
                        ) != android.content.pm.PackageManager.PERMISSION_GRANTED
                    ) {
                        permissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
                    } else {
                        openNotificationSettings(context)
                    }
                },
            ) { Text(if (usable) "通知设置" else "开启通知") }

            if (!exactAllowed) {
                OutlinedButton(onClick = { openExactAlarmSettings(context) }) {
                    Text("允许精确提醒")
                }
            }
        }

        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            OutlinedButton(
                onClick = {
                    scope.launch {
                        if (!NotificationManagerCompat.from(context).areNotificationsEnabled()) {
                            message = "系统通知已关闭：请先点「开启通知」"
                        } else {
                            runCatching { ReminderNotifier.notifyDaily(context) }
                                .onSuccess {
                                    message = "测试提醒已发送；若没看到请检查通知渠道/免打扰"
                                }
                                .onFailure { message = it.message ?: "发送失败" }
                            tick++
                        }
                    }
                },
            ) { Text("发送测试提醒") }
        }

        message?.let {
            Text(it, style = MaterialTheme.typography.bodySmall, color = tokens.seal)
        }
    }
}

private fun openNotificationSettings(context: android.content.Context) {
    val hasChannel = context.getSystemService(android.app.NotificationManager::class.java)
        ?.getNotificationChannel(ReminderNotifier.CHANNEL_ID) != null
    val intent = if (hasChannel) {
        Intent(Settings.ACTION_CHANNEL_NOTIFICATION_SETTINGS).apply {
            putExtra(Settings.EXTRA_APP_PACKAGE, context.packageName)
            putExtra(Settings.EXTRA_CHANNEL_ID, ReminderNotifier.CHANNEL_ID)
        }
    } else {
        Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS).apply {
            putExtra(Settings.EXTRA_APP_PACKAGE, context.packageName)
        }
    }
    runCatching {
        context.startActivity(intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
    }
}

private fun openExactAlarmSettings(context: android.content.Context) {
    if (Build.VERSION.SDK_INT < Build.VERSION_CODES.S) return
    val request = Intent(
        Settings.ACTION_REQUEST_SCHEDULE_EXACT_ALARM,
        Uri.parse("package:${context.packageName}"),
    ).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
    runCatching { context.startActivity(request) }.onFailure {
        // 未声明 SCHEDULE_EXACT_ALARM（33+ 用 USE_EXACT_ALARM）时回退应用详情。
        runCatching {
            context.startActivity(
                Intent(
                    Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
                    Uri.parse("package:${context.packageName}"),
                ).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
            )
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun ReminderTimeDialog(
    initialHour: Int,
    initialMinute: Int,
    onConfirm: (hour: Int, minute: Int) -> Unit,
    onDismiss: () -> Unit,
) {
    val state = rememberTimePickerState(
        initialHour = initialHour,
        initialMinute = initialMinute,
        is24Hour = true,
    )
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("选择提醒时间") },
        text = { TimePicker(state = state) },
        confirmButton = {
            TextButton(onClick = { onConfirm(state.hour, state.minute) }) { Text("确定") }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("取消") }
        },
    )
}

@Composable
private fun ExplanationCacheSection() {
    val context = LocalContext.current
    val app = context.applicationContext as? MotangApplication ?: return
    val scope = rememberCoroutineScope()
    val repository = remember(app) { ExplanationRepository(context) }
    var message by remember { mutableStateOf<String?>(null) }
    val tokens = LocalInkTokens.current

    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Text("AI 缓存", style = MaterialTheme.typography.titleMedium, color = tokens.ink)
        Text(
            "清空已生成的解析；换 Prompt / 换模型也会自动失效。",
            style = MaterialTheme.typography.bodySmall,
            color = tokens.pencil,
        )
        OutlinedButton(
            onClick = {
                scope.launch {
                    runCatching { repository.clear() }
                        .onSuccess { message = "已清空 AI 解析缓存" }
                        .onFailure { message = it.message ?: "清空失败" }
                }
            },
        ) { Text("清空 AI 解析缓存") }
        message?.let {
            Text(it, style = MaterialTheme.typography.bodySmall, color = tokens.seal)
        }
    }
}

@Composable
private fun detailBody(text: String, scale: FontScale) {
    Text(
        text = text,
        style = MaterialTheme.typography.bodyLarge.copy(
            fontSize = MaterialTheme.typography.bodyLarge.fontSize * scale.multiplier,
            lineHeight = MaterialTheme.typography.bodyLarge.lineHeight * scale.multiplier,
        ),
        color = LocalInkTokens.current.ink,
        textAlign = TextAlign.Start,
    )
}

@Preview(name = "设置-360dp", widthDp = 360, heightDp = 900)
@Composable
private fun SettingsPanePreview() {
    MotangTheme {
        io.github.xht252.motang.ui.InkBackground(modifier = Modifier.fillMaxSize()) {
            SettingsPane(
                fontScale = FontScale.Large,
                onFontScaleChange = {},
                reminder = io.github.xht252.motang.data.ReminderSettings(),
                onReminderChange = {},
                onOpenModelManager = {},
            )
        }
    }
}
