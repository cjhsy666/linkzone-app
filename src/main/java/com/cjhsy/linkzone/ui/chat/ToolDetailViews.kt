package com.cjhsy.linkzone.ui.chat

import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.cjhsy.linkzone.ui.chat.md.buildHighlighted
import com.cjhsy.linkzone.ui.chat.md.rememberMdHighlightsBuilder

/**
 * 工具详情的结构化视图。
 *
 * 分工：`ToolRich.kt` 负责「原始字符串 → 结构」（纯逻辑、可单测），
 * 这里只负责「结构 → 像素」。两者分开是因为着色/解析的错误在界面上
 * 只表现为「颜色不对」「少了一行」，靠肉眼很难发现。
 */

/** 详情区最高高度。与 dsh-go 的 `_kDetailMaxHeight = 280` 一致。 */
private const val DETAIL_MAX_DP = 260

/** 单次最多渲染的行数：再多会拖慢首帧，且用户也不会逐行读。 */
private const val MAX_RENDER_LINES = 500

private val monoStyle = androidx.compose.ui.text.TextStyle(
    fontFamily = FontFamily.Monospace,
    fontSize = 12.sp,
    lineHeight = 18.sp,
)

// ============================================================================
// diff
// ============================================================================

/**
 * 彩色 diff。
 *
 * 增删整行着色（不止给字上色）：整行底色让「哪几行是新增的」在扫视时
 * 一眼可见，而只染字色时行与行之间仍是一整片。
 *
 * 横向滚动而不折行：折行会破坏「一行 = 一行代码」的对应关系，
 * 且 diff 的行号/增删标记在折行后看起来像多了一行。
 */
@Composable
internal fun DiffLinesView(
    lines: List<DiffLine>,
    onSurface: Color,
    maxHeightDp: Int = DETAIL_MAX_DP,
) {
    val shown = remember(lines) { lines.take(MAX_RENDER_LINES) }
    val addTint = Color(0xFF16A34A)
    val delTint = Color(0xFFDC2626)
    val ctx = onSurface.copy(alpha = 0.82f)

    Box(
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(max = maxHeightDp.dp)
            .clip(RoundedCornerShape(8.dp))
            .background(onSurface.copy(alpha = 0.035f))
            .verticalScroll(rememberScrollState())
    ) {
        val hScroll = rememberScrollState()
        Column(Modifier.horizontalScroll(hScroll)) {
            shown.forEach { line ->
                val (bg, fg) = when (line.kind) {
                    DiffKind.Add -> addTint.copy(alpha = 0.14f) to addTint
                    DiffKind.Del -> delTint.copy(alpha = 0.14f) to delTint
                    DiffKind.Hunk -> MaterialTheme.colorScheme.primary.copy(alpha = 0.08f) to
                        MaterialTheme.colorScheme.primary.copy(alpha = 0.85f)
                    DiffKind.Meta -> Color.Transparent to onSurface.copy(alpha = 0.5f)
                    DiffKind.Context -> Color.Transparent to ctx
                }
                Text(
                    text = line.text.ifEmpty { " " },
                    style = monoStyle,
                    color = fg,
                    softWrap = false,
                    maxLines = 1,
                    // 底色只覆盖文字本身（含内边距）：在 horizontalScroll 里
                    // fillMaxWidth 是无界约束下的空操作，硬写会让人误以为能铺满整行。
                    modifier = Modifier
                        .background(bg, RoundedCornerShape(2.dp))
                        .padding(horizontal = 8.dp, vertical = 1.dp),
                )
            }
            if (lines.size > shown.size) {
                Text(
                    text = "…还有 ${lines.size - shown.size} 行",
                    style = monoStyle,
                    color = onSurface.copy(alpha = 0.5f),
                    modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp),
                )
            }
            Spacer(Modifier.height(4.dp))
        }
    }
}

// ============================================================================
// 带行号的代码
// ============================================================================

/**
 * 行号 + 语法高亮的代码视图。
 *
 * 行号用**独立的一列 Text**，而不是拼进每行字符串：拼进去会让高亮库
 * 把行号也当成代码着色（数字常被识别成字面量），且复制时会带上行号。
 * 两列用同一套等宽字体与行高，因此逐行对齐——这也是 dsh-go 的做法。
 */
@Composable
internal fun CodeLinesView(
    text: String,
    language: String?,
    onSurface: Color,
    startLine: Int = 1,
    maxHeightDp: Int = DETAIL_MAX_DP,
) {
    val lines = remember(text) { text.split('\n') }
    val capped = remember(lines) { lines.take(MAX_RENDER_LINES) }
    val dark = onSurface.needsDarkSyntax()
    val builder = rememberMdHighlightsBuilder(dark = dark)
    val highlighted: AnnotatedString = remember(capped, language, builder) {
        // 高亮整段：行号在另一列，所以这里不需要做偏移换算
        buildHighlighted(capped.joinToString("\n"), language, builder)
    }
    val gutter = remember(capped) {
        (startLine until startLine + capped.size).joinToString("\n")
    }
    val numWidth = remember(startLine, capped) {
        // 行号列宽按最长行号算：等宽字体下 n 位数字 = n 字符宽
        (startLine + capped.size - 1).toString().length
    }

    Box(
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(max = maxHeightDp.dp)
            .clip(RoundedCornerShape(8.dp))
            .background(onSurface.copy(alpha = 0.035f))
            .verticalScroll(rememberScrollState())
    ) {
        Row {
            // 行号列：不参与横向滚动，长行滑走时它固定不动
            Text(
                text = gutter,
                style = monoStyle,
                color = onSurface.copy(alpha = 0.34f),
                softWrap = false,
                maxLines = capped.size.coerceAtLeast(1),
                modifier = Modifier
                    .width((numWidth * 8 + 14).dp)
                    .padding(start = 8.dp, top = 6.dp, bottom = 6.dp),
            )
            Text(
                text = highlighted,
                style = monoStyle,
                softWrap = false,
                modifier = Modifier
                    .horizontalScroll(rememberScrollState())
                    .padding(end = 10.dp, top = 6.dp, bottom = 6.dp),
            )
        }
    }
    if (lines.size > capped.size) {
        Text(
            text = "…还有 ${lines.size - capped.size} 行未显示",
            style = MaterialTheme.typography.labelSmall,
            color = onSurface.copy(alpha = 0.5f),
            modifier = Modifier.padding(top = 2.dp),
        )
    }
}

// ============================================================================
// shell 输出
// ============================================================================

/**
 * shell 结果。
 *
 * 关键改进是**解析出退出码**：旧实现把 `{"exit_code":0,...}` 整个铺给用户看，
 * 命令成没成要自己读 JSON。成功时整块静默（行尾也不显示），失败才给红色
 * 退出码——与「成功不打扰」的总体原则一致。
 *
 * stdout/stderr 分开渲染：两者混在一起时，错误信息会淹没在大量正常输出里。
 */
@Composable
internal fun ShellOutputView(
    raw: String,
    onSurface: Color,
    maxHeightDp: Int = DETAIL_MAX_DP,
) {
    val r = remember(raw) { parseShellOutput(raw) }
    val muted = onSurface.copy(alpha = 0.62f)
    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        if (r.stdout.isNotBlank()) {
            AnsiText(r.stdout, onSurface, maxHeightDp)
        }
        if (r.stderr.isNotBlank()) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text("stderr", style = MaterialTheme.typography.labelSmall, color = muted)
            }
            AnsiText(r.stderr, Color(0xFFDC2626), maxHeightDp)
        }
        // 退出码只在异常时显示：成功是默认状态，写出来只是噪音
        if (r.timedOut) {
            Text("超时终止", style = MaterialTheme.typography.labelSmall, color = Color(0xFFF59E0B))
        } else if (r.exitCode != null && r.exitCode != 0) {
            Text("退出码 ${r.exitCode}", style = MaterialTheme.typography.labelSmall, color = Color(0xFFDC2626))
        }
    }
}

/**
 * 带 ANSI 配色的文本。
 *
 * `ls --color`、`git status`、`pytest` 默认都输出 SGR 序列。不透传的话
 * 用户看到的是 `[32m` 之类的前缀——比没有颜色更糟。
 */
@Composable
internal fun AnsiText(text: String, onSurface: Color, maxHeightDp: Int = DETAIL_MAX_DP) {
    val spans = remember(text) { parseAnsi(text) }
    val annotated = remember(spans, onSurface) {
        AnnotatedString.Builder().apply {
            spans.forEach { s ->
                val start = length
                append(s.text)
                val c = s.color
                if (c != null) addStyle(SpanStyle(color = Color(c)), start, length)
            }
        }.toAnnotatedString()
    }
    val hScroll = rememberScrollState()
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(max = maxHeightDp.dp)
            .clip(RoundedCornerShape(8.dp))
            .background(onSurface.copy(alpha = 0.035f))
            .verticalScroll(rememberScrollState())
    ) {
        Text(
            text = annotated,
            style = monoStyle,
            color = onSurface.copy(alpha = 0.86f),
            softWrap = false,
            modifier = Modifier
                .horizontalScroll(hScroll)
                .padding(8.dp),
        )
    }
}

// ============================================================================
// grep / glob
// ============================================================================

/**
 * 搜索结果：`路径:行号 内容`。
 *
 * 旧实现把 `{"hits":[{"path":"a.kt","line":12,"text":"..."}]}` 原样铺开，
 * 一条命中占三四行。这里压成一行，路径暗、行号主色、内容是正文，
 * 20 条命中在一屏内扫完。
 */
@Composable
internal fun GrepResultView(raw: String, onSurface: Color, maxHeightDp: Int = DETAIL_MAX_DP) {
    val hits = remember(raw) { parseGrepOutput(raw) }
    if (hits.isEmpty()) {
        Text(
            "没有匹配",
            style = MaterialTheme.typography.labelSmall,
            color = onSurface.copy(alpha = 0.5f),
        )
        return
    }
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(max = maxHeightDp.dp)
            .clip(RoundedCornerShape(8.dp))
            .background(onSurface.copy(alpha = 0.035f))
            .verticalScroll(rememberScrollState())
    ) {
        Column(Modifier.padding(8.dp), verticalArrangement = Arrangement.spacedBy(3.dp)) {
            hits.take(MAX_RENDER_LINES).forEach { hit ->
                Row(verticalAlignment = Alignment.Top) {
                    Text(
                        text = hit.path,
                        style = MaterialTheme.typography.labelSmall.copy(fontFamily = FontFamily.Monospace),
                        color = MaterialTheme.colorScheme.primary.copy(alpha = 0.9f),
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f, fill = false),
                    )
                    Text(
                        text = ":${hit.line}",
                        style = MaterialTheme.typography.labelSmall.copy(fontFamily = FontFamily.Monospace),
                        color = onSurface.copy(alpha = 0.45f),
                    )
                    Spacer(Modifier.width(6.dp))
                    Text(
                        text = hit.text,
                        style = MaterialTheme.typography.labelSmall.copy(fontFamily = FontFamily.Monospace),
                        color = onSurface.copy(alpha = 0.8f),
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(2f),
                    )
                }
            }
        }
    }
    if (hits.size > MAX_RENDER_LINES) {
        Text(
            "…还有 ${hits.size - MAX_RENDER_LINES} 条",
            style = MaterialTheme.typography.labelSmall,
            color = onSurface.copy(alpha = 0.5f),
        )
    }
}

/** 文件列表：一行一个，等宽。 */
@Composable
internal fun GlobResultView(raw: String, onSurface: Color, maxHeightDp: Int = DETAIL_MAX_DP) {
    val files = remember(raw) { parseGlobOutput(raw) }
    if (files.isEmpty()) {
        Text(
            "没有匹配的文件",
            style = MaterialTheme.typography.labelSmall,
            color = onSurface.copy(alpha = 0.5f),
        )
        return
    }
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(max = maxHeightDp.dp)
            .clip(RoundedCornerShape(8.dp))
            .background(onSurface.copy(alpha = 0.035f))
            .verticalScroll(rememberScrollState())
    ) {
        Column(Modifier.padding(8.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            files.take(MAX_RENDER_LINES).forEach { path ->
                Text(
                    text = path,
                    style = MaterialTheme.typography.labelSmall.copy(fontFamily = FontFamily.Monospace),
                    color = onSurface.copy(alpha = 0.82f),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
    }
}

// ============================================================================
// 小工具
// ============================================================================

/** 文字偏亮时用深色语法高亮板。与 MdCodeCard 的判定口径一致。 */
private fun Color.needsDarkSyntax(): Boolean = luminance() > 0.5f
