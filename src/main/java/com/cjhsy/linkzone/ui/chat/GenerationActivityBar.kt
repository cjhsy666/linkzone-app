package com.cjhsy.linkzone.ui.chat

import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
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
import androidx.compose.ui.text.font.FontFamily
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
 * 同时存在时活动条在最下（紧贴输入条，因为它是「此刻」），待办条在它之上。
 * dsh-go 的顺序是待办 → 目标 → 活动胶囊 → 输入条，这里对齐：待办 → 目标 →
 * 活动 → 输入条。
 *
 * # 和旧版的差别
 *
 * 旧版自己写了一套样式（圆角 12、padding 12/2、surfaceVariant 0.35、7dp 圆点）。
 * 现在改用 [DockBarFrame] + [DockRow]，并由 [DockDeck] 统一提供底板：高度、
 * 左右边距与其它三条完全一致，
 * 叠起来是一条干净的分栏而不是四块不同的砖。
 *
 * 左端的「呼吸圆点」仍保留但放进 [DockGlyphSlot] 的 20dp 格子里——这样
 * 首字位置和别的条对齐，而不是被一个 7dp 的点带偏。
 *
 * @param startedAt 本轮开始时间（毫秒）；用于每秒刷新已用时长
 * @param chars 已产出的正文字数（用于估算实时输出速度）
 * @param activeTodo 当前进行中的待办项（有清单时显示它，比「生成中」具体）
 * @param onOpenDetail 点内容区查看本轮运行轨迹
 * @param onStop 点右侧方块停止
 */
@Composable
internal fun GenerationActivityBar(
    startedAt: Long,
    chars: Int,
    activeTodo: TodoItem?,
    onOpenDetail: () -> Unit,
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
    val charsPerSecond = if (chars > 0 && elapsedMs >= 500L) {
        chars * 1000f / elapsedMs
    } else {
        0f
    }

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

    val muted = MaterialTheme.colorScheme.onSurfaceVariant
    // 有清单时优先显示「正在做的那一项」——它比「生成中」有用得多。
    val label = activeTodo?.content?.takeIf { it.isNotBlank() } ?: "生成中"

    DockBarFrame(modifier = modifier) {
        DockRow(
            leading = {
                DockGlyphSlot {
                    Box(
                        modifier = Modifier
                            .size(8.dp)
                            .clip(CircleShape)
                            .background(MaterialTheme.colorScheme.primary.copy(alpha = dotAlpha)),
                    )
                }
            },
            content = {
                DockSwitchingText(
                    text = label,
                    style = DockText.title(),
                    modifier = Modifier.fillMaxWidth(),
                )
            },
            // 输出速度与时长并排；等宽字体避免数字变化时左右抖动。
            accessory = {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    if (chars > 0) {
                        Text(
                            text = if (charsPerSecond > 0f) {
                                "${formatActivitySpeed(charsPerSecond)} 字/s"
                            } else {
                                "${formatActivityChars(chars)} 字"
                            },
                            style = DockText.detail(muted),
                            fontFamily = FontFamily.Monospace,
                        )
                        Spacer(Modifier.width(8.dp))
                    }
                    Text(
                        text = formatActivityElapsed(elapsedMs),
                        style = DockText.detail(muted),
                        fontFamily = FontFamily.Monospace,
                    )
                }
            },
            trailing = {
                // 停止键只消费自己的点击；点其余区域进入运行轨迹。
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
            },
            onClick = onOpenDetail,
        )
    }
}

/** 已用时长：<1 分钟显示秒，否则分:秒 */
private fun formatActivityElapsed(ms: Long): String {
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
private fun formatActivityChars(chars: Int): String =
    if (chars < 1000) chars.toString() else "%.1fk".format(chars / 1000f)

private fun formatActivitySpeed(charsPerSecond: Float): String =
    if (charsPerSecond < 10f) "%.1f".format(charsPerSecond) else charsPerSecond.toInt().toString()
