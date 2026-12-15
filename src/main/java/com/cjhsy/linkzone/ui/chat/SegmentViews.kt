package com.cjhsy.linkzone.ui.chat

import android.content.Intent
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.wrapContentHeight
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.wrapContentWidth
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Description
import androidx.compose.material.icons.filled.InsertDriveFile
import androidx.compose.material.icons.filled.Image
import androidx.compose.material.icons.filled.KeyboardArrowRight
import androidx.compose.material.icons.filled.LocationOn
import androidx.compose.material.icons.filled.OpenInNew
import androidx.compose.material.icons.filled.Person
import androidx.compose.material.icons.filled.Poll
import androidx.compose.material.icons.filled.TouchApp
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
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
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil.compose.AsyncImage
import coil.request.ImageRequest
import com.cjhsy.linkzone.data.model.ChatSource
import com.cjhsy.linkzone.data.model.MessageSegment
import com.cjhsy.linkzone.data.model.sourceItems
import com.cjhsy.linkzone.ui.chat.md.MarkdownContent
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import java.net.URI

/**
 * 消息段渲染入口。
 *
 * 任何内容（文本/Markdown/媒体）长按都经 [onMediaLongClick] 上抛（弹消息操作菜单）。
 *
 * # 这里不再有「划选模式」
 *
 * 旧实现有一个 `freeCopy` 开关：为 true 时把整段内容包进 `SelectionContainer`，
 * 长按让位给文本选择。它带来三个问题——状态在界面上看不见、退出方式是
 * 「点空白」因而不可发现、并且和长按菜单抢同一个手势。
 *
 * 划选现在发生在独立的「选择文字」面板里（[com.cjhsy.linkzone.ui.chat.SelectTextSheet]），
 * 原位交互完全不受影响。这里只负责正常渲染。
 */
@Composable
fun SegmentContent(
    segments: List<MessageSegment>?,
    fallback: String,
    isSelf: Boolean,
    baseUrl: String,
    onMediaLongClick: (() -> Unit)? = null,
    /** 点击文本/Markdown 非链接区域回调（编辑等） */
    onTextClick: (() -> Unit)? = null,
    /**
     * 打开交付文件（`present` 卡片点击）。参数是工作区相对路径。
     *
     * 与 [onTextClick] 分开：那个同时用于「点正文进入编辑」，
     * 语义完全不同，共用一个回调会让点文件卡触发编辑。
     */
    onOpenFile: ((String) -> Unit)? = null,
    /**
     * 打开本轮轨迹面板（`sys.turn` 脚注右侧的「›」）。
     *
     * 与「详情」展开分开：详情是就地一行行读；面板是遮罩式的
     * 「这一轮慢在哪」，看完就关。
     */
    onOpenTrace: (() -> Unit)? = null,
    /**
     * 正文是否占满父容器宽：AI 文档流为 true；用户消息传 false，
     * 纯文本按内容收束贴右，块级元素仍可撑满限宽容器。
     */
    fillWidth: Boolean = true,
    /**
     * 工具行是否播放入场动画。
     *
     * 只有**正在流式生成的那条消息**传 true。历史消息千万不能传 true：LazyColumn
     * 滑出视口会销毁条目，往上翻时重新组装，入场动画（淡入 + 高度从 0 长高，
     * 240ms）就会对每一条历史工具行重播一遍——既不符合语义，也是滑动卡顿的大头。
     */
    animateEnter: Boolean = false,
    /**
     * 正文覆盖文本（打字 pacing 用）：非 null 时，最后一段正文按该文本渲染。
     *
     * 只覆盖**最后一个** text/markdown 段：pacing 的目标就是「正在生成的那段」，
     * 其余段（思考、工具、来源）原样渲染。
     */
    streamingTextOverride: String? = null,
) {
    // 自己气泡的前景色跟随主题 onPrimary（暗色主题 primary 是亮青，配深字；浅色紫配白字），
    // 不要硬编码白——暗色下亮青底白字完全看不清
    val onSurface = if (isSelf) MaterialTheme.colorScheme.onPrimary else MaterialTheme.colorScheme.onSurface
    val linkColor = if (isSelf) MaterialTheme.colorScheme.onPrimary else MaterialTheme.colorScheme.primary
    if (segments.isNullOrEmpty()) {
        val plain: @Composable () -> Unit = {
            MarkdownContent(
                markdown = fallback.ifBlank { " " },
                textColor = onSurface,
                linkColor = linkColor,
                baseUrl = baseUrl,
                fillWidth = fillWidth,
            )
        }
        plain()
        return
    }
    val content: @Composable () -> Unit = {
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            // 找出「最后一个正文段」的下标：只有它需要 pacing 覆盖
            val lastTextIdx = segments.indexOfLast { it.type == "text" || it.type == "markdown" }
            // 连续的 tool 段攒成一批：达到 3 个就折叠成一行摘要。
            //
            // 为什么在这里分组而不是在 ViewModel 里：只有渲染层知道「相邻」
            // ——ViewModel 看到的是扁平 segments 列表，中间可能夹着 thinking
            // 或正文，那些是天然的分隔符，不能跨过去合并。
            var i = 0
            while (i < segments.size) {
                val seg = segments[i]
                if (seg.type == "tool") {
                    var j = i
                    while (j < segments.size && segments[j].type == "tool") j++
                    val run = segments.subList(i, j)
                    if (run.size >= TOOL_GROUP_THRESHOLD) {
                        ToolCallGroup(segs = run, onSurface = onSurface)
                    } else {
                        // 不足 3 个：逐行显示，信息量比摘要更大
                        Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                            // enterIndex 按序号错开入场动画（每项 30ms，最多 8 项）。
                            // 这三个是同时出现的（同一批工具调用），错开才不显得齐刷刷。
                            // 仅流式消息传 animateEnter，历史消息 -1 = 不参与动画。
                            run.forEachIndexed { idx, seg ->
                                ToolCallRow(
                                    seg,
                                    onSurface,
                                    enterIndex = if (animateEnter) idx else -1,
                                )
                            }
                        }
                    }
                    i = j
                    continue
                }
                SegmentView(
                    seg = seg,
                    isSelf = isSelf,
                    baseUrl = baseUrl,
                    onSurface = onSurface,
                    onMediaLongClick = onMediaLongClick,
                    onTextClick = onTextClick,
                    onOpenFile = onOpenFile,
                    onOpenTrace = onOpenTrace,
                    fillWidth = fillWidth,
                    textOverride = if (i == lastTextIdx) streamingTextOverride else null,
                )
                i++
            }
        }
    }
    content()
}

// ============================================================================
// 单段分发
// ============================================================================

@Composable
private fun SegmentView(
    seg: MessageSegment,
    isSelf: Boolean,
    baseUrl: String,
    onSurface: Color,
    onMediaLongClick: (() -> Unit)? = null,
    onTextClick: (() -> Unit)? = null,
    onOpenFile: ((String) -> Unit)? = null,
    onOpenTrace: (() -> Unit)? = null,
    fillWidth: Boolean = true,
    /** 非 null 时替换本段正文（打字 pacing） */
    textOverride: String? = null,
) {
    val muted = onSurface.copy(alpha = 0.72f)
    val context = LocalContext.current

    fun open(rawUrl: String) {
        if (rawUrl.isBlank()) return
        // 外部浏览器无法带请求头：服务器媒体 URL 以 ?token= 附带凭证（/public/uploads/ 已需鉴权）
        val url = com.cjhsy.linkzone.core.network.MediaAuth.urlWithToken(resolveMedia(rawUrl, baseUrl))
        runCatching {
            context.startActivity(Intent(Intent.ACTION_VIEW, android.net.Uri.parse(url)))
        }
    }

    // 文本段与 AI markdown 回复走同一渲染器：代码块/表格/SVG/图片/加粗等能力完全一致
    when (seg.type) {
        "text", "markdown" -> MarkdownContent(
            markdown = textOverride ?: seg.get(if (seg.type == "markdown") "content" else "text"),
            textColor = onSurface,
            linkColor = if (isSelf) MaterialTheme.colorScheme.onPrimary else MaterialTheme.colorScheme.primary,
            baseUrl = baseUrl,
            fillWidth = fillWidth,
        )

        "image" -> ImageBlock(seg, baseUrl, badge = null, onLongClick = onMediaLongClick)

        /*
         * 交付文件卡（`present` 的产物）。
         *
         * 画在正文下方，每行：文件图标 + 文件名 + 说明。
         * 点击回调走 onTextClick —— 调用方（ChatScreen）把它接到
         * 打开工作区文件的入口上。没有回调时退化为不可点。
         */
        "present" -> PresentFilesBlock(seg, onSurface, onOpenFile = onOpenFile)

        "flash" -> ImageBlock(seg, baseUrl, badge = "闪照", onLongClick = onMediaLongClick)

        "animation" -> ImageBlock(seg, baseUrl, badge = "GIF", onLongClick = onMediaLongClick)

        "voice" -> VoicePlayerRow(
            rawUrl = seg.mediaUrl,
            durationSec = seg.getInt("duration"),
            isSelf = isSelf,
            baseUrl = baseUrl
        )

        "audio" -> AudioCard(
            rawUrl = seg.mediaUrl,
            jumpUrl = "",
            title = seg.get("title").ifBlank { audioFileName(seg.mediaUrl) },
            artist = seg.get("artist"),
            rawCover = seg.get("cover"),
            baseUrl = baseUrl,
            onLongClick = onMediaLongClick
        )

        "video" -> InlineVideoPlayer(
            rawUrl = seg.mediaUrl,
            rawCover = seg.get("cover"),
            durationSec = seg.getInt("duration"),
            title = seg.get("title"),
            baseUrl = baseUrl,
            onLongClick = onMediaLongClick
        )

        "file" -> FileBlock(seg, isSelf, onClick = { open(seg.mediaUrl) })

        "reply" -> ReplyQuote(seg, onSurface)

        "link" -> LinkBlock(seg, baseUrl, isSelf, onClick = { open(seg.get("url")) })

        "location" -> LocationBlock(seg, isSelf)

        "contact" -> ContactBlock(seg, isSelf)

        "mention", "mention_all" -> Text(
            seg.display,
            style = MaterialTheme.typography.bodyMedium,
            fontWeight = FontWeight.SemiBold,
            color = if (isSelf) MaterialTheme.colorScheme.onPrimary else MaterialTheme.colorScheme.primary
        )

        "face", "sticker" -> FaceChip(seg, isSelf)

        "keyboard" -> KeyboardBlock(seg, onSurface)

        "forward" -> ForwardBlock(seg, onSurface)

        "node" -> NodeBlock(seg, onSurface)

        "music" -> AudioCard(
            // 有直链（data.audio）可播；仅有跳转链接时呈静态卡（去来源播放）
            rawUrl = seg.get("audio"),
            jumpUrl = seg.get("url"),
            title = seg.get("title").ifBlank {
                audioFileName(seg.get("audio").ifBlank { seg.get("url") })
            },
            artist = seg.get("artist"),
            rawCover = seg.get("cover"),
            baseUrl = baseUrl,
            onLongClick = onMediaLongClick
        )

        "card" -> GenericCardText(seg, onSurface)

        "rich" -> Text(
            extractXmlItems(seg.get("data")).ifBlank { "[富文本]" },
            style = MaterialTheme.typography.bodyMedium,
            color = onSurface
        )

        "poll" -> PollBlock(seg, onSurface)

        "poke" -> Row(verticalAlignment = Alignment.CenterVertically) {
            Icon(
                Icons.Filled.TouchApp, null,
                tint = if (isSelf) MaterialTheme.colorScheme.onPrimary else MaterialTheme.colorScheme.primary,
                modifier = Modifier.size(18.dp)
            )
            Spacer(Modifier.width(6.dp))
            Text("戳了戳你", style = MaterialTheme.typography.bodyMedium, color = onSurface)
        }

        "dice" -> DiceBlock(seg, emoji = "🎲", fallbackLabel = "掷骰子", onSurface = onSurface)

        "rps" -> RpsBlock(seg, onSurface)

        "tool" -> ToolCallRow(seg, onSurface)

        // 联网搜索来源摘要（仅 AI 回复）：胶囊摘要 + 底部来源列表
        "sources" -> if (!isSelf) SourcesRow(seg)

        "sys.abort" -> Text(
            "已终止${seg.get("reason").let { if (it.isNotBlank()) "：$it" else "" }}",
            style = MaterialTheme.typography.bodySmall, color = muted
        )

        "sys.listen_stop" -> Text(
            "语音监听已停止", style = MaterialTheme.typography.bodySmall, color = muted
        )

        "sys.emotion" -> Text(
            "${seg.get("emoji")} ${seg.get("emotion")}".trim(),
            style = MaterialTheme.typography.bodySmall, color = muted
        )

        // 本轮执行摘要：让「跑了几步、用了多久」一眼可见。
        // 没有它的话，判断这一轮是正常答完还是撞了步数上限只能翻日志。
        "sys.turn" -> {
            val steps = seg.getInt("steps")
            val ms = seg.getInt("ms")
            val spans = seg.data["spans"]?.let { el ->
                runCatching { el.jsonArray }.getOrNull()
            }.orEmpty()
            /*
             * 有两个入口，分工不同：
             *
             *   · 「详情」展开 → 逐步一行文字（第 N 步 · 3.1 秒 · 2 个工具）
             *   · 「›」   → 本轮轨迹面板（时间轴 + 构成条 + 用量）
             *
             * # 为什么要两个而不是只留面板
             *
             * 展开在这里是**就地**的：读完往前滚，那一行还在视线里。
             * 面板是**遮罩**：看一眼就关，适合「这一轮到底慢在哪」这种
             * 一次性追问，不适合放在对话流里常驻（它一开着就挡住回复）。
             *
             * 面板入口必须有：生成结束后活动条消失，那是**唯一**能打
             * 开轨迹的地方。没有它，轨迹数据就只是存着没人看。
             */
            // 「›」只在有逐步数据时出现：单步的轨迹面板没有信息增量
            // （一根满格条 = 总时长），点了等于白点。
            val canOpenTrace = spans.isNotEmpty() && onOpenTrace != null
            var expanded by remember(seg) { mutableStateOf(false) }
            Column {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    val metaParts = buildList {
                        if (ms > 0) add(formatTurnDuration(ms))
                        if (steps > 0) add("$steps 步")
                    }
                    if (metaParts.isNotEmpty()) {
                        Text(
                            metaParts.joinToString(" · "),
                            style = MaterialTheme.typography.bodySmall, color = muted,
                            modifier = Modifier
                                .clip(RoundedCornerShape(6.dp))
                                .clickable(enabled = spans.size > 1) { expanded = !expanded }
                                .padding(vertical = 2.dp),
                        )
                    }
                    if (spans.size > 1) {
                        Spacer(Modifier.width(6.dp))
                        Text(
                            if (expanded) "收起" else "详情",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.primary,
                            modifier = Modifier
                                .clip(RoundedCornerShape(6.dp))
                                .clickable { expanded = !expanded }
                                .padding(vertical = 2.dp),
                        )
                    }
                    if (canOpenTrace) {
                        Spacer(Modifier.width(6.dp))
                        // 「›」而不是箭头图标：与 DSH 的「32 秒 · 5 步 ›」一致，
                        // 且它比一个 16dp 图标更轻——这只是一行脚注。
                        Text(
                            "›",
                            style = MaterialTheme.typography.bodyMedium,
                            color = muted,
                            modifier = Modifier
                                .clip(RoundedCornerShape(6.dp))
                                .clickable { onOpenTrace?.invoke() }
                                // 触控目标补到 32dp：一个字符宽的点击区太小，
                                // 而脚注行高只有十几 dp。
                                .padding(horizontal = 6.dp)
                                .heightIn(min = 32.dp)
                                .wrapContentHeight(Alignment.CenterVertically),
                        )
                    }
                }
                if (expanded) {
                    // 每步一行：「第 N 步 · 3.1s · 2 个工具」
                    // 用户真正想知道的往往不是总时长，而是「哪一步卡住了」——
                    // 尤其是某一步工具执行占了 90% 时间的场景。
                    spans.forEach { el ->
                        val obj = runCatching { el.jsonObject }.getOrNull() ?: return@forEach
                        val step = obj["step"]?.jsonPrimitive?.contentOrNull.orEmpty()
                        val stepMs = obj["ms"]?.jsonPrimitive?.contentOrNull?.toLongOrNull() ?: 0L
                        val tools = obj["tools"]?.jsonPrimitive?.contentOrNull?.toIntOrNull() ?: 0
                        val ttft = obj["ttft"]?.jsonPrimitive?.contentOrNull?.toLongOrNull() ?: 0L
                        val line = buildList {
                            add("第 $step 步")
                            if (stepMs > 0) add(formatTurnDuration(stepMs))
                            // 首字延迟：用户体感上最在意的指标，单独标出来。
                            // 工具步的 ttft 通常极小（模型只是回了个 tool call），
                            // 纯模型步才是真正的「等它开口」。
                            if (ttft > 0 && ttft <= stepMs) {
                                add("首字 ${formatTtft(ttft)}")
                            }
                            if (tools > 0) add("$tools 个工具")
                        }.joinToString(" · ")
                        Text(
                            line,
                            style = MaterialTheme.typography.bodySmall,
                            color = muted,
                            modifier = Modifier.padding(start = 8.dp, top = 2.dp),
                        )
                    }
                }
            }
        }

        /**
         * 上下文压缩提示：让「AI 为什么忘了前面的事」有据可查。
         *
         * 展开显示摘要正文——用户能核对该保留的事实有没有被压掉，
         * 而不是只能笼统怀疑「它失忆了」。
         */
        "sys.compact" -> {
            val count = seg.getInt("count")
            val summary = seg.get("summary")
            var expanded by remember(seg) { mutableStateOf(false) }
            Column {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier.clickable(
                        enabled = summary.isNotBlank(),
                        onClick = { expanded = !expanded },
                    ),
                ) {
                    Text(
                        if (count > 0) "已压缩 $count 条早期消息" else "已压缩早期消息",
                        style = MaterialTheme.typography.bodySmall, color = muted
                    )
                    if (summary.isNotBlank()) {
                        Spacer(Modifier.width(4.dp))
                        Text(
                            if (expanded) "收起" else "查看摘要",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.primary,
                        )
                    }
                }
                if (expanded && summary.isNotBlank()) {
                    Spacer(Modifier.height(4.dp))
                    Text(
                        summary,
                        style = MaterialTheme.typography.bodySmall, color = muted
                    )
                }
            }
        }

        // 生成中标记：纯内部状态，落库时为「这轮还没跑完」留凭据。
        // 正常收尾会整条覆盖，不该出现在界面任何位置。
        "sys.pending" -> Unit

        else -> Text(
            seg.display, style = MaterialTheme.typography.bodyMedium, color = onSurface
        )
    }
}

// ============================================================================
// 工具调用段
// ============================================================================

/**
 * 工具调用折叠卡片（本地智能体消息）：
 * 一行摘要 = 图标 + 工具名 + 状态，点击展开查看输入/输出（等宽字体）。
 * 刻意保持轻量：浅色底、无阴影、无边框，与思考过程面板的视觉层级一致。
 *
 * 状态与 dsh-go 的 ToolStatus 对齐，六档对应真实生命周期：
 *  - `streaming`   参数仍在生成（卡片常驻展开，否则用户看不到它在长）
 *  - `running`     已派发、等结果
 *  - `awaiting`    审批请求挂着，在等你回答（工具一步都没跑）
 *  - `denied`      你拒绝了这次调用（不是失败——什么都没坏）
 *  - `interrupted` 生成被中断，参数不完整、工具没执行
 *  - 空 / `ok`     终态，由 [ok] 字段区分成败
 *
 * dsh-go 还有 `succeeded` / `failed`，对应这里的 `ok` 真/假；
 * 它的 `cancelled` 与这里的 `interrupted` 是同义（轮次结束前没拿到结果）。
 */

// ============================================================================
// 联网搜索来源
// ============================================================================

/**
 * 来源摘要胶囊（对齐 DeepSeek chat-demo）：站点字标 + 「N 个来源」+ 箭头，
 * 点击弹出底部来源列表，条目点击用系统浏览器打开。
 */
@OptIn(androidx.compose.material3.ExperimentalMaterial3Api::class)
@Composable
private fun SourcesRow(seg: MessageSegment) {
    val sources = remember(seg) { seg.sourceItems() }
    if (sources.isEmpty()) return
    var open by remember { mutableStateOf(false) }
    Surface(
        shape = RoundedCornerShape(50),
        color = MaterialTheme.colorScheme.surface,
        border = BorderStroke(0.6.dp, MaterialTheme.colorScheme.outlineVariant),
        modifier = Modifier.padding(top = 2.dp)
    ) {
        Row(
            modifier = Modifier
                .clip(RoundedCornerShape(50))
                .clickable { open = true }
                .padding(start = 6.dp, end = 10.dp, top = 5.dp, bottom = 5.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(4.dp)
        ) {
            sources.take(3).forEachIndexed { index, source ->
                SourceMonogram(source, size = 18.dp, index = index)
            }
            Spacer(Modifier.width(2.dp))
            Text(
                text = "${sources.size} 个来源",
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            Icon(
                Icons.Filled.KeyboardArrowRight,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.7f),
                modifier = Modifier.size(15.dp)
            )
        }
    }
    if (open) {
        ModalBottomSheet(onDismissRequest = { open = false }) {
            SourcesSheet(sources)
        }
    }
}

/** 站点字标：域名首字母 + 品牌淡色底，避免依赖外部 favicon 服务 */
@Composable
private fun SourceMonogram(source: ChatSource, size: Dp, index: Int = 0) {
    val scheme = MaterialTheme.colorScheme
    val fg = when (index % 3) {
        0 -> scheme.primary
        1 -> scheme.tertiary
        else -> scheme.secondary
    }
    Box(
        modifier = Modifier
            .size(size)
            .clip(CircleShape)
            .background(fg.copy(alpha = 0.12f)),
        contentAlignment = Alignment.Center
    ) {
        Text(
            text = hostOf(source.url).firstOrNull()?.uppercaseChar()?.toString() ?: "链",
            fontSize = (size.value * 0.5f).sp,
            fontWeight = FontWeight.SemiBold,
            color = fg
        )
    }
}

/** 底部来源列表：标题 + 域名 + 打开图标 */
@Composable
private fun SourcesSheet(sources: List<ChatSource>) {
    val context = LocalContext.current
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(max = 520.dp)
            .verticalScroll(rememberScrollState())
            .padding(start = 20.dp, end = 20.dp, bottom = 28.dp)
    ) {
        Row(modifier = Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Text(
                text = "参考来源",
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.SemiBold
            )
            Spacer(Modifier.weight(1f))
            Text(
                text = "${sources.size}",
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
        Spacer(Modifier.height(6.dp))
        sources.forEach { source ->
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(12.dp))
                    .clickable {
                        if (source.url.isNotBlank()) {
                            runCatching {
                                context.startActivity(
                                    Intent(Intent.ACTION_VIEW, android.net.Uri.parse(source.url))
                                )
                            }
                        }
                    }
                    .padding(vertical = 10.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                SourceMonogram(source, size = 30.dp)
                Spacer(Modifier.width(10.dp))
                Column(Modifier.weight(1f)) {
                    Text(
                        text = source.title.ifBlank { hostOf(source.url) },
                        style = MaterialTheme.typography.bodyMedium,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis
                    )
                    Spacer(Modifier.height(2.dp))
                    Text(
                        text = hostOf(source.url),
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
                Spacer(Modifier.width(8.dp))
                Icon(
                    Icons.Filled.OpenInNew,
                    contentDescription = "打开",
                    tint = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.7f),
                    modifier = Modifier.size(16.dp)
                )
            }
        }
    }
}

// ============================================================================
// 媒体段
// ============================================================================

/** 图片 / 闪照 / 动图：自适应展示，角标；点击全屏查看（双指缩放/双击放大）；长按冒泡弹菜单 */
@OptIn(androidx.compose.foundation.ExperimentalFoundationApi::class)
@Composable
private fun ImageBlock(
    seg: MessageSegment,
    baseUrl: String,
    badge: String?,
    isSelf: Boolean = false,
    onLongClick: (() -> Unit)? = null
) {
    val url = resolveMedia(seg.mediaUrl, baseUrl)
    var preview by remember { mutableStateOf(false) }
    // 不撑满父容器，按内容收束；外层 Column 的 horizontalAlignment 控制靠边
    Box(
        modifier = Modifier
            .widthIn(max = 280.dp)
            .heightIn(max = 280.dp)
            .clip(RoundedCornerShape(12.dp))
            .combinedClickable(
                onClick = { preview = true },
                onLongClick = onLongClick
            )
    ) {
        AsyncImage(
            // crossfade：远端图片加载完成后淡入，避免突兀闪现
            model = ImageRequest.Builder(LocalContext.current)
                .data(url)
                .crossfade(true)
                .build(),
            contentDescription = seg.get("name").ifBlank { "图片" },
            modifier = Modifier.wrapContentWidth(),
            contentScale = ContentScale.Fit
        )
        if (badge != null) {
            Box(
                modifier = Modifier
                    .align(Alignment.TopEnd)
                    .padding(6.dp)
                    .clip(RoundedCornerShape(6.dp))
                    .background(Color.Black.copy(alpha = 0.45f))
                    .padding(horizontal = 6.dp, vertical = 2.dp)
            ) {
                Text(
                    badge,
                    style = MaterialTheme.typography.labelSmall,
                    color = Color.White
                )
            }
        }
    }
    if (preview) {
        ZoomableImageDialog(rawUrl = url, baseUrl = "") { preview = false }
    }
}

/** 文件：图标 + 文件名 + 大小 */
@Composable
private fun FileBlock(seg: MessageSegment, isSelf: Boolean, onClick: () -> Unit) {
    NestedCard(isSelf, onClick = onClick) {
        IconBox(Icons.Filled.Description, isSelf)
        Spacer(Modifier.width(10.dp))
        Column(Modifier.weight(1f)) {
            Text(
                seg.get("name", "title").ifBlank { "文件" },
                style = MaterialTheme.typography.bodyMedium,
                fontWeight = FontWeight.Medium,
                color = nestedFg(isSelf),
                maxLines = 1, overflow = TextOverflow.Ellipsis
            )
            val size = seg.getInt("size", "file_size")
            if (size > 0) Text(
                formatFileSize(size), style = MaterialTheme.typography.labelSmall,
                color = nestedFg(isSelf).copy(alpha = 0.7f)
            )
        }
    }
}

// ============================================================================
// 结构段
// ============================================================================

/** 回复引用块：竖线 + 发送者 + 内容摘要 */
@Composable
private fun ReplyQuote(seg: MessageSegment, onSurface: Color) {
    val sender = seg.get("sender_name", "nickname")
    val preview = seg.get("text", "content").ifBlank { "..." }
    Row {
        Box(
            modifier = Modifier
                .width(3.dp)
                .height(30.dp)
                .background(
                    if (onSurface == Color.White) Color.White.copy(alpha = 0.7f)
                    else MaterialTheme.colorScheme.primary
                )
        )
        Spacer(Modifier.width(8.dp))
        Column {
            if (sender.isNotBlank()) Text(
                sender, style = MaterialTheme.typography.labelSmall,
                fontWeight = FontWeight.Medium,
                color = if (onSurface == Color.White) Color.White
                else MaterialTheme.colorScheme.primary
            )
            Text(
                preview,
                style = MaterialTheme.typography.bodySmall,
                color = onSurface.copy(alpha = 0.72f),
                maxLines = 1, overflow = TextOverflow.Ellipsis
            )
        }
    }
}

/** 链接分享：封面 + 标题 + 描述 + 来源 */
@Composable
private fun LinkBlock(seg: MessageSegment, baseUrl: String, isSelf: Boolean, onClick: () -> Unit) {
    val url = seg.get("url")
    val cover = seg.get("cover").let {
        if (it.isBlank()) it else resolveMedia(it, baseUrl)
    }
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(12.dp))
            .background(nestedBg(isSelf))
            .clickable(onClick = onClick)
    ) {
        if (cover.isNotBlank()) {
            AsyncImage(
                model = ImageRequest.Builder(LocalContext.current)
                    .data(cover)
                    .crossfade(true)
                    .build(),
                contentDescription = null,
                modifier = Modifier
                    .fillMaxWidth()
                    .height(150.dp),
                contentScale = ContentScale.Crop
            )
        }
        Column(Modifier.padding(12.dp)) {
            Text(
                seg.get("title").ifBlank { "链接分享" },
                style = MaterialTheme.typography.bodyMedium,
                fontWeight = FontWeight.SemiBold,
                color = nestedFg(isSelf),
                maxLines = 2, overflow = TextOverflow.Ellipsis
            )
            if (seg.get("description").isNotBlank()) Text(
                seg.get("description"),
                style = MaterialTheme.typography.bodySmall,
                color = nestedFg(isSelf).copy(alpha = 0.72f),
                maxLines = 2, overflow = TextOverflow.Ellipsis,
                modifier = Modifier.padding(top = 4.dp)
            )
            Text(
                hostOf(url),
                style = MaterialTheme.typography.labelSmall,
                color = nestedFg(isSelf).copy(alpha = 0.55f),
                modifier = Modifier.padding(top = 6.dp)
            )
        }
    }
}

/** 位置：卡片，点击打开地图 */
@Composable
private fun LocationBlock(seg: MessageSegment, isSelf: Boolean) {
    val context = LocalContext.current
    val lat = seg.getFloat("latitude")
    val lon = seg.getFloat("longitude")
    val title = seg.get("title", "name")
    val addr = seg.get("address")

    NestedCard(isSelf, onClick = {
        val geo = "geo:$lat,$lon?q=$lat,$lon"
        runCatching {
            context.startActivity(Intent(Intent.ACTION_VIEW, android.net.Uri.parse(geo)))
        }
    }) {
        IconBox(Icons.Filled.LocationOn, isSelf)
        Spacer(Modifier.width(10.dp))
        Column(Modifier.weight(1f)) {
            Text(
                title.ifBlank { "位置消息" },
                style = MaterialTheme.typography.bodyMedium,
                fontWeight = FontWeight.Medium, color = nestedFg(isSelf),
                maxLines = 1, overflow = TextOverflow.Ellipsis
            )
            Text(
                addr.ifBlank { "%.5f, %.5f".format(lat, lon) },
                style = MaterialTheme.typography.labelSmall,
                color = nestedFg(isSelf).copy(alpha = 0.7f),
                maxLines = 1, overflow = TextOverflow.Ellipsis
            )
        }
    }
}

/** 名片 */
@Composable
private fun ContactBlock(seg: MessageSegment, isSelf: Boolean) {
    NestedCard(isSelf) {
        IconBox(Icons.Filled.Person, isSelf)
        Spacer(Modifier.width(10.dp))
        Column {
            Text(
                seg.get("name").ifBlank { "联系人" },
                style = MaterialTheme.typography.bodyMedium,
                fontWeight = FontWeight.Medium, color = nestedFg(isSelf),
                maxLines = 1
            )
            Text(
                "ID: ${seg.get("user_id")}",
                style = MaterialTheme.typography.labelSmall,
                color = nestedFg(isSelf).copy(alpha = 0.7f),
                maxLines = 1
            )
        }
    }
}

/** QQ 表情 / 商城表情：小徽章 */
@Composable
private fun FaceChip(seg: MessageSegment, isSelf: Boolean) {
    Box(
        modifier = Modifier
            .clip(RoundedCornerShape(8.dp))
            .background(nestedBg(isSelf))
            .padding(horizontal = 10.dp, vertical = 6.dp)
    ) {
        Text(
            when {
                seg.get("name").isNotBlank() -> seg.get("name")
                seg.get("summary").isNotBlank() -> seg.get("summary")
                seg.get("id").isNotBlank() -> "表情 #${seg.get("id")}"
                else -> "表情"
            },
            style = MaterialTheme.typography.bodySmall,
            color = nestedFg(isSelf)
        )
    }
}

/** 按钮卡片：标题 + 按钮行（url 可点，data 仅展示） */
@Composable
private fun KeyboardBlock(seg: MessageSegment, onSurface: Color) {
    val light = onSurface != Color.White
    val accent = if (light) MaterialTheme.colorScheme.primary else Color.White
    val context = LocalContext.current
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(12.dp))
            .background(if (light) MaterialTheme.colorScheme.surfaceVariant else Color.White.copy(alpha = 0.18f))
            .padding(12.dp)
    ) {
        if (seg.get("title").isNotBlank()) Text(
            seg.get("title"), style = MaterialTheme.typography.titleSmall,
            fontWeight = FontWeight.SemiBold, color = onSurface
        )
        if (seg.get("description").isNotBlank()) Text(
            seg.get("description"), style = MaterialTheme.typography.bodySmall,
            color = onSurface.copy(alpha = 0.75f), modifier = Modifier.padding(top = 2.dp)
        )
        seg.getButtonRows().forEach { row ->
            Spacer(Modifier.height(8.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                row.forEach { btn ->
                    val clickable = btn.url.isNotBlank()
                    Box(
                        modifier = Modifier
                            .weight(1f)
                            .clip(RoundedCornerShape(10.dp))
                            .background(accent.copy(alpha = if (clickable) 0.16f else 0.08f))
                            .then(if (clickable) Modifier.clickable {
                                runCatching {
                                    context.startActivity(
                                        Intent(Intent.ACTION_VIEW, android.net.Uri.parse(btn.url))
                                    )
                                }
                            } else Modifier)
                            .padding(vertical = 9.dp),
                        contentAlignment = Alignment.Center
                    ) {
                        Text(
                            btn.label.ifBlank { "按钮" },
                            style = MaterialTheme.typography.labelLarge,
                            color = accent.copy(alpha = if (clickable) 1f else 0.6f),
                            maxLines = 1
                        )
                    }
                }
            }
        }
    }
}

/** 合并转发：标题 + 前几条节点摘要 */
@Composable
private fun ForwardBlock(seg: MessageSegment, onSurface: Color) {
    val nodes = seg.getSubSegments()
    val light = onSurface != Color.White
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(12.dp))
            .background(if (light) MaterialTheme.colorScheme.surfaceVariant else Color.White.copy(alpha = 0.18f))
            .padding(12.dp)
    ) {
        Text(
            "合并转发", style = MaterialTheme.typography.titleSmall,
            fontWeight = FontWeight.Bold, color = onSurface
        )
        Spacer(Modifier.height(6.dp))
        if (nodes.isNotEmpty()) {
            nodes.take(3).forEach { node ->
                val name = node.get("name").ifBlank { "用户" }
                val text = node.getSubSegments().firstOrNull()?.display ?: node.display
                Text(
                    "$name：${text.take(20)}",
                    style = MaterialTheme.typography.bodySmall,
                    color = onSurface.copy(alpha = 0.78f),
                    maxLines = 1, overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.padding(vertical = 2.dp)
                )
            }
            if (nodes.size > 3) Text(
                "共 ${nodes.size} 条记录",
                style = MaterialTheme.typography.labelSmall,
                color = onSurface.copy(alpha = 0.6f),
                modifier = Modifier.padding(top = 4.dp)
            )
        } else {
            Text(
                "转发记录 #${seg.get("id")}",
                style = MaterialTheme.typography.bodySmall,
                color = onSurface.copy(alpha = 0.7f)
            )
        }
    }
}

/** 节点（独立出现时） */
@Composable
private fun NodeBlock(seg: MessageSegment, onSurface: Color) {
    val name = seg.get("name").ifBlank { "用户" }
    val text = seg.getSubSegments().firstOrNull()?.display ?: ""
    Row(modifier = Modifier.fillMaxWidth()) {
        Text(
            "$name：", style = MaterialTheme.typography.bodySmall,
            fontWeight = FontWeight.Medium, color = onSurface
        )
        Text(
            text, style = MaterialTheme.typography.bodySmall,
            color = onSurface.copy(alpha = 0.75f),
            maxLines = 2, overflow = TextOverflow.Ellipsis
        )
    }
}

/** 投票 */
@Composable
private fun PollBlock(seg: MessageSegment, onSurface: Color) {
    val light = onSurface != Color.White
    val options = seg.getStringList("options")
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(12.dp))
            .background(if (light) MaterialTheme.colorScheme.surfaceVariant else Color.White.copy(alpha = 0.18f))
            .padding(12.dp)
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Icon(Icons.Filled.Poll, null, tint = onSurface, modifier = Modifier.size(18.dp))
            Spacer(Modifier.width(6.dp))
            Text(
                seg.get("title").ifBlank { "投票" },
                style = MaterialTheme.typography.titleSmall,
                fontWeight = FontWeight.SemiBold, color = onSurface
            )
        }
        Spacer(Modifier.height(8.dp))
        options.forEachIndexed { i, opt ->
            // 超过 26 个选项后字母会越出 A-Z（Char + Int 直接溢出到 '[' 等），
            // 退化为数字序号
            val label = if (i < 26) ('A' + i).toString() else (i + 1).toString()
            Text(
                "$label. $opt",
                style = MaterialTheme.typography.bodyMedium,
                color = onSurface.copy(alpha = 0.85f),
                modifier = Modifier.padding(vertical = 3.dp)
            )
        }
        val hints = buildList {
            if (seg.getBool("multi")) add("多选")
            if (seg.getBool("anonymous")) add("匿名")
            if (seg.getInt("expiry") > 0) add("限时${seg.getInt("expiry") / 60}分钟")
        }.joinToString(" · ")
        if (hints.isNotBlank()) Text(
            hints, style = MaterialTheme.typography.labelSmall,
            color = onSurface.copy(alpha = 0.6f), modifier = Modifier.padding(top = 4.dp)
        )
    }
}

/** 骰子 */
@Composable
private fun DiceBlock(seg: MessageSegment, emoji: String, fallbackLabel: String, onSurface: Color) {
    val value = seg.getInt("value")
    Row(verticalAlignment = Alignment.CenterVertically) {
        Text(
            if (value in 1..6) diceFace(value) else emoji,
            style = MaterialTheme.typography.headlineMedium
        )
        Spacer(Modifier.width(8.dp))
        Text(
            if (value in 1..6) "点数：$value" else fallbackLabel,
            style = MaterialTheme.typography.bodyMedium, color = onSurface
        )
    }
}

/** 猜拳 */
@Composable
private fun RpsBlock(seg: MessageSegment, onSurface: Color) {
    when (val v = seg.getInt("value")) {
        1L, 2L, 3L -> Row(verticalAlignment = Alignment.CenterVertically) {
            Text(rpsEmoji(v), style = MaterialTheme.typography.headlineMedium)
            Spacer(Modifier.width(8.dp))
            Text(rpsLabel(v), style = MaterialTheme.typography.bodyMedium, color = onSurface)
        }
        else -> Text(
            seg.get("emoji").ifBlank { "猜拳" },
            style = MaterialTheme.typography.bodyMedium, color = onSurface
        )
    }
}

/** QQ JSON 卡片兜底：尽力提取标题/描述 */
@Composable
private fun GenericCardText(seg: MessageSegment, onSurface: Color) {
    val direct = seg.get("description", "title")
    val nested = seg.data["data"]?.let { el ->
        runCatching {
            if (el is JsonObject) {
                listOf("desc", "title", "prompt").firstNotNullOfOrNull { k ->
                    el[k]?.jsonPrimitive?.contentOrNull?.takeIf { it.isNotBlank() }
                }
            } else {
                val prim = el.jsonPrimitive
                if (prim.isString) prim.contentOrNull else null
            }
        }.getOrNull()
    }
    Text(
        nested ?: direct.ifBlank { "[卡片消息]" },
        style = MaterialTheme.typography.bodyMedium, color = onSurface
    )
}

// Markdown 段渲染见 [MarkdownContent]（ui.chat.md 包：multiplatform-markdown-renderer 纯 Compose 渲染）

private val xmlItemRegex = Regex("""item\s+name="([^"]+)"""")

// ============================================================================
// 通用容器
// ============================================================================

@Composable
private fun NestedCard(
    isSelf: Boolean,
    onClick: (() -> Unit)? = null,
    content: @Composable RowScope.() -> Unit
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(12.dp))
            .background(nestedBg(isSelf))
            .then(if (onClick != null) Modifier.clickable(onClick = onClick) else Modifier)
            .padding(12.dp),
        verticalAlignment = Alignment.CenterVertically
    ) { content() }
}

@Composable
internal fun IconBox(icon: ImageVector, isSelf: Boolean) {
    Box(
        modifier = Modifier
            .size(38.dp)
            .clip(RoundedCornerShape(10.dp))
            .background(nestedFg(isSelf).copy(alpha = 0.16f)),
        contentAlignment = Alignment.Center
    ) {
        Icon(icon, null, tint = nestedFg(isSelf), modifier = Modifier.size(21.dp))
    }
}

@Composable
internal fun nestedBg(isSelf: Boolean): Color =
    if (isSelf) MaterialTheme.colorScheme.onPrimary.copy(alpha = 0.15f) else MaterialTheme.colorScheme.surfaceVariant

/**
 * 交付文件卡（`present` 的产物）。
 *
 * # 为什么渲染成卡片而不是一行文字
 *
 * 「它说生成了 report.md，但我找不到」是这个 App 里最常见的困惑。
 * 模型只吐路径字符串时，用户得自己开工作区、逐层点进目录。这里把
 * 文件名和说明直接摆出来，点一下就能打开——路径是给机器的，卡片是给人看的。
 *
 * # 为什么不用 NestedCard 逐行包
 *
 * 一次任务常交付多个文件，逐个套 NestedCard 会变成一叠厚卡片，
 * 把下面的工具区和操作行全推下去。这里用**一个**容器包多行，
 * 视觉上是一组，占比也小。
 *
 * # 目录显示
 *
 * 路径只显示最后两段（`docs/report.md`）。完整路径常长达
 * `src/main/java/com/...`，全部显示会把文件名挤成省略号——
 * 而文件名才是用户找东西时认的那个。
 */
@Composable
private fun PresentFilesBlock(
    seg: MessageSegment,
    onSurface: Color,
    onOpenFile: ((String) -> Unit)? = null,
) {
    val files = remember(seg.data) {
        runCatching {
            seg.data["files"]?.jsonArray?.mapNotNull { el ->
                val o = el as? JsonObject ?: return@mapNotNull null
                val path = o["path"]?.jsonPrimitive?.contentOrNull?.trim().orEmpty()
                if (path.isBlank()) return@mapNotNull null
                val note = o["description"]?.jsonPrimitive?.contentOrNull?.trim().orEmpty()
                path to note
            }.orEmpty()
        }.getOrDefault(emptyList())
    }
    if (files.isEmpty()) return

    val muted = onSurface.copy(alpha = 0.66f)

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(12.dp))
            .background(onSurface.copy(alpha = 0.05f))
            .padding(vertical = 4.dp, horizontal = 4.dp),
        verticalArrangement = Arrangement.spacedBy(2.dp),
    ) {
        files.forEach { (path, note) ->
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(8.dp))
                    .then(
                        if (onOpenFile != null) {
                            Modifier.clickable { onOpenFile(path) }
                        } else Modifier
                    )
                    .padding(horizontal = 10.dp, vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Icon(
                    imageVector = fileGlyph(path),
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.primary.copy(alpha = 0.9f),
                    modifier = Modifier.size(18.dp),
                )
                Spacer(Modifier.width(10.dp))
                Column(Modifier.weight(1f)) {
                    Text(
                        text = shortenPath(path),
                        style = MaterialTheme.typography.labelLarge,
                        color = onSurface,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    if (note.isNotBlank()) {
                        Text(
                            text = note,
                            style = MaterialTheme.typography.labelSmall,
                            color = muted,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                }
                if (onOpenFile != null) {
                    Icon(
                        imageVector = Icons.Filled.KeyboardArrowRight,
                        contentDescription = "打开",
                        tint = muted.copy(alpha = 0.7f),
                        modifier = Modifier.size(16.dp),
                    )
                }
            }
        }
    }
}

/** 路径只留最后两段，避免长包名把文件名挤掉。 */
internal fun shortenPath(path: String): String {
    val parts = path.trim().trimStart('/').split('/').filter { it.isNotEmpty() }
    return when {
        parts.isEmpty() -> path
        parts.size <= 2 -> parts.joinToString("/")
        else -> parts.takeLast(2).joinToString("/")
    }
}

/** 按扩展名给文件一个合适的图标。 */
private fun fileGlyph(path: String): androidx.compose.ui.graphics.vector.ImageVector =
    when (path.substringAfterLast('.', "").lowercase()) {
        "png", "jpg", "jpeg", "gif", "webp", "svg" -> Icons.Filled.Image
        "md", "txt", "log", "json", "yaml", "yml", "toml", "xml" -> Icons.Filled.Description
        else -> Icons.Filled.InsertDriveFile
    }

@Composable
internal fun nestedFg(isSelf: Boolean): Color =
    if (isSelf) MaterialTheme.colorScheme.onPrimary else MaterialTheme.colorScheme.onSurface

// ============================================================================
// 工具
// ============================================================================

fun formatFileSize(bytes: Long): String = when {
    bytes < 1024 -> "$bytes B"
    bytes < 1024 * 1024 -> "%.1f KB".format(bytes / 1024.0)
    else -> "%.1f MB".format(bytes / (1024.0 * 1024))
}

private fun hostOf(url: String): String = runCatching {
    URI(url).host?.removePrefix("www.") ?: url
}.getOrDefault(url)

/** 从音频链接提取可读文件名（URL 解码 + 去扩展名可选），音卡缺标题时兜底 */
private fun audioFileName(url: String): String {
    if (url.isBlank()) return "音频消息"
    val raw = url.substringBefore('?').substringAfterLast('/')
    val decoded = runCatching { java.net.URLDecoder.decode(raw, "UTF-8") }.getOrDefault(raw)
    return decoded.substringBeforeLast('.').ifBlank { "音频消息" }
}

/** 从 QQ XML 富文本中提取 item name（与后端 displayQQXML 对齐） */
private fun extractXmlItems(data: String): String =
    xmlItemRegex.findAll(data).mapNotNull { it.groupValues.getOrNull(1)?.trim() }
        .filter { it.isNotEmpty() }
        .joinToString("，")

private fun diceFace(value: Long): String = when (value) {
    1L -> "⚀"; 2L -> "⚁"; 3L -> "⚂"; 4L -> "⚃"; 5L -> "⚄"; else -> "⚅"
}

private fun rpsEmoji(value: Long): String = when (value) {
    1L -> "✊"; 2L -> "✌️"; else -> "✋"
}

private fun rpsLabel(value: Long): String = when (value) {
    1L -> "石头"; 2L -> "剪刀"; else -> "布"
}

/**
 * 把毫秒格式化成「12 秒」「1 分 05 秒」「2 分 30 秒」。
 *
 * 超过一分钟才显示分钟：短回合写「0 分 12 秒」既啰嗦又占宽度。
 */
private fun formatTurnDuration(ms: Long): String {
    val totalSec = (ms / 1000).toInt()
    return if (totalSec < 60) "$totalSec 秒"
    else "%d 分 %02d 秒".format(totalSec / 60, totalSec % 60)
}

/**
 * 首字延迟格式化：保留毫秒精度。
 *
 * 不能复用 [formatTurnDuration]——TTFT 常在 300~900ms 之间，
 * 按秒取整会全部显示「0 秒」，而这个数字恰恰是用户最在意的那一个。
 */
private fun formatTtft(ms: Long): String =
    if (ms < 1000) "$ms ms"
    // Locale.US：`%.1f` 默认取系统 Locale，阿拉伯语/波斯语环境会输出
    // 「٠٫٥ 秒」这类数字，中文界面里显得突兀。小数点在中文下是「.」，
    // 这里固定 US 即可。
    else String.format(java.util.Locale.US, "%.1f 秒", ms / 1000.0)

/**
 * 连续工具调用折叠成摘要的阈值。
 *
 * 1~2 次时逐行显示信息量更大且不占地方；到 3 次开始明显撑长消息，
 * 单行也难扫读，「改成一句摘要」的收益开始大于成本（与 dsh-go 一致）。
 */
internal const val TOOL_GROUP_THRESHOLD = 3
