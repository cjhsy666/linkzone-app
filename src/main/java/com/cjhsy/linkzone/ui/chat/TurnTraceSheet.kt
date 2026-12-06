package com.cjhsy.linkzone.ui.chat

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Build
import androidx.compose.material.icons.filled.Psychology
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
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
import com.cjhsy.linkzone.ai.exec.StepSpan
import com.cjhsy.linkzone.ai.exec.ToolPreview
import kotlinx.coroutines.delay
import java.util.Locale

/**
 * 「本轮轨迹」面板：一轮里每一段的用时，按真实时间排成时间轴。
 *
 * # 为什么要有这个面板
 *
 * 生成一次可能要一分钟以上（深度思考 + 多步工具）。活动条能回答「跑了
 * 多久」，回答不了这两个更要紧的问题：
 *
 *   · 慢在模型还是慢在工具？
 *   · 首字等了多久？（这是「感觉卡住」的主要来源）
 *
 * 答案决定下一步该做什么：模型慢 → 换模型；工具慢 → 那条工具有问题；
 * 首字慢 → 上下文太大、该压缩了。
 *
 * dsh-go 的「本轮轨迹」（trajectory_sheet.dart）就是为此存在。这里对齐
 * 它的三个部分：标题+总时长、时间构成条、逐段瀑布。
 *
 * # 两种数据源
 *
 *   · **生成中**：读 [ChatState.liveTrace]（引擎事件实时累积）
 *   · **已结束**：也读 liveTrace（封口后保留到下一轮开始）；为空时从
 *     最后一条消息的 `sys.turn` 段重建
 *
 * 两条路都产出 [TurnTrace]，下面的渲染不区分来源——用户不该看到
 * 「这轮能看、上一轮看不了」这种差别。
 *
 * # 为什么不画「等你」
 *
 * dsh-go 把审批/提问的等待单列（往往最长）。LinkZone 的审批会**挂起整个
 * 生成**，等待期间引擎时钟不推进，把它算进任何一段都会让时间轴说谎。
 * 等你的时间是真实存在的，但它显示在审批卡上——那才是等待的现场。
 */
@OptIn(androidx.compose.material3.ExperimentalMaterial3Api::class)
@Composable
internal fun TurnTraceSheet(
    trace: TurnTrace,
    spans: List<StepSpan> = emptyList(),
    toolInputs: Map<String, String> = emptyMap(),
    fallbackTotalMs: Long = 0L,
    onDismiss: () -> Unit,
) {
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)

    // 生成中每秒刷新：时间轴、进行中的段、总时长都跟着走。
    // 1s 而不是 500ms：这是「回顾」性质的面板，秒级够用，更快只会让数字闪。
    var now by remember { mutableLongStateOf(System.currentTimeMillis()) }
    LaunchedEffect(trace.running) {
        if (!trace.running) return@LaunchedEffect
        while (true) {
            now = System.currentTimeMillis()
            delay(1000)
        }
    }

    /*
     * 数据补齐：生成中的轨迹是实时攒的；历史轮次只有 spans。
     *
     * 两者都为空时（云端会话 / 旧数据）显示一句说明，而不是空面板——
     * 空面板会让人以为「坏了」，说明至少让人知道「这类会话不记这个」。
     */
    val effective = when {
        trace.segs.isNotEmpty() -> trace
        spans.isNotEmpty() -> TurnTrace.fromSpans(spans, fallbackTotalMs)
        else -> TurnTrace()
    }

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        sheetGesturesEnabled = false,
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(start = 20.dp, end = 20.dp, bottom = 24.dp),
        ) {
            // ---------- 标题：本轮轨迹 + 总时长 ----------
            val totalMs = effective.totalMs(now).let { if (it <= 0L) fallbackTotalMs else it }
            Row(verticalAlignment = Alignment.Bottom) {
                Text(
                    text = "本轮轨迹",
                    style = MaterialTheme.typography.titleLarge,
                    fontWeight = FontWeight.SemiBold,
                )
                Spacer(Modifier.width(10.dp))
                // 数字等宽：每秒跳变时宽度不变，整行不抖
                Text(
                    text = if (effective.running) formatTraceClock(totalMs) else formatTraceSpan(totalMs),
                    style = MaterialTheme.typography.titleMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    fontFamily = FontFamily.Monospace,
                    modifier = Modifier.padding(bottom = 2.dp),
                )
            }
            Spacer(Modifier.height(4.dp))
            Text(
                text = if (effective.running) "进行中" else "已结束",
                style = MaterialTheme.typography.bodySmall,
                color = if (effective.running) {
                    MaterialTheme.colorScheme.primary
                } else {
                    MaterialTheme.colorScheme.onSurfaceVariant
                },
            )

            if (effective.segs.isEmpty()) {
                Spacer(Modifier.height(20.dp))
                Text(
                    text = "这一轮没有记录到轨迹（云端会话不记录逐段耗时）。",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                return@Column
            }

            Spacer(Modifier.height(16.dp))

            // ---------- 时间构成：模型 / 工具 ----------
            TraceComposition(trace = effective, now = now, totalMs = totalMs)

            Spacer(Modifier.height(16.dp))

            // ---------- 逐段瀑布 ----------
            LazyColumn(
                modifier = Modifier.heightIn(max = 420.dp),
                verticalArrangement = Arrangement.spacedBy(2.dp),
            ) {
                items(effective.segs, key = { "${it.step}-${it.kind}-${it.startAt}" }) { seg ->
                    TraceSegRow(
                        seg = seg,
                        now = now,
                        totalMs = totalMs,
                        traceStart = effective.startAt,
                        toolInput = if (seg.kind == TraceSeg.Kind.TOOL) {
                            toolInputs[seg.toolName]
                        } else null,
                    )
                }
            }

            Spacer(Modifier.height(16.dp))

            // ---------- 用量 ----------
            TraceUsageFooter(trace = effective)
        }
    }
}

/** 时间构成条：模型 / 工具各占多少，下面一行图例。 */
@Composable
private fun TraceComposition(trace: TurnTrace, now: Long, totalMs: Long) {
    val modelMs = trace.modelMs(now)
    val toolMs = trace.toolMs(now)
    if (modelMs <= 0L && toolMs <= 0L) return

    val scheme = MaterialTheme.colorScheme
    // 分母取「总时长」与「两段之和」的较大者：段之和可能因间隙略小于总时长，
    // 也可能因并行工具略大于（同一段时间被两处计入）。用较大者保证不溢出。
    val scale = maxOf(totalMs, modelMs + toolMs, 1L)

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .height(6.dp),
    ) {
        if (modelMs > 0L) {
            Box(
                Modifier
                    .weight(modelMs.toFloat())
                    .height(6.dp)
                    .clip(RoundedCornerShape(3.dp))
                    .background(scheme.primary),
            )
        }
        if (modelMs > 0L && toolMs > 0L) Spacer(Modifier.width(2.dp))
        if (toolMs > 0L) {
            Box(
                Modifier
                    .weight(toolMs.toFloat())
                    .height(6.dp)
                    .clip(RoundedCornerShape(3.dp))
                    .background(scheme.tertiary),
            )
        }
        // 剩余（间隙：重试退避等）用极淡底色补齐，让「总时长」肉眼可辨
        val rest = (scale - modelMs - toolMs).coerceAtLeast(0L)
        if (rest > 0L) {
            Box(
                Modifier
                    .weight(rest.toFloat())
                    .height(6.dp)
                    .clip(RoundedCornerShape(3.dp))
                    .background(scheme.onSurface.copy(alpha = 0.06f)),
            )
        }
    }

    Spacer(Modifier.height(8.dp))
    Row(horizontalArrangement = Arrangement.spacedBy(16.dp)) {
        if (modelMs > 0L) LegendDot(color = scheme.primary, label = "模型 ${formatTraceSpan(modelMs)}")
        if (toolMs > 0L) LegendDot(color = scheme.tertiary, label = "工具 ${formatTraceSpan(toolMs)}")
    }
}

@Composable
private fun LegendDot(color: Color, label: String) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Box(
            Modifier
                .size(8.dp)
                .clip(CircleShape)
                .background(color)
        )
        Spacer(Modifier.width(6.dp))
        Text(
            text = label,
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

/**
 * 一段的轨迹行：步骤号 + 图标 + 标题 + 摘要 + 用时，下面一根按时长比例的细条。
 *
 * 细条为什么按「位置 + 长度」而不是从左边铺满：这根条的**长度本身就是
 * 信息**——一眼扫下去，最长的那根就是耗时最多的那步，不必逐个读数字。
 * 要是都从左起笔，「第 3 步发生在第 20 秒」这件事就丢了，而那正是瀑布的意义。
 */
@Composable
private fun TraceSegRow(
    seg: TraceSeg,
    now: Long,
    totalMs: Long,
    traceStart: Long,
    toolInput: String?,
) {
    val scheme = MaterialTheme.colorScheme
    val durMs = seg.durationMs(now)
    val isModel = seg.kind == TraceSeg.Kind.MODEL
    val accent = if (isModel) scheme.primary else scheme.tertiary

    val title = if (isModel) "思考" else {
        // 并行工具：只写第一个的名字 + 个数，整串名字在行里放不下
        when {
            seg.toolCount > 1 -> "${seg.toolName} 等 ${seg.toolCount} 个"
            seg.toolName.isNotBlank() -> seg.toolName
            else -> "工具"
        }
    }

    // 摘要：工具段显示参数前一段；模型段显示 token 数
    val detail = when {
        !isModel && !toolInput.isNullOrBlank() ->
            toolInput.replace('\n', ' ').replace("\"", "").trim().take(64)
        isModel && (seg.promptTokens > 0L || seg.completionTokens > 0L) ->
            "输入 ${formatTraceTokens(seg.promptTokens)} · 输出 ${formatTraceTokens(seg.completionTokens)}"
        else -> ""
    }

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 6.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            // 步骤号：等宽，避免 9→10 步时前缀变宽把标题挤歪
            Text(
                text = seg.step.toString(),
                style = MaterialTheme.typography.labelSmall,
                color = scheme.onSurfaceVariant,
                fontFamily = FontFamily.Monospace,
                modifier = Modifier.width(18.dp),
            )
            Icon(
                imageVector = if (isModel) Icons.Filled.Psychology else Icons.Filled.Build,
                contentDescription = null,
                tint = accent,
                modifier = Modifier.size(16.dp),
            )
            Spacer(Modifier.width(8.dp))
            Text(
                text = title,
                style = MaterialTheme.typography.bodyMedium,
                fontWeight = FontWeight.Medium,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f, fill = false),
            )
            Spacer(Modifier.weight(1f))
            Text(
                text = if (seg.open) formatTraceClock(durMs) else formatTraceSpan(durMs),
                style = MaterialTheme.typography.labelMedium,
                color = if (seg.open) accent else scheme.onSurfaceVariant,
                fontFamily = FontFamily.Monospace,
            )
        }

        if (detail.isNotBlank()) {
            Text(
                text = detail,
                style = MaterialTheme.typography.bodySmall,
                color = scheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.padding(start = 42.dp, top = 2.dp),
            )
        }

        /*
         * 细条：按该段在总时长里的位置和长度画。
         *
         * 宽度下限 0.4%：0.1 秒的工具在 60 秒总时长里算出来不到 1 像素，
         * 完全看不见等于没画。
         */
        if (totalMs > 0L) {
            val startFrac = ((seg.startAt - traceStart).toFloat() / totalMs.toFloat())
                .coerceIn(0f, 1f)
            val lenFrac = (durMs.toFloat() / totalMs.toFloat())
                .coerceIn(0.004f, (1f - startFrac).coerceAtLeast(0.004f))
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(start = 42.dp, top = 6.dp)
                    .height(3.dp),
            ) {
                if (startFrac > 0.002f) Spacer(Modifier.weight(startFrac))
                Box(
                    Modifier
                        .weight(lenFrac)
                        .height(3.dp)
                        .clip(RoundedCornerShape(2.dp))
                        .background(accent.copy(alpha = if (seg.open) 0.9f else 0.55f)),
                )
                val tail = (1f - startFrac - lenFrac).coerceAtLeast(0f)
                if (tail > 0.002f) Spacer(Modifier.weight(tail))
            }
        }
    }
}

/** 用量页脚：输入 / 输出 / 首字。 */
@Composable
private fun TraceUsageFooter(trace: TurnTrace) {
    val prompt = trace.promptTokens()
    val completion = trace.completionTokens()
    val ttft = trace.firstTokenMs()
    if (prompt <= 0L && completion <= 0L && ttft <= 0L) return

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(12.dp))
            .background(MaterialTheme.colorScheme.onSurface.copy(alpha = 0.04f))
            .padding(horizontal = 14.dp, vertical = 12.dp),
        horizontalArrangement = Arrangement.spacedBy(20.dp),
    ) {
        if (prompt > 0L) TraceStat(formatTraceTokens(prompt), "输入")
        if (completion > 0L) TraceStat(formatTraceTokens(completion), "输出")
        if (ttft > 0L) TraceStat(formatTraceSpan(ttft), "首字")
    }
}

@Composable
private fun TraceStat(value: String, label: String) {
    Column {
        Text(
            text = value,
            style = MaterialTheme.typography.titleMedium,
            fontFamily = FontFamily.Monospace,
        )
        Text(
            text = label,
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

// ---------- 格式化 ----------

/**
 * 静态时长：`0.3 秒`、`4.2 秒`、`47 秒`、`1 分 05 秒`。
 *
 * 对齐 dsh-go 的 formatSpan：10 秒以内给一位小数（那一段正是用户最在意的
 * 「首字等了多久」），超过则取整到秒（再多一位小数是噪音）。
 */
internal fun formatTraceSpan(ms: Long): String {
    if (ms <= 0L) return "0 秒"
    if (ms < 100L) return "0.1 秒"
    if (ms < 10_000L) {
        val text = String.format(Locale.US, "%.1f", ms / 1000.0)
        return if (text.endsWith(".0")) "${text.dropLast(2)} 秒" else "$text 秒"
    }
    val seconds = (ms / 1000).toInt()
    if (seconds < 60) return "$seconds 秒"
    if (seconds < 3600) {
        return "${seconds / 60} 分 ${(seconds % 60).toString().padStart(2, '0')} 秒"
    }
    val minutes = seconds / 60
    return "${minutes / 60} 时 ${(minutes % 60).toString().padStart(2, '0')} 分"
}

/** 走动的计时：`0:07`、`12:45` */
internal fun formatTraceClock(ms: Long): String {
    val total = (if (ms < 0L) 0L else ms) / 1000
    val m = total / 60
    val s = total % 60
    return "$m:${s.toString().padStart(2, '0')}"
}

/** token 数：1000 以上用 k，避免长数字挤占行宽 */
internal fun formatTraceTokens(n: Long): String =
    if (n < 1000L) n.toString() else String.format(Locale.US, "%.1fk", n / 1000.0)
