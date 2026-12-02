package com.cjhsy.linkzone.ui.chat

import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.cjhsy.linkzone.data.ai.TodoItem
import kotlinx.coroutines.delay

/**
 * 生成中的活动条（输入栏上方）。
 *
 * # 为什么需要它
 *
 * 生成一次可能要几十秒（深度思考、多步工具）。这期间界面上只有一个「停止」按钮，
 * 用户不知道：
 *   · 它在跑还是在卡住
 *   · 跑到第几步了
 *   · 已经花了多久
 *
 * 没有这些信息，人会以为应用死了，然后去点停止 —— 把一次本可完成的生成打断。
 *
 * # 与待办条的关系
 *
 * 两者回答不同问题：
 *   · 待办条（TodoProgressBar）：「任务整体还剩几项」
 *   · 活动条（本组件）：「这一轮正在干什么、跑了多久」
 *
 * 同时存在时活动条在上（它是即时的），待办条在下（它是全貌）。dsh-go 的
 * ActivityStrip 也把待办进度作为右端附属，但它的信息密度更高 ——
 * 这里保持三样就够：状态、耗时、已产出字数。
 *
 * @param startedAt 本轮开始时间（毫秒）；用于每秒刷新已用时长
 * @param chars 已产出的正文字数（0 表示还没开始吐字，处于思考/工具阶段）
 * @param activeTodo 当前进行中的待办项（有清单时显示它，比「生成中」具体）
 * @param onStop 点右侧方块停止
 */
@Composable
internal fun GenerationActivityBar(
    startedAt: Long,
    chars: Int,
    activeTodo: TodoItem?,
    onStop: () -> Unit,
    modifier: Modifier = Modifier,
) {
    // 每 500ms 刷新一次。用 500 而不是 1000：秒数跳变看起来更及时，
    // 而重组代价很小（这行文字没有布局复杂度）。
    var now by remember { mutableLongStateOf(System.currentTimeMillis()) }
    LaunchedEffect(startedAt) {
        if (startedAt <= 0L) return@LaunchedEffect
        while (true) {
            now = System.currentTimeMillis()
            delay(500)
        }
    }
    val elapsedMs = if (startedAt > 0L) (now - startedAt).coerceAtLeast(0L) else 0L

    // 呼吸圆点：静止的圆点读起来像「已暂停」，动起来才是「在跑」。
    val breathe = rememberInfiniteTransition(label = "activityBreathe")
    val dotAlpha by breathe.animateFloat(
        initialValue = 0.35f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(
            animation = tween(900),
            repeatMode = RepeatMode.Reverse,
        ),
        label = "dotAlpha",
    )

    Row(
        modifier = modifier
            .fillMaxWidth()
            .padding(horizontal = 12.dp, vertical = 2.dp)
            .clip(RoundedCornerShape(12.dp))
            .background(MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.35f))
            .padding(start = 12.dp, end = 6.dp, top = 8.dp, bottom = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(
            modifier = Modifier
                .size(7.dp)
                .clip(CircleShape)
                .background(MaterialTheme.colorScheme.primary.copy(alpha = dotAlpha)),
        )
        Spacer(Modifier.width(9.dp))

        Text(
            // 有清单时优先显示「正在做的那一项」——它比「生成中」有用得多。
            text = activeTodo?.content?.takeIf { it.isNotBlank() } ?: "生成中",
            style = MaterialTheme.typography.labelMedium,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f),
        )

        Spacer(Modifier.width(8.dp))

        // 已产出字数：只在真的开始吐字后显示，避免「0 字」这种噪声
        if (chars > 0) {
            Text(
                text = formatChars(chars),
                style = MaterialTheme.typography.labelSmall,
                fontFamily = FontFamily.Monospace,
                color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.8f),
            )
            Spacer(Modifier.width(8.dp))
        }

        Text(
            text = formatElapsed(elapsedMs),
            style = MaterialTheme.typography.labelSmall,
            fontFamily = FontFamily.Monospace,
            color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.8f),
        )

        Spacer(Modifier.width(6.dp))

        // 停止键：与输入栏右侧停止按钮同义，但这里更近、更不容易点错
        Box(
            modifier = Modifier
                .size(26.dp)
                .clip(RoundedCornerShape(8.dp))
                .clickable(onClick = onStop),
            contentAlignment = Alignment.Center,
        ) {
            Box(
                modifier = Modifier
                    .size(9.dp)
                    .clip(RoundedCornerShape(2.dp))
                    .background(MaterialTheme.colorScheme.error),
            )
        }
    }
}

/** 已用时长：<1 分钟显示秒，否则分:秒 */
private fun formatElapsed(ms: Long): String {
    val totalSec = ms / 1000
    return if (totalSec < 60) {
        "${totalSec}s"
    } else {
        val m = totalSec / 60
        val s = totalSec % 60
        "$m:${s.toString().padStart(2, '0')}"
    }
}

/** 字数：超过 1000 显示 1.2k，省得数字跳得太长 */
private fun formatChars(chars: Int): String =
    if (chars < 1000) chars.toString() else "%.1fk".format(chars / 1000f)
