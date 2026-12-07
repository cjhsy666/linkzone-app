package com.cjhsy.linkzone.ui.chat

import android.content.Context
import android.net.Uri
import android.provider.OpenableColumns
import android.widget.Toast
import com.cjhsy.linkzone.ui.components.AutoAIIcon
import com.cjhsy.linkzone.ui.components.computeAIIconByName
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.animateContentSize
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.keyframes
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Send
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.DriveFileRenameOutline
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.EditNote
import androidx.compose.material.icons.filled.ErrorOutline
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material.icons.filled.KeyboardArrowLeft
import androidx.compose.material.icons.filled.KeyboardArrowRight
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Psychology
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Reply
import androidx.compose.material.icons.filled.SmartToy
import androidx.compose.material.icons.filled.Stop
import androidx.compose.material.icons.filled.TextFormat
import androidx.compose.material.icons.filled.Undo
import androidx.compose.material.icons.filled.VolumeUp
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Popup
import androidx.compose.ui.window.PopupProperties
import com.cjhsy.linkzone.data.model.MessageItem
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * 纯视觉媒体段：任何一方都不套外层气泡（图片/闪照/动图/视频/语音/音卡）。
 * 音卡自带完整卡片容器（封面/波形/来源行），无需再套气泡。
 */
private val BARE_MEDIA_TYPES = setOf("image", "flash", "animation", "video", "voice", "music", "audio")

/**
 * 文档流友好的段类型：AI 长回复以无气泡文档流直出。
 *
 * # 判据是「这一段自己有没有容器」，不是「它是不是 IM 卡片」
 *
 * 整条消息是否进气泡，取决于 [incomingDocument]：
 * `contentSegs.all { it.type in DOCUMENT_FRIENDLY_TYPES }`。
 * 所以只要有一个段不在集合里，**整条消息**（包括正文）都会回落进气泡。
 *
 * 上一版按「IM 卡片」来划，注释写的是「文件/名片/位置/投票/按钮卡
 * 自动套气泡」。这条判据是错的：那些段自己已经有 `nestedBg` 容器
 * （见 [com.cjhsy.linkzone.ui.chat.SegmentViews] 里的 NestedCard /
 * LinkBlock / PresentFilesBlock），再套一层气泡就是**两层底叠在一起**。
 *
 * 用户实际看到的是：一条 AI 回复只要带了文件，整条（含正文）突然被
 * 装进一个灰色气泡，和平时直出的回复完全不同。而同样是卡片的 `link`
 * 却不会 —— 因为它恰好被加进了这个集合。这不是设计，是漏项。
 *
 * 现在的判据：**自己会画底的段一律留在文档流**。缺一个就整条变气泡，
 * 这是集合式判断最容易踩的坑，所以下面把「自带容器」的段都显式列出
 * 并注明理由。
 */
private val DOCUMENT_FRIENDLY_TYPES = setOf(
    "text", "markdown", "image", "flash", "animation", "video", "voice", "link",
    "reply", "mention", "mention_all", "sys.abort", "sys.listen_stop", "sys.emotion",
    // 执行摘要（用时/步数）：属于回答的脚注，必须跟随正文留在文档流里
    "sys.turn",
    // 上下文压缩提示：脚注性质，留在文档流
    "sys.compact",
    // 生成中标记：只是占位期间的内部状态，绝不能自己撑出一个气泡
    "sys.pending",
    "sys.stop",
    "music", "audio",
    // 联网搜索来源摘要：属于回答内容，必须留在文档流里
    "sources",
    // 本地智能体的工具调用卡：与正文同属回答内容，必须留在文档流里。
    // 一旦漏掉这里，带工具调用的回复会整体回落进气泡，和普通回复样式割裂
    "tool",
    // ---- 自带容器底的卡片 ----
    // 文件：FileBlock 用 NestedCard（12dp 圆角 + nestedBg 底色）
    "file",
    // 位置：LocationBlock 用 NestedCard
    "location",
    // 名片：ContactBlock 用 NestedCard
    "contact",
    // 表情：FaceChip 自画 8dp 圆角 + nestedBg 底色
    "face", "sticker",
    // 交付文件卡（present 工具派生）：PresentFilesBlock 自画底与圆角。
    // 它必然与正文同条出现（模型先交付、再写总结），漏掉它等于
    // 每次交付文件都让整条回复变气泡。
    "present",
)

/**
 * 统一消息项（云端 / 本地智能体共用）：
 * - 用户：右侧 85% 宽收束的文档流，文本与 AI 回复同款 markdown 渲染（代码块/列表/表格）；
 *   本地会话点击文字=仅编辑（直接改内容），操作行另有「编辑重发」（分叉新版本）
 *   与「重新生成」（截断当前分支重答）；版本节点显示 ‹ n/m › 切换器
 * - AI/框架：长文本/Markdown 走无气泡全宽文档流 + 思考过程折叠面板 + 下方快捷操作行；
 *   本地会话可「编辑回答」（直接改内容）；IM 卡片类段（文件/名片/投票等）自动回落气泡
 * - 长按弹出完整操作菜单（复制/选择文字/回复/编辑/编辑重发/编辑回答/重生成/换模型/撤回/删除），
 *   菜单显隐全部由能力参数决定（用户重新生成=截断重答；AI 重生成仅最后一条回复），不再靠消息 id 前缀猜测引擎
 *
 * @param isLocal 是否本地智能体会话（决定头像/署名/默认样式；编辑重发仅本地开放）
 * @param streaming 是否处于本地流式生成中的最后一条 AI 消息（禁动画/隐操作行）
 * @param canReply 可引用回复（云端/本地均开放）
 * @param canRecall 可撤回（云端/本地均开放；云端乐观消息除外）
 * @param canRegenerate 可重新生成（仅本地智能体）
 * @param versionCount 版本链节点版本数（用户消息 >1 时显示 ‹ n/m › 切换器，RikkaHub 式）
 * @param versionIndex 当前选中版本序号（0 起）
 * @param onSelectVersion 切换版本回调（参数为目标序号）
 * @param highlight 搜索定位高亮
 */
@OptIn(ExperimentalFoundationApi::class)
@Composable
fun MessageItemView(
    message: MessageItem,
    baseUrl: String,
    isLocal: Boolean,
    agentEmoji: String,
    streaming: Boolean,
    canReply: Boolean,
    canRecall: Boolean,
    canRegenerate: Boolean,
    onReply: () -> Unit,
    onRecall: () -> Unit,
    onDelete: () -> Unit,
    /** 编辑重发（仅用户消息·本地）：分叉新版本并重新生成回复 */
    onEdit: () -> Unit,
    /** 仅编辑（用户消息/AI 回答·本地）：直接改本条内容，不产生版本、不触发回复 */
    onModify: () -> Unit = {},
    /**
     * 「选择文字」→「引用选中」：把选中片段上抛给输入框。
     *
     * 与 [onReply] 的区别：[onReply] 引用整条消息（成 reply 段），
     * 这里只带一段文字进输入框，用户接着写自己的问题。
     */
    onQuote: (String) -> Unit = {},
    /**
     * 打开交付文件（`present` 卡片点击）。参数是工作区相对路径。
     *
     * 与「点正文进入编辑」完全不同，所以单独一个回调。
     * 云端 IM 会话不会有 present 段，传默认空实现即可。
     */
    onOpenFile: (String) -> Unit = {},
    /**
     * 打开本轮轨迹面板（消息尾部 `sys.turn` 脚注的「›」）。
     *
     * # 为什么这个入口是必须的
     *
     * 活动条只在生成中存在，生成一结束它就收走了 —— 那是界面上**唯一**
     * 带 onOpenDetail 的组件。所以如果不给脚注接上入口，轨迹数据在
     * 用户最需要看它的时候（刚跑完、想弄清慢在哪）恰好无处可点。
     */
    onOpenTrace: () -> Unit = {},
    onRegenerate: () -> Unit,
    /** 中断后「继续生成」回调；null 时不显示该按钮 */
    onContinue: (() -> Unit)? = null,
    versionCount: Int = 1,
    versionIndex: Int = 0,
    onSelectVersion: ((Int) -> Unit)? = null,
    highlight: Boolean = false,
    /** 当前用户昵称/头像（用户消息显示在右侧头像旁） */
    userName: String = "",
    userAvatarUrl: String = "",
    /** 当前模型名（AI 消息署名显示「智能体名 · 模型名」） */
    modelName: String = ""
) {
    // 长按弹出完整操作菜单
    var menuOpen by remember { mutableStateOf(false) }
    // 长按先弹浮动快捷条；「更多」才进完整操作面板（见下方 MessageQuickBar）
    var quickBarOpen by remember { mutableStateOf(false) }
    // 「选择文字」面板：null = 关闭。
    //
    // # 为什么不再有 freeCopy 布尔模式
    //
    // 旧实现让整条消息进入「自由复制」模式：气泡内部换手势、长按不再弹菜单、
    // 点任意位置退出。三个后果——状态看不见、退出方式不可发现、和长按抢手势。
    // 现在划选发生在一个独立面板里，原位交互完全不受影响。
    var selectTextOpen by remember { mutableStateOf(false) }
    // 复制反馈分两处（对齐 dsh-go）：操作行让图标原地变 ✓，菜单点完会关闭，
    // 所以额外弹一条「已复制」——否则用户不知道成没成。
    val copyWithToast = rememberCopyAction(toast = true)

    // 段提取统一走 MessageNodes 扩展（thinking→思考面板；sys.ver/sys.br→过滤；其余→正文）
    val thinkingText = remember(message.id, message.segments) { message.thinkingText() }
    val contentSegs = remember(message.id, message.segments) { message.visibleSegments() }
    // 复制/朗读用的全文：**只在真正用到时**才拼接。
    //
    // 旧实现在组合期无条件 join 三段文本（thinking 之外的全部正文）。流式期间
    // 每 40~140ms 就重组一次这条气泡，于是每帧做三次 O(n) 拷贝 + 一次大字符串
    // 分配，而操作行在生成中是隐藏的（interactionsEnabled=false），这份文本
    // 一次都没被读过。改成返回 lambda，点击时才执行。
    val copyableTextProvider = remember(message.id, thinkingText, contentSegs) {
        {
            contentSegs
                .filter { it.type == "text" || it.type == "markdown" }
                .map { it.get("text", "content") }
                .filter { it.isNotBlank() }
                .joinToString("\n")
                .let { it.ifBlank { if (thinkingText.isNotBlank()) "" else message.content } }
                .trim()
        }
    }
    // 「有没有可复制的文字」只需要判断，不需要拼接：
    // 任一段非空即为 true；全空时才回退 message.content（思考存在时不回退）。
    // 与旧实现 `join 后 isNotBlank` 等价，但不分配大字符串。
    val hasText = remember(message.id, thinkingText, contentSegs) {
        contentSegs.any {
            (it.type == "text" || it.type == "markdown") && it.get("text", "content").isNotBlank()
        } || (thinkingText.isBlank() && message.content.isNotBlank())
    }
    // 含图片段的消息同样允许编辑（编辑对话框支持保留/删除/新增图片）
    val hasImage = contentSegs.any { it.type == "image" || it.type == "flash" }

    // 搜索定位高亮：气泡走边框呼吸；文档流/裸媒体走柔和底色
    val highlightColor by animateColorAsState(
        targetValue = if (highlight) MaterialTheme.colorScheme.primary
        else Color.Transparent,
        animationSpec = tween(600),
        label = "hlColor"
    )

    // 样式选择：用户消息恒为气泡（纯媒体除外）；
    // 对方消息内容全是文档友好段 → 文档流，否则回落气泡
    val selfPureMedia = message.isSelf && contentSegs.isNotEmpty() &&
        contentSegs.all { it.type in BARE_MEDIA_TYPES }
    val incomingDocument = !message.isSelf && if (contentSegs.isEmpty()) {
        isLocal // 无段的纯 content 兜底：本地按文档流，云端 IM 按气泡
    } else {
        contentSegs.all { it.type in DOCUMENT_FRIENDLY_TYPES }
    }

    // 生成中（内容未定稿）不弹菜单、不显示操作行
    val interactionsEnabled = !(streaming && !message.isSelf)

    /*
     * 打字 pacing（对齐 dsh-go 的 StreamPacer，见 widgets/stream_pacer.dart）。
     *
     * 服务端与合并器的输出天然是「块状」的：一次到 24 个字，界面就跳 24 个字。
     * 帧率再高，观感也是「一顿一顿」。这里把到达量当目标，显示长度按帧往前追：
     *
     *   - 追上就停（不额外制造动画）；
     *   - 落后越多追得越快，积压上限约 0.35 秒 —— 快模型不会被拖慢；
     *   - 最低速率保证慢模型的最后几个字也能在合理时间内到齐。
     *
     * 只对正文生效，且只在 streaming 时启用；定稿后直接用完整文本。
     */
    val pacedText = if (streaming && !message.isSelf) {
        // 只用最后一段正文的文本做 pacing：思考/工具段不会「打字」
        val targetText = remember(contentSegs) {
            contentSegs.lastOrNull { it.type == "markdown" || it.type == "text" }
                ?.get("content", "text").orEmpty()
        }
        rememberPacedReveal(targetText)
    } else {
        null
    }

    Column(
        modifier = Modifier.fillMaxWidth(),
        horizontalAlignment = if (message.isSelf) Alignment.End else Alignment.Start,
        verticalArrangement = Arrangement.spacedBy(4.dp)
    ) {
        // ---------- 头部：头像 + 署名（与正文分行；正文从下一行起、自头像左缘开始） ----------
        if (!message.isSelf) {
            // 云端沿用 36dp 头像规格，本地智能体 32dp
            val avatarSize = if (isLocal) 32.dp else 36.dp
            // 本地智能体：模型 id 能匹配到厂商图标（RikkaHub 图标库）就用模型头像，否则回退 emoji 头像
            val modelIconMatched = remember(modelName) {
                isLocal && modelName.isNotBlank() && computeAIIconByName(modelName) != null
            }
            // AI 署名：智能体名 · 模型名（复合引用取 modelId 段；modelId 本身可含 '/'）
            val displayModel = com.cjhsy.linkzone.ai.provider.ModelRef.decode(modelName)?.second
                ?: modelName
            val senderLabel = if (displayModel.isNotBlank() && !message.senderName.contains(displayModel)) {
                "${message.senderName} · $displayModel"
            } else {
                message.senderName
            }
            Row(verticalAlignment = Alignment.CenterVertically) {
                if (modelIconMatched) AutoAIIcon(modelName, size = avatarSize)
                else if (isLocal) AgentAvatar(agentEmoji, size = avatarSize)
                else SenderAvatar(message.senderName, size = avatarSize)
                if (senderLabel.isNotBlank()) {
                    Spacer(Modifier.width(8.dp))
                    Text(
                        text = senderLabel,
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }
        } else {
            // 用户消息：昵称 + 头像同处头部行，正文在其下方右对齐
            Row(verticalAlignment = Alignment.CenterVertically) {
                if (userName.isNotBlank()) {
                    Text(
                        text = userName,
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    Spacer(Modifier.width(8.dp))
                }
                SelfAvatar(
                    size = if (isLocal) 32.dp else 36.dp,
                    name = userName,
                    avatarUrl = userAvatarUrl,
                    baseUrl = baseUrl
                )
            }
        }

        // 正文：AI 占满全宽（文档流需要）；用户靠右限宽（文档式 markdown 渲染需要更宽上限）
        val middleModifier = if (message.isSelf) {
            Modifier.widthIn(max = LocalConfiguration.current.screenWidthDp.dp * SELF_DOC_WIDTH_RATIO)
        } else {
            Modifier.fillMaxWidth()
        }
        Column(
            modifier = middleModifier,
            horizontalAlignment = if (message.isSelf) Alignment.End else Alignment.Start
        ) {

            if (message.recalled) {
                RecalledChip()
            } else if (message.isSelf) {
                // ---------- 用户消息：右对齐文档流（与 AI 同款 markdown 渲染；昵称/头像在头部行） ----------
                Row(
                    verticalAlignment = Alignment.Top,
                    horizontalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    // 发送状态与多行正文顶对齐（CenterVertically 会让图标飘在长文中间）
                    Box(modifier = Modifier.padding(top = 4.dp)) {
                        SendStatusIndicator(message)
                    }
                    // 去气泡：文本走完整 markdown 渲染（代码块/列表/表格等与 AI 回复一致），
                    // 内容在限宽容器内自然左对齐，整条靠右收束（ChatGPT 式）
                    Box(
                        modifier = Modifier
                            .highlightBackground(highlightColor)
                            .combinedClickable(
                                onClick = {
                                    if ((hasText || hasImage) && isLocal && !selfPureMedia) onModify()
                                },
                                onLongClick = { quickBarOpen = true }
                            )
                    ) {
                        SegmentContent(
                            segments = contentSegs.ifEmpty { null },
                            fallback = message.content,
                            isSelf = false,
                            baseUrl = baseUrl,
                            // 与 AI 回复同一渲染器；短消息按内容收宽贴右，块级元素撑满 85% 限宽
                            fillWidth = false,
                            onMediaLongClick = { quickBarOpen = true },
                            onTextClick = {
                                if ((hasText || hasImage) && isLocal && !selfPureMedia) onModify()
                            }
                        )
                    }
                }
            } else if (incomingDocument) {
                // ---------- AI 文档流：思考过程 + 无气泡正文 ----------
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .highlightBackground(highlightColor)
                        // 流式生成时内容连续增长，禁用尺寸动画避免布局抖动卡顿
                        .then(if (streaming) Modifier else Modifier.animateContentSize())
                        .combinedClickable(
                            onClick = { },
                            onLongClick = { if (interactionsEnabled) quickBarOpen = true }
                        )
                ) {
                    // 正文是否已有实质内容（思考结束后面板应自动收起）
                    val hasAnswerContent = contentSegs.any {
                        it.type != "markdown" ||
                            (it.get("content").isNotBlank() && it.get("content") != "…")
                    }
                    // 首 token 等待：无思考无正文时用三点呼吸动画替代静态省略号（DeepSeek 同款）
                    val awaitingFirstToken = streaming && thinkingText.isBlank() && !hasAnswerContent
                    if (thinkingText.isNotBlank()) {
                        ThinkingPanel(
                            thinking = thinkingText,
                            streaming = streaming && !hasAnswerContent,
                            durationMs = message.thinkingDurationMs()
                        )
                    }
                    if (awaitingFirstToken) {
                        WaitingDots()
                    } else if (hasAnswerContent) {
                        SegmentContent(
                            segments = contentSegs,
                            fallback = "",
                            isSelf = false,
                            baseUrl = baseUrl,
                            onOpenFile = onOpenFile,
                            onOpenTrace = onOpenTrace,
                            onMediaLongClick = { if (interactionsEnabled) quickBarOpen = true },
                            // 打字 pacing：只截取显示长度，其余原样传给渲染器。
                            // pacedText 为 null（非流式）时不做覆盖。
                            streamingTextOverride = pacedText?.let { shown ->
                                val full = contentSegs.lastOrNull {
                                    it.type == "markdown" || it.type == "text"
                                }?.get("content", "text").orEmpty()
                                if (shown >= full.length) null else full.take(shown)
                            },
                        )
                    } else if (message.content.isNotBlank()) {
                        // 无 segments 的兜底纯文本
                        SegmentContent(
                            segments = null,
                            fallback = message.content,
                            isSelf = false,
                            baseUrl = baseUrl,
                            onMediaLongClick = { if (interactionsEnabled) quickBarOpen = true }
                        )
                    } else if (thinkingText.isBlank()) {
                        Text(
                            text = "…",
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
            } else {
                // ---------- 对方 IM 卡片消息：回落气泡 ----------
                ChatBubble(
                    isSelf = false,
                    highlightColor = highlightColor,
                    uploading = false,
                    onClick = { },
                    onLongClick = { quickBarOpen = true }
                ) {
                SegmentContent(
                    segments = contentSegs.ifEmpty { null },
                    fallback = message.content,
                    isSelf = false,
                    baseUrl = baseUrl,
                    onOpenTrace = onOpenTrace,
                    onMediaLongClick = { quickBarOpen = true }
                )
                }
            }

            // 用户消息下方快捷操作行（RikkaHub 式）：
            // 复制/编辑(仅改内容)/编辑重发(分叉重答)/重新生成(截断)/版本切换器
            if (message.isSelf && !message.recalled) {
                SelfMessageActionBar(
                    isLocal = isLocal,
                    hasText = hasText,
                    canEdit = hasText || hasImage,
                    canRegenerate = canRegenerate,
                    versionCount = versionCount,
                    versionIndex = versionIndex,
                    onSelectVersion = onSelectVersion,
                    timestamp = message.displayTimestamp(),
                    copyText = copyableTextProvider,
                    onEdit = onEdit,
                    onModify = onModify,
                    onRegenerate = onRegenerate
                )
            }

            // AI 消息下方：中断时醒目「继续生成」卡片（独立一行，Deepseek 式）+ 快捷操作行
            if (!message.isSelf && !message.recalled) {
                val interrupted = message.segments?.any { it.type == "sys.stop" } == true
                androidx.compose.animation.AnimatedVisibility(
                    visible = interrupted && onContinue != null && interactionsEnabled,
                    enter = androidx.compose.animation.fadeIn(tween(240)) +
                        androidx.compose.animation.expandVertically(tween(240)),
                    exit = androidx.compose.animation.fadeOut(tween(150)) +
                        androidx.compose.animation.shrinkVertically(tween(150))
                ) {
                    ContinueGenerationBar(onClick = { onContinue?.invoke() })
                }
                if (interactionsEnabled) {
                    MessageActionBar(
                        hasText = hasText,
                        canEdit = isLocal,
                        canRegenerate = canRegenerate,
                        versionCount = versionCount,
                        timestamp = message.displayTimestamp(),
                        speakKey = message.id,
                        speakTextProvider = copyableTextProvider,
                        copyText = copyableTextProvider,
                        onEdit = onModify,
                        onRegenerate = onRegenerate
                    )
                }
            }

            // ---------- 长按快捷条 ----------
            // 先弹贴着消息的浮动工具栏（对齐 dshgo 的选区工具栏），常用动作
            // 一屏内完成；低频动作收进「更多」，不再一上来就拉整块底部面板。
            if (quickBarOpen) {
                val quickActions = buildList<Pair<String, () -> Unit>> {
                    if (hasText) {
                        add("复制" to { copyWithToast(copyableTextProvider()) })
                        add("选择文字" to { selectTextOpen = true })
                    }
                    if (canReply) add("引用" to { onReply() })
                }
                MessageQuickBar(
                    isSelf = message.isSelf,
                    actions = quickActions,
                    onMore = { menuOpen = true },
                    onDismiss = { quickBarOpen = false },
                )
            }

            // ---------- 完整操作面板（快捷条里的「更多」） ----------
            //
            // 长按先出上面的快捷条，低频动作（编辑 / 重生成 / 撤回 / 删除）
            // 收在这里，避免常用动作被一堆选项淹没：
            //   · 顶部先给这条消息的预览（长对话里确认「按对了没有」）
            //   · 动作带图标，按「对这条消息做什么 / 会生成新版本 / 破坏性」分三组
            //   · 组与组之间留白 + 组标题，避免 10 个平铺项一眼扫不出重点
            //
            // 动作的**显隐条件完全沿用旧实现**，只改呈现方式——这样长按行为
            // 与之前一致，只有观感变化。
            if (menuOpen) {
                // 预览：图片消息给缩略图，其余给正文前三行（剥掉 markdown 记号）
                val firstImageUrl = contentSegs
                    .firstOrNull { it.type == "image" || it.type == "flash" || it.type == "animation" }
                    ?.let { resolveMedia(it.mediaUrl, baseUrl) }
                MessageMenuSheet(
                    preview = menuPreviewText(copyableTextProvider()),
                    previewImageUrl = firstImageUrl,
                    previewImageName = contentSegs.firstOrNull {
                        it.type == "image" || it.type == "flash" || it.type == "animation"
                    }?.get("name"),
                    primary = buildList {
                        if (hasText) {
                            add(
                                MessageMenuAction(
                                    icon = Icons.Filled.ContentCopy,
                                    label = "复制",
                                ) { copyWithToast(copyableTextProvider()) }
                            )
                            add(
                                MessageMenuAction(
                                    icon = Icons.Filled.TextFormat,
                                    label = "选择文字",
                                    hint = "划选其中一段，可复制或引用",
                                ) { selectTextOpen = true }
                            )
                        }
                        if (canReply) {
                            add(
                                MessageMenuAction(
                                    icon = Icons.Filled.Reply,
                                    label = "回复",
                                ) { onReply() }
                            )
                        }
                        if (isLocal && !message.isSelf && hasText) {
                            add(
                                MessageMenuAction(
                                    icon = Icons.Filled.EditNote,
                                    label = "编辑回答",
                                    hint = "只改这条内容，不重新生成",
                                ) { onModify() }
                            )
                        }
                        // 撤回：云端乐观消息（local- 前缀）服务端尚不存在，不能撤回
                        if (canRecall && message.isSelf &&
                            (isLocal || !message.id.startsWith(LOCAL_PREFIX))
                        ) {
                            add(
                                MessageMenuAction(
                                    icon = Icons.Filled.Undo,
                                    label = "撤回",
                                ) { onRecall() }
                            )
                        }
                    },
                    fork = buildList {
                        if (canRegenerate) {
                            add(
                                MessageMenuAction(
                                    icon = Icons.Filled.Refresh,
                                    label = "重新生成",
                                    hint = "从这条重新作答，原回复作为旧版本保留",
                                ) { onRegenerate() }
                            )
                        }
                        if (isLocal && message.isSelf && (hasText || hasImage)) {
                            add(
                                MessageMenuAction(
                                    icon = Icons.Filled.Edit,
                                    label = "编辑重发",
                                    hint = "改完重新发送并重新作答",
                                ) { onEdit() }
                            )
                        }
                        if (isLocal && message.isSelf && (hasText || hasImage)) {
                            add(
                                MessageMenuAction(
                                    icon = Icons.Filled.DriveFileRenameOutline,
                                    label = "仅编辑内容",
                                    hint = "只改文字，不触发新回复",
                                ) { onModify() }
                            )
                        }
                    },
                    destructive = MessageMenuAction(
                        icon = Icons.Filled.Delete,
                        label = "删除",
                    ) { onDelete() },
                    onDismiss = { menuOpen = false },
                )
            }

            // ---------- 选择文字面板 ----------
            //
            // 与菜单互斥：菜单点「选择文字」时先打开面板，菜单自己会
            // dismiss（两个 ModalBottomSheet 叠在一起会互相挡）。
            if (selectTextOpen) {
                SelectTextSheet(
                    text = copyableTextProvider(),
                    markdown = contentSegs.any { it.type == "markdown" },
                    onCopyAll = {
                        copyWithToast(copyableTextProvider())
                        selectTextOpen = false
                    },
                    // 云端 IM 没有「引用一段文字」的链路（reply 段只记整条消息），
                    // 传 null 让面板不显示该按钮——显示一个点了没用的按钮更糟。
                    onQuote = if (isLocal) {
                        { selected ->
                            onQuote(selected)
                            selectTextOpen = false
                        }
                    } else null,
                    onDismiss = { selectTextOpen = false },
                )
            }
        }
    }
}

/** 高亮底色：文档流/裸媒体消息定位时的柔和提示（气泡用边框，这里用底色） */
private fun Modifier.highlightBackground(color: Color): Modifier =
    if (color == Color.Transparent) {
        this
    } else {
        this
            .clip(RoundedCornerShape(12.dp))
            .background(color.copy(alpha = 0.10f))
    }

/**
 * 统一消息气泡：半透明底 + 柔和阴影 + 20/6dp 不对称圆角。
 * 媒体上传中叠加半透明遮罩 + 居中进度（仅用户消息）。
 */
@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun ChatBubble(
    isSelf: Boolean,
    highlightColor: Color,
    uploading: Boolean,
    onClick: () -> Unit,
    onLongClick: () -> Unit,
    content: @Composable () -> Unit
) {
    val dark = isSystemInDarkTheme()
    val bubbleShape = RoundedCornerShape(
        topStart = if (isSelf) 20.dp else 6.dp,
        topEnd = if (isSelf) 6.dp else 20.dp,
        bottomStart = 20.dp,
        bottomEnd = 20.dp
    )
    val bubbleBg = if (isSelf) {
        MaterialTheme.colorScheme.primary.copy(alpha = if (dark) 0.90f else 0.94f)
    } else {
        MaterialTheme.colorScheme.surface.copy(alpha = if (dark) 0.82f else 0.90f)
    }
    Box {
        Box(
            modifier = Modifier
                .widthIn(max = LocalConfiguration.current.screenWidthDp.dp * MAX_BUBBLE_WIDTH_RATIO)
                .shadow(
                    elevation = 10.dp,
                    shape = bubbleShape,
                    ambientColor = Color.Black.copy(alpha = if (dark) 0.30f else 0.12f),
                    spotColor = if (isSelf) MaterialTheme.colorScheme.primary.copy(alpha = 0.30f)
                    else Color.Black.copy(alpha = if (dark) 0.30f else 0.12f)
                )
                .clip(bubbleShape)
                .background(bubbleBg)
                .then(
                    if (highlightColor != Color.Transparent) Modifier.border(2.dp, highlightColor, bubbleShape)
                    else if (!isSelf) Modifier.border(
                        0.6.dp,
                        MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.7f),
                        bubbleShape
                    ) else Modifier
                )
                .combinedClickable(onClick = onClick, onLongClick = onLongClick)
                .padding(horizontal = 14.dp, vertical = 10.dp)
        ) {
            content()
        }

        if (uploading) {
            Box(
                modifier = Modifier
                    .matchParentSize()
                    .clip(bubbleShape)
                    .background(Color.Black.copy(alpha = 0.28f)),
                contentAlignment = Alignment.Center
            ) {
                CircularProgressIndicator(
                    modifier = Modifier.size(26.dp),
                    strokeWidth = 2.5.dp,
                    color = Color.White
                )
            }
        }
    }
}

/** 撤回提示（双方统一样式） */
@Composable
private fun RecalledChip() {
    Box(
        modifier = Modifier
            .clip(RoundedCornerShape(16.dp))
            .background(MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.6f))
            .padding(horizontal = 14.dp, vertical = 10.dp)
    ) {
        Text(
            text = "消息已撤回",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.6f)
        )
    }
}

/**
 * 用户头像：优先显示网络头像（avatarUrl，baseUrl 解析相对路径），
 * 无图时回退主色圆形 + 昵称首字符。
 */
@Composable
private fun SelfAvatar(size: androidx.compose.ui.unit.Dp, name: String, avatarUrl: String, baseUrl: String) {
    val fullUrl = remember(avatarUrl, baseUrl) {
        when {
            avatarUrl.isBlank() -> ""
            avatarUrl.startsWith("http://") || avatarUrl.startsWith("https://") -> avatarUrl
            avatarUrl.startsWith("/") -> baseUrl.trimEnd('/') + avatarUrl
            else -> avatarUrl
        }
    }
    Box(
        modifier = Modifier
            .size(size)
            .clip(CircleShape)
            .background(MaterialTheme.colorScheme.primary),
        contentAlignment = Alignment.Center
    ) {
        if (fullUrl.isNotBlank()) {
            coil.compose.AsyncImage(
                model = fullUrl,
                contentDescription = "我的头像",
                contentScale = androidx.compose.ui.layout.ContentScale.Crop,
                modifier = Modifier
                    .size(size)
                    .clip(CircleShape)
            )
        } else {
            Text(
                text = name.take(1).ifBlank { "我" },
                style = MaterialTheme.typography.labelMedium,
                fontWeight = FontWeight.Bold,
                color = MaterialTheme.colorScheme.onPrimary
            )
        }
    }
}

/** 云端发送者头像：浅紫底圆形，显示首字符 */
@Composable
private fun SenderAvatar(name: String, size: androidx.compose.ui.unit.Dp) {
    Box(
        modifier = Modifier
            .size(size)
            .clip(CircleShape)
            .background(MaterialTheme.colorScheme.primaryContainer),
        contentAlignment = Alignment.Center
    ) {
        Text(
            text = name.take(1).ifBlank { "L" },
            style = MaterialTheme.typography.labelMedium,
            fontWeight = FontWeight.Bold,
            color = MaterialTheme.colorScheme.onPrimaryContainer
        )
    }
}

/** 智能体头像：emoji 圆形（无 emoji 时回退机器人图标），顶栏/空状态/消息列表共用 */
@Composable
internal fun AgentAvatar(
    emoji: String,
    size: androidx.compose.ui.unit.Dp,
    iconSize: androidx.compose.ui.unit.Dp? = null
) {
    Box(
        modifier = Modifier
            .size(size)
            .clip(CircleShape)
            .background(MaterialTheme.colorScheme.primaryContainer),
        contentAlignment = Alignment.Center
    ) {
        if (emoji.isBlank()) {
            Icon(
                imageVector = Icons.Filled.SmartToy,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.onPrimaryContainer,
                modifier = Modifier.size(iconSize ?: size * 0.5f)
            )
        } else {
            Text(
                text = emoji,
                style = MaterialTheme.typography.titleMedium,
                modifier = Modifier.padding(2.dp)
            )
        }
    }
}

/** 发送状态枚举：无指示 / 发送中 / 失败 */
private enum class SendStatus { None, Sending, Failed }

/**
 * 消息发送状态指示（QQ/微信式，所有消息类型统一）：
 * - Sending：旋转进度环（local- 乐观消息等待服务端确认期间；
 *   媒体上传阶段由气泡上的遮罩进度承载）
 * - Failed：红色感叹号，弹性缩放入场 + 水平轻抖一次
 * - None：占位消失
 */
@Composable
private fun SendStatusIndicator(message: MessageItem) {
    val status = when {
        message.uploadFailed -> SendStatus.Failed
        message.uploading -> SendStatus.None
        message.id.startsWith(LOCAL_PREFIX) -> SendStatus.Sending
        else -> SendStatus.None
    }
    AnimatedContent(
        targetState = status,
        transitionSpec = {
            (fadeIn(tween(160)) + scaleIn(tween(160)))
                .togetherWith(fadeOut(tween(160)) + scaleOut(tween(160)))
        },
        label = "sendStatus"
    ) { st ->
        when (st) {
            SendStatus.Sending -> CircularProgressIndicator(
                modifier = Modifier
                    .padding(end = 6.dp)
                    .size(14.dp),
                strokeWidth = 1.6.dp,
                color = MaterialTheme.colorScheme.outline
            )
            SendStatus.Failed -> FailedStatusIcon()
            SendStatus.None -> Spacer(Modifier.size(0.dp))
        }
    }
}

/** 发送失败图标：弹性缩放入场，随后水平轻抖一次 */
@Composable
private fun FailedStatusIcon() {
    val scale = remember { Animatable(0f) }
    val shakeX = remember { Animatable(0f) }
    LaunchedEffect(Unit) {
        scale.animateTo(
            1f,
            spring(
                dampingRatio = Spring.DampingRatioMediumBouncy,
                stiffness = Spring.StiffnessMedium
            )
        )
        shakeX.animateTo(
            0f,
            keyframes {
                durationMillis = 320
                0f at 0
                -3f at 60
                3f at 130
                -2f at 200
                2f at 260
                0f at 320
            }
        )
    }
    Box(
        modifier = Modifier
            .padding(end = 6.dp)
            .offset(x = shakeX.value.dp)
            .graphicsLayer {
                scaleX = scale.value
                scaleY = scale.value
            }
            .size(18.dp)
            .clip(CircleShape)
            .background(MaterialTheme.colorScheme.error),
        contentAlignment = Alignment.Center
    ) {
        Icon(
            imageVector = Icons.Filled.ErrorOutline,
            contentDescription = "发送失败",
            tint = Color.White,
            modifier = Modifier.size(13.dp)
        )
    }
}

/**
 * 用户消息下方快捷操作行（RikkaHub 式，右对齐）：
 * 时间戳 / 复制 / 编辑（仅改内容）/ 编辑重发（分叉重答）/ 重新生成（截断重答）/ ‹ n/m › 版本切换。
 * - 编辑：直接修改本条消息，不产生版本、不重新生成
 * - 编辑重发：显式分叉，保留旧答案并可切回旧版
 * - 重新生成：删除该消息之后当前分支的全部消息，以它为最后一轮重新回答（不产生支线）
 */
@Composable
private fun SelfMessageActionBar(
    isLocal: Boolean,
    hasText: Boolean,
    canEdit: Boolean,
    canRegenerate: Boolean,
    versionCount: Int,
    versionIndex: Int,
    onSelectVersion: ((Int) -> Unit)?,
    timestamp: Long,
    /**
     * 复制源。传 lambda 而不是成品字符串：流式期间这条气泡每 40~140ms
     * 重组一次，提前拼接全文是纯浪费（点下去才需要）。
     */
    copyText: () -> String,
    onEdit: () -> Unit,
    onModify: () -> Unit,
    onRegenerate: () -> Unit
) {
    Row(
        modifier = Modifier.padding(top = 2.dp, end = 2.dp),
        horizontalArrangement = Arrangement.spacedBy(2.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        val time = formatMessageTime(timestamp)
        if (time.isNotBlank()) {
            Text(
                text = time,
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.6f),
                modifier = Modifier.padding(end = 4.dp)
            )
        }
        if (hasText) CopyIconButton(text = copyText, buttonSize = 28.dp)
        if (isLocal && canEdit) {
            ActionBarIcon(Icons.Filled.Edit, "编辑", onModify)
            ActionBarIcon(Icons.AutoMirrored.Filled.Send, "编辑重发", onEdit)
        }
        if (canRegenerate) ActionBarIcon(Icons.Filled.Refresh, "重新生成", onRegenerate)
        if (versionCount > 1 && onSelectVersion != null) {
            VersionSwitcher(
                versionCount = versionCount,
                versionIndex = versionIndex,
                onSelectVersion = onSelectVersion
            )
        }
    }
}

/**
 * AI 消息下方快捷操作行（RikkaHub 式）：
 * 复制 / 编辑回答（仅本地，直接改内容）/ 朗读 / 重新生成 / 多模型重答 / 行尾时间戳。
 * 弱化小图标，不抢正文视觉。
 * 朗读：点按朗读消息（自动去除 markdown 语法噪音），同一条再点停止，点别的消息切换。
 */
@Composable
private fun MessageActionBar(
    hasText: Boolean,
    canEdit: Boolean,
    canRegenerate: Boolean,
    versionCount: Int,
    timestamp: Long,
    speakKey: String? = null,
    /** 朗读文本按需取：生成中这行是隐藏的，没必要每帧拼全文 */
    speakTextProvider: (() -> String)? = null,
    /** 复制源：同 [speakTextProvider]，点下去才拼全文 */
    copyText: () -> String,
    onEdit: () -> Unit,
    onRegenerate: () -> Unit
) {
    if (!hasText && !canRegenerate && versionCount <= 1) return
    Row(
        modifier = Modifier.padding(top = 2.dp, start = 2.dp),
        horizontalArrangement = Arrangement.spacedBy(2.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        // 复制用带 ✓ 反馈的按钮：点完图标原地变对勾，1.4 秒后自己变回来。
        // 不弹 Toast —— 操作行就在手指旁边，变个图标已经足够，
        // 底部再弹一条只会让人分心。
        if (hasText) CopyIconButton(text = copyText, buttonSize = 28.dp)
        if (canEdit && hasText) ActionBarIcon(Icons.Filled.Edit, "编辑回答", onEdit)
        // hasText 与「provider 返回非空」等价（见 MessageBubble 里的推导），
        // 所以这里用 hasText 判断是否显示按钮，不必提前拼接全文。
        if (!speakKey.isNullOrBlank() && speakTextProvider != null && hasText) {
            val context = LocalContext.current
            val playingThis = TtsPlayer.currentKey == speakKey
            ActionBarIcon(
                icon = if (playingThis) Icons.Filled.Stop else Icons.Filled.VolumeUp,
                label = if (playingThis) "停止朗读" else "朗读",
                onClick = {
                    TtsPlayer.toggle(context, speakKey, speakTextProvider())?.let { msg ->
                        Toast.makeText(context, "朗读启动失败：$msg", Toast.LENGTH_SHORT).show()
                    }
                },
                active = playingThis
            )
        }
        if (canRegenerate) {
            ActionBarIcon(Icons.Filled.Refresh, "重新生成", onRegenerate)
        }
        Spacer(Modifier.weight(1f))
        // 行尾时间戳（RikkaHub 式弱化展示）
        val time = formatMessageTime(timestamp)
        if (time.isNotBlank()) {
            Text(
                text = time,
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.6f),
                modifier = Modifier.padding(end = 4.dp)
            )
        }
    }
}

/**
 * 中断续写卡（Deepseek 式）：中断后醒目的「继续生成」入口。
 * 品牌色浅底胶囊卡 + 播放图标，一眼可辨、点击区域充足，
 * 替代原先混在操作行里的 12sp 小字（用户几乎注意不到）。
 */
@Composable
private fun ContinueGenerationBar(onClick: () -> Unit) {
    Surface(
        shape = RoundedCornerShape(12.dp),
        color = MaterialTheme.colorScheme.primary.copy(alpha = 0.08f),
        border = BorderStroke(0.6.dp, MaterialTheme.colorScheme.primary.copy(alpha = 0.32f)),
        modifier = Modifier.padding(top = 8.dp, bottom = 2.dp)
    ) {
        Row(
            modifier = Modifier
                .clip(RoundedCornerShape(12.dp))
                .clickable(onClick = onClick)
                .padding(horizontal = 12.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Icon(
                imageVector = Icons.Filled.PlayArrow,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.primary,
                modifier = Modifier.size(15.dp)
            )
            Spacer(Modifier.width(5.dp))
            Text(
                text = "已中断 · 继续生成",
                style = MaterialTheme.typography.labelMedium,
                fontWeight = FontWeight.Medium,
                color = MaterialTheme.colorScheme.primary
            )
        }
    }
}

/**
 * 版本切换器（RikkaHub ChatMessageBranch 式）：‹ 当前/总数 ›。
 * 仅用户消息节点（编辑重发/重发产生的版本链）使用；端点（已是首/末版本）箭头半透明不可用。
 */
@Composable
private fun VersionSwitcher(
    versionCount: Int,
    versionIndex: Int,
    onSelectVersion: (Int) -> Unit,
    modifier: Modifier = Modifier
) {
    // 现代化分段胶囊：弱化底座 + ‹ n/m ›，端点箭头降透明表示不可用
    Row(
        modifier = modifier
            .clip(RoundedCornerShape(50))
            .background(MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.55f))
            .padding(horizontal = 3.dp, vertical = 1.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        val canPrev = versionIndex > 0
        val canNext = versionIndex < versionCount - 1
        Icon(
            imageVector = Icons.Filled.KeyboardArrowLeft,
            contentDescription = "上一版本",
            tint = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = if (canPrev) 0.9f else 0.35f),
            modifier = Modifier
                .size(20.dp)
                .clip(CircleShape)
                .clickable(enabled = canPrev) { onSelectVersion(versionIndex - 1) }
                .padding(3.dp)
        )
        // n/m 计数切换时淡入淡出，避免生硬跳变
        AnimatedContent(
            targetState = versionIndex,
            transitionSpec = {
                (fadeIn(tween(140)) + scaleIn(tween(140), initialScale = 0.85f))
                    .togetherWith(fadeOut(tween(110)) + scaleOut(tween(110), targetScale = 0.85f))
            },
            label = "versionCount"
        ) { idx ->
            Text(
                text = "${idx + 1}/$versionCount",
                style = MaterialTheme.typography.labelSmall,
                fontWeight = FontWeight.Medium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(horizontal = 1.dp)
            )
        }
        Icon(
            imageVector = Icons.Filled.KeyboardArrowRight,
            contentDescription = "下一版本",
            tint = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = if (canNext) 0.9f else 0.35f),
            modifier = Modifier
                .size(20.dp)
                .clip(CircleShape)
                .clickable(enabled = canNext) { onSelectVersion(versionIndex + 1) }
                .padding(3.dp)
        )
    }
}

@Composable
private fun ActionBarIcon(
    icon: ImageVector,
    label: String,
    onClick: () -> Unit,
    active: Boolean = false
) {
    IconButton(onClick = onClick, modifier = Modifier.size(28.dp)) {
        Icon(
            imageVector = icon,
            contentDescription = label,
            tint = if (active) MaterialTheme.colorScheme.primary
            else MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.8f),
            modifier = Modifier.size(16.dp)
        )
    }
}

/**
 * 首 token 等待指示：三点依次呼吸（对齐 DeepSeek chat-demo 的 waiting dots）。
 * 比静态省略号更能传达「正在生成」，且只在等待期出现，不干扰流式正文。
 */
@Composable
private fun WaitingDots() {
    val transition = rememberInfiniteTransition(label = "waitingDots")
    Row(
        modifier = Modifier.padding(vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(5.dp)
    ) {
        repeat(3) { index ->
            val alpha by transition.animateFloat(
                initialValue = 0.25f,
                targetValue = 1f,
                animationSpec = infiniteRepeatable(
                    animation = tween(
                        durationMillis = 900,
                        delayMillis = index * 120,
                        easing = LinearEasing
                    ),
                    repeatMode = RepeatMode.Reverse
                ),
                label = "waitingDot$index"
            )
            Box(
                modifier = Modifier
                    .size(5.dp)
                    .clip(CircleShape)
                    .background(MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = alpha))
            )
        }
    }
}

/** 思考过程折叠面板（流式时默认展开，结束后自动收起；手动切换后以手动为准） */
@Composable
internal fun ThinkingPanel(thinking: String, streaming: Boolean, durationMs: Long = 0L) {
    // 「默认展开思考过程」偏好（设置 → 回复偏好）。
    //
    // 旧实现只写了 `userExpanded ?: streaming`，那个设置项**从未被读取**——
    // 用户在设置里打开开关后，思考块仍然要手动点开。这里补上默认值：
    //   - 用户手动点过 → 以他的选择为准（userExpanded 非空）
    //   - 否则读偏好；流式期间仍然强制展开（那时价值全在「能看见它在想」）
    val context = LocalContext.current
    val defaultExpanded = remember(context) {
        runCatching {
            com.cjhsy.linkzone.core.storage.LlmPrefs(
                context,
                kotlinx.serialization.json.Json { ignoreUnknownKeys = true },
            ).getBoolean(com.cjhsy.linkzone.core.storage.LlmPrefs.KEY_THINKING_EXPANDED, true)
        }.getOrDefault(true)
    }
    var userExpanded by remember { mutableStateOf<Boolean?>(null) }
    val expanded = userExpanded ?: (streaming || defaultExpanded)
    // 思考正文滚动：流式时贴底跟随（用户主动上翻后不再抢夺滚动位置）
    val thinkScroll = rememberScrollState()
    LaunchedEffect(thinking, expanded) {
        if (expanded && streaming && thinkScroll.maxValue - thinkScroll.value <= 48) {
            thinkScroll.scrollTo(thinkScroll.maxValue)
        }
    }
    val chevron by animateFloatAsState(
        targetValue = if (expanded) 180f else 0f,
        animationSpec = tween(200),
        label = "thinkChevron"
    )
    // 流式思考中：图标呼吸脉冲，暗示正在生成
    val pulse by if (streaming) {
        rememberInfiniteTransition(label = "thinkPulse").animateFloat(
            initialValue = 0.55f,
            targetValue = 1f,
            animationSpec = infiniteRepeatable(tween(900), RepeatMode.Reverse),
            label = "thinkPulseAlpha"
        )
    } else {
        remember { mutableStateOf(1f) }
    }
    val dark = isSystemInDarkTheme()
    val brand = if (dark) Color(0xFF7A98FB) else Color(0xFF4D6BFE)
    val preview = remember(thinking) { thinkingFirstLine(thinking) }
    val tickerHeight = with(LocalDensity.current) { (18.sp * 3f).toDp() }
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .padding(bottom = 8.dp)
            .clip(RoundedCornerShape(14.dp))
            .background(
                Brush.verticalGradient(
                    listOf(
                        brand.copy(alpha = if (dark) 0.10f else 0.05f),
                        MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.30f),
                    )
                )
            )
            .border(0.7.dp, brand.copy(alpha = 0.16f), RoundedCornerShape(14.dp))
    ) {
        Column {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(14.dp))
                    .clickable { userExpanded = !expanded }
                    .padding(horizontal = 10.dp, vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Box(
                    modifier = Modifier
                        .size(20.dp)
                        .clip(RoundedCornerShape(6.dp))
                        .background(brand.copy(alpha = if (dark) 0.20f else 0.10f)),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        imageVector = Icons.Filled.Psychology,
                        contentDescription = null,
                        tint = brand.copy(alpha = pulse),
                        modifier = Modifier.size(13.dp)
                    )
                }
                Spacer(Modifier.width(8.dp))
                Text(
                    text = if (streaming) "思考中" else "思考",
                    style = MaterialTheme.typography.labelMedium,
                    fontWeight = if (streaming) FontWeight.Medium else null,
                    color = MaterialTheme.colorScheme.onSurface.copy(alpha = pulse)
                )
                if (!streaming && durationMs > 0L) {
                    Text(
                        text = " · ${((durationMs + 500) / 1000).coerceAtLeast(1)} 秒",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.7f)
                    )
                }
                if (!expanded && preview.isNotBlank()) {
                    Text(
                        text = "·",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.5f),
                        modifier = Modifier.padding(horizontal = 5.dp)
                    )
                    Text(
                        text = preview,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.6f),
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f)
                    )
                } else {
                    Spacer(Modifier.weight(1f))
                }
                Icon(
                    imageVector = Icons.Filled.KeyboardArrowDown,
                    contentDescription = if (expanded) "收起" else "展开",
                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier
                        .size(16.dp)
                        .rotate(chevron)
                )
            }
            androidx.compose.animation.AnimatedVisibility(
                visible = expanded,
                enter = androidx.compose.animation.expandVertically(tween(220)) +
                    androidx.compose.animation.fadeIn(tween(220)),
                exit = androidx.compose.animation.shrinkVertically(tween(180)) +
                    androidx.compose.animation.fadeOut(tween(180))
            ) {
                // 思考正文：弱化次要信息观感（降透明 + 舒适行高）
                //
                // 流式期间只渲染**尾部窗口**。旧实现把整段思考塞进一个 Text：
                // 推理模型的思考动辄几千字，每来一帧整段重新排版，思考块长得
                // 比正文还慢——这正是「思考中…」那一块最卡的地方。
                // dsh-go 的做法是 3 行窗口 + 只改 transform（thinking_pill.dart
                // 的 _FluidTicker）。这里取等价的最小改动：恒定窗口，排版量不随
                // 思考长度增长；结束（streaming=false）后恢复完整文本，用户仍能
                // 展开看到全文。
                val displayThinking = remember(thinking, streaming) {
                    if (streaming) tailWindow(thinking, THINKING_WINDOW_CHARS) else thinking
                }
                Box(
                    modifier = Modifier
                        .padding(start = 9.dp, end = 9.dp, bottom = 9.dp)
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(10.dp))
                        .background(
                            MaterialTheme.colorScheme.surface.copy(
                                alpha = if (isSystemInDarkTheme()) 0.35f else 0.55f
                            )
                        )
                        .padding(horizontal = 10.dp, vertical = 6.dp)
                ) {
                    Text(
                        text = displayThinking,
                        style = MaterialTheme.typography.bodySmall.copy(lineHeight = 18.sp),
                        color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.82f),
                        modifier = Modifier
                            .fillMaxWidth()
                            .then(
                                if (streaming) Modifier.height(tickerHeight)
                                else Modifier.heightIn(max = 280.dp)
                            )
                            .verticalScroll(thinkScroll)
                    )
                }
            }
        }
    }
}

/** 收起时的一行预览：思考正文第一行，去掉 Markdown 加粗标记。 */
private fun thinkingFirstLine(text: String): String =
    text.trim()
        .lineSequence()
        .firstOrNull { it.isNotBlank() }
        .orEmpty()
        .replace("**", "")
        .trim()

/**
 * 长按消息后的浮动快捷条。
 *
 * 形态对齐 dshgo 的选区工具栏：贴着消息顶部的一枚玻璃胶囊，横向排列
 * 复制 / 选择文字 / 引用 等常用动作，最后一个「更多」进完整面板。
 * 之前长按直接拉起 ModalBottomSheet，动作还没看到就先盖住半屏对话。
 */
@Composable
private fun MessageQuickBar(
    isSelf: Boolean,
    actions: List<Pair<String, () -> Unit>>,
    onMore: () -> Unit,
    onDismiss: () -> Unit,
) {
    val offsetY = with(LocalDensity.current) { 40.dp.roundToPx() }
    Popup(
        alignment = if (isSelf) Alignment.TopEnd else Alignment.TopStart,
        offset = IntOffset(0, offsetY),
        onDismissRequest = onDismiss,
        properties = PopupProperties(focusable = true),
    ) {
        Row(
            modifier = Modifier
                .shadow(10.dp, RoundedCornerShape(22.dp))
                .clip(RoundedCornerShape(22.dp))
                .background(MaterialTheme.colorScheme.surfaceContainerLowest)
                .border(
                    0.7.dp,
                    MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.7f),
                    RoundedCornerShape(22.dp),
                )
                .padding(horizontal = 3.dp, vertical = 2.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            actions.forEach { (label, action) ->
                QuickBarItem(label) {
                    onDismiss()
                    action()
                }
            }
            Box(
                Modifier
                    .padding(horizontal = 2.dp)
                    .width(1.dp)
                    .height(18.dp)
                    .background(MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.8f)),
            )
            QuickBarItem("更多") {
                onDismiss()
                onMore()
            }
        }
    }
}

@Composable
private fun QuickBarItem(label: String, onClick: () -> Unit) {
    Text(
        text = label,
        style = MaterialTheme.typography.labelLarge,
        color = MaterialTheme.colorScheme.onSurface,
        modifier = Modifier
            .clip(RoundedCornerShape(18.dp))
            .clickable(onClick = onClick)
            .padding(horizontal = 11.dp, vertical = 8.dp),
    )
}

// ============ 时间 / 文件工具 ============

/**
 * 打字 pacing：把「块状到达」的文本平滑成连续生长。
 *
 * 返回当前应当显示的**字符数**，由调用方按该长度截取文本。
 *
 * # 为什么需要
 *
 * 合并器与网络都让文字成块到达（一次 24 字）。即使帧率是 60fps，肉眼看到的
 * 仍是「跳一下、停一下」。dsh-go 用 [StreamPacer] 解决同一问题：按到达速率
 * 平滑出字，落后超限就加速。
 *
 * # 为什么用 withFrameNanos 而不是定时器
 *
 * 插入动画只有在下一帧绘制时才可见。用 `delay(16)` 驱动的独立循环会在
 * 60fps 屏幕上产生与 vsync 错相的抖动；`withFrameNanos` 直接挂到绘制帧上，
 * 每一帧推进一次，天然与屏幕同步，也不会在界面不可见时白烧 CPU。
 *
 * # 参数
 *
 * - 追赶上限 [PACER_MAX_LAG]：最多落后 0.35 秒的到达量。超过就全速追平，
 *   避免「模型早写完了、界面还在慢慢打字」。
 * - 最低速率 [PACER_MIN_CPS]：保证极慢的流也能在合理时间内出完。
 */
@Composable
private fun rememberPacedReveal(target: String): Int {
    // 目标长度变化时重算；文本被替换（重新生成）时长度会变小，同样能正确处理
    val targetLen = target.length
    var shown by remember { mutableIntStateOf(targetLen) }
    // 到达速率估计（字符/秒），初始给一个保守值
    var rate by remember { mutableFloatStateOf(60f) }
    var lastFrame by remember { mutableLongStateOf(0L) }
    var lastArrived by remember { mutableIntStateOf(targetLen) }

    LaunchedEffect(targetLen) {
        // 目标变短 = 文本被替换，直接落到新长度，不做「回缩动画」
        if (targetLen < shown) {
            shown = targetLen
            lastArrived = targetLen
        }
        while (shown < targetLen) {
            withFrameNanos { now ->
                if (lastFrame == 0L) lastFrame = now
                val dtSec = ((now - lastFrame) / 1_000_000_000.0).toFloat().coerceIn(0f, 0.1f)
                lastFrame = now

                // 本帧新到达的量 -> 观测速率，指数平滑（时间常数约 0.8s）
                val arrivedNow = targetLen - lastArrived
                if (arrivedNow > 0) {
                    val observed = arrivedNow / dtSec.coerceAtLeast(0.001f)
                    val blend = 1f - kotlin.math.exp(-dtSec / 0.8f)
                    rate += (observed - rate) * blend
                    lastArrived = targetLen
                }
                val effectiveRate = rate.coerceAtLeast(PACER_MIN_CPS)
                // 落后超过上限：全速追平（一帧内直接补齐）
                val backlog = targetLen - shown
                val maxLagChars = (effectiveRate * PACER_MAX_LAG).toInt().coerceAtLeast(1)
                shown = if (backlog > maxLagChars) targetLen
                else (shown + (effectiveRate * dtSec).toInt().coerceAtLeast(1))
                    .coerceAtMost(targetLen)
            }
        }
    }
    return shown
}

private const val PACER_MAX_LAG = 0.35f
private const val PACER_MIN_CPS = 24f

/**
 * 流式思考窗口的字符数。
 *
 * 取值依据：思考正文用 bodySmall + 18sp 行高、面板最多 280dp 高，
 * 约 15 行 × 平均 30 字 ≈ 450。留一点余量，让「快满屏」时还有一行缓冲，
 * 不会出现「刚看到就滚走」。
 */
private const val THINKING_WINDOW_CHARS = 600

/**
 * 取文本尾部约 [maxChars] 个字符，并尽量对齐到行首。
 *
 * 对齐行首是为了不让窗口从一个词/一个句子的中间开始——那样第一行会是被
 * 截断的半句，读起来像乱码。找不到换行就按字符硬截。
 */
private fun tailWindow(text: String, maxChars: Int): String {
    if (text.length <= maxChars) return text
    val cut = text.length - maxChars
    val lineStart = text.indexOf('\n', cut)
    val start = if (lineStart in cut until text.length - 1) lineStart + 1 else cut
    return text.substring(start)
}

/** 消息时间：间隔超过 5 分钟才显示（由调用方判断），格式 HH:mm */
// SimpleDateFormat 非线程安全，用 ThreadLocal 复用而不是每次调用新建
private val messageTimeFormat = ThreadLocal.withInitial {
    SimpleDateFormat("HH:mm", Locale.getDefault())
}

fun formatMessageTime(timestamp: Long): String {
    if (timestamp <= 0L) return ""
    val millis = when {
        timestamp < 10_000_000_000L -> timestamp * 1000L          // 秒
        timestamp < 10_000_000_000_000L -> timestamp              // 毫秒
        timestamp < 10_000_000_000_000_000L -> timestamp / 1000L  // 微秒
        else -> timestamp
    }
    return messageTimeFormat.get()!!.format(Date(millis))
}

/** 两条消息是否应显示时间分隔（间隔 > 5 分钟） */
fun shouldShowTime(prevTs: Long, curTs: Long): Boolean {
    if (prevTs <= 0L) return true
    fun toMicro(ts: Long): Long = when {
        ts < 10_000_000_000L -> ts * 1_000_000
        ts < 10_000_000_000_000L -> ts * 1000
        else -> ts
    }
    return toMicro(curTs) - toMicro(prevTs) > 5 * 60 * 1_000_000L
}

/** 把 content:// Uri 复制到缓存目录，返回临时 File（保留原始文件名，供上传使用） */
fun uriToCacheFile(context: Context, uri: Uri): File? {
    return runCatching {
        var displayName: String? = null
        context.contentResolver.query(uri, null, null, null, null)?.use { cursor ->
            val idx = cursor.getColumnIndex(OpenableColumns.DISPLAY_NAME)
            if (idx >= 0 && cursor.moveToFirst()) displayName = cursor.getString(idx)
        }
        if (displayName.isNullOrBlank()) {
            val mimeType = context.contentResolver.getType(uri) ?: "application/octet-stream"
            val ext = when {
                mimeType.startsWith("image/") -> ".jpg"
                mimeType.startsWith("video/") -> ".mp4"
                mimeType.startsWith("audio/") -> ".m4a"
                else -> ""
            }
            displayName = "upload_${System.currentTimeMillis()}$ext"
        }
        // 净化文件名：去掉路径分隔符并限长，防止逃逸缓存目录或超长文件名
        val safeName = displayName!!.replace(File.separatorChar, '_')
            .replace("/", "_").take(120)
        val temp = File(context.cacheDir, safeName)
        context.contentResolver.openInputStream(uri)?.use { input ->
            temp.outputStream().use { output -> input.copyTo(output) }
        }
        temp
    }.getOrNull()
}

private const val MAX_BUBBLE_WIDTH_RATIO = 0.62f

/** 用户文档式消息（markdown 渲染）的最大宽度占比：代码块/列表需要更宽，仍留右侧收束感 */
private const val SELF_DOC_WIDTH_RATIO = 0.85f
