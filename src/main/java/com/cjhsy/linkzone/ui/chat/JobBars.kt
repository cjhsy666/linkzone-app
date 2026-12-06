package com.cjhsy.linkzone.ui.chat

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material.icons.filled.Terminal
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.cjhsy.linkzone.workspace.JobRegistry
import kotlinx.coroutines.delay

/**
 * 后台任务条：显示工作区里正在跑的命令，可展开看详情并中止。
 *
 * # 为什么放在输入栏上方
 *
 * 后台任务最危险的一点是「用户不知道它在跑」——他可能以为 App 卡住了，
 * 或者重复让模型再跑一次 `npm install`。这条悬浮在输入栏上方，
 * 与待办条、目标条、活动条是同一个视觉层级：都在回答「现在发生了什么」。
 *
 * # 为什么只显示运行中的
 *
 * 已完成的任务在结果里已经由模型转述过了；把它们堆在这里只会让
 * 界面变成日志窗口。
 *
 * # 和旧版的差别
 *
 * 旧版用 `tertiaryContainer` 做底色、圆角 12、图标 18dp、展开区里塞
 * TextButton。现在：
 *   · 底色走 [DockSurface]（与其它条同一套半透明 + 细描边），
 *     类别差异只体现在左端图标颜色上——一屏四条各不相同会显得吵
 *   · 展开区与待办条同一套（限高 + 内部滚动 + 走 ExpandReveal）
 *   · 「中止」从 TextButton 收成一个 26dp 的圆形按钮：它是条内的
 *     破坏性操作，不该占掉一行宽度
 *
 * # 为什么自己计时
 *
 * JobRegistry 的 `startedAt` 是固定值，但界面上「已经跑了 2:31」必须
 * 自己每秒重算。订阅整个 registry 只为刷新秒数代价太大，这里用一个
 * 局部 ticker：只在有条目运行时跑，全部结束就停。
 */
@Composable
internal fun JobProgressBar(
    jobs: List<JobRegistry.Job>,
    onKill: (String) -> Unit,
    modifier: Modifier = Modifier,
) {
    val running = jobs.filter { it.isRunning }
    if (running.isEmpty()) return

    var expanded by remember { mutableStateOf(false) }

    // 局部 ticker：秒数刷新不该让整个 ChatScreen 重组
    var now by remember { mutableLongStateOf(System.currentTimeMillis()) }
    LaunchedEffect(running.size) {
        while (true) {
            now = System.currentTimeMillis()
            delay(1000)
        }
    }

    val muted = MaterialTheme.colorScheme.onSurfaceVariant
    val first = running.first()
    val title = if (running.size == 1) "后台任务" else "${running.size} 个任务"

    DockSurface(modifier = modifier, accent = MaterialTheme.colorScheme.tertiary) {
        Column {
            DockRow(
                leading = {
                    DockGlyph(
                        icon = Icons.Filled.Terminal,
                        color = MaterialTheme.colorScheme.tertiary,
                        iconSize = 17.dp,
                    )
                },
                content = {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(
                            text = title,
                            style = DockText.title(),
                            modifier = Modifier.padding(end = 6.dp),
                        )
                        Text(
                            text = first.command,
                            style = DockText.detail().copy(fontFamily = FontFamily.Monospace),
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f, fill = false),
                        )
                    }
                },
                // 时长放右端附属：它是「还在跑」的最直观证据
                accessory = {
                    Text(
                        text = formatJobElapsed(now - first.startedAt),
                        style = DockText.detail(muted),
                        fontFamily = FontFamily.Monospace,
                    )
                },
                trailing = {
                    DockGlyphSlot {
                        Icon(
                            imageVector = Icons.Filled.KeyboardArrowDown,
                            contentDescription = if (expanded) "收起" else "展开",
                            tint = muted.copy(alpha = 0.7f),
                            modifier = Modifier
                                .size(18.dp)
                                .rotate(if (expanded) 180f else 0f),
                        )
                    }
                },
                onClick = { expanded = !expanded },
            )

            AnimatedVisibility(
                visible = expanded,
                enter = expandVertically(tween(180)) + fadeIn(tween(180)),
                exit = shrinkVertically(tween(140)) + fadeOut(tween(120)),
            ) {
                Column(
                    modifier = Modifier
                        .heightIn(max = 180.dp)
                        .verticalScroll(rememberScrollState())
                        .padding(
                            start = DockMetrics.edge,
                            end = DockMetrics.edge,
                            bottom = DockMetrics.edge,
                        ),
                ) {
                    running.forEach { job ->
                        JobDockRow(
                            job = job,
                            elapsedMs = now - job.startedAt,
                            onKill = { onKill(job.id) },
                        )
                    }
                }
            }
        }
    }
}

/**
 * 展开区里的一行任务。
 *
 * 三行信息：命令（等宽，最多两行）、工作区 + 时长、右端中止键。
 * 「输出在结束后可读」这句仍保留——它是这一版执行器的真实限制，
 * 用户和模型都需要知道，否则会以为「没输出」是出错。
 */
@Composable
private fun JobDockRow(
    job: JobRegistry.Job,
    elapsedMs: Long,
    onKill: () -> Unit,
) {
    val muted = MaterialTheme.colorScheme.onSurfaceVariant
    Row(
        modifier = Modifier
            .heightIn(min = 32.dp)
            .padding(vertical = 3.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        DockGlyph(
            icon = Icons.Filled.Terminal,
            color = muted.copy(alpha = 0.6f),
            iconSize = 14.dp,
        )
        Spacer(Modifier.width(DockMetrics.glyphGap))
        Column(Modifier.weight(1f)) {
            Text(
                text = job.command,
                style = MaterialTheme.typography.bodySmall.copy(fontFamily = FontFamily.Monospace),
                color = MaterialTheme.colorScheme.onSurface,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
            Text(
                text = "${job.workspaceName} · ${formatJobElapsed(elapsedMs)} · 输出在结束后可读",
                style = MaterialTheme.typography.labelSmall,
                color = muted,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
        Spacer(Modifier.width(DockMetrics.trailingGap))
        // 破坏性操作收成一个小圆键：展开区里它出现 N 次，
        // 用带文字的按钮会把每一行都撑成两行高。
        Box(
            modifier = Modifier
                .size(26.dp)
                .clip(RoundedCornerShape(8.dp))
                .background(MaterialTheme.colorScheme.error.copy(alpha = 0.12f))
                .clickable(onClick = onKill),
            contentAlignment = Alignment.Center,
        ) {
            Icon(
                imageVector = Icons.Filled.Close,
                contentDescription = "中止",
                tint = MaterialTheme.colorScheme.error,
                modifier = Modifier.size(14.dp),
            )
        }
    }
}

/** 已运行时长：秒级足够，分钟级以上换算成 m/s */
private fun formatJobElapsed(ms: Long): String {
    val totalSec = (ms / 1000).coerceAtLeast(0)
    return when {
        totalSec < 60 -> "${totalSec}s"
        totalSec < 3600 -> "${totalSec / 60}m${totalSec % 60}s"
        else -> "${totalSec / 3600}h${(totalSec % 3600) / 60}m"
    }
}
