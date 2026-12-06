package com.cjhsy.linkzone.ui.chat

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Build
import androidx.compose.material.icons.filled.Description
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.FolderOpen
import androidx.compose.material.icons.filled.Image
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material.icons.filled.KeyboardArrowRight
import androidx.compose.material.icons.filled.Public
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.SmartToy
import androidx.compose.material.icons.filled.Terminal
import androidx.compose.material.icons.filled.Today
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.key
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.cjhsy.linkzone.data.model.MessageSegment
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive

/**
 * 一次工具调用的**单行**行（学 dsh-go 的 ToolRow）。
 *
 * ```
 * ▣ 运行 · flutter test test/auth        ◌
 * ▣ 编辑 · lib/auth/login_controller.dart
 * ```
 *
 * # 相对旧 ToolBlock 的改动
 *
 * | | 旧 | 新 |
 * |---|---|---|
 * | 标题 | `workspace_read_file` | `读取 · notes/todo.md` |
 * | 图标 | 一个 Build 图标 | 按类别分色分图标 |
 * | 高度 | 至少两行（名字 + 状态） | 单行 32dp |
 * | 状态 | 常驻文字（"成功"） | 成功时静默，只在过程中出现 |
 *
 * # 为什么成功状态要静默
 *
 * 旧实现里成功的工具永远挂着一个"成功"，一行 20 条工具就有 20 个"成功"——
 * 全是噪音。用户真正关心的是**异常**：失败、被拒、还在跑。dsh-go 的做法是
 * 成功后什么都不显示，失败才出红叉；点开就能看结果。信息密度反而更高。
 */
@Composable
internal fun ToolCallRow(
    seg: MessageSegment,
    onSurface: Color,
    /** 分组内缩进用，独立显示时为 0 */
    indent: androidx.compose.ui.unit.Dp = 0.dp,
    /** 本行在「连续工具调用」里的序号，用于入场动画错开；-1 = 不参与动画 */
    enterIndex: Int = -1,
) {
    val p = remember(seg.get("name"), seg.get("input")) { seg.toolPresentation() }
    val status = seg.get("status")
    val awaiting = status == "awaiting"

    /*
     * 展开态：用户的选择优先，否则默认收起（对齐 dsh-go）。
     *
     * # 旧的写法为什么闪
     *
     *     var expanded by remember { mutableStateOf(streaming || awaiting) }
     *     LaunchedEffect(settled) { if (settled) expanded = false }
     *
     * 两个问题叠在一起：
     *
     * 1. 每次工具调用都会经历 streaming → running → settled。初始值让
     *    `streaming` 时展开，`LaunchedEffect` 又在 settled 时收起——
     *    等于**每跑一个工具就播一遍「展开 160ms + 收起 120ms」**。
     *    连续几个工具就是连续几次上下弹动，用户看到的就是「一直闪」。
     *
     * 2. `LaunchedEffect` 在**用户手动操作之后**仍然会写。用户点开的详情，
     *    会因为后台某个工具跑完而被关掉。
     *
     * # 现在的规则
     *
     * - 用户点过 → 一切听用户的（`userExpanded` 非 null 后永不自动改）
     * - 没点过 → 收起。单行摘要里已经有命令/路径/增删行数，
     *    详情是「想深究时才点开」，不是默认要看的东西。
     *
     * 关键在于这里**没有任何 effect 会写 `userExpanded`**——没有写入就
     * 没有「展开/收起」这对动画的重复播放。规则本身抽到
     * [resolveToolExpanded] 以便单测。
     */
    var userExpanded by remember { mutableStateOf<Boolean?>(null) }
    val expanded = resolveToolExpanded(userExpanded)

    val body: @Composable () -> Unit = {
        ToolCallRowBody(
            p, seg, status, expanded, onSurface, indent, awaiting,
        ) { userExpanded = !expanded }
    }

    // 入场动画只在该行**首次组装**时跑一次。
    // 后续参数增长（每帧一个新 seg）不能让动画重播，否则整行会不断淡入。
    var entered by remember { mutableStateOf(false) }
    LaunchedEffect(enterIndex) { entered = true }

    if (enterIndex >= 0 && !entered) {
        StreamEnter(index = enterIndex, content = body)
    } else {
        body()
    }
}

@Composable
private fun ToolCallRowBody(
    p: ToolPresentation,
    seg: MessageSegment,
    status: String,
    expanded: Boolean,
    onSurface: Color,
    indent: androidx.compose.ui.unit.Dp,
    awaiting: Boolean,
    onToggle: () -> Unit,
) {
    val muted = onSurface.copy(alpha = 0.62f)

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(start = indent)
    ) {
        // ---------- 单行：图标 + 动词 + 摘要 + 状态 ----------
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(8.dp))
                // 参数生成中也允许点：用户可以主动折叠，不用等它跑完
                .clickable(onClick = onToggle)
                .padding(vertical = 5.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            ToolGlyph(p.tone, if (awaiting) onSurface.copy(alpha = 0.9f) else muted)

            Spacer(Modifier.width(8.dp))

            Text(
                text = p.verb,
                style = MaterialTheme.typography.labelMedium,
                fontWeight = FontWeight.Medium,
                color = if (failedOrDenied(seg)) MaterialTheme.colorScheme.error else onSurface,
                maxLines = 1,
            )

            if (p.summary.isNotBlank()) {
                Spacer(Modifier.width(6.dp))
                Text(
                    text = "·",
                    style = MaterialTheme.typography.labelMedium,
                    color = muted.copy(alpha = 0.5f),
                )
                Spacer(Modifier.width(6.dp))
                Text(
                    text = p.summary,
                    style = if (p.summaryIsCode) {
                        MaterialTheme.typography.labelSmall.copy(fontFamily = FontFamily.Monospace)
                    } else {
                        MaterialTheme.typography.labelSmall
                    },
                    color = if (failedOrDenied(seg)) {
                        MaterialTheme.colorScheme.error.copy(alpha = 0.85f)
                    } else {
                        muted
                    },
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f, fill = false),
                )
            }

            Spacer(Modifier.weight(1f))

            ToolStatusTrail(seg, muted, p.diffCounts)

            // 详情在任何阶段都可打开；固定入口避免状态切换时行尾来回跳动。
            Spacer(Modifier.width(2.dp))
            Icon(
                if (expanded) Icons.Filled.KeyboardArrowDown else Icons.Filled.KeyboardArrowRight,
                contentDescription = if (expanded) "收起" else "展开",
                tint = muted.copy(alpha = 0.6f),
                modifier = Modifier.size(15.dp)
            )
        }

        // ---------- 详情：代码井，分区 + 限高 ----------
        AnimatedVisibility(
            visible = expanded,
            enter = expandVertically(tween(160)) + fadeIn(tween(160)),
            exit = shrinkVertically(tween(120)) + fadeOut(tween(120)),
        ) {
            ToolDetailWell(seg, onSurface, p)
        }
    }
}

/**
 * 详情区：输入 / 输出两栏，各自限高滚动。
 *
 * 旧实现把 `input` 与 `output` 直接铺成 Text，`workspace_write_file`
 * 写 5KB 文件就把卡片撑到几屏高，把下面的正文全挤出屏幕。
 * dsh-go 的做法是「代码井」：半透明底 + 边框 + 独立滚动，最高 280dp。
 */
private val FILE_DETAIL_TOOLS = setOf(
    "workspace_read_file",
    "workspace_write_file",
    "workspace_edit_file",
)

@Composable
private fun ToolDetailWell(seg: MessageSegment, onSurface: Color, p: ToolPresentation) {
    val name = seg.get("name")
    val input = seg.get("input")
    val output = seg.get("output")
    val status = seg.get("status")
    val muted = onSurface.copy(alpha = 0.62f)
    val codeColor = onSurface.copy(alpha = 0.88f)
    val failed = failedOrDenied(seg)

    if (input.isBlank() && output.isBlank()) {
        Box(Modifier.padding(vertical = 6.dp)) {
            Text(
                text = when (status) {
                    "streaming" -> "正在生成参数…"
                    "running" -> "执行中…"
                    else -> "无详情"
                },
                style = MaterialTheme.typography.labelSmall,
                color = muted,
            )
        }
        return
    }

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(top = 2.dp, bottom = 6.dp)
            .clip(RoundedCornerShape(10.dp))
            .background(onSurface.copy(alpha = 0.035f))
            .border(0.5.dp, onSurface.copy(alpha = 0.09f), RoundedCornerShape(10.dp))
            .padding(horizontal = 10.dp, vertical = 8.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        // ---------- 参数 ----------
        //
        // edit 工具的参数里就藏着 diff（old_text / new_text），
        // 先把这份「最有价值的内容」画出来，再附原始参数。
        // 顺序不能反：diff 是结论，JSON 是佐证。
        if (input.isNotBlank()) {
            val command = if (name == "workspace_shell") {
                p.args?.get("command")?.jsonPrimitive?.contentOrNull
            } else {
                null
            }
            val filePath = if (name in FILE_DETAIL_TOOLS) {
                p.args?.get("path")?.jsonPrimitive?.contentOrNull
            } else {
                null
            }

            when {
                !command.isNullOrBlank() -> DetailSection(
                    title = "命令",
                    body = command,
                    onSurface = onSurface,
                    codeColor = codeColor,
                )

                !filePath.isNullOrBlank() -> {
                    val offset = p.args?.get("offset")?.jsonPrimitive?.intOrNull
                    val limit = p.args?.get("limit")?.jsonPrimitive?.intOrNull
                    val window = if (name == "workspace_read_file") {
                        listOfNotNull(
                            offset?.let { "第 $it 行起" },
                            limit?.let { "最多 $it 行" },
                        ).joinToString(" · ").ifBlank { null }
                    } else {
                        null
                    }
                    SectionLabelRow(title = "文件", note = window)
                    Text(
                        text = filePath,
                        style = MaterialTheme.typography.labelSmall.copy(fontFamily = FontFamily.Monospace),
                        color = codeColor,
                    )
                }
            }

            val diff = p.diff
            if (!diff.isNullOrEmpty()) {
                val (add, del) = p.diffCounts ?: (0 to 0)
                SectionLabelRow(
                    title = "本次替换",
                    trailing = { DiffCounts(add, del) },
                )
                DiffLinesView(diff, onSurface)
            } else if (command == null && filePath == null) {
                DetailSection(
                    title = if (status == "streaming") "参数（生成中）" else "参数",
                    body = p.prettyInput,
                    onSurface = onSurface,
                    codeColor = codeColor,
                )
            }
        }

        // ---------- 结果 ----------
        //
        // 输出是 JSON（shell / grep / glob / write），按工具解析成结构；
        // read_file 是裸文本，走代码视图（带行号与高亮）。
        if (output.isNotBlank()) {
            when (name) {
                "workspace_shell" -> {
                    SectionLabelRow(title = "输出")
                    ShellOutputView(output, onSurface)
                }
                "workspace_read_file" -> {
                    val r = remember(output) { parseReadOutput(output) }
                    val start = remember(input) { p.args?.get("offset")?.jsonPrimitive?.intOrNull ?: 1 }
                    SectionLabelRow(title = "内容", note = r.note)
                    CodeLinesView(
                        text = r.text,
                        language = languageForPath(p.args?.get("path")?.jsonPrimitive?.contentOrNull),
                        onSurface = onSurface,
                        startLine = start,
                    )
                }
                "workspace_grep" -> {
                    SectionLabelRow(title = "匹配")
                    GrepResultView(output, onSurface)
                }
                "workspace_glob" -> {
                    SectionLabelRow(title = "文件")
                    GlobResultView(output, onSurface)
                }
                "workspace_write_file", "workspace_edit_file" -> {
                    SectionLabelRow(title = "结果")
                    Text(
                        text = outputSummary(output),
                        style = MaterialTheme.typography.labelSmall,
                        color = if (failed) MaterialTheme.colorScheme.error else muted,
                    )
                    val written = if (name == "workspace_write_file") {
                        p.args?.get("text")?.jsonPrimitive?.contentOrNull.orEmpty()
                    } else {
                        ""
                    }
                    if (written.isNotBlank()) {
                        SectionLabelRow(title = "写入内容")
                        CodeLinesView(
                            text = written,
                            language = languageForPath(p.args?.get("path")?.jsonPrimitive?.contentOrNull),
                            onSurface = onSurface,
                        )
                    }
                }
                else -> {
                    DetailSection(
                        title = "结果",
                        body = output,
                        onSurface = onSurface,
                        codeColor = if (failed) MaterialTheme.colorScheme.error.copy(alpha = 0.85f) else codeColor,
                    )
                }
            }
        }
    }
}

/**
 * 小标题行，可带右对齐的补充信息。
 *
 * `note` 用于 read_file 的截断提示：那行标记原本混在代码里（会被当成第一行），
 * 挪到标题右侧既保住信息又不污染代码。
 */
@Composable
private fun SectionLabelRow(
    title: String,
    note: String? = null,
    trailing: (@Composable androidx.compose.foundation.layout.RowScope.() -> Unit)? = null,
) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Text(
            text = title,
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.5f),
        )
        if (note != null) {
            Spacer(Modifier.width(6.dp))
            Text(
                text = note,
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.4f),
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f, fill = false),
            )
        }
        Spacer(Modifier.weight(1f))
        trailing?.invoke(this)
    }
}

/**
 * `workspace_write_file` / `workspace_edit_file` 的结果摘要。
 *
 * 输出是 `{"success":true,"path":"a.kt","size_bytes":812}`。用户关心的是
 * 「写进了哪个文件、多大」，所以直接读 JSON 拼一句话；解析失败就原样返回，
 * 至少不丢信息。
 */
private fun outputSummary(raw: String): String {
    val obj = runCatching {
        kotlinx.serialization.json.Json.parseToJsonElement(raw).jsonObject
    }.getOrNull() ?: return raw
    val ok = obj["success"]?.jsonPrimitive?.contentOrNull == "true"
    val size = obj["size_bytes"]?.jsonPrimitive?.intOrNull
    val replacements = obj["replacements"]?.jsonPrimitive?.intOrNull
    return when {
        !ok -> raw
        replacements != null && size != null -> "已替换 $replacements 处 · ${formatBytes(size)}"
        replacements != null -> "已替换 $replacements 处"
        size != null -> "已写入 · ${formatBytes(size)}"
        else -> "已完成"
    }
}

private fun formatBytes(n: Int): String = when {
    n < 1024 -> "$n B"
    n < 1024 * 1024 -> String.format(java.util.Locale.US, "%.1f KB", n / 1024.0)
    else -> String.format(java.util.Locale.US, "%.1f MB", n / 1048576.0)
}

@Composable
private fun DetailSection(
    title: String,
    body: String,
    onSurface: Color,
    codeColor: Color,
) {
    Column {
        SectionLabelRow(title = title)
        Spacer(Modifier.height(3.dp))
        ClippedTextWell(
            text = body,
            onSurface = onSurface,
            title = title,
            colorFor = { codeColor },
        ) { chunk, color ->
            Text(
                text = chunk,
                style = MaterialTheme.typography.bodySmall.copy(
                    fontFamily = FontFamily.Monospace,
                    lineHeight = MaterialTheme.typography.bodySmall.fontSize * 1.45f,
                ),
                color = color,
                softWrap = false,
                modifier = Modifier
                    .horizontalScroll(rememberScrollState())
                    .padding(horizontal = 10.dp, vertical = 6.dp),
            )
        }
    }
}

/**
 * 行尾状态。
 *
 * 只有**需要用户注意**的状态才出现：
 *   - 参数生成中 / 执行中 → 呼吸小圆点
 *   - 等你确认 → 主色（要你动手）
 *   - 失败 / 被拒 / 中断 → 对应颜色
 *   - 成功 → **什么都不显示**
 */
@Composable
private fun ToolStatusTrail(
    seg: MessageSegment,
    muted: Color,
    diffCounts: Pair<Int, Int>?,
) {
    val status = seg.get("status")
    val ok = seg.getBool("ok")
    Box(contentAlignment = Alignment.CenterEnd) {
        when (status) {
            "streaming" -> Row(verticalAlignment = Alignment.CenterVertically) {
                ToolRunningIndicator(muted)
                Spacer(Modifier.width(6.dp))
                Text("生成参数", style = MaterialTheme.typography.labelSmall, color = muted)
            }
            "running" -> ToolRunningIndicator(muted)
            "awaiting" -> Text(
                "等你确认",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.primary,
                fontWeight = FontWeight.Medium,
            )
            "denied" -> Text("已拒绝", style = MaterialTheme.typography.labelSmall, color = muted)
            "interrupted" -> Text("已中断", style = MaterialTheme.typography.labelSmall, color = muted)
            else -> if (!ok) {
                Text(
                    "失败",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.error,
                )
            } else if (diffCounts != null && (diffCounts.first > 0 || diffCounts.second > 0)) {
                DiffCounts(diffCounts.first, diffCounts.second)
            }
        }
    }
}

@Composable
private fun DiffCounts(add: Int, del: Int) {
    Row(horizontalArrangement = Arrangement.spacedBy(5.dp)) {
        if (add > 0) Text(
            "+$add",
            style = MaterialTheme.typography.labelSmall.copy(fontFamily = FontFamily.Monospace),
            color = Color(0xFF16A34A),
        )
        if (del > 0) Text(
            "−$del",
            style = MaterialTheme.typography.labelSmall.copy(fontFamily = FontFamily.Monospace),
            color = Color(0xFFDC2626),
        )
    }
}

/** 与 dshgo 的 QuietArc 一致：运行中只显示一只低干扰细环。 */
@Composable
private fun ToolRunningIndicator(color: Color) {
    CircularProgressIndicator(
        modifier = Modifier.size(12.dp),
        color = color,
        strokeWidth = 1.5.dp,
    )
}

/** 类别图标块：圆角方块 + 类别色（学 dsh-go 的 ToolGlyph）。 */
@Composable
private fun ToolGlyph(tone: ToolTone, tint: Color) {
    Box(
        modifier = Modifier
            .size(18.dp)
            .clip(RoundedCornerShape(5.dp))
            .background(toneColor(tone).copy(alpha = 0.14f)),
        contentAlignment = Alignment.Center,
    ) {
        Icon(
            imageVector = toneIcon(tone),
            contentDescription = null,
            tint = toneColor(tone).copy(alpha = tint.alpha.coerceAtLeast(0.55f)),
            modifier = Modifier.size(11.dp),
        )
    }
}

/**
 * 类别配色。
 *
 * 不新造颜色：都从主题色派生，暗色/浅色主题自动跟随。
 * 六类足够区分——再多就退化回"each tool a color"。
 */
@Composable
private fun toneColor(tone: ToolTone): Color = when (tone) {
    ToolTone.Terminal -> Color(0xFF10B981)  // 绿：命令
    ToolTone.Read -> Color(0xFF3B82F6)      // 蓝：读取
    ToolTone.Edit -> Color(0xFFF59E0B)      // 琥珀：编辑
    ToolTone.Search -> Color(0xFF8B5CF6)    // 紫：搜索
    ToolTone.Web -> Color(0xFF06B6D4)       // 青：联网
    ToolTone.Agent -> Color(0xFFEC4899)     // 粉：委派
    ToolTone.Plan -> Color(0xFF64748B)      // 灰蓝：规划
    ToolTone.Media -> Color(0xFFF97316)     // 橙：媒体
    ToolTone.Neutral -> MaterialTheme.colorScheme.onSurfaceVariant
}

private fun toneIcon(tone: ToolTone): ImageVector = when (tone) {
    ToolTone.Terminal -> Icons.Filled.Terminal
    ToolTone.Read -> Icons.Filled.Description
    ToolTone.Edit -> Icons.Filled.Edit
    ToolTone.Search -> Icons.Filled.Search
    ToolTone.Web -> Icons.Filled.Public
    ToolTone.Agent -> Icons.Filled.SmartToy
    ToolTone.Plan -> Icons.Filled.Today
    ToolTone.Media -> Icons.Filled.Image
    ToolTone.Neutral -> Icons.Filled.Build
}

private fun failedOrDenied(seg: MessageSegment): Boolean {
    if (seg.toolIsActive()) return false
    val status = seg.get("status")
    if (status == "denied" || status == "interrupted") return false
    return !seg.getBool("ok")
}

/**
 * 工具行的展开态：用户的选择优先，否则**默认收起**。
 *
 * # 为什么默认不展开（对齐 dsh-go）
 *
 * 旧实现在 `streaming` 时自动展开，理由是「参数正在生成，那时内容就是全部价值」。
 * 实际观感恰好相反：一次工具调用会经历
 *
 *     streaming（展开 160ms 动画）→ running（收起 120ms）→ settled
 *
 * 每跑一个工具，列表就上下弹一次。连续 5 个工具就是 5 次，用户原话是
 * 「每次运行都会展开，然后运行完关闭，就会一直闪」。
 *
 * dsh-go 的 `_expandedFor` 是：
 *
 *     _toggled ?? (card == inline && (pluginView is DshUiParsed || media != null))
 *
 * 也就是说**只有带原生卡片/图片时才默认展开**，普通命令与文件操作一律收起。
 * 因为那类内容在单行摘要里已经表达了（`▣ 运行 · flutter test test/auth`），
 * 展开详情不是「顺便看到」，反而把正文挤下去。
 *
 * # 用户点过之后
 *
 * 一切听用户的。旧实现有 `LaunchedEffect(settled) { if (settled) expanded = false }`，
 * 会在后台工具跑完时把用户刚点开的详情关掉——这次一并去掉。
 *
 * @param userChoice 用户手动点过的结果；null = 没点过
 */
internal fun resolveToolExpanded(userChoice: Boolean?): Boolean =
    userChoice ?: false

/**
 * 连续多次工具调用的**折叠摘要**（学 dsh-go 的 ToolGroup）。
 *
 * dsh-go 的规则：连续 ≥3 次调用压成一行「执行 2 条命令 · 读了 3 个文件」，
 * 展开后所有行挂在左边细线下。
 *
 * # 为什么阈值是 3
 *
 * 1~2 次时逐行显示信息量更大且不占地方；到 3 次才开始明显撑长消息，
 * 而此时单行已经很难扫读，"改成一句摘要"的收益开始大于成本。
 *
 * # 正在跑的永远露在外面
 *
 * 折叠会把进度藏起来——用户看到摘要行不变，会以为卡住了。
 * 所以未结束的调用一律展开在摘要下面，收起只作用于已完成的。
 */
@Composable
internal fun ToolCallGroup(
    segs: List<MessageSegment>,
    onSurface: Color,
) {
    var expanded by remember { mutableStateOf(false) }
    val muted = onSurface.copy(alpha = 0.62f)

    // 摘要与失败计数仍需要区分「已结束」段；行本身的可见性由各自的状态决定。
    val done = segs.filterNot { it.toolIsActive() }
    val failedCount = done.count { failedOrDenied(it) }
    val summary = remember(segs) { summarizeToolGroup(segs) }

    Column(Modifier.fillMaxWidth()) {
        // ---------- 摘要行 ----------
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(8.dp))
                .clickable { expanded = !expanded }
                .padding(vertical = 5.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            // 摘要图标：取第一段的类别，代表这一批主要在做什么
            ToolGlyph(
                remember(segs) { segs.first().toolPresentation().tone },
                muted,
            )
            Spacer(Modifier.width(8.dp))
            Text(
                text = summary,
                style = MaterialTheme.typography.labelMedium,
                color = onSurface.copy(alpha = 0.85f),
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f),
            )
            if (failedCount > 0) {
                Spacer(Modifier.width(6.dp))
                Text(
                    "$failedCount 失败",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.error,
                )
            }
            Spacer(Modifier.width(4.dp))
            Icon(
                if (expanded) Icons.Filled.KeyboardArrowDown else Icons.Filled.KeyboardArrowRight,
                contentDescription = if (expanded) "收起" else "展开",
                tint = muted.copy(alpha = 0.6f),
                modifier = Modifier.size(15.dp)
            )
        }

        // ---------- 全部行：一个稳定的列表 ----------
        //
        // # 旧实现为什么闪
        //
        // 旧代码把行分成两块渲染：
        //
        //     if (!expanded && active.isNotEmpty()) { active.forEach { ToolCallRow(...) } }
        //     AnimatedVisibility(expanded) { segs.forEach { ToolCallRow(...) } }
        //
        // 一次工具调用**结束**时，它从 `active` 消失、进入 `done`。于是这一行
        // 从「未结束块」被移到「展开块」——Compose 眼里是两个不同的位置，
        // 等于销毁重建：
        //   · `remember` 的展开态、测量到的高度全部丢失
        //   · 两边各自的 enter/exit 动画都会播一遍
        //     （expandVertically 160ms + shrinkVertically 120ms）
        //
        // 一轮里工具一多，就是用户看到的「每跑一个工具都展开、跑完又收起，一直闪」。
        //
        // # 现在
        //
        // 所有行始终在**同一个** Column 里，按出现顺序排列，用 `key(callId)`
        // 锁定身份。可见性交给每行自己的 AnimatedVisibility：
        //   · 收起时只留未结束的行（实时进度不能藏）
        //   · 展开时全部显示
        // 行本身不换位置，所以状态不丢、动画不重播。dsh-go 的 ToolRow 也是
        // 同一行组件自己管展开，不靠父级在两个列表间搬。
        val showLine = expanded
        Row(
            Modifier
                .fillMaxWidth()
                .drawBehind {
                    if (showLine) {
                        // 直接按整组实际高度画线，不再是一条固定 12dp 的短线。
                        drawRect(
                            color = muted.copy(alpha = 0.25f),
                            topLeft = Offset(8.dp.toPx(), 2.dp.toPx()),
                            size = Size(
                                width = 1.5.dp.toPx(),
                                height = (size.height - 4.dp.toPx()).coerceAtLeast(0f),
                            ),
                        )
                    }
                }
        ) {
            Column(
                modifier = Modifier
                    .weight(1f)
                    .padding(start = if (showLine) 20.dp else 26.dp)
            ) {
                segs.forEachIndexed { idx, seg ->
                    key(seg.get("call_id").ifBlank { idx.toString() }) {
                        val isActive = seg.toolIsActive()
                        AnimatedVisibility(
                            visible = expanded || isActive,
                            // 只做淡入淡出 + 高度收缩：真正的「长出来」由行内的
                            // StreamEnter 负责，这里再叠一层纵向展开会双重动画。
                            enter = fadeIn(tween(140)),
                            exit = shrinkVertically(tween(120)) + fadeOut(tween(120)),
                        ) {
                            // 展开出来的是历史调用（用户主动点开的），不该再播入场动画，
                            // 所以只有进行中的行才传 enterIndex。
                            ToolCallRow(
                                seg, onSurface,
                                enterIndex = if (isActive && expanded) idx else -1,
                            )
                        }
                    }
                }
            }
        }
    }
}

/**
 * 摘要文案：「执行 2 条命令 · 读了 3 个文件 · 搜索 1 次」。
 *
 * 学 dsh-go 的 `summarizeTools`：按类别计数，**文件类药物按路径去重**
 * （同一个文件读了三次算一个），因为用户关心的是"碰了哪些文件"，
 * 不是"摸了几次"。
 */
internal fun summarizeToolGroup(segs: List<MessageSegment>): String {
    var commands = 0
    var searches = 0
    var web = 0
    var agents = 0
    var plans = 0
    var others = 0
    val edited = LinkedHashSet<String>()
    val read = LinkedHashSet<String>()

    for (seg in segs) {
        val p = seg.toolPresentation()
        val path = runCatching { p.args?.get("path")?.toString()?.trim('"') }.getOrNull()
        // 失败/被拒/中断的文件操作不算"改过/读过"
        val happened = seg.get("status") !in setOf("failed", "denied", "interrupted") && seg.getBool("ok")
        when (p.tone) {
            ToolTone.Terminal -> if (p.name != "job_list") commands++
            ToolTone.Edit -> if (happened) edited.add(path ?: seg.get("call_id"))
            ToolTone.Read -> if (happened) read.add(path ?: seg.get("call_id"))
            ToolTone.Search -> searches++
            ToolTone.Web -> web++
            ToolTone.Agent -> agents++
            ToolTone.Plan -> plans++
            else -> others++
        }
    }

    val parts = buildList {
        if (commands > 0) add("执行 $commands 条命令")
        if (edited.isNotEmpty()) add("改了 ${edited.size} 个文件")
        if (read.isNotEmpty()) add("读了 ${read.size} 个文件")
        if (searches > 0) add("搜索 $searches 次")
        if (web > 0) add("联网 $web 次")
        if (agents > 0) add("委派 $agents 次")
        if (plans > 0) add("规划 $plans 次")
        if (others > 0) add("调用 $others 次")
    }
    return if (parts.isEmpty()) "${segs.size} 次工具调用" else parts.joinToString(" · ")
}
