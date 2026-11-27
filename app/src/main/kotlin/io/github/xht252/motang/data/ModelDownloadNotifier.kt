package io.github.xht252.motang.data

import android.Manifest
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.core.content.ContextCompat
import io.github.xht252.motang.MainActivity

/**
 * 模型下载进度通知。
 *
 * 下载可能持续数分钟，用户切走后仍能在通知栏看到进度；点击直达模型管理页。
 * 渠道为静默（LOW、无声音/震动），避免打断阅读。
 */
object ModelDownloadNotifier {

    private const val CHANNEL_ID = "model_download"
    private const val NOTIFICATION_ID = 4301

    fun progress(context: Context, name: String, downloaded: Long, total: Long) {
        val builder = base(context, name)
            .setSmallIcon(android.R.drawable.stat_sys_download)
            .setContentTitle("正在下载模型")
            .setOngoing(true)
            .setOnlyAlertOnce(true)
        if (total > 0) {
            val percent = ((downloaded * 100) / total).toInt().coerceIn(0, 100)
            builder.setProgress(100, percent, false)
                .setContentText("$name · $percent%")
        } else {
            builder.setProgress(0, 0, true)
                .setContentText("$name · 已下载 ${downloaded / 1024 / 1024} MB")
        }
        post(context, builder.build())
    }

    fun done(context: Context, name: String) {
        val notification = base(context, name)
            .setSmallIcon(android.R.drawable.stat_sys_download_done)
            .setContentTitle("模型下载完成")
            .setContentText("$name 已安装")
            .setOngoing(false)
            .setAutoCancel(true)
            .build()
        post(context, notification)
    }

    fun failed(context: Context, name: String, reason: String) {
        val notification = base(context, name)
            .setSmallIcon(android.R.drawable.stat_notify_error)
            .setContentTitle("模型下载失败")
            .setContentText("$name：$reason")
            .setStyle(NotificationCompat.BigTextStyle().bigText("$name：$reason"))
            .setOngoing(false)
            .setAutoCancel(true)
            .build()
        post(context, notification)
    }

    private fun base(context: Context, name: String): NotificationCompat.Builder {
        val intent = Intent(context, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP
            putExtra(MainActivity.EXTRA_DESTINATION, MainActivity.DESTINATION_MODEL)
        }
        val pending = PendingIntent.getActivity(
            context,
            NOTIFICATION_ID,
            intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
        return NotificationCompat.Builder(context, CHANNEL_ID)
            .setContentIntent(pending)
            .setPriority(NotificationCompat.PRIORITY_LOW)
            .setSilent(true)
            .setContentText(name)
    }

    private fun post(context: Context, notification: android.app.Notification) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
            ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) !=
            PackageManager.PERMISSION_GRANTED
        ) {
            return
        }
        val manager = context.getSystemService(NotificationManager::class.java) ?: return
        ensureChannel(manager)
        manager.notify(NOTIFICATION_ID, notification)
    }

    private fun ensureChannel(manager: NotificationManager) {
        if (manager.getNotificationChannel(CHANNEL_ID) != null) return
        val channel = NotificationChannel(
            CHANNEL_ID,
            "模型下载",
            NotificationManager.IMPORTANCE_LOW,
        ).apply {
            description = "显示端侧模型下载进度"
            setSound(null, null)
            enableVibration(false)
        }
        manager.createNotificationChannel(channel)
    }
}
