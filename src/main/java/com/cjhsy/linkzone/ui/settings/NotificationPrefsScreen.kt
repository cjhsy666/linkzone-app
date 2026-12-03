package com.cjhsy.linkzone.ui.settings

import android.content.Intent
import android.provider.Settings
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.core.app.NotificationManagerCompat
import com.cjhsy.linkzone.core.storage.NotifyPrefs

/**
 * 通知设置。
 *
 * # 为什么只有一项开关
 *
 * App 发两类通知：
 *   · 「正在生成」—— 前台服务的一部分，**关不掉**。它不是提醒，
 *     而是让系统别杀掉生成任务的代价（Android 要求前台服务必须挂通知）。
 *     把它做成开关是骗人的：关掉后长任务在后台会被系统回收。
 *   · 「回复完成」—— 真正的提醒，就是这一项。
 *
 * # 为什么下面还有「系统通知权限」
 *
 * 开关是开的、权限被系统关掉时，用户会觉得「这功能坏了」。
 * 这里显式显示权限状态并给一个跳转入口，比让他自己去系统设置里找好。
 */
@Composable
internal fun NotificationPrefsScreen(onBack: () -> Unit) {
    val context = LocalContext.current
    val prefs = remember { NotifyPrefs(context) }
    var turnDone by remember { mutableStateOf(prefs.notifyOnTurnDone) }
    // 每次进页面读一次：用户可能刚在系统设置里改过
    val enabled = remember { NotificationManagerCompat.from(context).areNotificationsEnabled() }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background)
            .safeDrawingPadding()
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 20.dp, vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                text = "通知",
                style = MaterialTheme.typography.titleLarge,
                fontWeight = FontWeight.Bold,
            )
            Spacer(Modifier.weight(1f))
            TextButton(onClick = onBack) { Text("返回") }
        }

        LazyColumn(
            modifier = Modifier.fillMaxWidth(),
            contentPadding = androidx.compose.foundation.layout.PaddingValues(
                start = 20.dp, end = 20.dp, bottom = 32.dp
            ),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            item {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(12.dp))
                        .background(MaterialTheme.colorScheme.surface)
                        .padding(horizontal = 14.dp, vertical = 14.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Column(Modifier.weight(1f)) {
                        Text("回复完成时提醒", style = MaterialTheme.typography.bodyLarge)
                        Spacer(Modifier.height(3.dp))
                        Text(
                            "App 在后台时，AI 生成结束后弹一条通知",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    Switch(
                        checked = turnDone,
                        onCheckedChange = {
                            turnDone = it
                            prefs.notifyOnTurnDone = it
                        },
                    )
                }
            }

            item { Spacer(Modifier.height(12.dp)) }

            item {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(12.dp))
                        .background(MaterialTheme.colorScheme.surface)
                        .padding(horizontal = 14.dp, vertical = 14.dp),
                ) {
                    Text(
                        text = if (enabled) "系统通知权限：已开启" else "系统通知权限：已关闭",
                        style = MaterialTheme.typography.bodyLarge,
                        color = if (enabled) MaterialTheme.colorScheme.onSurface
                        else MaterialTheme.colorScheme.error,
                    )
                    Spacer(Modifier.height(3.dp))
                    Text(
                        text = if (enabled) {
                            "生成中的常驻通知也在系统通知里，它无法在 App 内关闭 —— " +
                                "那是让长任务在后台不被系统回收的代价。"
                        } else {
                            "开关打开也不会弹出通知。点下面去系统设置里允许。"
                        },
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    if (!enabled) {
                        Spacer(Modifier.height(6.dp))
                        TextButton(
                            onClick = {
                                runCatching {
                                    context.startActivity(
                                        Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS)
                                            .putExtra(Settings.EXTRA_APP_PACKAGE, context.packageName)
                                            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                                    )
                                }
                            },
                            contentPadding = androidx.compose.foundation.layout.PaddingValues(0.dp),
                        ) { Text("打开系统通知设置") }
                    }
                }
            }
        }
    }
}
