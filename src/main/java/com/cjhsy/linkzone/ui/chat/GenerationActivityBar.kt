package com.cjhsy.linkzone.ui.chat

import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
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
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.cjhsy.linkzone.data.ai.TodoItem
import com.cjhsy.linkzone.data.model.MessageItem
import com.cjhsy.linkzone.data.model.MessageSegment
import kotlinx.coroutines.delay
import kotlin.math.PI
import kotlin.math.sin

/**
 * dshgo ActivityStrip 的 Compose 版本。
 *
 * 独立玻璃胶囊：鲸尾 + 主状态 + 次级说明 + 本轮时间。
 * 短按打开本轮轨迹，长按临时显示速度；停止操作留在输入框，不挤进状态条。
 */
@Composable
internal fun GenerationActivityBar(
    startedAt: Long,
    chars: Int,
    messages: List<MessageItem>,
    activeTodo: TodoItem?,
    onOpenDetail: () -> Unit,
    modifier: Modifier = Modifier,
) {
    var now by remember { mutableLongStateOf(System.currentTimeMillis()) }
    LaunchedEffect(startedAt) {
        if (startedAt <= 0L) return@LaunchedEffect
        while (true) {
            now = System.currentTimeMillis()
            delay(500)
        }
    }
    val elapsedMs = if (startedAt > 0L) (now - startedAt).coerceAtLeast(0L) else 0L
    val charsPerSecond = if (chars > 0 && elapsedMs >= 500L) chars * 1000f / elapsedMs else 0f
    val activity = remember(messages, chars > 0, activeTodo) {
        activityCopyOf(messages, chars > 0, activeTodo)
    }

    var showStats by remember { mutableStateOf(false) }
    LaunchedEffect(showStats) {
        if (!showStats) return@LaunchedEffect
        delay(4_000)
        showStats = false
    }

    val whaleColor = when {
        activity.waiting -> Color(0xFFE5A94F)
        isSystemInDarkTheme() -> Color(0xFF7A98FB)
        else -> Color(0xFF4D6BFE)
    }
    val clock = formatActivityElapsed(elapsedMs)

    DockBarFrame(
        modifier = modifier,
        onClick = onOpenDetail,
        onLongClick = { showStats = true },
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(min = DockMetrics.height)
                .padding(start = 9.dp, end = 14.dp, top = 6.dp, bottom = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            WhaleTailIndicator(
                color = whaleColor,
                speed = charsPerSecond,
                waiting = activity.waiting,
            )
            Spacer(Modifier.width(6.dp))
            if (showStats) {
                Text(
                    text = "运行统计",
                    style = DockText.title(),
                    modifier = Modifier.padding(end = 6.dp),
                )
                Text(
                    text = "本轮 $clock · " + if (charsPerSecond >= 1f) {
                        "${formatActivitySpeed(charsPerSecond)} 字/s"
                    } else {
                        "等待出字"
                    },
                    style = DockText.detail(),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f),
                )
            } else {
                Text(
                    text = activity.title,
                    style = DockText.title(if (activity.waiting) whaleColor else null),
                    modifier = Modifier.padding(end = 6.dp),
                    maxLines = 1,
                )
                DockSwitchingText(
                    text = activity.detail,
                    style = DockText.detail().copy(
                        fontFamily = if (activity.detailIsCode) FontFamily.Monospace else FontFamily.Default,
                    ),
                    modifier = Modifier.weight(1f),
                )
                Spacer(Modifier.width(8.dp))
                Text(
                    text = clock,
                    style = MaterialTheme.typography.labelSmall.copy(
                        color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.8f),
                    ),
                    fontFamily = FontFamily.Monospace,
                )
            }
        }
    }
}

private data class ActivityCopy(
    val title: String,
    val detail: String,
    val detailIsCode: Boolean = false,
    val waiting: Boolean = false,
)

/** 从真实流式段推导状态：等待确认 > 运行工具 > 回复正文 > 思考。 */
private fun activityCopyOf(
    messages: List<MessageItem>,
    hasText: Boolean,
    activeTodo: TodoItem?,
): ActivityCopy {
    var activeTool: MessageSegment? = null
    for (messageIndex in messages.indices.reversed()) {
        val segments = messages[messageIndex].segments.orEmpty()
        for (segmentIndex in segments.indices.reversed()) {
            val segment = segments[segmentIndex]
            if (segment.type == "tool" && segment.toolIsActive()) {
                activeTool = segment
                break
            }
        }
        if (activeTool != null) break
    }

    activeTool?.let { segment ->
        val view = segment.toolPresentation()
        val awaiting = segment.get("status") == "awaiting"
        return ActivityCopy(
            title = if (awaiting) "等待确认" else view.verb,
            detail = view.summary.ifBlank {
                if (segment.get("status") == "streaming") "正在生成参数" else "正在执行"
            },
            detailIsCode = view.summaryIsCode,
            waiting = awaiting,
        )
    }

    val todo = activeTodo?.content?.takeIf { it.isNotBlank() }
    return if (hasText) {
        ActivityCopy(title = "回复中", detail = todo ?: "正在输出答案")
    } else {
        ActivityCopy(title = "思考中", detail = todo ?: "等它开口…")
    }
}

/** 小幅摆动的鲸尾：仅 Canvas 自己重绘，速度随出字速度变化。 */
@Composable
private fun WhaleTailIndicator(color: Color, speed: Float, waiting: Boolean) {
    val duration = when {
        waiting -> 2200
        speed >= 35f -> 650
        speed >= 8f -> 950
        else -> 1500
    }
    val transition = rememberInfiniteTransition(label = "activityWhale")
    val phase by transition.animateFloat(
        initialValue = 0f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(tween(duration, easing = LinearEasing)),
        label = "activityWhalePhase",
    )
    val sway = sin(phase * 2 * PI).toFloat()
    Canvas(
        Modifier
            .size(25.dp, 20.dp)
            .graphicsLayer { rotationZ = sway * 7f },
    ) {
        val w = size.width
        val h = size.height
        val cx = w / 2f
        val topX = cx + sway * w * 0.055f
        drawLine(
            color = color,
            start = Offset(cx, h * 0.9f),
            end = Offset(topX, h * 0.47f),
            strokeWidth = h * 0.12f,
            cap = StrokeCap.Round,
        )
        val left = Path().apply {
            moveTo(topX, h * 0.51f)
            cubicTo(w * 0.40f, h * 0.45f, w * 0.24f, h * 0.12f, w * 0.08f, h * 0.16f)
            cubicTo(w * 0.12f, h * 0.43f, w * 0.31f, h * 0.58f, topX, h * 0.51f)
            close()
        }
        val right = Path().apply {
            moveTo(topX, h * 0.51f)
            cubicTo(w * 0.60f, h * 0.45f, w * 0.76f, h * 0.12f, w * 0.92f, h * 0.16f)
            cubicTo(w * 0.88f, h * 0.43f, w * 0.69f, h * 0.58f, topX, h * 0.51f)
            close()
        }
        drawPath(left, color)
        drawPath(right, color)
    }
}

/** 与 dshgo formatClock 一致：0:07 / 12:45 / 1:02:05。 */
private fun formatActivityElapsed(ms: Long): String {
    val total = (ms / 1000).coerceAtLeast(0L)
    val h = total / 3600
    val m = (total % 3600) / 60
    val s = (total % 60).toString().padStart(2, '0')
    return if (h > 0) "$h:${m.toString().padStart(2, '0')}:$s" else "$m:$s"
}

private fun formatActivitySpeed(charsPerSecond: Float): String =
    if (charsPerSecond < 9.95f) "%.1f".format(charsPerSecond) else charsPerSecond.toInt().toString()
