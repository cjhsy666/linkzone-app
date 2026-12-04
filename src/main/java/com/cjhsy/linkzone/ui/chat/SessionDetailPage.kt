package com.cjhsy.linkzone.ui.chat

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ArrowBack
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.ErrorOutline
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material.icons.filled.KeyboardArrowUp
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import com.cjhsy.linkzone.data.model.MessageItem
import com.cjhsy.linkzone.data.model.MessageSegment

/**
 * 会话详情（整页）—— 点聊天页顶栏标题进入。
 *
 * # 为什么是整页而不是弹层
 *
 * 这一页要看的是「这一轮究竟做了什么」：思考了几次、调了哪些工具、
 * 每步花了多久。dsh-go 的 `SessionDetailPage` 同样是整页，因为它
 * 天然是一条可滚动的长列表——底部弹层的高度根本不够。
 *
 * # 数据来源
 *
 * 只用 [MessageItem.segments]，不读任何新接口：
 *  - `thinking` 段带 `ms`（思考耗时）
 *  - `tool` 段带 `name` / `input` / `output` / `ok`（一次工具调用）
 *
 * 这两类是本地智能体会话写库时就有的事实，不是这里重新计算的。
 * 云端会话没有这些段，页面会退化成「标题 + 统计 + 纯文本轮次」。
 *
 * # 只读
 *
 * 不提供改模型、换智能体、重命名。那些归各自的设置页——
 * 详情页一旦混进编辑操作，用户点进来就得先判断「我是来看的还是来改的」。
 */
@Composable
internal fun SessionDetailPage(
    title: String,
    avatarEmoji: String,
    agentName: String,
    modelLabel: String,
    locationLabel: String,
    locationHint: String,
    convId: String,
    messages: List<MessageItem>,
    onBack: () -> Unit,
    /** 智能体的上下文条数上限（0 = 不限制）；只用于显示，不参与计算 */
    contextLimit: Int = 0,
    /** 本会话是否已产生过上下文检查点（压缩过） */
    compressed: Boolean = false,
) {
    val turns = remember(messages) { buildTurns(messages) }
    val totalSteps = turns.sumOf { it.steps.size }
    // 上下文构成：全部从 segments 数出来，不读新接口
    val toolCalls = remember(messages) {
        messages.sumOf { m -> m.segments.orEmpty().count { it.type == "tool" } }
    }
    val thinkingBlocks = remember(messages) {
        messages.sumOf { m -> m.segments.orEmpty().count { it.type == "thinking" } }
    }
    // 改动文件：成功的编辑类调用按路径去重。
    //
    // 与 dsh-go 的 sessionChangesOf（turn_summary.dart:282）同算法：
    // 只看工具名与入参路径，不看工具输出。
    // 失败的调用不算——它没改到文件。
    val changedFiles = remember(turns) {
        turns.asSequence()
            .flatMap { it.steps.asSequence() }
            .filter { it.kind == Step.Kind.Tool && it.ok && it.path != null }
            .mapNotNull { it.path }
            .distinct()
            .count()
    }

    Surface(
        modifier = Modifier.fillMaxSize(),
        color = MaterialTheme.colorScheme.background,
    ) {
        Column(Modifier.fillMaxSize().statusBarsPadding()) {
            // ---------- 顶部：返回 + 标题 ----------
            // 与外观/设置等页面同一套：左返回键 + 标题 + 右侧留白，
            // 标题用 titleLarge + SemiBold。之前这里是标题左对齐紧贴返回键，
            // 两行文字（标题 + 共 N 轮）挤在一起，与其他页面不像一家。
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 8.dp, vertical = 6.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                IconButton(onClick = onBack) {
                    Icon(Icons.Filled.ArrowBack, contentDescription = "返回")
                }
                Spacer(Modifier.width(2.dp))
                Column(Modifier.weight(1f)) {
                    Text(
                        text = "会话详情",
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.SemiBold,
                    )
                    Spacer(Modifier.height(1.dp))
                    Text(
                        text = title,
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
                Text(
                    text = "共 ${turns.size} 轮",
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(end = 12.dp),
                )
            }

            HorizontalDivider(
                thickness = 0.5.dp,
                color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.08f),
            )

            LazyColumn(
                modifier = Modifier.fillMaxSize().navigationBarsPadding(),
                contentPadding = androidx.compose.foundation.layout.PaddingValues(
                    start = 20.dp, end = 20.dp, top = 16.dp, bottom = 28.dp,
                ),
                verticalArrangement = Arrangement.spacedBy(16.dp),
            ) {
                // ---------- 统计卡：用时 / 步骤 / 改动文件 ----------
                item(key = "stats") {
                    StatsCard(
                        duration = formatDuration(turns.sumOf { it.durationMs }),
                        steps = totalSteps.toString(),
                        files = changedFiles.toString(),
                    )
                }

                // ---------- 来源信息 ----------
                item(key = "meta") {
                    Column {
                        DetailRow("运行位置", locationLabel, locationHint)
                        Spacer(Modifier.height(10.dp))
                        DetailRow(
                            "智能体",
                            listOfNotNull(
                                agentName.ifBlank { null },
                                modelLabel.ifBlank { null },
                            ).joinToString(" · ").ifBlank { "—" },
                        )
                        Spacer(Modifier.height(10.dp))
                        DetailRow("会话 ID", convId, mono = true)
                    }
                }

                // ---------- 上下文（这一轮实际喂给模型的东西有多少） ----------
                //
                // 只报可数的量，不报 token：模型配置里没有上下文窗口长度字段，
                // 硬算一个百分比等于编造。消息条数、工具调用数、思考块数这些
                // 都是本地能精确统计的，也正好是用户「这次怎么这么慢/贵」的
                // 三个直接来源。
                item(key = "context") {
                    Column {
                        Spacer(Modifier.height(20.dp))
                        Text(
                            text = "上下文",
                            style = MaterialTheme.typography.titleSmall,
                            fontWeight = FontWeight.SemiBold,
                        )
                        Spacer(Modifier.height(10.dp))
                        DetailRow("消息", "${messages.count { !it.recalled }} 条")
                        Spacer(Modifier.height(8.dp))
                        DetailRow("工具调用", "$toolCalls 次")
                        Spacer(Modifier.height(8.dp))
                        DetailRow("思考块", "$thinkingBlocks 段")
                        if (contextLimit > 0) {
                            Spacer(Modifier.height(8.dp))
                            DetailRow(
                                "触发截断",
                                "超过 $contextLimit 条后开始阶梯式截断",
                            )
                        }
                        if (compressed) {
                            Spacer(Modifier.height(8.dp))
                            DetailRow("压缩", "已把早期消息总结为检查点")
                        }
                    }
                }

                if (turns.isEmpty()) {
                    item(key = "empty") {
                        Text(
                            text = "还没有对话内容",
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.padding(top = 24.dp),
                        )
                    }
                }

                // ---------- 逐轮展开 ----------
                items(turns, key = { it.index }) { turn ->
                    TurnCard(turn)
                }
            }
        }
    }
}

// ============ 一轮 ============

/**
 * 一轮对话：一条用户消息 + 它触发的全部步骤。
 *
 * [durationMs] 是「首条用户消息 → 该轮最后一条助手消息」的跨度。
 * 没有精确的逐轮计时字段，用时间戳差值是最接近事实的估算；
 * 时间戳缺失时给 0，界面显示「—」而不是编一个数。
 */
private data class Turn(
    val index: Int,
    val prompt: String,
    val durationMs: Long,
    val steps: List<Step>,
)

private data class Step(
    val kind: Kind,
    val label: String,
    val detail: String,
    val durationMs: Long,
    val ok: Boolean,
    /** 该次调用的目标文件路径（仅编辑类工具，已归一化）；null = 不涉及文件 */
    val path: String? = null,
) {
    enum class Kind { Thinking, Tool }
}


/**
 * 把消息流切成「轮」。
 *
 * 切分依据是用户消息：每遇到一条 `isSelf` 就开始新的一轮。
 * 助手消息与其后的工具/思考段都归入当前轮。
 *
 * 这样切而不是按「助手消息」切，是因为一次回答可能产生多条助手消息
 * （工具循环每步都会产生一条），按助手切会把同一轮拆成好几轮。
 */
private fun buildTurns(messages: List<MessageItem>): List<Turn> {
    val out = mutableListOf<Turn>()
    var prompt: String? = null
    var steps = mutableListOf<Step>()
    var startedAt = 0L
    var lastAt = 0L

    fun flush() {
        val p = prompt ?: return
        out += Turn(
            index = out.size,
            prompt = p,
            durationMs = if (startedAt > 0 && lastAt >= startedAt) lastAt - startedAt else 0L,
            steps = steps,
        )
        steps = mutableListOf()
        startedAt = 0L
        lastAt = 0L
    }

    for (m in messages) {
        if (m.recalled) continue
        if (m.isSelf) {
            flush()
            prompt = m.displayText
            startedAt = m.timestamp
            lastAt = m.timestamp
            continue
        }
        if (prompt == null) continue  // 孤立的助手消息（历史截断）：忽略
        if (m.timestamp > lastAt) lastAt = m.timestamp
        steps += toSteps(m)
    }
    flush()
    return out
}

/**
 * 编辑类工具：这些调用会改文件。
 *
 * 与 dsh-go 的 `toolKindOf()`（app/lib/ui/chat/turn_summary.dart:16）同一个思路：
 * **按工具名分类**，而不是去解析工具输出。
 *
 * 只收 workspace 的两个文件工具。`workspace_shell` 不列：它能跑
 * `sed -i` / `git checkout`，但它自己也不知道动了哪些文件，
 * dsh-go 对 shell 的处理同样是把「已知内容」清空而不是算作改动。
 */
private val EDIT_TOOLS = setOf(
    "workspace_write_file",
    "workspace_edit_file",
)

/**
 * 工具名是否可能改文件。
 *
 * 精确集合优先（本项目自己的 workspace_*），再放宽到常见命名：
 * MCP 文件系统工具常叫 `filesystem_write_file` / `fs_edit`，
 * 统一写成 `isEditToolName` 而不是到处 `contains`。
 */
private fun isEditToolName(name: String): Boolean =
    name in EDIT_TOOLS ||
        name.endsWith("_write_file") ||
        name.endsWith("_edit_file") ||
        name.endsWith("_write") ||
        name.endsWith("_edit") ||
        name == "write" ||
        name == "edit"

/**
 * 从工具入参 JSON 里取目标文件路径。
 *
 * 兼容 `path` 与 `file_path` 两种命名——dsh-go 的
 * `ToolView.path` 就是 `arg('file_path') ?? arg('path')`
 * （app/lib/ui/chat/tool_view.dart:202）。
 *
 * 入参可能因截断（`TOOL_INPUT_MAX`）而不是合法 JSON，解析失败即视为无路径。
 */
private fun pathOfInput(rawInput: String): String? {
    val obj = runCatching {
        kotlinx.serialization.json.Json.parseToJsonElement(rawInput)
            .jsonObject
    }.getOrNull() ?: return null
    val raw = listOf("path", "file_path", "filePath").firstNotNullOfOrNull { key ->
        // 用 runCatching 包住 jsonPrimitive：它在元素不是原始类型
        // （例如模型把 path 传成了对象）时会抛异常。
        runCatching { obj[key]?.jsonPrimitive?.contentOrNull }.getOrNull()
            ?.takeIf { it.isNotBlank() }
    } ?: return null
    // 归一化：去掉 ./ 前缀与重复斜杠，保证 `./a/b.md` 与 `a/b.md` 算同一个文件
    var p = raw.trim()
    while (p.startsWith("./")) p = p.substring(2)
    return p.replace("//", "/").ifBlank { null }
}

/** 从一条助手消息里抽出可展示的步骤（思考 / 工具） */
private fun toSteps(m: MessageItem): List<Step> = buildList {
    m.segments.orEmpty().forEach { seg ->
        when (seg.type) {
            "thinking" -> {
                val text = seg.get("text")
                if (text.isNotBlank()) {
                    add(
                        Step(
                            kind = Step.Kind.Thinking,
                            label = "思考",
                            detail = text.lineSequence().firstOrNull().orEmpty().take(120),
                            durationMs = seg.getInt("ms"),
                            ok = true,
                        )
                    )
                }
            }
            "tool" -> {
                val name = seg.get("name").ifBlank { "工具" }
                // detail 用压平后的文本；path 必须用原始入参解析，
                // 压平会破坏 JSON 结构（引号内的换行被替换掉）。
                val flatInput = seg.get("input").replace('\n', ' ').trim()
                // 被拒绝/被中断的调用没跑过：ok 为 false 会渲染成红色错误图标，
                // 但这不是「执行失败」。详情页用中性标签区分，和气泡卡片保持一致。
                val toolStatus = seg.get("status")
                val label = when (toolStatus) {
                    "denied" -> "$name（已拒绝）"
                    "interrupted" -> "$name（已中断）"
                    else -> name
                }
                add(
                    Step(
                        kind = Step.Kind.Tool,
                        label = label,
                        detail = flatInput.take(120),
                        durationMs = 0L,
                        ok = seg.getBool("ok"),
                        path = if (isEditToolName(name)) pathOfInput(seg.get("input")) else null,
                    )
                )
            }
        }
    }
}

// ============ 组件 ============

/**
 * 统计卡片：三格并排，每格「数字 + 标签」，包在一张卡片里。
 *
 * 之前是三个裸文字直接排在页面上，和下方「运行位置 / 智能体」那组
 * 右对齐的键值对是两套排版语言，看起来像两个页面拼在一起。
 * 收进卡片后，它成为页面上的「第一块信息」，与下面的卡片同构。
 */
@Composable
private fun StatsCard(duration: String, steps: String, files: String) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(16.dp))
            .background(MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.28f))
            .padding(vertical = 14.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        StatCell(duration, "用时", Modifier.weight(1f))
        StatDivider()
        StatCell(steps, "步骤", Modifier.weight(1f))
        StatDivider()
        StatCell(files, "改动文件", Modifier.weight(1f))
    }
}

@Composable
private fun StatDivider() {
    Box(
        Modifier
            .height(28.dp)
            .width(0.5.dp)
            .background(MaterialTheme.colorScheme.onSurface.copy(alpha = 0.10f))
    )
}

@Composable
private fun StatCell(value: String, label: String, modifier: Modifier = Modifier) {
    Column(
        modifier = modifier,
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Text(
            text = value,
            style = MaterialTheme.typography.titleLarge,
            fontWeight = FontWeight.SemiBold,
        )
        Spacer(Modifier.height(2.dp))
        Text(
            text = label,
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

@Composable
private fun TurnCard(turn: Turn) {
    var expanded by remember(turn.index) { mutableStateOf(true) }

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(16.dp))
            .background(MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.28f))
            .padding(14.dp),
    ) {
        // 轮次头
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                text = "第 ${turn.index + 1} 轮",
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Spacer(Modifier.weight(1f))
            if (turn.durationMs > 0) {
                Text(
                    text = formatDuration(turn.durationMs),
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            IconButton(
                onClick = { expanded = !expanded },
                modifier = Modifier.size(28.dp),
            ) {
                Icon(
                    imageVector = if (expanded) Icons.Filled.KeyboardArrowUp
                    else Icons.Filled.KeyboardArrowDown,
                    contentDescription = if (expanded) "收起" else "展开",
                    modifier = Modifier.size(18.dp),
                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }

        Spacer(Modifier.height(6.dp))
        Text(
            text = turn.prompt,
            style = MaterialTheme.typography.bodyMedium,
            maxLines = if (expanded) 6 else 2,
            overflow = TextOverflow.Ellipsis,
        )

        if (expanded && turn.steps.isNotEmpty()) {
            Spacer(Modifier.height(4.dp))
            Text(
                text = "${turn.steps.size} 步" + turn.steps
                    .filter { it.durationMs > 0 }
                    .sumOf { it.durationMs }
                    .let { if (it > 0) " · ${formatDuration(it)}" else "" },
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.8f),
            )
            Spacer(Modifier.height(10.dp))
            turn.steps.forEachIndexed { i, step ->
                if (i > 0) Spacer(Modifier.height(8.dp))
                StepRow(step)
            }
        }
    }
}

@Composable
private fun StepRow(step: Step) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Box(
            modifier = Modifier
                .size(22.dp)
                .clip(RoundedCornerShape(7.dp))
                .background(
                    when {
                        step.kind == Step.Kind.Thinking ->
                            MaterialTheme.colorScheme.primary.copy(alpha = 0.14f)
                        step.ok -> MaterialTheme.colorScheme.secondary.copy(alpha = 0.14f)
                        else -> MaterialTheme.colorScheme.error.copy(alpha = 0.14f)
                    }
                ),
            contentAlignment = Alignment.Center,
        ) {
            Icon(
                imageVector = when {
                    step.kind == Step.Kind.Thinking -> Icons.Filled.CheckCircle
                    step.ok -> Icons.Filled.CheckCircle
                    else -> Icons.Filled.ErrorOutline
                },
                contentDescription = null,
                modifier = Modifier.size(13.dp),
                tint = when {
                    step.kind == Step.Kind.Thinking -> MaterialTheme.colorScheme.primary
                    step.ok -> MaterialTheme.colorScheme.secondary
                    else -> MaterialTheme.colorScheme.error
                },
            )
        }
        Spacer(Modifier.width(10.dp))
        Text(
            text = step.label,
            style = MaterialTheme.typography.bodySmall,
            fontWeight = FontWeight.Medium,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
        if (step.detail.isNotBlank()) {
            Spacer(Modifier.width(8.dp))
            Text(
                text = step.detail,
                style = MaterialTheme.typography.labelSmall.copy(fontFamily = FontFamily.Monospace),
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f),
            )
        } else {
            Spacer(Modifier.weight(1f))
        }
        if (step.durationMs > 0) {
            Spacer(Modifier.width(8.dp))
            Text(
                text = formatDuration(step.durationMs),
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.8f),
            )
        }
    }
}

@Composable
private fun DetailRow(
    label: String,
    value: String,
    hint: String = "",
    mono: Boolean = false,
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.Top,
        horizontalArrangement = Arrangement.SpaceBetween,
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.width(76.dp),
        )
        Column(
            modifier = Modifier.weight(1f),
            horizontalAlignment = Alignment.End,
        ) {
            Text(
                text = value,
                style = if (mono) {
                    MaterialTheme.typography.labelSmall.copy(fontFamily = FontFamily.Monospace)
                } else {
                    MaterialTheme.typography.bodyMedium
                },
                color = if (mono) MaterialTheme.colorScheme.onSurfaceVariant
                else MaterialTheme.colorScheme.onSurface,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
            if (hint.isNotBlank()) {
                Spacer(Modifier.height(1.dp))
                Text(
                    text = hint,
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.7f),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
    }
}

/** 毫秒 → 「2.6 秒」/「1 分 06 秒」。小于 100ms 显示 <0.1 秒（与 dsh-go 一致） */
private fun formatDuration(ms: Long): String {
    if (ms <= 0) return "—"
    if (ms < 100) return "<0.1 秒"
    if (ms < 60_000) {
        val tenths = (ms + 50) / 100
        return "${tenths / 10}.${tenths % 10} 秒"
    }
    val totalSec = (ms + 500) / 1000
    val m = totalSec / 60
    val s = totalSec % 60
    return "$m 分 ${s.toString().padStart(2, '0')} 秒"
}
