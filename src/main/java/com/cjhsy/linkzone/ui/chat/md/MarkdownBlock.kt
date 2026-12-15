package com.cjhsy.linkzone.ui.chat.md

import android.content.ClipData
import android.content.Intent
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.InlineTextContent
import androidx.compose.foundation.text.appendInlineContent
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.outlined.ContentCopy
import androidx.compose.material.icons.outlined.Download
import androidx.compose.material3.ColorScheme
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.LocalTextStyle
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ProvideTextStyle
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.RectangleShape
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.platform.ClipEntry
import androidx.compose.ui.platform.LocalClipboard
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.LinkAnnotation
import androidx.compose.ui.text.Placeholder
import androidx.compose.ui.text.PlaceholderVerticalAlign
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.withLink
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.TextUnitType
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.em
import androidx.compose.ui.unit.sp
import androidx.compose.ui.util.fastForEach
import androidx.core.net.toUri
import com.cjhsy.linkzone.ui.charts.ChartCard
import com.cjhsy.linkzone.ui.charts.ChartSpec
import com.cjhsy.linkzone.ui.components.DataTable
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.mapLatest
import kotlinx.coroutines.launch
import kotlinx.serialization.json.Json
import org.intellij.markdown.IElementType
import org.intellij.markdown.MarkdownElementTypes
import org.intellij.markdown.MarkdownTokenTypes
import org.intellij.markdown.ast.ASTNode
import org.intellij.markdown.ast.LeafASTNode
import org.intellij.markdown.flavours.gfm.GFMElementTypes
import org.intellij.markdown.flavours.gfm.GFMFlavourDescriptor
import org.intellij.markdown.flavours.gfm.GFMTokenTypes
import org.intellij.markdown.html.HtmlGenerator
import org.intellij.markdown.parser.MarkdownParser
import org.jsoup.Jsoup
import org.jsoup.nodes.Document

/**
 * Markdown AST 渲染 —— 移植自 RikkaHub (richtext/Markdown.kt)。
 * 关键特性：Dispatchers.Default 后台解析 AST + 顶层节点分块渲染，
 * 流式追加时只有最后一个块重组，长文滚动不卡。
 *
 * 本地化适配：fontSizeRatio=1f、LaTeX 渲染常开、等宽字体用 FontFamily.Monospace、
 * 代码块走现有 MdCodeCard（mermaid 走 MdMermaidIsland）、图片走 ZoomableAsyncImage。
 */

private val flavour by lazy {
    GFMFlavourDescriptor(
        makeHttpsAutoLinks = true, useSafeLinks = true
    )
}

private val parser by lazy {
    MarkdownParser(flavour)
}

/** 一次扫描同时跳过代码并规范化公式，避免多个正则反复扫描及替换后偏移失效。 */
private val MARKDOWN_PREPROCESS_REGEX = Regex(
    """```[\s\S]*?```|`[^`\n]*`|\\\((.+?)\\\)|\\\[(.+?)\\\]""",
    RegexOption.DOT_MATCHES_ALL,
)
private val BREAK_LINE_REGEX = Regex("(?i)<br\\s*/?>")
private val LATEX_BLOCK_LINE_BREAK_REGEX = Regex("""[ \t]*\r?\n[ \t]*""")

/**
 * 流式解析的最长退避间隔（毫秒）。
 * 对齐 DeepSeek chat-demo `useThrottleMarkdownRender` 的 MAX_WAIT。
 */
private const val MARKDOWN_MAX_WAIT_MS = 2000L

/**
 * 退避倍率：一次解析总共占用「本次解析耗时 × 该倍率」的时间预算。
 * 渲染越快刷新越频繁；渲染一旦变慢自动降频，避免
 * 「解析速度永远追不上 token 速度」造成的持续掉帧。
 */
private const val MARKDOWN_COST_RATE = 2L

/**
 * 触发退避的解析耗时阈值（毫秒，约一帧 16.7ms）。
 *
 * 必需要有这个阈值：ChatViewModel 已按正文长度做 40–140ms 的 emit 节流，
 * 若这里对每次解析都无条件 delay，短回复会被「ViewModel 节流 + 本层退避」
 * 双重延迟，反而比改动前更卡。只在一帧内解析不完时才补偿。
 */
private const val MARKDOWN_SLOW_MS = 16L

@Composable
internal fun TextUnit.toDp(): Dp = with(LocalDensity.current) {
    if (this@toDp.type == TextUnitType.Sp) this@toDp.toDp() else 0.dp
}

// 预处理 Markdown：代码原样保留，只规范化代码外的 LaTeX 定界符。
private fun preProcess(content: String): String =
    MARKDOWN_PREPROCESS_REGEX.replace(content) { match ->
        match.groups[1]?.value?.let { formula ->
            return@replace "$" + formula + "$"
        }
        match.groups[2]?.value?.let { formula ->
            val normalized = formula.trim().replace(LATEX_BLOCK_LINE_BREAK_REGEX, " ")
            return@replace "$$" + normalized + "$$"
        }
        match.value
    }

internal data class MarkdownParseResult(
    val preprocessed: String,
    val astTree: ASTNode,
    /** 含 HTML 时在同一次后台解析中生成 DOM；普通 Markdown 为 null。 */
    val htmlDocument: Document?,
    /**
     * 顶层节点按长度切成的块。最后一块是「活块」（内容还在长），其余是冻结块。
     *
     * 切点只落在**顶层节点之间**：一个围栏、一张表、一个列表都是单个顶层节点，
     * 所以永远不可能切进代码块中间。这与 dsh-go 的 markdown_split.dart 是同一
     * 思路（只切在包本身的分段边界上），只是这里不需要判断 fence/表格/列表缩进
     * ——顶层划分天然满足。
     */
    val blocks: List<MdBlock> = emptyList(),
)

/**
 * 一个渲染块：一组相邻的顶层节点。
 *
 * 刻意**不保存文本切片**：分块切片的总长等于整篇文档，为每条消息存一份等于
 * 把正文复制一遍（长回答可达几十 KB × 多轮消息）。块的重组边界只需要节点
 * 引用，文本仍从 `preprocessed` 按偏移取。
 */
internal class MdBlock(val nodes: List<ASTNode>)

/**
 * 每块至少这么多字符。
 *
 * 太小会切出很多块（每块一个 Column + 一个可记忆子树，管理成本上升）；
 * 太大则单块重绘的工作量变大。1200 字约等于一屏半，与 dsh-go 的
 * MarkdownBody.blockLength 同量级。
 */
private const val MD_BLOCK_MIN_CHARS = 1200

/**
 * 把顶层节点按累计长度切块。
 *
 * 只切顶层节点之间的边界，原因见 [MarkdownParseResult.blocks] 的说明。
 * 累计长度用节点的原始偏移区间，不需要重新扫描文本。
 */
private fun splitMdBlocks(tree: ASTNode, minChars: Int = MD_BLOCK_MIN_CHARS): List<MdBlock> {
    val children = tree.children
    if (children.isEmpty()) return emptyList()
    val out = ArrayList<MdBlock>(4)
    var start = 0
    var size = 0
    for (i in children.indices) {
        size += children[i].endOffset - children[i].startOffset
        if (i == children.lastIndex || size >= minChars) {
            out += MdBlock(nodes = children.subList(start, i + 1).toList())
            start = i + 1
            size = 0
        }
    }
    return out
}

private fun ASTNode.containsHtml(): Boolean {
    if (type == MarkdownElementTypes.HTML_BLOCK || type == MarkdownTokenTypes.HTML_TAG) return true
    return children.any { it.containsHtml() }
}

private fun parseMarkdown(content: String): MarkdownParseResult {
    val preprocessed = preProcess(content)
    val astTree = parser.buildMarkdownTreeFromString(preprocessed)
    val hasHtml = astTree.containsHtml()
    val htmlDocument = if (hasHtml) {
        runCatching {
            val html = HtmlGenerator(preprocessed, astTree, flavour).generateHtml()
            Jsoup.parse(html)
        }.getOrElse { Jsoup.parse("") }
    } else {
        null
    }
    return MarkdownParseResult(
        preprocessed = preprocessed,
        astTree = astTree,
        htmlDocument = htmlDocument,
        blocks = if (hasHtml) emptyList() else splitMdBlocks(astTree),
    )
}

/**
 * 解析结果 LRU 缓存（按预处理后字符数计量）。
 *
 * LazyColumn 滑出视口的条目会被销毁，`remember` 里的解析结果随之丢失。旧实现
 * 回看时只能从零重新解析：先渲染一帧原文（`Text(content)` 兜底），AST 解析完再
 * 替换成真正的 Markdown，表现为「往回滑一顿、文字闪一下」。缓存命中后首帧即可
 * 直接渲染，滚动回看零解析。
 *
 * 上限取 8 万字符：AST/Jsoup DOM 的开销远大于字符本身，再大容易顶到内存。
 * 流式更新产生的中间态也会写入，靠 LRU 自然淘汰，不需要额外判断。
 */
private object MdParseCache {
    private const val MAX_CHARS = 80_000

    private val cache = object : android.util.LruCache<String, MarkdownParseResult>(MAX_CHARS) {
        override fun sizeOf(key: String, value: MarkdownParseResult): Int =
            value.preprocessed.length.coerceAtLeast(1)
    }

    fun get(content: String): MarkdownParseResult? = cache.get(content)

    fun put(content: String, result: MarkdownParseResult) {
        cache.put(content, result)
    }
}

@Composable
fun MarkdownBlock(
    content: String,
    modifier: Modifier = Modifier,
    style: TextStyle = LocalTextStyle.current,
    onClickCitation: (String) -> Unit = {}
) {
    // 首次也在后台解析；长文打开会话时不再阻塞主线程。
    // 初始值直接查缓存：滑回来（条目被重建）时命中即可首帧渲染，不再闪原文。
    var data by remember { mutableStateOf<MarkdownParseResult?>(MdParseCache.get(content)) }

    // 监听内容变化，重新解析 AST 树（后台线程，防止频繁更新掉帧）。
    //
    // 退避策略对齐 DeepSeek chat-demo 的 useThrottleMarkdownRender：
    // 每次解析后记录耗时，下一次至少等待「耗时 × MARKDOWN_COST_RATE」（上限 MARKDOWN_MAX_WAIT_MS）。
    // 光靠事件侧的按长度节流（LocalExecutionEngine.streamThrottleMs）不够——
    // 它无法感知本次解析本身的成本，当解析比 emit 更慢时刷新会持续堆积，
    // 表现为长回答「一顿一顿」。
    val updatedContent by rememberUpdatedState(content)
    LaunchedEffect(Unit) {
        snapshotFlow { updatedContent }
            .distinctUntilChanged()
            .mapLatest { text ->
                // 已有解析结果（滚动回看、同一段内容重复出现）直接复用
                MdParseCache.get(text)?.let { return@mapLatest it }
                val startedAt = android.os.SystemClock.uptimeMillis()
                val parsed = parseMarkdown(text)
                val cost = android.os.SystemClock.uptimeMillis() - startedAt
                // 只在「一帧内解析不完」时补偿剩余预算（已花掉的 cost 要扣除），
                // 解析很快时完全不放慢，交给 ViewModel 的长度节流控制节奏。
                // mapLatest 期间到达的新内容会被合并，等待不会累积。
                if (cost >= MARKDOWN_SLOW_MS) {
                    val remaining = cost * (MARKDOWN_COST_RATE - 1)
                    kotlinx.coroutines.delay(kotlin.math.min(MARKDOWN_MAX_WAIT_MS, remaining))
                }
                MdParseCache.put(text, parsed)
                parsed
            }
            .catch { exception -> exception.printStackTrace() }
            .flowOn(Dispatchers.Default)
            .collect { data = it }
    }

    val parsed = data
    if (parsed == null) {
        // 首帧先显示原文，既避免同步解析卡顿，也避免长文解析期间消息空白。
        Text(text = content, modifier = modifier.padding(horizontal = 4.dp), style = style)
        return
    }

    val htmlDocument = parsed.htmlDocument
    if (htmlDocument != null) {
        MarkdownNew(
            document = htmlDocument,
            modifier = modifier,
            style = style,
            onClickCitation = onClickCitation,
        )
    } else {
        ProvideTextStyle(style) {
            Column(
                modifier = modifier.padding(horizontal = 4.dp)
            ) {
                // 按块渲染：每块用自己的文本切片做 key，内容没变的块在 Compose
                // 侧被整体跳过（remember 命中 → MarkdownNode 里的 AnnotatedString
                // 复用旧值 → Text 拿到同一个对象 → 不重排版）。
                //
                // 旧实现直接遍历顶层节点：虽然单看每个节点都在 remember，但长回答
                // 流式刷新时**末块变长会让所有后续节点位移**，且 MarkdownNode 的
                // 递归层级每次重建；实测整篇重排比只重排末块贵一个量级。
                // 块数量通常是个位数，Column 的管理开销可以忽略。
                val blocks = parsed.blocks
                if (blocks.isEmpty()) {
                    parsed.astTree.children.fastForEach { child ->
                        MarkdownNode(
                            node = child, content = parsed.preprocessed, onClickCitation = onClickCitation
                        )
                    }
                } else {
                    blocks.forEachIndexed { index, block ->
                        // key 用「块序号 + 文本长度」而不是整块文本：
                        //   - 纯长度不够（末块内容变但长度可能相同），加序号区分块；
                        //   - 用整块文本当 key 会让末块每帧被重建，代码块「展开/复制
                        //     成功」这类内部状态每帧被重置，用户点不动按钮。
                        // 块序号在前，块内容变长时 Compose 仍认为是同一块（只是内容
                        // 变了），内部 remember 该失效的自然失效，该保留的（展开态）
                        // 也能保留。
                        key(index, block.nodes.firstOrNull()?.startOffset ?: -1) {
                            Column {
                                block.nodes.fastForEach { child ->
                                    MarkdownNode(
                                        node = child,
                                        content = parsed.preprocessed,
                                        onClickCitation = onClickCitation,
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

object HeaderStyle {
    private const val LINE_HEIGHT_RATIO = 1.4f

    fun fromLevel(level: Int, fontSizeRatio: Float): TextStyle {
        // 对齐 dshgo：紧凑的层级差异，避免聊天正文里的标题像落地页。
        val fontSize = when (level) {
            1 -> 20.sp
            2 -> 18.sp
            3 -> 17.sp
            4 -> 16.sp
            5 -> 15.sp
            else -> 14.sp
        } * fontSizeRatio

        return TextStyle(
            fontStyle = FontStyle.Normal,
            fontWeight = FontWeight.SemiBold,
            fontSize = fontSize,
            lineHeight = fontSize * LINE_HEIGHT_RATIO,
        )
    }

    fun verticalPadding(level: Int) = when (level) {
        1 -> 10.dp
        2 -> 8.dp
        3 -> 6.dp
        4 -> 5.dp
        5 -> 4.dp
        else -> 3.dp
    }

    fun fromMarkdownType(type: IElementType, fontSizeRatio: Float): TextStyle = fromLevel(
        level = when (type) {
            MarkdownElementTypes.ATX_1 -> 1
            MarkdownElementTypes.ATX_2 -> 2
            MarkdownElementTypes.ATX_3 -> 3
            MarkdownElementTypes.ATX_4 -> 4
            MarkdownElementTypes.ATX_5 -> 5
            MarkdownElementTypes.ATX_6 -> 6
            else -> 6
        },
        fontSizeRatio = fontSizeRatio,
    )

    fun verticalPadding(type: IElementType) = verticalPadding(
        level = when (type) {
            MarkdownElementTypes.ATX_1 -> 1
            MarkdownElementTypes.ATX_2 -> 2
            MarkdownElementTypes.ATX_3 -> 3
            MarkdownElementTypes.ATX_4 -> 4
            MarkdownElementTypes.ATX_5 -> 5
            else -> 6
        }
    )
}

@Composable
private fun MarkdownNode(
    node: ASTNode,
    content: String,
    modifier: Modifier = Modifier,
    onClickCitation: (String) -> Unit = {},
    listLevel: Int = 0
) {
    when (node.type) {
        // 文件根节点
        MarkdownElementTypes.MARKDOWN_FILE -> {
            node.children.fastForEach { child ->
                MarkdownNode(
                    node = child, content = content, modifier = modifier, onClickCitation = onClickCitation
                )
            }
        }

        // 段落
        MarkdownElementTypes.PARAGRAPH -> {
            Paragraph(
                node = node, content = content, modifier = modifier, onClickCitation = onClickCitation
            )
        }

        // 标题
        MarkdownElementTypes.ATX_1, MarkdownElementTypes.ATX_2, MarkdownElementTypes.ATX_3, MarkdownElementTypes.ATX_4, MarkdownElementTypes.ATX_5, MarkdownElementTypes.ATX_6 -> {
            val style = HeaderStyle.fromMarkdownType(
                type = node.type,
                fontSizeRatio = 1f,
            )
            val headingPadding = HeaderStyle.verticalPadding(node.type)
            ProvideTextStyle(value = LocalTextStyle.current.merge(style)) {
                FlowRow(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                    node.children.fastForEach { node ->
                        if (node.type == MarkdownTokenTypes.ATX_CONTENT) {
                            Paragraph(
                                node = node,
                                content = content,
                                onClickCitation = onClickCitation,
                                modifier = modifier.padding(vertical = headingPadding),
                                trim = true,
                            )
                        }
                    }
                }
            }
        }

        // 列表
        MarkdownElementTypes.UNORDERED_LIST -> {
            UnorderedListNode(
                node = node,
                content = content,
                modifier = modifier,
                onClickCitation = onClickCitation,
                level = listLevel
            )
        }

        MarkdownElementTypes.ORDERED_LIST -> {
            OrderedListNode(
                node = node,
                content = content,
                modifier = modifier,
                onClickCitation = onClickCitation,
                level = listLevel
            )
        }

        // Checkbox
        GFMTokenTypes.CHECK_BOX -> {
            val isChecked = node.getTextInNode(content).trim() == "[x]"
            Surface(
                shape = RoundedCornerShape(2.dp),
                color = MaterialTheme.colorScheme.primary.copy(alpha = 0.1f),
                modifier = modifier,
            ) {
                Box(
                    modifier = Modifier
                        .padding(2.dp)
                        .size(LocalTextStyle.current.fontSize.toDp() * 0.8f),
                    contentAlignment = Alignment.Center,
                ) {
                    if (isChecked) {
                        Icon(
                            imageVector = Icons.Filled.Check,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.primary
                        )
                    }
                }
            }
        }

        // 引用块
        MarkdownElementTypes.BLOCK_QUOTE -> {
            val contentColor = LocalContentColor.current
            ProvideTextStyle(
                LocalTextStyle.current.copy(
                    color = contentColor.copy(alpha = 0.76f),
                    fontStyle = FontStyle.Normal,
                )
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(vertical = 4.dp)
                        .clip(RoundedCornerShape(8.dp))
                        .background(contentColor.copy(alpha = 0.055f))
                        .drawBehind {
                            drawRect(
                                color = contentColor.copy(alpha = 0.28f),
                                size = size.copy(width = 3.dp.toPx()),
                            )
                        }
                        .padding(horizontal = 12.dp, vertical = 8.dp)
                ) {
                    node.children.fastForEach { child ->
                        MarkdownNode(
                            node = child, content = content, onClickCitation = onClickCitation
                        )
                    }
                }
            }
        }

        // 链接
        MarkdownElementTypes.INLINE_LINK -> {
            val linkText = node.findChildOfTypeRecursive(MarkdownElementTypes.LINK_TEXT)
                ?.findChildOfTypeRecursive(GFMTokenTypes.GFM_AUTOLINK, MarkdownTokenTypes.TEXT)?.getTextInNode(content)
                ?: ""
            val linkDest =
                node.findChildOfTypeRecursive(MarkdownElementTypes.LINK_DESTINATION)?.getTextInNode(content) ?: ""
            val context = LocalContext.current
            Text(
                text = linkText,
                color = MaterialTheme.colorScheme.primary,
                textDecoration = TextDecoration.Underline,
                modifier = modifier.clickable {
                    val intent = Intent(Intent.ACTION_VIEW, linkDest.toUri())
                    context.startActivity(intent)
                })
        }

        // 加粗和斜体
        MarkdownElementTypes.EMPH -> {
            ProvideTextStyle(TextStyle(fontStyle = FontStyle.Italic)) {
                node.children.fastForEach { child ->
                    MarkdownNode(
                        node = child, content = content, modifier = modifier, onClickCitation = onClickCitation
                    )
                }
            }
        }

        MarkdownElementTypes.STRONG -> {
            ProvideTextStyle(TextStyle(fontWeight = FontWeight.Bold)) {
                node.children.fastForEach { child ->
                    MarkdownNode(
                        node = child, content = content, modifier = modifier, onClickCitation = onClickCitation
                    )
                }
            }
        }

        // GFM 特殊元素
        GFMElementTypes.STRIKETHROUGH -> {
            Text(
                text = node.getTextInNode(content), textDecoration = TextDecoration.LineThrough, modifier = modifier
            )
        }

        GFMElementTypes.TABLE -> {
            TableNode(node = node, content = content, modifier = modifier)
        }

        MarkdownTokenTypes.HORIZONTAL_RULE -> {
            HorizontalDivider(
                modifier = Modifier.padding(vertical = 16.dp),
                color = MaterialTheme.colorScheme.primary.copy(alpha = 0.5f),
                thickness = 0.5.dp
            )
        }

        // 图片
        MarkdownElementTypes.IMAGE -> {
            val altText = node.findChildOfTypeRecursive(MarkdownElementTypes.LINK_TEXT)?.getTextInNode(content) ?: ""
            val imageUrl =
                node.findChildOfTypeRecursive(MarkdownElementTypes.LINK_DESTINATION)?.getTextInNode(content) ?: ""
            Column(
                modifier = modifier, horizontalAlignment = Alignment.CenterHorizontally
            ) {
                ZoomableAsyncImage(
                    model = imageUrl,
                    contentDescription = altText,
                    modifier = Modifier
                        .clip(RoundedCornerShape(8.dp))
                        .widthIn(min = 120.dp)
                        .heightIn(min = 120.dp),
                )
            }
        }

        GFMElementTypes.INLINE_MATH -> {
            val formula = node.getTextInNode(content)
            MathInline(
                formula, modifier = modifier.padding(horizontal = 1.dp),
                fontSize = LocalTextStyle.current.fontSize
            )
        }

        GFMElementTypes.BLOCK_MATH -> {
            val formula = node.getTextInNode(content)
            MathBlock(
                formula, modifier = modifier
                    .fillMaxWidth()
                    .padding(vertical = 8.dp),
                fontSize = LocalTextStyle.current.fontSize
            )
        }

        MarkdownElementTypes.CODE_SPAN -> {
            val code = node.getTextInNode(content).trim('`')
            Text(
                text = code,
                fontFamily = FontFamily.Monospace,
                style = LocalTextStyle.current.copy(fontFeatureSettings = "'calt' 0, 'liga' 0, 'clig' 0"),
                modifier = modifier
            )
        }

        MarkdownElementTypes.CODE_BLOCK -> {
            val code = node.getTextInNode(content)
            Text(
                text = code,
                modifier = modifier,
            )
        }

        // 代码块
        MarkdownElementTypes.CODE_FENCE -> {
            // 这里不能直接取CODE_FENCE_CONTENT的内容，因为首行indent没有包含在内
            // 因此，需要往上找到最后一个EOL元素，用它来作为代码块的起始offset
            val contentStartIndex = node.children.indexOfFirst { it.type == MarkdownTokenTypes.CODE_FENCE_CONTENT }
            if (contentStartIndex == -1) return
            val eolElement =
                node.children.subList(0, contentStartIndex).findLast { it.type == MarkdownTokenTypes.EOL } ?: return
            val codeContentStartOffset = eolElement.endOffset
            val codeContentEndOffset =
                node.children.findLast { it.type == MarkdownTokenTypes.CODE_FENCE_CONTENT }?.endOffset ?: return
            val code = content.substring(
                codeContentStartOffset, codeContentEndOffset
            ).trimIndent()

            val language =
                node.findChildOfTypeRecursive(MarkdownTokenTypes.FENCE_LANG)?.getTextInNode(content) ?: "plaintext"
            val hasEnd = node.findChildOfTypeRecursive(MarkdownTokenTypes.CODE_FENCE_END) != null

            HighlightCodeBlock(
                code = code,
                language = language,
                modifier = Modifier
                    .padding(bottom = 4.dp)
                    .fillMaxWidth(),
                completeCodeBlock = hasEnd
            )
        }

        MarkdownTokenTypes.TEXT -> {
            val text = node.getTextInNode(content)
            Text(
                text = text,
                modifier = modifier,
            )
        }

        MarkdownElementTypes.HTML_BLOCK -> {
            val text = node.getTextInNode(content)
            SimpleHtmlBlock(
                html = text, modifier = modifier
            )
        }

        // 其他类型的节点，递归处理子节点
        else -> {
            // 递归处理其他节点的子节点
            node.children.fastForEach { child ->
                MarkdownNode(
                    node = child, content = content, modifier = modifier, onClickCitation = onClickCitation
                )
            }
        }
    }
}

@Composable
private fun UnorderedListNode(
    node: ASTNode,
    content: String,
    modifier: Modifier = Modifier,
    onClickCitation: (String) -> Unit = {},
    level: Int = 0
) {
    val bulletStyle = when (level % 3) {
        0 -> "• "
        1 -> "◦ "
        else -> "▪ "
    }

    Column(
        modifier = modifier.padding(start = (level * 8).dp)
    ) {
        node.children.fastForEach { child ->
            if (child.type == MarkdownElementTypes.LIST_ITEM) {
                ListItemNode(
                    node = child,
                    content = content,
                    bulletText = bulletStyle,
                    onClickCitation = onClickCitation,
                    level = level
                )
            }
        }
    }
}

@Composable
private fun OrderedListNode(
    node: ASTNode,
    content: String,
    modifier: Modifier = Modifier,
    onClickCitation: (String) -> Unit = {},
    level: Int = 0
) {
    Column(modifier.padding(start = (level * 8).dp)) {
        var index = 1
        node.children.fastForEach { child ->
            if (child.type == MarkdownElementTypes.LIST_ITEM) {
                val numberText =
                    child.findChildOfTypeRecursive(MarkdownTokenTypes.LIST_NUMBER)?.getTextInNode(content) ?: "$index. "
                ListItemNode(
                    node = child,
                    content = content,
                    bulletText = numberText,
                    onClickCitation = onClickCitation,
                    level = level
                )
                index++
            }
        }
    }
}

@Composable
private fun ListItemNode(
    node: ASTNode, content: String, bulletText: String, onClickCitation: (String) -> Unit = {}, level: Int
) {
    Column {
        // 分离列表项的直接内容和嵌套列表
        val (directContent, nestedLists) = separateContentAndLists(node)
        // directContent 渲染处理
        if (directContent.isNotEmpty()) {
            Row(modifier = Modifier.fillMaxWidth().padding(vertical = 1.dp)) {
                // 固定悬挂缩进：数字右对齐，后续行与首行共用同一条文字起点。
                Text(
                    text = bulletText.trim(),
                    modifier = Modifier.width(28.dp),
                    textAlign = TextAlign.End,
                    color = LocalContentColor.current.copy(alpha = 0.65f),
                )
                Spacer(Modifier.width(8.dp))
                FlowRow(
                    modifier = Modifier.weight(1f),
                    itemVerticalAlignment = Alignment.CenterVertically,
                ) {
                    directContent.fastForEach { contentChild ->
                        MarkdownNode(
                            node = contentChild,
                            content = content,
                            onClickCitation = onClickCitation,
                            listLevel = level,
                        )
                    }
                }
            }
        }
        // nestedLists 渲染处理
        nestedLists.fastForEach { nestedList ->
            MarkdownNode(
                node = nestedList, content = content, onClickCitation = onClickCitation, listLevel = level + 1 // 增加层级
            )
        }
    }
}

// 分离列表项的直接内容和嵌套列表
private fun separateContentAndLists(listItemNode: ASTNode): Pair<List<ASTNode>, List<ASTNode>> {
    val directContent = mutableListOf<ASTNode>()
    val nestedLists = mutableListOf<ASTNode>()
    listItemNode.children.fastForEach { child ->
        when (child.type) {
            MarkdownElementTypes.UNORDERED_LIST, MarkdownElementTypes.ORDERED_LIST -> {
                nestedLists.add(child)
            }

            else -> {
                directContent.add(child)
            }
        }
    }
    return directContent to nestedLists
}

@Composable
private fun Paragraph(
    node: ASTNode,
    content: String,
    trim: Boolean = false,
    onClickCitation: (String) -> Unit = {},
    modifier: Modifier,
) {
    if (node.findChildOfTypeRecursive(MarkdownElementTypes.IMAGE, GFMElementTypes.BLOCK_MATH) != null) {
        FlowRow(modifier = modifier) {
            node.children.fastForEach { child ->
                MarkdownNode(
                    node = child, content = content, onClickCitation = onClickCitation
                )
            }
        }
        return
    }

    val colorScheme = MaterialTheme.colorScheme
    val textStyle = LocalTextStyle.current
    val density = LocalDensity.current
    val latexColorArgb = LocalContentColor.current.toArgb()
    // 只按本段文本缓存；文本变化时一起替换公式 map，避免流式更新累积失效条目。
    val nodeText = content.substring(node.startOffset, node.endOffset)
    val inlineContents = remember(nodeText, colorScheme, density, textStyle, onClickCitation) {
        mutableStateMapOf<String, InlineTextContent>()
    }
    val hasInlineMath = remember(nodeText) {
        node.findChildOfTypeRecursive(GFMElementTypes.INLINE_MATH) != null
    }
    FlowRow(
        modifier = modifier.then(
            if (node.nextSibling() != null) Modifier.padding(bottom = LocalTextStyle.current.fontSize.toDp())
            else Modifier
        )
    ) {
        val annotatedString = remember(
            nodeText,
            latexColorArgb,
            colorScheme,
            density,
            textStyle,
            onClickCitation,
        ) {
            buildAnnotatedString {
                node.children.fastForEach { child ->
                    appendMarkdownNodeContent(
                        node = child,
                        content = content,
                        inlineContents = inlineContents,
                        colorScheme = colorScheme,
                        onClickCitation = onClickCitation,
                        style = textStyle,
                        density = density,
                        trim = trim,
                        latexColorArgb = latexColorArgb,
                    )
                }
            }
        }
        Text(
            text = annotatedString,
            modifier = Modifier,
            inlineContent = inlineContents,
            softWrap = true,
            overflow = TextOverflow.Visible,
            style = LocalTextStyle.current.copy(
                lineHeight = if (hasInlineMath) TextUnit.Unspecified else LocalTextStyle.current.lineHeight
            )
        )
    }
}

@Composable
private fun TableNode(node: ASTNode, content: String, modifier: Modifier = Modifier) {
    // 提取表格的标题行和数据行
    val headerNode = node.children.find { it.type == GFMElementTypes.HEADER }
    val rowNodes = node.children.filter { it.type == GFMElementTypes.ROW }

    // 计算列数（从标题行获取）
    val columnCount = headerNode?.children?.count { it.type == GFMTokenTypes.CELL } ?: 0

    // 检查是否有足够的列来显示表格
    if (columnCount == 0) return

    // 提取表头单元格文本
    val headerCells =
        headerNode?.children?.filter { it.type == GFMTokenTypes.CELL }?.map { it.getTextInNode(content).trim() }
            ?: emptyList()

    // 提取所有行的数据
    val rows = rowNodes.map { rowNode ->
        rowNode.children.filter { it.type == GFMTokenTypes.CELL }.map { it.getTextInNode(content).trim() }
    }

    // 创建表头/行单元格 composable 列表。
    // remember：旧实现在每次重组时重建 rows × columnCount 个 lambda（20 行 5 列 = 100 个新对象/次），
    // 大表格在滚动与流式刷新时会产生可观测的分配压力。
    val headers = remember(columnCount, headerCells) {
        List(columnCount) { columnIndex ->
            @Composable {
                MarkdownBlock(
                    content = if (columnIndex < headerCells.size) headerCells[columnIndex] else "",
                )
            }
        }
    }

    val rowComposables = remember(columnCount, rows) {
        rows.map { rowData ->
            List(columnCount) { columnIndex ->
                @Composable {
                    MarkdownBlock(
                        content = if (columnIndex < rowData.size) rowData[columnIndex] else "",
                    )
                }
            }
        }
    }

    val clipboardManager = LocalClipboard.current
    val scope = rememberCoroutineScope()
    val context = LocalContext.current

    // 表格原始markdown文本（用于复制）和CSV内容（用于下载）
    val tableMarkdown = remember(node, content) { node.getTextInNode(content).trim() }
    val tableCsv = remember(headerCells, rows) { buildTableCsv(headerCells, rows) }

    val createDocumentLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.CreateDocument("text/csv")
    ) { uri ->
        uri?.let {
            scope.launch {
                try {
                    context.contentResolver.openOutputStream(it)?.use { outputStream ->
                        outputStream.write(tableCsv.toByteArray())
                    }
                } catch (e: Exception) {
                    e.printStackTrace()
                }
            }
        }
    }

    // 渲染表格卡片（工具栏 + 表格）
    Column(
        modifier = modifier
            .padding(vertical = 8.dp)
            .clip(MaterialTheme.shapes.large)
            .border(BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant), MaterialTheme.shapes.large)
            .background(MaterialTheme.colorScheme.surfaceContainer)
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .background(MaterialTheme.colorScheme.surfaceContainerHighest)
                .padding(horizontal = 12.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                text = "表格",
                fontSize = 12.sp,
                lineHeight = 12.sp,
                fontWeight = FontWeight.SemiBold,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Spacer(Modifier.weight(1f))
            Row(
                horizontalArrangement = Arrangement.spacedBy(16.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                val iconSize = 16.dp
                val iconTint = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.5f)

                Icon(
                    imageVector = Icons.Outlined.ContentCopy,
                    contentDescription = "Copy",
                    tint = iconTint,
                    modifier = Modifier
                        .clip(RoundedCornerShape(4.dp))
                        .clickable {
                            scope.launch {
                                clipboardManager.setClipEntry(ClipEntry(ClipData.newPlainText("table", tableMarkdown)))
                            }
                        }
                        .padding(4.dp)
                        .size(iconSize)
                )

                Icon(
                    imageVector = Icons.Outlined.Download,
                    contentDescription = "Download",
                    tint = iconTint,
                    modifier = Modifier
                        .clip(RoundedCornerShape(4.dp))
                        .clickable {
                            createDocumentLauncher.launch("table_${System.currentTimeMillis()}.csv")
                        }
                        .padding(4.dp)
                        .size(iconSize)
                )
            }
        }
        DataTable(
            headers = headers,
            rows = rowComposables,
            columnMinWidths = List(columnCount) { 80.dp },
            columnMaxWidths = List(columnCount) { 200.dp },
            outerBorder = null,
            shape = RectangleShape,
            scrollKey = tableMarkdown,
        )
    }
}

// 构建CSV内容，对包含逗号/引号/换行的字段进行转义
private fun buildTableCsv(headerCells: List<String>, rows: List<List<String>>): String {
    fun escape(field: String): String {
        return if (field.any { it == ',' || it == '"' || it == '\n' }) {
            "\"${field.replace("\"", "\"\"")}\""
        } else {
            field
        }
    }
    return buildString {
        appendLine(headerCells.joinToString(",") { escape(it) })
        rows.forEach { row ->
            appendLine(row.joinToString(",") { escape(it) })
        }
    }
}

private fun AnnotatedString.Builder.appendMarkdownNodeContent(
    node: ASTNode,
    content: String,
    trim: Boolean = false,
    inlineContents: MutableMap<String, InlineTextContent>,
    colorScheme: ColorScheme,
    density: Density,
    style: TextStyle,
    latexColorArgb: Int = 0,
    onClickCitation: (String) -> Unit = {},
) {
    when {
        node.type == MarkdownTokenTypes.BLOCK_QUOTE -> {}

        node.type == GFMTokenTypes.GFM_AUTOLINK -> {
            val link = node.getTextInNode(content)
            withLink(LinkAnnotation.Url(link)) {
                withStyle(SpanStyle(fontStyle = FontStyle.Italic)) {
                    append(link)
                }
            }
        }

        node is LeafASTNode -> {
            val text = node.getTextInNode(content).let {
                if (trim) {
                    it.trim()
                } else {
                    it
                }.replace(BREAK_LINE_REGEX, "\n")
            }
            append(
                text = text,
            )
        }

        node.type == MarkdownElementTypes.EMPH -> {
            withStyle(SpanStyle(fontStyle = FontStyle.Italic)) {
                node.children.trim(MarkdownTokenTypes.EMPH, 1).fastForEach {
                    appendMarkdownNodeContent(
                        node = it,
                        content = content,
                        inlineContents = inlineContents,
                        colorScheme = colorScheme,
                        density = density,
                        style = style,
                        latexColorArgb = latexColorArgb,
                        onClickCitation = onClickCitation
                    )
                }
            }
        }

        node.type == MarkdownElementTypes.STRONG -> {
            withStyle(SpanStyle(fontWeight = FontWeight.Bold)) {
                node.children.trim(MarkdownTokenTypes.EMPH, 2).fastForEach {
                    appendMarkdownNodeContent(
                        node = it,
                        content = content,
                        inlineContents = inlineContents,
                        colorScheme = colorScheme,
                        density = density,
                        style = style,
                        latexColorArgb = latexColorArgb,
                        onClickCitation = onClickCitation
                    )
                }
            }
        }

        node.type == GFMElementTypes.STRIKETHROUGH -> {
            withStyle(SpanStyle(textDecoration = TextDecoration.LineThrough)) {
                node.children.trim(GFMTokenTypes.TILDE, 2).fastForEach {
                    appendMarkdownNodeContent(
                        node = it,
                        content = content,
                        inlineContents = inlineContents,
                        colorScheme = colorScheme,
                        density = density,
                        style = style,
                        latexColorArgb = latexColorArgb,
                        onClickCitation = onClickCitation
                    )
                }
            }
        }

        node.type == MarkdownElementTypes.INLINE_LINK -> {
            val linkDest =
                node.findChildOfTypeRecursive(MarkdownElementTypes.LINK_DESTINATION)?.getTextInNode(content) ?: ""
            val linkText = node.findChildOfTypeRecursive(MarkdownElementTypes.LINK_TEXT)?.getTextInNode(content)
                ?.trim { it == '[' || it == ']' } ?: linkDest
            withLink(LinkAnnotation.Url(linkDest)) {
                withStyle(
                    SpanStyle(
                        color = colorScheme.primary, textDecoration = TextDecoration.Underline
                    )
                ) {
                    append(linkText)
                }
            }
        }

        node.type == MarkdownElementTypes.AUTOLINK -> {
            val links = node.children.trim(MarkdownTokenTypes.LT, 1).trim(MarkdownTokenTypes.GT, 1)
            links.fastForEach { link ->
                withLink(LinkAnnotation.Url(link.getTextInNode(content))) {
                    withStyle(SpanStyle(fontStyle = FontStyle.Italic)) {
                        append(link.getTextInNode(content))
                    }
                }
            }
        }

        node.type == MarkdownElementTypes.CODE_SPAN -> {
            val code = node.getTextInNode(content).trim('`')
            withStyle(
                SpanStyle(
                    fontFamily = FontFamily.Monospace,
                    fontFeatureSettings = "'calt' 0, 'liga' 0, 'clig' 0",
                    fontSize = 0.875.em,
                    color = colorScheme.primary,
                    background = colorScheme.primary.copy(alpha = 0.10f),
                )
            ) {
                append(' ')
                append(code)
                append(' ')
            }
        }

        node.type == GFMElementTypes.INLINE_MATH -> {
            val formula = node.getTextInNode(content)
            val fontSizePx = with(density) { style.fontSize.toPx() }
            // 将过长的行内公式按顶层运算符水平拆分为多段，每段最大宽度限制为字号的两倍，
            // 使其能在文本流中换行，避免单体公式超出可用宽度被挤出屏幕
            val drawables = splitLatex(
                latex = formula,
                maxWidthPx = fontSizePx * 2,
                fontSize = fontSizePx,
                color = latexColorArgb,
            )
            if (drawables.isEmpty()) {
                // 拆分失败时回退为单体内联渲染
                appendInlineContent(formula, "[Latex]")
                val (width, height) = with(density) {
                    assumeLatexSize(
                        latex = formula, fontSize = fontSizePx
                    ).let {
                        it.width().toSp() to it.height().toSp()
                    }
                }
                inlineContents.putIfAbsent(/* key = */ formula,/* value = */ InlineTextContent(
                    placeholder = Placeholder(
                        width = width,
                        height = height,
                        placeholderVerticalAlign = PlaceholderVerticalAlign.TextCenter
                    ), children = {
                        MathInline(
                            latex = formula, modifier = Modifier
                        )
                    })
                )
            } else {
                drawables.forEachIndexed { index, drawable ->
                    // 段间插入零宽空格，提供换行点
                    if (index > 0) append('​')
                    val key = "latex:${formula.hashCode()}:$index"
                    appendInlineContent(key, "[Latex]")
                    val (width, height) = with(density) {
                        drawable.bounds.width().toSp() to drawable.bounds.height().toSp()
                    }
                    inlineContents.putIfAbsent(
                        key, InlineTextContent(
                            placeholder = Placeholder(
                                width = width,
                                height = height,
                                placeholderVerticalAlign = PlaceholderVerticalAlign.TextCenter
                            ), children = {
                                LatexDrawable(drawable = drawable)
                            })
                    )
                }
            }
        }

        // 其他类型继续递归处理
        else -> {
            node.children.fastForEach {
                appendMarkdownNodeContent(
                    node = it,
                    content = content,
                    inlineContents = inlineContents,
                    colorScheme = colorScheme,
                    density = density,
                    style = style,
                    latexColorArgb = latexColorArgb,
                    onClickCitation = onClickCitation
                )
            }
        }
    }
}

/** ```chart 围栏 JSON 解析（宽松模式，容忍模型输出的引号/转义瑕疵） */
private val LENIENT_JSON = Json { isLenient = true; ignoreUnknownKeys = true }

@Composable
internal fun HighlightCodeBlock(
    code: String,
    language: String,
    modifier: Modifier = Modifier,
    completeCodeBlock: Boolean = true,
) {
    val textColor = LocalContentColor.current
    val lang = language.trim().lowercase()
    // 围栏未闭合（流式中）：内容每帧都在长，而 mermaid/svg 走离屏 WebView 渲染、
    // chart 走 JSON 解析——每次都要重新入队、等超时、再回退，视觉上就是闪烁 + 卡顿。
    // 未闭合时统一按普通代码块显示，闭合后再切换成渲染结果。
    //
    // 旧实现把 completeCodeBlock 一路传下来却从未使用（参数是死的），
    // 所以未闭合的围栏也会立刻触发渲染。
    if (completeCodeBlock) {
        when (lang) {
            "mermaid" -> {
                Box(modifier = modifier) {
                    MdMermaidIsland(code, textColor)
                }
                return
            }
            "svg" -> {
                Box(modifier = modifier) {
                    MdSvgIsland(code, textColor)
                }
                return
            }
            "chart" -> {
                // ```chart 围栏：内容为 JSON（与 ChartSpec 相同结构），解析成功渲染原生图表卡片，
                // 失败（含流式输出未写完）回退普通代码块
                val spec = remember(code) {
                    runCatching { ChartSpec.fromJson(LENIENT_JSON.parseToJsonElement(code)) }.getOrNull()
                }
                if (spec != null) {
                    Box(modifier = modifier) {
                        ChartCard(spec = spec)
                    }
                    return
                }
            }
        }
    }
    val highlightsBuilder = rememberMdHighlightsBuilder(dark = textColor.luminance() > 0.5f)
    Box(modifier = modifier) {
        MdCodeCard(
            code = code,
            language = language,
            style = MaterialTheme.typography.bodySmall.copy(
                fontFamily = FontFamily.Monospace,
                fontSize = 13.sp,
                lineHeight = 20.sp,
            ),
            textColor = textColor,
            highlightsBuilder = highlightsBuilder,
            highlight = completeCodeBlock,
        )
    }
}

internal fun ASTNode.getTextInNode(text: String): String {
    return text.substring(startOffset, endOffset)
}

private fun ASTNode.nextSibling(): ASTNode? {
    val brother = this.parent?.children ?: return null
    for (i in brother.indices) {
        if (brother[i] == this) {
            if (i + 1 < brother.size) {
                return brother[i + 1]
            }
        }
    }
    return null
}

internal fun ASTNode.findChildOfTypeRecursive(vararg types: IElementType): ASTNode? {
    if (this.type in types) return this
    for (child in children) {
        val result = child.findChildOfTypeRecursive(*types)
        if (result != null) return result
    }
    return null
}

private fun List<ASTNode>.trim(type: IElementType, size: Int): List<ASTNode> {
    if (this.isEmpty() || size <= 0) return this
    var start = 0
    var end = this.size
    // 从头裁剪
    var trimmed = 0
    while (start < end && trimmed < size && this[start].type == type) {
        start++
        trimmed++
    }
    // 从尾裁剪
    trimmed = 0
    while (end > start && trimmed < size && this[end - 1].type == type) {
        end--
        trimmed++
    }
    return this.subList(start, end)
}
