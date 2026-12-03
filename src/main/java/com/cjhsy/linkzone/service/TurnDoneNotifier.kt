package com.cjhsy.linkzone.service

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.os.Build
import androidx.core.app.NotificationManagerCompat
import com.cjhsy.linkzone.MainActivity
import com.cjhsy.linkzone.R

/**
 * 「回复完成」提醒。
 *
 * # 与 [ChatGenerationForegroundService] 的分工
 *
 * 前台服务的那条通知表达「正在生成」，是**常驻**的，生成结束就消失 ——
 * 它不能用来告诉用户「生成完了」。用户锁屏等待时，唯一能感知到
 * 结束的方式就是结束瞬间弹一条新通知。
 *
 * # 只在后台弹
 *
 * App 在前台时不弹：用户正看着屏幕，消息已经在眼前了，再弹一条
 * 只会挡视线。判断由调用方（ChatViewModel 的 ProcessLifecycle 观察者）做。
 *
 * # 为什么用独立的渠道
 *
 * 渠道是用户唯一能单独关掉某一类通知的粒度（Android 8+）。
 * 「正在生成」和「生成完了」混在一个渠道里，用户想关掉提醒就会
 * 连带把前台服务通知关掉——那会让长任务在后台更容易被杀。
 */
object TurnDoneNotifier {

    private const val CHANNEL_ID = "turn_done"
    private const val NOTIFICATION_ID = 7102

    /**
     * 弹一条「回复已完成」。
     *
     * @param convName 会话名，作为通知副标题，让用户知道是哪条对话
     */
    fun notifyDone(context: Context, convName: String) {
        ensureChannel(context)

        val open = PendingIntent.getActivity(
            context,
            0,
            Intent(context, MainActivity::class.java).apply {
                flags = Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
            },
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )

        val builder = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            Notification.Builder(context, CHANNEL_ID)
        } else {
            @Suppress("DEPRECATION")
            Notification.Builder(context)
        }

        val notification = builder
            .setContentTitle("回复已完成")
            .setContentText(convName.ifBlank { "点击查看" })
            .setSmallIcon(R.mipmap.ic_launcher_foreground)
            .setContentIntent(open)
            .setAutoCancel(true)
            .setOnlyAlertOnce(true)
            .build()

        // 用户可能关掉了通知权限：这里失败不能影响生成收尾
        runCatching {
            NotificationManagerCompat.from(context).notify(NOTIFICATION_ID, notification)
        }
    }

    /** 用户回到 App 时收掉，避免通知栏堆着已经看过的消息 */
    fun clear(context: Context) {
        runCatching {
            NotificationManagerCompat.from(context).cancel(NOTIFICATION_ID)
        }
    }

    private fun ensureChannel(context: Context) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) return
        val manager = context.getSystemService(NotificationManager::class.java) ?: return
        if (manager.getNotificationChannel(CHANNEL_ID) != null) return
        manager.createNotificationChannel(
            NotificationChannel(CHANNEL_ID, "回复完成", NotificationManager.IMPORTANCE_DEFAULT)
                .apply {
                    description = "AI 在后台完成回复时提醒"
                    setShowBadge(true)
                }
        )
    }
}
