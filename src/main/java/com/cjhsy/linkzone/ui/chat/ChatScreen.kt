package com.cjhsy.linkzone.ui.chat

import android.Manifest
import android.content.pm.PackageManager
import android.net.Uri
import android.os.SystemClock
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedContent
import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandHorizontally
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.shrinkHorizontally
import androidx.compose.animation.shrinkVertically
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.interaction.DragInteraction
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.ui.draw.rotate
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.ime
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.AddPhotoAlternate
import androidx.compose.material.icons.filled.ArrowDownward
import androidx.compose.material.icons.filled.ArrowUpward
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Flag
import androidx.compose.material.icons.filled.Checklist
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material.icons.filled.KeyboardArrowUp
import androidx.compose.material.icons.filled.RadioButtonChecked
import androidx.compose.material.icons.filled.RadioButtonUnchecked
import androidx.compose.material.icons.filled.MoreHoriz
import androidx.compose.material.icons.filled.Bolt
import androidx.compose.material.icons.filled.Build
import androidx.compose.material.icons.filled.CameraAlt
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.HelpOutline
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.ErrorOutline
import androidx.compose.material.icons.filled.InsertDriveFile
import androidx.compose.material.icons.filled.Keyboard
import androidx.compose.material.icons.filled.Menu
import androidx.compose.material.icons.filled.Mic
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Chat
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.withStyle
import androidx.compose.material.icons.filled.SmartToy
import androidx.compose.material.icons.filled.Videocam
import androidx.compose.material.icons.filled.WifiOff
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TextField
import androidx.compose.material3.TextFieldDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.scale
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Popup
import androidx.compose.ui.window.PopupProperties
import androidx.core.content.ContextCompat
import androidx.core.content.FileProvider
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import coil.compose.AsyncImage
import com.cjhsy.linkzone.R
import com.cjhsy.linkzone.ai.exec.StepSpan
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.longOrNull
import com.cjhsy.linkzone.data.model.MessageSegment
import com.cjhsy.linkzone.di.BASE_URL
import com.cjhsy.linkzone.ui.components.AutoAIIcon
import com.cjhsy.linkzone.ui.navigation.Routes
import com.cjhsy.linkzone.ui.theme.SuccessGreen
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import org.koin.androidx.compose.koinViewModel

/** 云端空状态建议提问（点击直接发送） */
private val SUGGESTIONS = listOf(
    "你好，介绍一下你自己",
    "你能帮我做什么？",
    "今天有什么可以帮我的？"
)

/** 本地智能体空会话建议提问 */
private val LOCAL_SUGGESTIONS = listOf(
    "你好，介绍一下你自己",
    "你能帮我做什么？",
    "写一段代码示例"
)

/**
 * 唯一对话页（云端 LinkZone / 本地智能体统一界面）—— 豆包式单会话画布 +
 * RikkaHub 式 AI 文档流消息。
 *
 * 会话绑定一个「对话引擎」，由 currentConvId 前缀区分：
 * - 云端：LinkZone 适配器，服务端智能体/插件响应；
 * - 本地：用户自建智能体（RikkaHub 式），本机直连 AI 服务商流式生成。
 * 同一套页面骨架/消息列表/输入栏，差异通过能力参数与插槽收敛：
 * 顶栏标题区点击（云端→引擎选择器；本地→模型面板）、扩展 chips（仅本地）、
 * 连接状态条（仅云端）、思考过程/重生成能力（仅本地）。
 *
 * @param onOpenDrawer 打开左侧抽屉（功能入口）
 * @param onOpenEnginePicker 弹出对话引擎选择器
 * @param onNewConversation 顶栏右上角新建对话（弹出引擎选择器）
 * @param onManageAgents 本地模型面板中的「管理智能体」入口
 */
@Composable
fun ChatScreen(
    onOpenDrawer: () -> Unit,
    onOpenEnginePicker: () -> Unit,
    onNewConversation: () -> Unit,
    onManageAgents: () -> Unit,
    onOpenWorkspace: () -> Unit = {},
    /** 页面内跳转（目前只有空态的「添加模型服务」用到） */
    onNavigate: ((String) -> Unit)? = null,
    viewModel: ChatViewModel = koinViewModel()
) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    val chatModels by viewModel.chatModels.collectAsStateWithLifecycle()
    val quickMessages by viewModel.quickMessages.collectAsStateWithLifecycle()
    val skills by viewModel.skills.collectAsStateWithLifecycle()
    val mcpServers by viewModel.mcpServers.collectAsStateWithLifecycle()
    val mcpStatus by viewModel.mcpStatus.collectAsStateWithLifecycle()
    val recentModelIds by viewModel.recentModelIds.collectAsStateWithLifecycle()
    val allPrompts by viewModel.allPrompts.collectAsStateWithLifecycle()
    val allLorebooks by viewModel.allLorebooks.collectAsStateWithLifecycle()
    val allQuickMessages by viewModel.allQuickMessages.collectAsStateWithLifecycle()
    val userProfile by viewModel.userProfile.collectAsStateWithLifecycle()
    // 后台任务：只订阅版本号，变了再取一次列表（任务数是个位数）
    val jobRevision by viewModel.jobRevision.collectAsStateWithLifecycle()
    val backgroundJobs = remember(jobRevision) { viewModel.backgroundJobs() }

    // 多模型重答已移除：与「重新生成」语义重叠且易误触。
    // 顶栏模型选择面板保留（扩展面板的「换模型」仍走它）。
    var showModelSheet by remember { mutableStateOf(false) }
    // AI 扩展面板（本地：推理/MCP/技能/记忆/本地工具）
    var showExtensionSheet by remember { mutableStateOf(false) }
    // 斜杠技能：选中后写成「使用 <技能名>」的草稿，等用户补完需求再发送。
    // 不提供「直接执行」——技能通常需要用户说明要对什么做事。
    var skillDraft by remember { mutableStateOf<String?>(null) }
    // 会话详情（点顶栏头像打开）
    var showSessionDetail by remember { mutableStateOf(false) }
    // 本轮轨迹（点活动条打开）：半屏弹层，不盖住对话
    var showTrace by remember { mutableStateOf(false) }
    // 点顶栏 + 时的确认框
    var showNewConvConfirm by remember { mutableStateOf(false) }

    /*
     * 覆盖层与系统返回键。
     *
     * 详情页与搜索面板都是「盖在聊天页上的另一屏」，但它们是
     * AnimatedVisibility 而不是导航目的地 —— 没有自己的返回栈，
     * 所以系统返回键会直接退出 App。玩家点返回却发现整个 App 关掉，
     * 是最容易被判定为「坏了」的交互。
     *
     * 按「最上层优先」注册：详情 > 搜索 > 扩展面板 > 模型面板。
     * enabled=false 时 BackHandler 不拦截，事件继续往下传。
     */
    BackHandler(enabled = showSessionDetail) { showSessionDetail = false }
    BackHandler(enabled = !showSessionDetail && state.searchOpen) { viewModel.closeSearch() }
    BackHandler(enabled = !showSessionDetail && !state.searchOpen && showExtensionSheet) {
        showExtensionSheet = false
    }
    BackHandler(
        enabled = !showSessionDetail && !state.searchOpen && !showExtensionSheet && showModelSheet
    ) { showModelSheet = false }
    BackHandler(enabled = showNewConvConfirm) { showNewConvConfirm = false }

    // 模型选择面板打开时加载全部启用 Provider 的模型
    LaunchedEffect(showModelSheet) {
        if (showModelSheet) viewModel.loadChatModels()
    }

    // 首次本地生成时申请通知权限（Android 13+，前台服务通知需要）
    val notifPermissionLauncher = androidx.activity.compose.rememberLauncherForActivityResult(
        contract = androidx.activity.result.contract.ActivityResultContracts.RequestPermission()
    ) { }
    var notifRequested by remember { mutableStateOf(false) }
    LaunchedEffect(state.generating) {
        if (state.generating && !notifRequested &&
            android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.TIRAMISU
        ) {
            notifRequested = true
            notifPermissionLauncher.launch(android.Manifest.permission.POST_NOTIFICATIONS)
        }
    }

    // 搜索定位高亮自动清除
    LaunchedEffect(state.highlightMessageId) {
        if (state.highlightMessageId != null) {
            delay(2200)
            viewModel.clearHighlight()
        }
    }

    // 引擎判定：本地智能体会话（local-conv- 前缀）完全脱离服务器，不依赖连接
    // 宿主判定统一走 HostRef：三种宿主（云端/服务端/本地）由此一处决定。
    // notCloud 合并了「本地」与「服务端」——两者对 UI 的诉求一致
    // （不显示「连接已断开」红条、不显示 WS 徽标）。
    val host = com.cjhsy.linkzone.core.host.HostRef.of(
        state.currentConvId,
        state.currentBotId,
    )
    val isLocal = host?.isLocal == true
    val isHarness = host?.isServer == true
    val notCloud = isLocal || isHarness
    val agent = state.currentAgent

    // Box 包一层：会话详情是**整页**覆盖，不是弹层。
    // dsh-go 的 SessionDetailPage 也是整页（顶部返回键 + 大标题 + 分栏），
    // 因为它承载的信息量（逐轮步骤、耗时）在底部弹层里放不下。
    Box(Modifier.fillMaxSize()) {

    // 明确铺一层主题底色：暗色模式下避免列表边缘/过顶辉光露出白色窗口底
    Surface(
        modifier = Modifier.fillMaxSize(),
        color = MaterialTheme.colorScheme.background
    ) {
        // navigationBarsPadding 在外、imePadding 在内：insets 按几何方式消费，
        // 键盘弹起时 ime 会扣掉已消费的导航栏高度，不会双重 padding；
        // 键盘收起时只避让导航栏。顶栏状态栏在 ChatTopBar 内单独处理。
        Column(
            modifier = Modifier
                .fillMaxSize()
                .navigationBarsPadding()
                .imePadding()
        ) {
            val ctx = LocalContext.current
            ChatTopBar(
                // harness 会话也显示「智能体名 + 头像」而不是云端标题：
                // 它是某个具体智能体的会话，不是 LinkZone 主会话。
                isLocal = notCloud,
                cloudTitle = state.currentName.let {
                    if (it.isBlank() || it == ChatViewModel.NEW_CONV_NAME) "LinkZone" else it
                },
                agentName = state.currentName.let {
                    if (it.isBlank() || it == ChatViewModel.NEW_CONV_NAME) "新对话" else it
                },
                avatarEmoji = agent?.avatarEmoji.orEmpty(),
                onOpenDrawer = onOpenDrawer,
                onOpenSearch = viewModel::openSearch,
                onOpenDetail = { showSessionDetail = true },
                // 标题 → AI 扩展面板（原来只能从底部「AI 扩展」chip 进，
                // 那个入口已删；现在由标题承担）。
                onOpenExtensions = { showExtensionSheet = true },
                // 新建对话：先确认。
                //
                // 之前点一下就直接开新会话 —— 手指擦到就丢开当前的，
                // 而「回来」需要去抽屉里翻。这一步不可逆（当前会话不会
                // 被销毁，但用户的注意力被切走了），所以值得一次确认。
                onNewConversation = { showNewConvConfirm = true },
                // 标题下那行：区分本机直连 / 服务端 SSE / 云端连接状态
                statusLabel = when {
                    isHarness -> "服务端 · SSE"
                    isLocal -> "本机 · 直连"
                    else -> if (state.connected) "已连接" else "未连接"
                },
                statusOk = if (notCloud) true else state.connected,
            )

            // 连接状态条：断开时红色条滑入，连接后滑出（本地/服务端智能体会话不展示）
            if (!notCloud) {
                ConnectionStatusBar(connected = state.connected)
            }

            if (state.searchOpen) {
                // 会话内搜索面板（覆盖消息流区域）
                SearchPanel(
                    state = state,
                    onQueryChange = viewModel::updateSearchQuery,
                    onClose = viewModel::closeSearch,
                    onJump = viewModel::jumpToSearchResult,
                    modifier = Modifier.weight(1f)
                )
            } else {
                MessageList(
                    state = state,
                    isLocal = isLocal,
                    agentEmoji = agent?.avatarEmoji.orEmpty(),
                    onLoadMore = viewModel::loadMore,
                    onSend = viewModel::sendMessage,
                    onReply = viewModel::setReplyTo,
                    onRecall = viewModel::recall,
                    onDelete = viewModel::deleteMessage,
                    onEdit = viewModel::startEditMessage,
                    onModify = viewModel::startModifyMessage,
                    onRegenerate = viewModel::regenerateAt,
                    onQuote = viewModel::setQuoteSeed,
                    onOpenFile = { path ->
                        // 交付文件卡点击：记下待打开路径，再切到工作区。
                        // 工作区页读这个标记自动展开/滚动到该文件。
                        viewModel.requestOpenWorkspaceFile(path)
                        onOpenWorkspace()
                    },
                    onContinue = viewModel::continueGeneration,
                    onSelectVersion = viewModel::selectVersion,
                    onOpenTrace = { showTrace = true },
                    modifier = Modifier.weight(1f),
                    userName = userProfile?.username.orEmpty(),
                    userAvatarUrl = userProfile?.avatarUrl.orEmpty(),
                    noModel = isLocal && chatModels.isEmpty(),
                    onSetupModel = { onNavigate?.invoke(Routes.LLM_PROVIDERS) },
                    // 传完整模型 id：头像图标匹配用全量 id，署名显示取末段
                    modelName = agent?.chatModelId.orEmpty()
                )
            }

            // 错误卡片：展开/收起带动画，仅右侧关闭按钮可清除（避免误触）
            AnimatedVisibility(
                visible = state.error != null,
                enter = expandVertically(tween(200)) + fadeIn(tween(200)),
                exit = shrinkVertically(tween(200)) + fadeOut(tween(200))
            ) {
                state.error?.let { err ->
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 12.dp, vertical = 6.dp)
                            .clip(RoundedCornerShape(12.dp))
                            .background(MaterialTheme.colorScheme.error.copy(alpha = 0.08f))
                            .padding(start = 12.dp, end = 4.dp, top = 6.dp, bottom = 6.dp)
                    ) {
                        Icon(
                            Icons.Filled.ErrorOutline,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.error,
                            modifier = Modifier.size(18.dp)
                        )
                        Spacer(Modifier.width(8.dp))
                        Text(
                            text = err,
                            color = MaterialTheme.colorScheme.error,
                            style = MaterialTheme.typography.bodySmall,
                            modifier = Modifier.weight(1f)
                        )
                        IconButton(onClick = viewModel::clearError, modifier = Modifier.size(28.dp)) {
                            Icon(
                                Icons.Filled.Close,
                                contentDescription = "关闭",
                                tint = MaterialTheme.colorScheme.error.copy(alpha = 0.7f),
                                modifier = Modifier.size(16.dp)
                            )
                        }
                    }
                }
            }

            // AI 回复建议：首答后由 LLM 生成，点击直接发送
            AnimatedVisibility(
                visible = state.aiSuggestions.isNotEmpty(),
                enter = expandVertically(tween(200)) + fadeIn(tween(200)),
                exit = shrinkVertically(tween(200)) + fadeOut(tween(200))
            ) {
                LazyRow(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    contentPadding = PaddingValues(horizontal = 12.dp),
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(vertical = 4.dp)
                ) {
                    items(state.aiSuggestions) { suggestion ->
                        Box(
                            modifier = Modifier
                                .clip(RoundedCornerShape(50))
                                .background(MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.5f))
                                .clickable { viewModel.sendCombined(suggestion, emptyList()) }
                                .padding(horizontal = 14.dp, vertical = 7.dp)
                        ) {
                            Text(
                                text = suggestion,
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurface
                            )
                        }
                    }
                }
            }

            // ask_user 追问卡：模型信息不足时挂起生成，等待用户作答后继续
            AnimatedVisibility(
                visible = state.askUser != null,
                enter = expandVertically(tween(200)) + fadeIn(tween(200)),
                exit = shrinkVertically(tween(200)) + fadeOut(tween(200))
            ) {
                state.askUser?.let { prompt ->
                    AskUserAnswerCard(
                        prompt = prompt,
                        onSubmit = viewModel::submitAskUser,
                        onSkip = viewModel::skipAskUser
                    )
                }
            }

            // 工具调用确认卡：写文件/改文件/shell 等操作挂起生成，批准后才执行（RikkaHub 式）
            AnimatedVisibility(
                visible = state.toolApproval != null,
                enter = expandVertically(tween(200)) + fadeIn(tween(200)),
                exit = shrinkVertically(tween(200)) + fadeOut(tween(200))
            ) {
                state.toolApproval?.let { req ->
                    ToolApprovalCard(
                        request = req,
                        onApprove = { viewModel.resolveToolApproval(true) },
                        onAllowAlways = { viewModel.resolveToolApproval(true, alwaysAllow = true) },
                        onDeny = { viewModel.resolveToolApproval(false) }
                    )
                }
            }

            // ask_user_for_photo 选图卡：模型要图时挂起生成，弹系统 Photo Picker 后回传
            AnimatedVisibility(
                visible = state.askPhotoReason != null,
                enter = expandVertically(tween(200)) + fadeIn(tween(200)),
                exit = shrinkVertically(tween(200)) + fadeOut(tween(200))
            ) {
                state.askPhotoReason?.let { reason ->
                    AskPhotoCard(
                        reason = reason,
                        onPicked = viewModel::submitAskPhoto,
                        onCancel = viewModel::cancelAskPhoto
                    )
                }
            }

            // 编辑消息种子（DeepSeek 式复用底部输入框，仅本地会话）：
            // resend=true 编辑重发（分叉新版本并重新生成）；resend=false 仅编辑（直接改内容）
            val editSeed = state.editing?.let { t ->
                EditSeed(
                    messageId = t.message.id,
                    resend = t.resend,
                    isSelf = t.message.isSelf,
                    text = t.message.visibleSegments()
                        .filter { it.type == "text" || it.type == "markdown" }
                        .map { it.get("text", "content") }
                        .filter { it.isNotBlank() }
                        .joinToString("\n")
                        .ifBlank { t.message.content },
                    images = t.message.visibleSegments()
                        .filter { it.type == "image" || it.type == "flash" }
                )
            }

            ChatInputBar(
                sending = state.sending,
                enabled = state.ready,
                generating = state.generating,
                quickMessages = quickMessages,
                onStopGenerate = viewModel::stopGenerating,
                replyTo = state.replyTo,
                onCancelReply = viewModel::clearReplyTo,
                onSendCombined = { text, attachments ->
                    viewModel.sendCombined(text, attachments)
                },
                editSeed = editSeed,
                onConfirmEdit = { text, kept, added ->
                    val t = state.editing ?: return@ChatInputBar
                    if (t.resend) viewModel.confirmEditMessage(text, kept, added)
                    else viewModel.confirmModifyMessage(text, kept, added)
                },
                onCancelEdit = viewModel::cancelEditMessage,
                onUploadPending = { file, onDone ->
                    viewModel.uploadPending(file, onDone)
                },
                onSendLocation = { lat, lon ->
                    viewModel.sendSegments(
                        listOf(com.cjhsy.linkzone.data.model.Segments.location(lat, lon)),
                        "[位置]"
                    )
                },
                // 底部功能 chips（联网搜索 / 推理 / AI 扩展）已移除：
                // 三者都能从顶栏标题进入的扩展面板里操作，
                // 留着等于同一件事两个入口，还白占输入框上方一整行。

                /*
                 * 目标条：跨轮目标，只在**进行中**时显示。
                 *
                 * # 上一轮的 bug
                 *
                 * 上一版我把 GoalBar 内部的 done / abandoned 分支删掉了
                 * （只保留 active 的样式），但调用点仍然是
                 * `state.goal?.let { GoalBar(it) }`，没有过滤状态。
                 *
                 * 后果：一个已标 done 的目标会被画成**进行中**的样子
                 * （primary 色旗标 + 正常字色），而且因为 GoalBar 里不再
                 * 有「已完成」的右端文字，用户看到的是一条永远进行中、
                 * 永远不动的目标 —— 比之前更糟。
                 *
                 * 这里补上过滤。完成/放弃后条直接收走；「目标完成了」
                 * 这件事由对话里那次 update_goal 的工具卡记录，那是带
                 * 上下文的凭据，不需要一根常驻的条再告示一遍。
                 *
                 * # 与待办条的区别
                 *
                 * 待办条还有未完成项时要留着（用户要知道还剩什么）。
                 * 目标条不同：它是一句话意图，做完了就该消失，用户的下一步
                 * 请求自然会让模型开新目标或不需要目标。
                 */
                goalBar = state.goal?.takeIf { it.isActive }?.let { g ->
                    { GoalBar(goal = g, onClear = { viewModel.clearGoal() }) }
                },

                /*
                 * 待办条：这一轮的分步清单。
                 *
                 * 显示条件是「正在生成」或「还有未完成项」。
                 *
                 * # 上一版错在哪
                 *
                 * 上一版按 dsh-go 的 `TodoDockSummary.of(items, running)` 放宽成
                 * 「有清单就显示」，理由是完成态的清单是「这一轮的收尾凭据」。
                 *
                 * 但 dsh-go 那个组件在**对话流里**，会随消息滚走；LinkZone 这根
                 * 是压在输入框上方的**浮条**，它占的是每一屏都少一行对话的位置。
                 * 全完成后它永远显示「6/6 · 全部完成」—— 一个再也不会变、
                 * 也不提供新信息的状态。用户看到的就是一块常驻的死重。
                 *
                 * 「这一轮做完了什么」在对话里已经有记录（模型最后那条回复，
                 * 加上各次工具卡），不需要一根常驻绿条再告示一遍。
                 *
                 * 所以：生成中保留（此时「做完了」是有信息量的 —— 说明接下来
                 * 只剩写总结）；停下后只要还有未完成项也保留（用户要知道剩什么）；
                 * 全完成且已停下就收走。
                 *
                 * running 决定第二段文案是「正在：」还是「下一步：」。
                 */
                todoBar = if (
                    state.todos.isNotEmpty() &&
                    (state.generating || state.todos.any { !it.isDone })
                ) {
                    { TodoProgressBar(todos = state.todos, running = state.generating) }
                } else null,
                activityBar = if (state.generating) {
                    {
                        GenerationActivityBar(
                            startedAt = state.generatingStartedAt,
                            chars = state.generatingChars,
                            activeTodo = state.todos.firstOrNull { it.isActive },
                            // 点活动条看「本轮轨迹」：接着用户在活动条上看到的
                            // 「跑了多久」，回答他真正想问的下一个问题——
                            // 「慢在模型还是工具」。
                            //
                            // 旧实现跳到整页「会话详情」（总共几轮、改过哪些
                            // 文件、上下文条数）。那是**会话**视角，不是
                            // **本轮**视角，而且整页会盖住对话。dsh-go 在这里
                            // 弹的是半屏轨迹（trajectory_sheet.dart），
                            // 用户能一边看轨迹一边看着回复。
                            onOpenDetail = { showTrace = true },
                            onStop = viewModel::stopGenerating,
                        )
                    }
                } else null,
                jobBar = if (backgroundJobs.isNotEmpty()) {
                    { JobProgressBar(jobs = backgroundJobs, onKill = viewModel::killBackgroundJob) }
                } else null,
                slashCommands = if (isLocal) {
                    buildSlashCommands(
                        skills = skills,
                        onCompact = viewModel::compressContextNow,
                        onNewChat = viewModel::newConversationForCurrentAgent,
                        onOpenExtensions = { showExtensionSheet = true },
                        onOpenAiHub = { onNavigate?.invoke(Routes.LLM_HUB) },
                        // 技能不是客户端动作，它是 use_skill 工具的输入。
                        // 斜杠入口省掉的是「让模型自己挑技能」这一步。
                        onUseSkill = { name -> skillDraft = "使用技能「$name」：" },                    )
                } else emptyList(),
                onRunSlashCommand = { cmd, arg ->
                    if (cmd.kind == SlashCommand.Kind.Skill) {
                        // 技能需要用户补「对什么做事」：预填草稿，不直接执行
                        skillDraft = "使用技能「${cmd.name}」："
                    } else {
                        cmd.run?.invoke(arg)
                    }
                },
                draftSeed = skillDraft,
                onDraftConsumed = { skillDraft = null },
                quoteSeed = state.quoteSeed,
                onQuoteConsumed = viewModel::consumeQuoteSeed,
            )
        }
    }

    // ---------- 顶栏模型选择面板（本地，按服务商分组，点选即改默认模型） ----------
    if (showModelSheet) {
        LocalModelSheet(
            models = chatModels,
            currentModelId = state.currentAgent?.chatModelId.orEmpty(),
            recentModelIds = recentModelIds,
            onPick = { modelId ->
                val current = state.currentAgent
                if (current != null) viewModel.setLocalAgentModel(current, modelId)
            },
            onManageAgents = {
                showModelSheet = false
                onManageAgents()
            },
            onDismiss = { showModelSheet = false }
        )
    }

    // ---------- AI 扩展面板（本地：会话级全功能配置，仅本会话生效） ----------
    if (showExtensionSheet) {
        LocalExtensionSheet(
            agent = state.currentAgent,
            skills = skills,
            prompts = allPrompts,
            lorebooks = allLorebooks,
            quickMessages = allQuickMessages,
            mcpServers = mcpServers,
            mcpStatus = mcpStatus,
            agentOverridden = state.agentOverridden,
            onResetOverride = viewModel::resetAgentOverride,
            onPickModel = {
                showExtensionSheet = false
                showModelSheet = true
            },
            onSwitchAgent = {
                showExtensionSheet = false
                onOpenEnginePicker()
            },
            onBindWorkspace = viewModel::bindWorkspace,
            onBindSshWorkspace = viewModel::bindSshWorkspace,
            onCreateWorkspace = viewModel::createAndBindWorkspace,
            onOpenWorkspaceManager = onOpenWorkspace,
            onCompressNow = viewModel::compressContextNow,
            onUpdate = { transform -> viewModel.updateCurrentAgent(transform) },
            onDismiss = { showExtensionSheet = false }
        )
    }

    // ---------- 本轮轨迹（半屏弹层，点活动条打开） ----------
    //
    // 与「会话详情」的分工：
    //   · 本轮轨迹：这一轮慢在哪（模型/工具/首字），点活动条触发
    //   · 会话详情：这个会话整体做了什么（几轮、改过哪些文件），点顶栏触发
    //
    // 用 ModalBottomSheet 而不是整页：生成中用户还想看着回复长出来，
    // 整页会把对话全盖掉。
    //
    // 数据取 state.liveTrace：生成中实时攒，结束后封口保留到下一轮开始。
    // 为空时（云端会话/刚打开历史）退回最后一条消息的 sys.turn 重建。
    if (showTrace) {
        TurnTraceSheet(
            trace = state.liveTrace,
            /*
             * spans / toolInputs 只依赖「最后一条助手消息」，用 state.messages
             * 做 key 就够了。显式标注类型：runCatching + getOrDefault 的组合
             * 在空列表时推不出 R（Kotlin 的 R 需要由 lambda 返回值确定，
             * 而 emptyList() 的泛型参数无从推断）。
             */
            spans = remember(state.messages) {
                runCatching<List<StepSpan>> {
                    val last = state.messages.lastOrNull { !it.isSelf && it.segments != null }
                    parseTurnSpans(last)
                }.getOrDefault(emptyList())
            },
            toolInputs = remember(state.messages) {
                collectToolInputs(state.messages)
            },
            fallbackTotalMs = remember(state.messages) {
                lastTurnTotalMs(state.messages)
            },
            onDismiss = { showTrace = false },
        )
    }

// ---------- 会话详情（整页，点顶栏标题打开） ----------
    // 进来时滑入、返回时滑出。它盖住整个聊天页，但聊天页不销毁——
    // 关掉详情立刻回到原滚动位置与输入框内容。
    AnimatedVisibility(
        visible = showSessionDetail,
        enter = slideInHorizontally(tween(260)) { it } + fadeIn(tween(160)),
        exit = slideOutHorizontally(tween(220)) { it } + fadeOut(tween(140)),
    ) {
        SessionDetailPage(
            title = state.currentName.let {
                if (it.isBlank() || it == ChatViewModel.NEW_CONV_NAME) {
                    if (notCloud) "新对话" else "LinkZone"
                } else it
            },
            avatarEmoji = agent?.avatarEmoji.orEmpty(),
            agentName = state.currentAgent?.name
                ?: if (isHarness) "服务端智能体" else "",
            modelLabel = agent?.chatModelId?.substringAfterLast('/').orEmpty(),
            locationLabel = when {
                isHarness && host?.kind == com.cjhsy.linkzone.core.host.HostKind.Remote -> "远程服务器"
                isHarness -> "我的账号"
                isLocal -> "本机"
                else -> "我的账号"
            },
            locationHint = when {
                isHarness -> (host?.id ?: "").ifBlank { "SSE 直连" }
                isLocal -> "本地智能体 · 消息不出设备"
                else -> "云端主会话"
            },
            convId = state.currentConvId,
            messages = state.messages,
            onBack = { showSessionDetail = false },
            contextLimit = state.currentAgent?.contextMessageLimit ?: 0,
            // 检查点只在内存（manualCheckpoint），不落库，
            // 所以这里报的是「本次会话内是否压缩过」，重启后归零。
            compressed = state.compressedThisSession,
        )
    }

    /*
     * 短提示浮条：压在输入胶囊正上方。
     *
     * # 为什么要套一层 Box
     *
     * `Modifier.align` 是 BoxScope 的扩展函数，只能在某个 Box 的
     * content lambda 里调用。根 Box 的 lambda 里可以直接用，但这里
     * 再套一层是为了不受外层 padding 影响——外层 Box 没有 padding，
     * 套不套都行，这里保留一层作为显式的对齐容器。
     *
     * # 位置
     *
     * 根 Box 内、Surface 外：Surface 里有 imePadding，键盘弹起时
     * 浮条会被顶到屏幕上方，反而盖住正文。
     *
     * # 距底 64dp
     *
     * 输入胶囊约 44dp + 底部 padding 10dp ≈ 54dp，留 10dp 呼吸。
     * 再高就会挡住最后一行消息。
     */
    Box(Modifier.fillMaxSize()) {
        BriefNoticeBar(
            message = BriefNoticeCenter.message,
            onDismiss = { BriefNoticeCenter.clear() },
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .navigationBarsPadding()
                .padding(bottom = 64.dp),
        )
    }
    }  // Box

    // ---------- 新建对话确认 ----------
    if (showNewConvConfirm) {
        val remains = state.messages.count { !it.recalled }
        AlertDialog(
            onDismissRequest = { showNewConvConfirm = false },
            title = { Text("新建对话？") },
            text = {
                Text(
                    if (remains > 0) {
                        "会在当前智能体下开一条新会话。这条（${remains} 条消息）保留在抽屉里，随时可以回去。"
                    } else {
                        "会在当前智能体下开一条新会话。"
                    }
                )
            },
            confirmButton = {
                TextButton(onClick = {
                    showNewConvConfirm = false
                    onNewConversation()
                }) { Text("新建") }
            },
            dismissButton = {
                TextButton(onClick = { showNewConvConfirm = false }) { Text("取消") }
            },
        )
    }

    // 手动压缩结果提示（一次性 Toast）
    val compressNotice by viewModel.manualCompressNotice.collectAsStateWithLifecycle()
    val noticeCtx = LocalContext.current
    LaunchedEffect(compressNotice) {
        compressNotice?.let {
            Toast.makeText(noticeCtx, it, Toast.LENGTH_SHORT).show()
            viewModel.consumeCompressNotice()
        }
    }
}

// ---------- 本轮轨迹：从消息段重建历史数据 ----------

/**
 * 从最后一条助手消息的 `sys.turn` 段解析出每步明细。
 *
 * # 为什么历史轮次只能重建、不能实时攒
 *
 * 生成中的轨迹由引擎事件实时累积（state.liveTrace）。已经落库的轮次
 * 没有那份数据了——`liveTrace` 在被新一轮覆盖后就没了。而用户点开
 * 轨迹时，看到的很可能是上一轮（比如刚答完，或者切换会话回来）。
 *
 * `sys.turn` 段里的 `spans` 是终态的每步耗时 + token，够重建出一条
 * 「哪一步慢」的时间轴（见 [TurnTrace.fromSpans]）。缺的只有绝对时刻，
 * 那本来也没存。
 */
private fun parseTurnSpans(m: com.cjhsy.linkzone.data.model.MessageItem?): List<StepSpan> {
    if (m == null) return emptyList()
    val seg = m.segments.orEmpty().lastOrNull { it.type == "sys.turn" } ?: return emptyList()
    val arr = seg.data["spans"] as? kotlinx.serialization.json.JsonArray ?: return emptyList()
    return arr.mapNotNull { el ->
        val o = el as? kotlinx.serialization.json.JsonObject ?: return@mapNotNull null
        fun num(k: String): Long =
            o[k]?.jsonPrimitive?.longOrNull ?: 0L
        StepSpan(
            step = num("step").toInt(),
            durationMs = num("ms"),
            promptTokens = num("pt"),
            completionTokens = num("ct"),
            toolCalls = num("tools").toInt(),
            ttftMs = num("ttft"),
        )
    }
}

/** 最后一条助手消息的本轮总耗时（sys.turn 的 ms 字段） */
private fun lastTurnTotalMs(messages: List<com.cjhsy.linkzone.data.model.MessageItem>): Long {
    val m = messages.lastOrNull { !it.isSelf && it.segments != null } ?: return 0L
    val seg = m.segments.orEmpty().lastOrNull { it.type == "sys.turn" } ?: return 0L
    return seg.data["ms"]?.jsonPrimitive?.longOrNull ?: 0L
}

/**
 * 工具名 → 入参原文，供轨迹行显示「它在做什么」。
 *
 * 取最后一条助手消息里的 tool 段：轨迹面板展示的是「这一轮」，所以只看
 * 最后一条。同名工具被调用多次时保留**最后一次**的入参——用户点开面板
 * 多半在关心最近那几次。
 */
private fun collectToolInputs(
    messages: List<com.cjhsy.linkzone.data.model.MessageItem>
): Map<String, String> {
    val m = messages.lastOrNull { !it.isSelf && it.segments != null } ?: return emptyMap()
    val out = LinkedHashMap<String, String>()
    m.segments.orEmpty().forEach { seg ->
        if (seg.type != "tool") return@forEach
        val name = seg.get("name")
        val input = seg.get("input")
        if (name.isNotBlank() && input.isNotBlank()) out[name] = input
    }
    return out
}


/**
 * 统一顶部栏：菜单 + 标题（点开详情）+ 搜索 + 新建。
 *
 * ```text
 *  (≡)  ( 🤖 标题           )  (🔍) (+)
 *       ( ● 状态            )
 * ```
 *
 * # 与 dsh-go 的对齐
 *
 * `chat_header.dart` 的标题胶囊点击是 `onTitleTap → SessionDetailPage`，
 * 也就是「看这个会话是什么」，不是「换一个会话」。
 *
 * 之前这里点标题会弹引擎选择器——那是个错误的前提：**标题回答的是
 * 「我在跟谁聊」**，点它的自然追问是详情。换位置有专门的入口
 * （抽屉底部胶囊），不该复用标题。
 *
 * # 去掉了什么
 *
 * - **模型胶囊**：换模型退回到「设置 → 模型服务」与长按消息的菜单。
 *   顶栏每多一个可点元素，标题就少一分辨识度。
 * - **重答（多模型）**：本地会话的「换个模型再答一遍」是低频且容易
 *   误触的操作，且它和「重新生成」在语义上高度重叠。
 * - **引擎切换下拉箭头**：标题不再暗示可切换。
 *
 * 保留搜索：它是这个 App 既有能力，且比 dsh-go 放进菜单更常用。
 */
@Composable
private fun ChatTopBar(
    isLocal: Boolean,
    cloudTitle: String,
    agentName: String,
    avatarEmoji: String,
    onOpenDrawer: () -> Unit,
    onOpenSearch: () -> Unit,
    /** 点头像 → 会话详情 */
    onOpenDetail: () -> Unit,
    /** 点标题 → AI 扩展面板 */
    onOpenExtensions: () -> Unit,
    /** 右上角新建对话：用当前智能体直接开一条 */
    onNewConversation: () -> Unit,
    /** 标题下那行状态（"生成中" / "已连接" / "本机"） */
    statusLabel: String = "",
    statusOk: Boolean = true,
) {
    Column {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .background(MaterialTheme.colorScheme.background)
                .statusBarsPadding()
                .padding(start = 6.dp, end = 8.dp, top = 6.dp, bottom = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            TopBarKey(onClick = onOpenDrawer) {
                Icon(Icons.Filled.Menu, contentDescription = "菜单", modifier = Modifier.size(21.dp))
            }

            Spacer(Modifier.width(6.dp))

            /*
             * 标题胶囊拆成两个热区（对齐用户要求）：
             *
             *   [头像] → 会话详情（谁在说话、跑了多久、逐轮步骤）
             *   [标题] → AI 扩展面板（模型、推理等级、能力开关）
             *
             * # 为什么拆
             *
             * 原来整颗胶囊都指向详情，而「扩展面板」只能从底部那个
             * 「AI 扩展」chip 进 —— 两件事挤在一个入口上，用户想改
             * 推理等级却先看到了一屏统计数据。
             *
             * 拆开之后两个目标各自直觉成立：头像 = 「这条对话是谁」，
             * 标题 = 「这个智能体怎么配」。这也是主流 IM 的惯例
             * （点头像看资料，点名字看设置）。
             *
             * 云端会话没有智能体可配，扩展入口对它没有意义，
             * 所以那里标题仍指向详情，避免点出一个空面板。
             */
            Row(
                modifier = Modifier
                    .weight(1f)
                    .heightIn(min = 44.dp)
                    .clip(RoundedCornerShape(22.dp))
                    .background(MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.40f)),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                if (isLocal) {
                    Box(
                        modifier = Modifier
                            .clip(RoundedCornerShape(22.dp))
                            .clickable(onClick = onOpenDetail)
                            .padding(start = 8.dp, end = 4.dp, top = 4.dp, bottom = 4.dp),
                    ) {
                        AgentAvatar(avatarEmoji, size = 28.dp, iconSize = 17.dp)
                    }
                    Spacer(Modifier.width(2.dp))
                }
                Column(
                    modifier = Modifier
                        .weight(1f)
                        .clip(RoundedCornerShape(22.dp))
                        .clickable(onClick = if (isLocal) onOpenExtensions else onOpenDetail)
                        .padding(
                            start = if (isLocal) 4.dp else 10.dp,
                            end = 12.dp,
                            top = 5.dp,
                            bottom = 5.dp,
                        ),
                ) {
                    Text(
                        text = if (isLocal) agentName else cloudTitle,
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.SemiBold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    if (statusLabel.isNotBlank()) {
                        Spacer(Modifier.height(1.dp))
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Box(
                                modifier = Modifier
                                    .size(5.dp)
                                    .clip(CircleShape)
                                    .background(
                                        if (statusOk) SuccessGreen
                                        else MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.45f)
                                    )
                            )
                            Spacer(Modifier.width(5.dp))
                            Text(
                                text = statusLabel,
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.8f),
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                    }
                }
            }

            Spacer(Modifier.width(4.dp))

            TopBarKey(onClick = onOpenSearch) {
                Icon(Icons.Filled.Search, contentDescription = "搜索", modifier = Modifier.size(20.dp))
            }
            // 新建：当前智能体再接一条（不弹选择器）
            TopBarKey(onClick = onNewConversation) {
                Icon(Icons.Filled.Add, contentDescription = "新建对话", modifier = Modifier.size(21.dp))
            }
        }
        HorizontalDivider(
            thickness = 0.5.dp,
            color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.6f)
        )
    }
}

/** 顶栏圆键：44dp 热区 + 36dp 圆形底（dsh-go 的 GlassSurface circle 对应物） */
@Composable
private fun TopBarKey(
    onClick: () -> Unit,
    content: @Composable () -> Unit,
) {
    Box(
        modifier = Modifier
            .size(44.dp)
            .clip(CircleShape)
            .clickable(onClick = onClick),
        contentAlignment = Alignment.Center,
    ) {
        Box(
            modifier = Modifier
                .size(36.dp)
                .clip(CircleShape)
                .background(MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.35f)),
            contentAlignment = Alignment.Center,
        ) { content() }
    }
}

/** 连接状态条：断网时从顶部滑入红色警示条，恢复后收起 */
@Composable
private fun ConnectionStatusBar(connected: Boolean) {
    AnimatedVisibility(
        visible = !connected,
        enter = slideInVertically(tween(260)) { -it } + fadeIn(tween(260)),
        exit = slideOutVertically(tween(200)) { -it } + fadeOut(tween(200))
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .background(MaterialTheme.colorScheme.errorContainer)
                .padding(horizontal = 16.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.Center
        ) {
            Icon(
                imageVector = Icons.Filled.WifiOff,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.onErrorContainer,
                modifier = Modifier.size(14.dp)
            )
            Spacer(Modifier.width(8.dp))
            Text(
                text = "当前网络不可用，消息将在恢复后发送",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onErrorContainer
            )
        }
    }
}

/** 消息流：空状态（云端 Logo / 本地智能体头像 + 建议提问）或统一消息列表 */
@OptIn(androidx.compose.foundation.ExperimentalFoundationApi::class)
@Composable
private fun MessageList(
    state: ChatUiState,
    isLocal: Boolean,
    agentEmoji: String,
    onLoadMore: () -> Unit,
    onSend: (String) -> Unit,
    onReply: (com.cjhsy.linkzone.data.model.MessageItem) -> Unit,
    onRecall: (com.cjhsy.linkzone.data.model.MessageItem) -> Unit,
    onDelete: (com.cjhsy.linkzone.data.model.MessageItem) -> Unit,
    onEdit: (com.cjhsy.linkzone.data.model.MessageItem) -> Unit,
    onModify: (com.cjhsy.linkzone.data.model.MessageItem) -> Unit,
    onRegenerate: (com.cjhsy.linkzone.data.model.MessageItem) -> Unit,
    /** 「选择文字」→「引用选中」：把片段交给输入框 */
    onQuote: (String) -> Unit = {},
    /** 打开交付文件（present 卡片点击）：切到工作区打开该文件 */
    onOpenFile: (String) -> Unit = {},
    /** 打开本轮轨迹面板（消息尾部 sys.turn 脚注的「›」） */
    onOpenTrace: () -> Unit = {},
    onContinue: () -> Unit = {},
    onSelectVersion: (String, Int) -> Unit,
    modifier: Modifier = Modifier,
    /** 当前用户昵称/头像 + 当前模型名（消息气泡署名显示用） */
    userName: String = "",
    userAvatarUrl: String = "",
    modelName: String = "",
    /** 本机通道下没有任何可用模型：空态改为配置引导（见 EmptyState 的 noModel） */
    noModel: Boolean = false,
    /** 空态「添加模型服务」点击 */
    onSetupModel: (() -> Unit)? = null,
) {
    val listState = rememberLazyListState()

    // 版本节点视图：按分支约束解析出当前可见分支后渲染（切版本时下方整条分支联动切换）
    val nodes = remember(state.messages) { state.messages.toMessageNodes().resolveVisible() }

    // 当前分支最后一条 AI 回复：只有它允许「重新生成 / 多模型重答」。
    // 用户消息上的「重新生成」走截断语义（删除其后全部消息再重答，见 VM.regenerateAt），
    // 任何一轮都可用；想保留旧答案改问法请走「编辑重发」（显式分叉，可切回旧版）。
    val lastBotAnchor = remember(nodes) { nodes.lastOrNull { !it.isSelf }?.anchorId }

    // 列表头部在有更多历史时多一个「加载更早」按钮项，node 的列表下标 = 节点下标 + 头部项数
    val headerCount = if (state.hasMore) 1 else 0

    // 进软件 / 切换会话时首包到达：直接定位到最新消息（QQ 式），不是顶部
    // （普通 remember：进程重建后仍需重新定位；用 saveable 会残留导致不滚底）
    var scrolledFor by remember { mutableStateOf("") }
    LaunchedEffect(state.currentConvId, state.messages.isEmpty()) {
        if (state.currentConvId.isBlank()) return@LaunchedEffect
        // 会话被清空（切换/删除后重开）：重置定位标记，下一包到达时重新滚底
        if (state.messages.isEmpty()) {
            scrolledFor = ""
            return@LaunchedEffect
        }
        // 搜索跳转待定位：先别滚到底，由高亮定位逻辑接管（否则会互相抢滚动位置）
        if (state.highlightMessageId != null) {
            scrolledFor = state.currentConvId
            return@LaunchedEffect
        }
        if (scrolledFor != state.currentConvId) {
            scrolledFor = state.currentConvId
            listState.scrollToItem(nodes.lastIndex + (if (state.hasMore) 1 else 0))
        }
    }

    // 搜索结果跳转定位：命中隐藏版本时先切到该版本，再瞬时定位。
    // 用 scrollToItem 而非 animateScrollToItem：长距离动画期间高亮会提前过期，
    // 且回到搜索面板时会与贴底/新消息滚动竞争，导致落点不准。
    LaunchedEffect(state.highlightMessageId) {
        val target = state.highlightMessageId ?: return@LaunchedEffect
        val idx = nodes.indexOfFirst { n -> n.versions.any { it.id == target } }
        if (idx < 0) return@LaunchedEffect
        val node = nodes[idx]
        if (node.selected.id != target) {
            val versionIdx = node.versions.indexOfFirst { it.id == target }
            if (versionIdx >= 0) onSelectVersion(node.anchorId, versionIdx)
        }
        listState.scrollToItem(idx + (if (state.hasMore) 1 else 0))
    }

    // 翻页（加载更早）锚定：加载完成头部插入历史后，把首个可见消息恢复到原位置，
    // 消除"跳到列表头"的跳变感
    var pendingAnchor by remember { mutableStateOf<Pair<String, Int>?>(null) }
    LaunchedEffect(state.messages.size) {
        val anchor = pendingAnchor ?: return@LaunchedEffect
        pendingAnchor = null
        val newIdx = nodes.indexOfFirst { it.anchorId == anchor.first }
        if (newIdx >= 0) {
            listState.scrollToItem(newIdx + headerCount, anchor.second)
        }
    }

    // 新消息到达时：自己发的消息一定滚到底；对方消息仅在已贴近底部时滚动，
    // 用户正在翻看历史（或向上翻页加载）时不打断
    val lastId = nodes.lastOrNull()?.selected?.id
    LaunchedEffect(lastId) {
        // 搜索定位优先：搜索面板关闭时列表重新进入组合也会触发本 effect，
        // 必须让位给高亮跳转，否则会被「滚到底」覆盖
        if (state.highlightMessageId != null) return@LaunchedEffect
        val last = nodes.lastOrNull() ?: return@LaunchedEffect
        val bottomIndex = nodes.lastIndex + headerCount
        val lastVisible = listState.layoutInfo.visibleItemsInfo.lastOrNull()?.index
        val nearBottom = lastVisible == null || lastVisible >= bottomIndex - 1
        if (last.isSelf || nearBottom) {
            listState.animateScrollToItem(bottomIndex)
        }
    }

    // ---------- 流式输出贴底跟随（ChatGPT 式 stick-to-bottom） ----------
    // 正文/思考增长时，用户仍贴底则持续滚底（即时滚动无动画，80ms 节流不抖动）；
    // 用户上翻立即释放跟随，回到底部附近自动恢复。
    // 跟随状态只由用户手势决定：程序化滚动不干扰（DragInteraction 仅在用户拖动时触发）
    var followStream by remember { mutableStateOf(true) }
    var userDragging by remember { mutableStateOf(false) }
    LaunchedEffect(state.generating) { if (state.generating) followStream = true }
    LaunchedEffect(listState) {
        listState.interactionSource.interactions.collect { interaction ->
            when (interaction) {
                is DragInteraction.Start -> userDragging = true
                is DragInteraction.Stop, is DragInteraction.Cancel -> {
                    userDragging = false
                    // 拖动结束瞬间采样：末条底边贴近视口底端（容差 ~56dp）则保持/恢复跟随
                    val info = listState.layoutInfo
                    val last = info.visibleItemsInfo.lastOrNull()
                    followStream = last != null &&
                        last.index >= info.totalItemsCount - 1 &&
                        last.offset + last.size <= info.viewportEndOffset + 160
                }
            }
        }
    }
    val streamBottomIndex = nodes.lastIndex + headerCount
    val streamTail = nodes.lastOrNull()?.selected
    // 流式尾部内容长度（正文 + 思考过程 + 工具卡），每次刷新都会变化，驱动滚底。
    //
    // # 为什么必须把工具卡算进来
    //
    // 旧实现只算 `content + thinking`。工具卡出现时气泡真的变高了，
    // 但这个长度没变 → `LaunchedEffect` 不触发 → 列表不跟。
    // 结果就是「工具卡长出来了，但视口没动」，卡片顺势长到屏幕外；
    // 等正文涌入、长度突然跳变，列表又猛滚到底 —— 那一下「跳」就在这里。
    val streamTailLen = if (state.generating && streamTail != null) {
        streamTail.content.length +
            (streamTail.segments
                ?.filter { it.type == "thinking" }
                ?.sumOf { it.get("text").length } ?: 0) +
            // 工具卡按「张数 + 入参长度」估算：卡片高度主要由标题行和
            // 折行的参数摘要决定，张数更关键，入参长度用来捕捉同一张卡
            // 从 streaming 变 settled 时的行数变化。
            (streamTail.segments
                ?.filter { it.type == "tool" }
                ?.sumOf { 40 + it.get("input").length.coerceAtMost(200) } ?: 0)
    } else 0
    LaunchedEffect(streamTailLen, streamBottomIndex) {
        if (state.generating && followStream && !userDragging && streamBottomIndex >= 0) {
            // 超大 scrollOffset 触发列表最大滚动位置钳制 = 末条底边贴齐视口底
            listState.scrollToItem(streamBottomIndex, Int.MAX_VALUE)
        }
    }

    // ---------- 键盘弹起贴底跟随 ----------
    // 外层 imePadding 使列表视口随键盘缩短：原本贴底时逐帧钉底（复用流式跟随的
    // followStream 判定，只在用户上翻看历史时才不跟随），最新消息不被键盘遮挡。
    // imeBottom 在键盘动画期间逐帧变化，每次重组都滚到最大滚动位，内容随键盘平滑上移
    val imeBottom = WindowInsets.ime.getBottom(LocalDensity.current)
    LaunchedEffect(imeBottom) {
        // 搜索跳转期间键盘收起会连续触发本 effect，不能让「钉底」覆盖跳转落点
        if (state.highlightMessageId != null) return@LaunchedEffect
        if (imeBottom > 0 && followStream && !userDragging && streamBottomIndex >= 0) {
            listState.scrollToItem(streamBottomIndex, Int.MAX_VALUE)
        }
    }

    if (state.messages.isEmpty() && !state.loading) {
        EmptyState(
            isLocal = isLocal,
            agentEmoji = agentEmoji,
            agentName = state.currentAgent?.name?.ifBlank { "智能体" } ?: "智能体",
            onSend = onSend,
            enabled = state.ready,
            // 本机通道下没有任何 chat 模型时，界面上「问我任何问题」是空承诺：
            // 点建议会立刻报「尚未配置可用模型」。改成显式的配置引导。
            noModel = noModel,
            onSetupModel = onSetupModel,
            modifier = modifier
        )
        return
    }

    Box(modifier = modifier.fillMaxWidth()) {
        LazyColumn(
            modifier = Modifier.fillMaxSize(),
            state = listState,
            verticalArrangement = Arrangement.spacedBy(14.dp),
            contentPadding = PaddingValues(horizontal = 16.dp, vertical = 12.dp)
        ) {
            if (state.hasMore) {
                item {
                    Box(modifier = Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
                        TextButton(
                            onClick = {
                                // 记录首个可见消息项（key 非 String 的是"加载更早"头部按钮），
                                // 加载完成后恢复到原位置
                                val anchorItem = listState.layoutInfo.visibleItemsInfo
                                    .firstOrNull { it.key is String }
                                pendingAnchor = anchorItem?.let { (it.key as String) to it.offset }
                                onLoadMore()
                            },
                            colors = androidx.compose.material3.ButtonDefaults.textButtonColors(
                                contentColor = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.8f)
                            )
                        ) {
                            Text(
                                "加载更早的消息",
                                style = MaterialTheme.typography.labelMedium
                            )
                        }
                    }
                }
            }

            itemsIndexed(nodes, key = { _, n -> n.anchorId }) { index, node ->
                // 入场动画只给列表尾部的新消息播放（发/收消息体感不变）；
                // 历史消息不挂动画状态（rememberSaveable + 动画），滚动更流畅
                val isNew = index >= nodes.lastIndex - 2
                Column(
                    modifier = Modifier
                        // 条目增删/位置变化平滑过渡（撤回/删除/版本切换不再瞬跳）；
                        // 关闭自带淡入淡出，避免与 messageEnter 叠加
                        .animateItem(fadeInSpec = null, fadeOutSpec = null)
                        .then(if (isNew) Modifier.messageEnter() else Modifier)
                ) {
                    val msg = node.selected
                    val prev = nodes.getOrNull(index - 1)?.selected
                    if (shouldShowTime(prev?.let { it.displayTimestamp() } ?: 0L, msg.displayTimestamp())) {
                        // 现代化时间分隔：居中弱化胶囊（QQ/Telegram 式）
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(vertical = 6.dp),
                            contentAlignment = Alignment.Center
                        ) {
                            Text(
                                text = formatMessageTime(msg.displayTimestamp()),
                                style = MaterialTheme.typography.labelSmall,
                                fontWeight = FontWeight.Medium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.75f),
                                modifier = Modifier
                                    .clip(RoundedCornerShape(50))
                                    .background(MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.55f))
                                    .padding(horizontal = 10.dp, vertical = 3.dp)
                            )
                        }
                    }
                    // 仅本地流式生成中的 AI 消息（占位气泡同 id 定稿）：
                    // 禁尺寸动画/隐操作行，消除布局抖动
                    val streaming = isLocal && state.generating && !msg.isSelf &&
                        msg.id.startsWith("bot-local-msg-")
                    MessageItemView(
                        message = msg,
                        baseUrl = BASE_URL.trimEnd('/'),
                        isLocal = isLocal,
                        agentEmoji = agentEmoji,
                        streaming = streaming,
                        // 回复/撤回云端与本地均开放；重生成：本地会话用户消息（截断重答）
                        // 或当前分支最后一条 AI 回复（当前线路重发）
                        canReply = true,
                        canRecall = true,
                        canRegenerate = isLocal &&
                            (node.isSelf || node.anchorId == lastBotAnchor),
                        // 版本链（RikkaHub 式）：仅编辑重发/重发的用户消息显示 ‹ n/m › 切换器；
                        // AI 回复重新生成走当前线路（旧版不占线），MessageActionBar 不渲染切换器
                        versionCount = node.versions.size,
                        versionIndex = node.selectedIndex,
                        onSelectVersion = { idx -> onSelectVersion(node.anchorId, idx) },
                        highlight = node.versions.any { it.id == state.highlightMessageId },
                        onReply = { onReply(msg) },
                        onRecall = { onRecall(msg) },
                        onDelete = { onDelete(msg) },
                        onEdit = { onEdit(msg) },
                        onModify = { onModify(msg) },
                        onRegenerate = { onRegenerate(msg) },
                        onQuote = onQuote,
                        onOpenFile = onOpenFile,
                        onOpenTrace = onOpenTrace,
                        onContinue = onContinue.takeIf { isLocal && !streaming },
                        userName = userName,
                        userAvatarUrl = userAvatarUrl,
                        modelName = modelName
                    )
                }
            }
        }

        // 回到底部按钮：向上翻消息后浮现，点击平滑滚回底部。
        // 只从 listState 派生（totalItemsCount 随新消息自动更新），
        // 避免 remember 捕获旧 state 导致按钮状态不刷新
        val showScrollToBottom by remember {
            derivedStateOf {
                val info = listState.layoutInfo
                val lastVisible = info.visibleItemsInfo.lastOrNull()?.index
                    ?: return@derivedStateOf false
                lastVisible < info.totalItemsCount - 2
            }
        }
        val scope = rememberCoroutineScope()
        AnimatedVisibility(
            visible = showScrollToBottom,
            enter = fadeIn(tween(180)) + scaleIn(tween(180), initialScale = 0.6f),
            exit = fadeOut(tween(180)) + scaleOut(tween(180), targetScale = 0.6f),
            modifier = Modifier
                .align(Alignment.BottomEnd)
                .padding(end = 16.dp, bottom = 16.dp)
        ) {
            Surface(
                shape = CircleShape,
                color = MaterialTheme.colorScheme.surface,
                tonalElevation = 6.dp,
                shadowElevation = 6.dp,
                modifier = Modifier
                    .size(44.dp)
                    .clickable {
                        // 回到底部后恢复流式跟随；下标 = 末节点 + 头部偏移（旧版用 messages 下标会错位）
                        followStream = true
                        scope.launch {
                            listState.animateScrollToItem(nodes.lastIndex + headerCount)
                        }
                    }
            ) {
                Box(contentAlignment = Alignment.Center) {
                    Icon(
                        imageVector = Icons.Filled.ArrowDownward,
                        contentDescription = "回到底部",
                        tint = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.size(20.dp)
                    )
                }
            }
        }
    }
}

/**
 * 空状态：云端=品牌 Logo 问候；本地=智能体大头像 + 名称问候；下方建议提问 chips
 */
@Composable
private fun EmptyState(
    isLocal: Boolean,
    agentEmoji: String,
    agentName: String,
    onSend: (String) -> Unit,
    enabled: Boolean,
    /** 本机通道但没有任何可用 chat 模型：改为配置引导，不显示建议胶囊 */
    noModel: Boolean = false,
    onSetupModel: (() -> Unit)? = null,
    modifier: Modifier = Modifier
) {
    // 首次进入空会话：整体轻微上浮淡入
    AnimatedVisibility(
        visible = true,
        modifier = modifier,
        enter = fadeIn(tween(420)) +
            slideInVertically(tween(420)) { it / 10 }
    ) {
        Column(
            modifier = Modifier.fillMaxSize().padding(horizontal = 32.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.Center
        ) {
            if (isLocal) {
                AgentAvatar(
                    emoji = agentEmoji,
                    size = 88.dp,
                    iconSize = 44.dp
                )
                Spacer(Modifier.height(20.dp))
                Text(
                    text = agentName,
                    style = MaterialTheme.typography.titleLarge,
                    fontWeight = FontWeight.Bold
                )
            } else {
                Box(
                    modifier = Modifier
                        .size(96.dp)
                        .clip(CircleShape)
                        .background(MaterialTheme.colorScheme.primary.copy(alpha = 0.08f)),
                    contentAlignment = Alignment.Center
                ) {
                    // 使用与 APP 图标/web 端同款的品牌 logo（透明底 PNG）
                    Image(
                        painter = painterResource(R.mipmap.ic_launcher_foreground),
                        contentDescription = null,
                        modifier = Modifier.size(84.dp)
                    )
                }
                Spacer(Modifier.height(20.dp))
                Text(
                    text = "我是 LinkZone 智能助手",
                    style = MaterialTheme.typography.titleLarge,
                    fontWeight = FontWeight.Bold
                )
            }
            Spacer(Modifier.height(8.dp))
            if (noModel) {
                // 没配模型时不能显示「问我任何问题」——点了必然报错。
                Text(
                    text = "还没有可用的模型，先添加一个模型服务",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    textAlign = TextAlign.Center
                )
                Spacer(Modifier.height(20.dp))
                Surface(
                    shape = RoundedCornerShape(50),
                    color = MaterialTheme.colorScheme.primary,
                    modifier = Modifier
                        .clip(RoundedCornerShape(50))
                        .clickable { onSetupModel?.invoke() }
                ) {
                    Text(
                        text = "添加模型服务",
                        style = MaterialTheme.typography.labelLarge,
                        fontWeight = FontWeight.SemiBold,
                        color = MaterialTheme.colorScheme.onPrimary,
                        modifier = Modifier.padding(horizontal = 20.dp, vertical = 10.dp)
                    )
                }
            } else {
                Text(
                    text = "问我任何问题，或从下面开始",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Spacer(Modifier.height(28.dp))
                val suggestions = if (isLocal) LOCAL_SUGGESTIONS else SUGGESTIONS
                LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    items(suggestions, key = { it }) { suggestion ->
                        Surface(
                            shape = RoundedCornerShape(50),
                            color = MaterialTheme.colorScheme.surface,
                            modifier = Modifier.clickable(enabled = enabled) { onSend(suggestion) }
                        ) {
                            Text(
                                text = suggestion,
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurface,
                                modifier = Modifier.padding(horizontal = 14.dp, vertical = 8.dp)
                            )
                        }
                    }
                }
            }
        }
    }
}

/** 录音手势状态（云端/本地聊天界面共用） */
internal enum class RecordUi { IDLE, RECORDING, WILL_CANCEL }

/** 待发送附件上传状态（选中即预上传） */
internal enum class MediaUploadState { UPLOADING, UPLOADED, FAILED }

/** 待发送附件：文件 + 类型（image/video/file）+ 预上传状态/服务端 URL，发送后清除；
 * [originSeg] 非空表示编辑消息时预填的原有图片段（确认时作为保留段回传，不再上传） */
internal data class PendingMedia(
    val file: java.io.File,
    val type: String?,
    val id: Long = System.nanoTime(),
    val uploadState: MediaUploadState = MediaUploadState.UPLOADING,
    val remoteUrl: String? = null,
    val remoteSegType: String = "",
    val remoteName: String = "",
    val remoteSize: Long = 0L,
    val originSeg: com.cjhsy.linkzone.data.model.MessageSegment? = null
)

/** 编辑消息种子：非空时底部输入栏进入编辑模式（DeepSeek 式复用发送框，不再弹对话框） */
internal data class EditSeed(
    val messageId: String,
    val resend: Boolean,
    val isSelf: Boolean,
    val text: String,
    val images: List<com.cjhsy.linkzone.data.model.MessageSegment>
)

/**
 * 工具调用确认卡（RikkaHub 式调用前确认）：
 * 写文件/改文件/shell 等操作执行前挂起生成，展示工具名+关键参数摘要+完整入参（可展开）。
 * 「批准执行」仅本次放行，「总是允许」写入权限设置后该工具不再询问，「拒绝」以 error 回告模型。
 */
@Composable
private fun ToolApprovalCard(
    request: ToolApprovalRequest,
    onApprove: () -> Unit,
    onAllowAlways: () -> Unit,
    onDeny: () -> Unit
) {
    var showFullInput by remember(request.toolCallId) { mutableStateOf(false) }
    Surface(
        color = MaterialTheme.colorScheme.surface,
        contentColor = MaterialTheme.colorScheme.onSurface,
        shape = RoundedCornerShape(12.dp),
        shadowElevation = 2.dp,
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 12.dp, vertical = 4.dp)
    ) {
        Column(
            modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(
                    imageVector = Icons.Filled.Build,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.size(16.dp)
                )
                Spacer(Modifier.width(6.dp))
                Text(
                    text = "允许执行「${request.toolName}」吗？",
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.SemiBold,
                    modifier = Modifier.weight(1f),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
            if (request.summary.isNotBlank()) {
                Text(
                    text = request.summary,
                    style = MaterialTheme.typography.bodySmall.copy(fontFamily = FontFamily.Monospace),
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = if (showFullInput) Int.MAX_VALUE else 3,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(8.dp))
                        .background(MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.4f))
                        .padding(horizontal = 8.dp, vertical = 6.dp)
                )
            }
            if (showFullInput && request.input.isNotBlank() && request.input != request.summary) {
                Text(
                    text = request.input,
                    style = MaterialTheme.typography.labelSmall.copy(fontFamily = FontFamily.Monospace),
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(max = 200.dp)
                        .verticalScroll(rememberScrollState())
                        .clip(RoundedCornerShape(8.dp))
                        .background(MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.25f))
                        .padding(horizontal = 8.dp, vertical = 6.dp)
                )
            }
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically
            ) {
                TextButton(onClick = { showFullInput = !showFullInput }) {
                    Text(
                        if (showFullInput) "收起参数" else "查看完整参数",
                        style = MaterialTheme.typography.labelMedium
                    )
                }
            }
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                OutlinedButton(
                    onClick = onDeny,
                    modifier = Modifier.weight(1f),
                    colors = ButtonDefaults.outlinedButtonColors(
                        contentColor = MaterialTheme.colorScheme.error
                    )
                ) { Text("拒绝") }
                OutlinedButton(onClick = onAllowAlways, modifier = Modifier.weight(1f)) {
                    Text("总是允许")
                }
                Button(onClick = onApprove, modifier = Modifier.weight(1f)) { Text("批准") }
            }
        }
    }
}


/**
 * ask_user_for_photo 选图卡（HITL）：
 * 模型调用 ask_user_for_photo 后生成挂起，此卡浮在输入栏上方。
 * 点击「去相册选图」启动系统 Photo Picker（无需任何权限，系统授权临时只读），
 * 选完把图拷进缓存以 file:// 回传工具；点「不提供」则取消。
 */
@Composable
private fun AskPhotoCard(
    reason: String,
    onPicked: (Uri) -> Unit,
    onCancel: () -> Unit
) {
    val photoPickerLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.PickVisualMedia()
    ) { uri ->
        if (uri != null) onPicked(uri) else onCancel()
    }

    Surface(
        color = MaterialTheme.colorScheme.surface,
        contentColor = MaterialTheme.colorScheme.onSurface,
        shape = RoundedCornerShape(12.dp),
        shadowElevation = 2.dp,
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 12.dp, vertical = 4.dp)
    ) {
        Column(
            modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(
                    imageVector = Icons.Filled.AddPhotoAlternate,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.size(16.dp)
                )
                Spacer(Modifier.width(6.dp))
                Text(
                    text = "智能体需要一张图片",
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.SemiBold,
                    modifier = Modifier.weight(1f)
                )
                TextButton(onClick = onCancel) {
                    Text("不提供", style = MaterialTheme.typography.labelMedium)
                }
            }

            Text(
                text = reason,
                style = MaterialTheme.typography.bodyMedium
            )

            Button(
                onClick = {
                    photoPickerLauncher.launch(
                        androidx.activity.result.PickVisualMediaRequest(
                            ActivityResultContracts.PickVisualMedia.ImageOnly
                        )
                    )
                },
                shape = RoundedCornerShape(12.dp),
                colors = ButtonDefaults.buttonColors(
                    containerColor = MaterialTheme.colorScheme.primary
                ),
                modifier = Modifier
                    .fillMaxWidth()
                    .height(40.dp)
            ) {
                Text("去相册选图", style = MaterialTheme.typography.labelLarge)
            }
        }
    }
}

/**
 * 底部输入栏（豆包式）：
 * - 行布局：相机 | 胶囊输入框 | 麦克风 | ⊕（或发送）
 * - 附件面板选中后加入待发送列表（缩略条浮在输入区上方），不直接发送
 * - 发送时文字 + 所有附件组合发出（文字在前，附件依次跟发）
 * - 按住说话：按下开始录音，松开发送，上滑取消；录音中显示居中浮层与计时
 */
@OptIn(androidx.compose.material3.ExperimentalMaterial3Api::class)
@Composable
internal fun ChatInputBar(
    sending: Boolean,
    enabled: Boolean,
    generating: Boolean,
    quickMessages: List<com.cjhsy.linkzone.data.model.LlmQuickMessage>,
    onStopGenerate: () -> Unit,
    replyTo: com.cjhsy.linkzone.data.model.MessageItem?,
    onCancelReply: () -> Unit,
    onSendCombined: (String, List<PendingMediaItem>) -> Unit,
    onSendLocation: (Double, Double) -> Unit,
    /** 编辑消息种子：非空时进入编辑模式（预填原文/图片，发送即确认编辑） */
    editSeed: EditSeed? = null,
    /** 编辑确认：文本 + 保留的原有图片段 + 新增附件 */
    onConfirmEdit: (String, List<com.cjhsy.linkzone.data.model.MessageSegment>, List<PendingMediaItem>) -> Unit = { _, _, _ -> },
    onCancelEdit: () -> Unit = {},
    /** 附件预上传：选中入列后立即调用，完成回调更新条目状态 */
    onUploadPending: (java.io.File, (Result<com.cjhsy.linkzone.data.model.UploadResponse>) -> Unit) -> Unit,
    /** 待办进度条：模型维护的清单（空列表时调用方应传 null） */
    /** 会话目标条（跨轮目标，空时不显示） */
    goalBar: (@Composable () -> Unit)? = null,
    todoBar: (@Composable () -> Unit)? = null,
    /** 后台任务条：工作区里正在跑的命令（没有运行中的任务时传 null） */
    jobBar: (@Composable () -> Unit)? = null,
    /** 生成中的活动条（generating 时应传，否则 null） */
    activityBar: (@Composable () -> Unit)? = null,
    /** 斜杠命令清单（本地会话传入；云端会话传空） */
    slashCommands: List<SlashCommand> = emptyList(),
    /** 执行一条斜杠命令；arg 为命令名之后的剩余文本 */
    onRunSlashCommand: (SlashCommand, String) -> Unit = { _, _ -> },
    /**
     * 外部写入的草稿（斜杠技能用）：非空时覆盖输入框并清空该标记。
     *
     * 技能需要用户补充「要对什么做事」，所以不能直接执行 ——
     * 把「使用 <技能名>：」预填进输入框，让用户接着写。
     */
    draftSeed: String? = null,
    /** 草稿已消费，调用方复位 draftSeed */
    onDraftConsumed: () -> Unit = {},
    /**
     * 「选择文字」→「引用选中」带过来的一段原文。
     *
     * 与 [draftSeed] 的区别：那是**替换**（技能草稿是全新内容），
     * 这里是**追加**——用户可能已经写了一半，引用是补充而不是覆盖。
     */
    quoteSeed: String? = null,
    /** 片段已插入，调用方复位 quoteSeed */
    onQuoteConsumed: () -> Unit = {},
) {
    val context = LocalContext.current
    var input by remember { mutableStateOf("") }
    val focusRequester = remember { FocusRequester() }

    // 外部草稿（斜杠技能）写入输入框并聚焦，用户接着补需求
    LaunchedEffect(draftSeed) {
        if (!draftSeed.isNullOrBlank()) {
            input = draftSeed
            onDraftConsumed()
            runCatching { focusRequester.requestFocus() }
        }
    }

    /*
     * 「选择文字」→「引用选中」：把片段作为引用块追加进输入框。
     *
     * # 为什么是追加而不是覆盖
     *
     * 用户可能已经写到一半再回去选一段引用。覆盖会把已写的字吞掉，
     * 而用户完全看不出为什么（引用面板一关，输入框里只剩引用）。
     *
     * # 引用块用 Markdown 的 `>` 形式
     *
     * 输入框支持 markdown，`>` 在渲染后是引用样式，模型也读得懂
     * 「这是引用而非我的原话」。用「」包裹同样容易被混淆成用户
     * 自己说的话。
     *
     * # 光标位置
     *
     * 插入后请求焦点：用户下一步就是写自己的问题。不自动滚到最底部
     * 也没关系——输入框 maxLines 有限，长引用时会自己滚。
     */
    LaunchedEffect(quoteSeed) {
        val q = quoteSeed
        if (!q.isNullOrBlank()) {
            input = appendQuote(current = input, quote = q)
            onQuoteConsumed()
            runCatching { focusRequester.requestFocus() }
        }
    }
    var panelOpen by remember { mutableStateOf(false) }
    var voiceMode by remember { mutableStateOf(false) }
    val keyboardController = LocalSoftwareKeyboardController.current

    // 待发送附件列表（豆包式：选中不直接发，浮在输入区上方）
    var pendingAttachments by remember { mutableStateOf(listOf<PendingMedia>()) }

    // 编辑模式进出（DeepSeek 式复用发送框）：进入时预填原文与原图并弹键盘聚焦，
    // 退出（取消/确认后 VM 清空 editing）时还原输入区。普通发送不受影响
    var wasEditing by remember { mutableStateOf(false) }
    LaunchedEffect(editSeed?.messageId) {
        val seed = editSeed
        if (seed != null) {
            wasEditing = true
            input = seed.text
            pendingAttachments = seed.images.map { seg ->
                PendingMedia(
                    file = java.io.File(""),
                    type = seg.type,
                    uploadState = MediaUploadState.UPLOADED,
                    remoteUrl = seg.mediaUrl,
                    remoteSegType = seg.type,
                    remoteName = seg.get("name"),
                    originSeg = seg
                )
            }
            panelOpen = false
            voiceMode = false
            runCatching {
                focusRequester.requestFocus()
                keyboardController?.show()
            }
        } else if (wasEditing) {
            wasEditing = false
            input = ""
            pendingAttachments = emptyList()
        }
    }

    /**
     * 附件选中即预上传（DeepSeek/豆包式）：先入列显示上传动画，
     * 后台上传完成后回填服务端 URL / 标记失败，发送时直接引用免二次上传。
     */
    fun addAttachment(file: java.io.File, type: String?) {
        val item = PendingMedia(file = file, type = type)
        pendingAttachments = pendingAttachments + item
        onUploadPending(file) { result ->
            pendingAttachments = pendingAttachments.map { pm ->
                if (pm.id != item.id) pm
                else result.fold(
                    onSuccess = { up ->
                        pm.copy(
                            uploadState = MediaUploadState.UPLOADED,
                            remoteUrl = up.url,
                            remoteSegType = up.segType,
                            remoteName = up.name,
                            remoteSize = up.size
                        )
                    },
                    onFailure = { pm.copy(uploadState = MediaUploadState.FAILED) }
                )
            }
        }
    }

    val recorder = remember { VoiceRecorder(context.applicationContext) }
    var recordState by remember { mutableStateOf(RecordUi.IDLE) }
    var recordStartMs by remember { mutableLongStateOf(0L) }
    var elapsedMs by remember { mutableLongStateOf(0L) }

    // 录音计时（100ms 刷新）
    LaunchedEffect(recordState) {
        if (recordState != RecordUi.IDLE) {
            while (true) {
                elapsedMs = SystemClock.elapsedRealtime() - recordStartMs
                delay(100)
            }
        }
    }

    // 离开页面时确保释放录音器
    DisposableEffect(Unit) {
        onDispose { recorder.cancel() }
    }

    val recordPermissionLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { _ ->
        // 授权结果不自动开录（手指交互已结束），用户再次按住即可
    }

    fun hasRecordPermission(): Boolean =
        ContextCompat.checkSelfPermission(context, Manifest.permission.RECORD_AUDIO) ==
            PackageManager.PERMISSION_GRANTED

    val density = LocalDensity.current
    val cancelThresholdPx = with(density) { 90.dp.toPx() }

    // 快捷拍照 launcher（输入行左侧相机按钮）
    var pendingCapture = remember { arrayOf<java.io.File?>(null) }
    val quickCameraLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.TakePicture()
    ) { success ->
        val file = pendingCapture[0]
        pendingCapture[0] = null
        if (success && file != null && file.exists() && file.length() > 0) {
            addAttachment(file, "image")
        } else {
            file?.delete()
        }
    }

    /** 组合发送：文字 + 附件合并为单条消息 */
    fun doSend() {
        val text = input.trim()
        // 斜杠命令：整段就是 `/name` 或 `/name arg` 时执行命令而不是发消息。
        // 放在最前面 —— 命令不该被当成聊天内容发给模型。
        if (slashCommands.isNotEmpty() && text.startsWith("/")) {
            parseSlashInput(text)?.let { si ->
                resolveSlashCommand(slashCommands, si.token)?.let { cmd ->
                    input = ""
                    onRunSlashCommand(cmd, si.arg)
                    return
                }
            }
        }
        // 预上传未完成/失败时不允许发送（DeepSeek/豆包同款约束）
        if (pendingAttachments.any { it.uploadState == MediaUploadState.UPLOADING }) {
            Toast.makeText(context, "附件上传中，请稍候", Toast.LENGTH_SHORT).show()
            return
        }
        if (pendingAttachments.any { it.uploadState == MediaUploadState.FAILED }) {
            Toast.makeText(context, "附件上传失败，请移除后重试", Toast.LENGTH_SHORT).show()
            return
        }
        // 编辑模式：原有图片段（originSeg）回传为保留项，其余附件为新增
        if (editSeed != null) {
            val kept = pendingAttachments.mapNotNull { it.originSeg }
            val added = pendingAttachments.filter { it.originSeg == null }.map {
                PendingMediaItem(
                    file = it.file, type = it.type,
                    remoteUrl = it.remoteUrl, remoteSegType = it.remoteSegType,
                    remoteName = it.remoteName, remoteSize = it.remoteSize
                )
            }
            onConfirmEdit(text, kept, added)
            input = ""
            pendingAttachments = emptyList()
            panelOpen = false
            return
        }
        val items = pendingAttachments.map {
            PendingMediaItem(
                file = it.file, type = it.type,
                remoteUrl = it.remoteUrl, remoteSegType = it.remoteSegType,
                remoteName = it.remoteName, remoteSize = it.remoteSize
            )
        }
        onSendCombined(text, items)
        input = ""
        pendingAttachments = emptyList()
        panelOpen = false
    }

    // 悬浮式输入区（豆包式）：无通栏底色，各层悬浮在页面背景之上
    Column(
        Modifier
            .fillMaxWidth()
            .padding(horizontal = 12.dp)
            .padding(top = 4.dp, bottom = 10.dp)
    ) {
        // 回复引用预览条（悬浮小卡，展开/收起动画）
        AnimatedVisibility(
            visible = replyTo != null,
            enter = expandVertically(tween(200)) + fadeIn(tween(200)),
            exit = shrinkVertically(tween(200)) + fadeOut(tween(200))
        ) {
            replyTo?.let { ReplyPreviewBar(it, onCancelReply) }
        }

        // 编辑消息横幅（DeepSeek 式：编辑态浮在输入区上方，X 取消）
        AnimatedVisibility(
            visible = editSeed != null,
            enter = expandVertically(tween(200)) + fadeIn(tween(200)),
            exit = shrinkVertically(tween(200)) + fadeOut(tween(200))
        ) {
            editSeed?.let { EditPreviewBar(it, onCancelEdit) }
        }

        // 待发送附件预览条（悬浮缩略卡 + X 移除）
        AnimatedVisibility(
            visible = pendingAttachments.isNotEmpty(),
            enter = expandVertically(tween(200)) + fadeIn(tween(200)),
            exit = shrinkVertically(tween(180)) + fadeOut(tween(180))
        ) {
            PendingMediaStrip(
                items = pendingAttachments,
                onRemove = { item ->
                    pendingAttachments = pendingAttachments.filter { it.id != item.id }
                    item.file.delete()
                    }
                )
            }

            // 快捷指令条（智能体关联，点击填入输入框）
            AnimatedVisibility(
                visible = quickMessages.isNotEmpty(),
                enter = expandVertically(tween(200)) + fadeIn(tween(200)),
                exit = shrinkVertically(tween(180)) + fadeOut(tween(180))
            ) {
                var showAllQuick by remember { mutableStateOf(false) }
                val fillQuick: (com.cjhsy.linkzone.data.model.LlmQuickMessage) -> Unit = { quick ->
                    input = if (input.isBlank()) quick.content else input + quick.content
                }
                LazyRow(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier.padding(vertical = 6.dp)
                ) {
                    // 横条只露出前 2 条，其余全部收进面板（云端插件命令可能很多）
                    items(quickMessages.take(2), key = { it.id }) { quick ->
                        Surface(
                            shape = RoundedCornerShape(50),
                            color = MaterialTheme.colorScheme.surface,
                            tonalElevation = 2.dp,
                            shadowElevation = 6.dp,
                            border = BorderStroke(0.6.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f)),
                            modifier = Modifier.clickable { fillQuick(quick) }
                        ) {
                            Row(
                                modifier = Modifier.padding(horizontal = 14.dp, vertical = 8.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(6.dp)
                            ) {
                                Icon(
                                    imageVector = Icons.Filled.Bolt,
                                    contentDescription = null,
                                    tint = MaterialTheme.colorScheme.primary,
                                    modifier = Modifier.size(14.dp)
                                )
                                Text(
                                    quick.title,
                                    style = MaterialTheme.typography.labelLarge,
                                    maxLines = 1
                                )
                            }
                        }
                    }
                    // 指令较多时提供全量面板入口，避免无限横向翻找
                    if (quickMessages.size > 2) {
                        item(key = "__quick_all__") {
                            Surface(
                                shape = RoundedCornerShape(50),
                                color = MaterialTheme.colorScheme.surface,
                                tonalElevation = 2.dp,
                                shadowElevation = 6.dp,
                                border = BorderStroke(0.6.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f)),
                                modifier = Modifier.clickable { showAllQuick = true }
                            ) {
                                Row(
                                    modifier = Modifier.padding(horizontal = 14.dp, vertical = 8.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                                ) {
                                    Icon(
                                        imageVector = Icons.Filled.MoreHoriz,
                                        contentDescription = null,
                                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                        modifier = Modifier.size(14.dp)
                                    )
                                    Text(
                                        "全部 ${quickMessages.size}",
                                        style = MaterialTheme.typography.labelLarge,
                                        maxLines = 1,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }
                            }
                        }
                    }
                }

                // 全量快捷指令面板：双列网格，适合存放大量插件命令
                if (showAllQuick) {
                    ModalBottomSheet(onDismissRequest = { showAllQuick = false }) {
                        Text(
                            "快捷指令",
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.SemiBold,
                            modifier = Modifier.padding(horizontal = 20.dp)
                        )
                        Spacer(Modifier.height(10.dp))
                        LazyVerticalGrid(
                            columns = GridCells.Fixed(2),
                            horizontalArrangement = Arrangement.spacedBy(10.dp),
                            verticalArrangement = Arrangement.spacedBy(10.dp),
                            contentPadding = PaddingValues(start = 20.dp, end = 20.dp, bottom = 28.dp)
                        ) {
                            items(quickMessages.size, key = { quickMessages[it].id }) { i ->
                                val quick = quickMessages[i]
                                Surface(
                                    shape = RoundedCornerShape(16.dp),
                                    color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.45f),
                                    modifier = Modifier.clickable {
                                        fillQuick(quick)
                                        showAllQuick = false
                                    }
                                ) {
                                    Column(Modifier.padding(horizontal = 14.dp, vertical = 12.dp)) {
                                        Row(verticalAlignment = Alignment.CenterVertically) {
                                            Icon(
                                                imageVector = Icons.Filled.Bolt,
                                                contentDescription = null,
                                                tint = MaterialTheme.colorScheme.primary,
                                                modifier = Modifier.size(13.dp)
                                            )
                                            Spacer(Modifier.width(4.dp))
                                            Text(
                                                quick.title,
                                                style = MaterialTheme.typography.labelLarge,
                                                maxLines = 1,
                                                overflow = TextOverflow.Ellipsis
                                            )
                                        }
                                        Spacer(Modifier.height(3.dp))
                                        Text(
                                            quick.content,
                                            style = MaterialTheme.typography.bodySmall,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                                            maxLines = 2,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
            }

            // 斜杠命令面板：在输入胶囊上方（与微信、Slack 的习惯一致，
            // 面板紧贴它服务的输入框）。
            // 斜杠命令面板：输入以 / 开头时出现。
            // 放在输入胶囊上方（Slack / 微信的习惯：面板紧贴它服务的输入框）。
            val slashInput = if (slashCommands.isNotEmpty()) parseSlashInput(input) else null
            if (slashInput != null) {
                val matched = filterSlashCommands(slashCommands, slashInput.token)
                // 参数已经开始输入、且命令名已经完全匹配时不显示面板：
                // 用户此时在填参数，面板只会挡住输入框。
                val exact = resolveSlashCommand(slashCommands, slashInput.token)
                val shouldShow = when {
                    matched.isEmpty() -> false
                    slashInput.hasArg && exact != null -> false
                    else -> true
                }
                if (shouldShow) {
                    SlashCommandPanel(
                        commands = matched,
                        onPick = { cmd ->
                            input = "/${cmd.name} "
                            if (cmd.hint == null) {
                                // 无需参数：直接执行并清空输入
                                input = ""
                                onRunSlashCommand(cmd, "")
                            }
                        },
                    )
                }
            }

            /*
             * ---------- 停靠区：输入胶囊上方的四条 ----------
             *
             * 顺序对齐 dsh-go 的 composer 列（ui/chat/dock/chat_dock.dart）：
             *
             *     待办  →  目标  →  生成活动  →  输入条
             *     └ 长期意图 ─┘    └ 此刻 ─┘
             *
             * 越靠下越「即时」：活动条紧贴输入条，因为它在描述「你按下
             * 发送之后发生了什么」；待办在最上，因为它在描述「整件事
             * 还剩多少」。目标夹在中间——它比待办更长命，但比活动条安静。
             *
             * 后台任务单独排在**最上**：它跨轮次存活，用户可能在闲聊时
             * 它还在跑，所以不能被任何一个「当前这一轮」的条挤下去。
             *
             * # 为什么外面要套 DockDeck
             *
             * 上一版每根条自己画底色 + 圆角 + 描边，结果是几个互不相接
             * 的「气泡」。dsh-go 的两根条在同一个 BackdropGroup 里共用
             * 一份背景，间距处露出的还是同一层玻璃 —— 读起来是一块面板
             * 分两行。这里用 DockDeck 承担那层共用底板，四条本身不画底。
             *
             * # 为什么每条都套 DockSlot
             *
             * 直接 if 会让条「瞬间出现/消失」，上方聊天列表随之跳一下。
             * DockSlot 把出现/收回做成高度 + 透明度的同步动画。
             */
            DockDeck(
                visible = jobBar != null || todoBar != null || goalBar != null || activityBar != null,
            ) {
                Column {
                    DockSlot(content = jobBar)
                    DockSlot(content = todoBar)
                    DockSlot(content = goalBar)
                    DockSlot(content = activityBar)
                }
            }

            // ---------- 悬浮输入胶囊：相机 | 输入/语音 | 麦克风 | ⊕/发送 ----------
            val pillShape = RoundedCornerShape(28.dp)
            val pillBg = MaterialTheme.colorScheme.surface
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .shadow(
                        elevation = 16.dp,
                        shape = pillShape,
                        ambientColor = Color.Black.copy(alpha = if (isSystemInDarkTheme()) 0.40f else 0.14f),
                        spotColor = Color.Black.copy(alpha = if (isSystemInDarkTheme()) 0.40f else 0.14f)
                    )
                    .clip(pillShape)
                    .background(pillBg)
                    .border(0.6.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f), pillShape)
                    /*
                     * 内边距对齐停靠条的 DockMetrics.edge（8）：四条条的
                     * 左端图标格与胶囊内的相机键落在同一条竖线上，
                     * 整个底部才像「一列」而不是四个独立的框。
                     */
                    .padding(start = DockMetrics.edge, end = DockMetrics.edge, top = 4.dp, bottom = 4.dp),
                verticalAlignment = Alignment.Bottom
            ) {
                // 快捷相机（胶囊内左侧，豆包式）
                // 所有图标统一 44dp 底座 + bottom 2dp：单行输入时与文字中心线齐平
                IconButton(
                    onClick = {
                        val photo = java.io.File(
                            context.cacheDir,
                            "photo_${System.currentTimeMillis()}.jpg"
                        )
                        pendingCapture[0] = photo
                        val uri = FileProvider.getUriForFile(
                            context, "${context.packageName}.fileprovider", photo
                        )
                        quickCameraLauncher.launch(uri)
                    },
                    enabled = enabled && !sending,
                    modifier = Modifier.size(DockInputMetrics.key)
                ) {
                    Icon(
                        imageVector = Icons.Filled.CameraAlt,
                        contentDescription = "拍照",
                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.size(22.dp)
                    )
                }

                // 输入区（胶囊中段，无独立底色）
                Box(
                    modifier = Modifier
                        .weight(1f)
                        .heightIn(min = 48.dp),
                    contentAlignment = Alignment.CenterStart
                ) {
                    if (voiceMode) {
                        // ---------- 按住说话 ----------
                        val active = recordState != RecordUi.IDLE
                        val holdBg by animateColorAsState(
                            targetValue = if (active) MaterialTheme.colorScheme.primary.copy(alpha = 0.16f)
                            else Color.Transparent,
                            animationSpec = tween(150),
                            label = "holdBg"
                        )
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .heightIn(min = 48.dp)
                                .background(holdBg)
                                .pointerInput(enabled, sending) {
                                    if (!enabled || sending) return@pointerInput
                                    awaitEachGesture {
                                        val down = awaitFirstDown(requireUnconsumed = false)
                                        if (!hasRecordPermission()) {
                                            recordPermissionLauncher.launch(
                                                Manifest.permission.RECORD_AUDIO
                                            )
                                            return@awaitEachGesture
                                        }
                                        if (!recorder.start()) return@awaitEachGesture
                                        recordStartMs = SystemClock.elapsedRealtime()
                                        elapsedMs = 0L
                                        recordState = RecordUi.RECORDING

                                        var cancelArmed = false
                                        while (true) {
                                            val event = awaitPointerEvent()
                                            val change = event.changes.first()
                                            val dy = change.position.y - down.position.y
                                            val shouldCancel = dy < -cancelThresholdPx
                                            if (shouldCancel != cancelArmed) {
                                                cancelArmed = shouldCancel
                                                recordState = if (cancelArmed) RecordUi.WILL_CANCEL
                                                else RecordUi.RECORDING
                                            }
                                            if (!change.pressed) {
                                                if (cancelArmed) {
                                                    recorder.cancel()
                                                } else {
                                                    when (val r = recorder.finish()) {
                                                        null -> Toast.makeText(
                                                            context, "说话时间太短", Toast.LENGTH_SHORT
                                                        ).show()
                                                        else -> onSendCombined("", listOf(PendingMediaItem(r.file, "voice")))
                                                    }
                                                }
                                                recordState = RecordUi.IDLE
                                                break
                                            }
                                        }
                                    }
                                },
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.Center
                        ) {
                            Icon(
                                imageVector = Icons.Filled.Mic,
                                contentDescription = null,
                                tint = if (active) MaterialTheme.colorScheme.primary
                                else MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.size(20.dp)
                            )
                            Spacer(Modifier.width(6.dp))
                            Text(
                                text = when (recordState) {
                                    RecordUi.RECORDING -> "松开发送 · 上滑取消"
                                    RecordUi.WILL_CANCEL -> "松开手指，取消发送"
                                    RecordUi.IDLE -> "按住 说话"
                                },
                                style = MaterialTheme.typography.bodyMedium,
                                color = if (recordState == RecordUi.WILL_CANCEL)
                                    MaterialTheme.colorScheme.error
                                else MaterialTheme.colorScheme.onSurface
                            )
                        }
                    } else {
                        // ---------- 文字输入 ----------
                        // BasicTextField + 自定义装饰盒：与语音条同高（min 48dp、垂直居中），
                        // M3 TextField 内置 56dp 最小高度会导致文/语切换时胶囊高度跳动
                        BasicTextField(
                            value = input,
                            onValueChange = { input = it },
                            modifier = Modifier
                                .fillMaxWidth()
                                .focusRequester(focusRequester),
                            enabled = enabled,
                            maxLines = 4,
                            textStyle = MaterialTheme.typography.bodyMedium
                                .copy(color = MaterialTheme.colorScheme.onSurface),
                            cursorBrush = SolidColor(MaterialTheme.colorScheme.primary),
                            decorationBox = { inner ->
                                Box(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .heightIn(min = 48.dp)
                                        .padding(horizontal = 4.dp),
                                    contentAlignment = Alignment.CenterStart
                                ) {
                                    if (input.isEmpty()) {
                                        Text(
                                            text = if (pendingAttachments.isNotEmpty()) "输入问题或直接发送"
                                            else "发消息…",
                                            style = MaterialTheme.typography.bodyMedium,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.6f)
                                        )
                                    }
                                    inner()
                                }
                            }
                        )
                    }
                }

                Spacer(Modifier.width(4.dp))

                // ⊕ 功能面板开关（与相机同规格：44dp + bottom 2dp；面板展开时变为 X）
                IconButton(
                    onClick = { panelOpen = !panelOpen },
                    enabled = enabled && !sending,
                    modifier = Modifier.size(DockInputMetrics.key)
                ) {
                    Icon(
                        imageVector = if (panelOpen) Icons.Filled.Close
                        else Icons.Filled.Add,
                        contentDescription = if (panelOpen) "收起面板" else "功能",
                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.size(22.dp)
                    )
                }

                Spacer(Modifier.width(2.dp))

                // 最右按钮（微信式）：无内容→麦克风切语音；有内容→发送↑；生成中→■停止；
                // 语音模式下变为键盘图标切回文字输入
                //
                // 生成中若有内容，按钮变回「发送」：此时发送 = 插话（steering），
                // 引擎会在下一步把这句话带上。没有它，「说一半发现方向错了」只能
                // 先停止再重发，前面跑完的工具全白费。
                val canSend = (input.isNotBlank() || pendingAttachments.isNotEmpty()) && !sending
                val sendingNow = generating && canSend
                val showStop = generating && !canSend
                val sendBg by animateColorAsState(
                    targetValue = if (canSend || showStop) MaterialTheme.colorScheme.primary
                    else Color.Transparent,
                    animationSpec = tween(180),
                    label = "sendBg"
                )
                val sendTint by animateColorAsState(
                    targetValue = if (canSend || showStop) Color.White
                    else MaterialTheme.colorScheme.onSurfaceVariant,
                    animationSpec = tween(180),
                    label = "sendTint"
                )
                Box(
                    modifier = Modifier
                        .size(DockInputMetrics.key)
                        .clip(CircleShape)
                        .background(sendBg)
                        .clickable(enabled = !sending) {
                            when {
                                showStop -> onStopGenerate()
                                canSend -> doSend()
                                else -> voiceMode = !voiceMode
                            }
                        },
                    contentAlignment = Alignment.Center
                ) {
                    // 麦克风/↑/■ 状态切换：缩放 + 淡入淡出过渡，避免生硬跳变
                    val sendState = when {
                        showStop -> "stop"
                        sending -> "sending"
                        canSend -> "send"
                        voiceMode -> "keyboard"
                        else -> "mic"
                    }
                    AnimatedContent(
                        targetState = sendState,
                        transitionSpec = {
                            (fadeIn(tween(150)) + scaleIn(tween(150), initialScale = 0.6f))
                                .togetherWith(fadeOut(tween(120)) + scaleOut(tween(120), targetScale = 0.6f))
                        },
                        label = "sendBtn"
                    ) { st ->
                        when (st) {
                            // 生成中：停止按钮（方形停符）
                            "stop" -> Box(
                                modifier = Modifier
                                    .size(12.dp)
                                    .clip(RoundedCornerShape(2.dp))
                                    .background(Color.White)
                            )
                            "sending" -> CircularProgressIndicator(
                                modifier = Modifier.size(16.dp),
                                strokeWidth = 2.dp,
                                color = Color.White
                            )
                            else -> Icon(
                                imageVector = when (st) {
                                    "send" -> Icons.Filled.ArrowUpward
                                    "keyboard" -> Icons.Filled.Keyboard
                                    else -> Icons.Filled.Mic
                                },
                                contentDescription = when (st) {
                                    "send" -> "发送"
                                    "keyboard" -> "键盘"
                                    else -> "语音"
                                },
                                tint = sendTint,
                                modifier = Modifier.size(20.dp)
                            )
                        }
                    }
                }
            }

            // 功能面板（拍照/相册/录像/位置/文件）：展开在输入胶囊**下方**，贴屏幕底边
            AnimatedVisibility(
                visible = panelOpen,
                enter = expandVertically(tween(220)) + fadeIn(tween(220)),
                exit = shrinkVertically(tween(180)) + fadeOut(tween(180))
            ) {
                Surface(
                    shape = RoundedCornerShape(24.dp),
                    color = MaterialTheme.colorScheme.surface,
                    tonalElevation = 2.dp,
                    shadowElevation = 10.dp,
                    border = BorderStroke(0.6.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.6f)),
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(vertical = 6.dp)
                ) {
                    AttachPanel(
                        enabled = enabled && !sending,
                        onSendMedia = { file, forcedType ->
                            addAttachment(file, forcedType)
                        },
                        onSendLocation = onSendLocation
                    )
                }
            }
        }

    // 录音中浮层（Window 级 Popup，居中卡片 + 半透明遮罩）
    if (recordState != RecordUi.IDLE) {
        RecordingOverlay(state = recordState, elapsedMs = elapsedMs)
    }
}

/** 按扩展名判定是否图片文件（相册/文件多选时段类型可能缺失） */
private fun java.io.File.hasImageExt(): Boolean {
    val n = name.lowercase()
    return n.endsWith(".jpg") || n.endsWith(".jpeg") || n.endsWith(".png") ||
        n.endsWith(".webp") || n.endsWith(".gif") || n.endsWith(".bmp") ||
        n.endsWith(".heic") || n.endsWith(".heif") || n.endsWith(".avif")
}

/** 待发送附件预览条：图片/视频/文件缩略卡 + X 移除 + 上传动画（豆包式） */
@OptIn(androidx.compose.foundation.ExperimentalFoundationApi::class)
@Composable
internal fun PendingMediaStrip(
    items: List<PendingMedia>,
    onRemove: (PendingMedia) -> Unit,
    modifier: Modifier = Modifier
) {
    // 图片点击全屏预览（本地 file:// 直接可开；编辑预填的远端图走 resolveMedia）
    var preview by remember { mutableStateOf<PendingMedia?>(null) }
    preview?.let { item ->
        if (item.originSeg != null) {
            ZoomableImageDialog(
                rawUrl = item.remoteUrl.orEmpty(),
                baseUrl = BASE_URL.trimEnd('/'),
                onDismiss = { preview = null }
            )
        } else {
            ZoomableImageDialog(
                rawUrl = "file://" + item.file.absolutePath,
                baseUrl = "",
                onDismiss = { preview = null }
            )
        }
    }

    LazyRow(
        modifier = modifier
            .fillMaxWidth()
            .padding(start = 12.dp, top = 8.dp, end = 12.dp),
        horizontalArrangement = Arrangement.spacedBy(10.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        items(items, key = { it.id }) { item ->
            Box(
                modifier = Modifier
            ) {
                // 缩略卡
                Box(
                    modifier = Modifier
                        .size(width = 68.dp, height = 68.dp)
                        .clip(RoundedCornerShape(14.dp))
                        .background(MaterialTheme.colorScheme.surfaceVariant)
                ) {
                    // 相册多选时 onSendMedia 的 type 为 null：结合上传结果/扩展名判定，
                    // 否则图片会落进文件卡片分支（只显示文档图标 + 文件名，不显示缩略图）
                    val mediaKind = when {
                        item.type == "image" || item.remoteSegType == "image" -> "image"
                        item.type == "video" || item.remoteSegType == "video" -> "video"
                        item.type == null && item.remoteSegType.isBlank() && item.file.hasImageExt() -> "image"
                        else -> item.type ?: "file"
                    }
                    when (mediaKind) {
                        "image" -> {
                            AsyncImage(
                                // 编辑预填项无本地文件，按远端地址渲染；其余用本地文件
                                model = if (item.originSeg != null)
                                    resolveMedia(item.remoteUrl.orEmpty(), BASE_URL.trimEnd('/'))
                                else item.file,
                                contentDescription = null,
                                contentScale = ContentScale.Crop,
                                modifier = Modifier
                                    .fillMaxSize()
                                    .clickable { preview = item }
                            )
                        }
                        "video" -> {
                            // 视频缩略帧（深色底 + 摄像机图标 + 文件名）
                            Box(
                                modifier = Modifier
                                    .fillMaxSize()
                                    .background(Color(0xFF0B1120)),
                                contentAlignment = Alignment.Center
                            ) {
                                Icon(
                                    imageVector = Icons.Filled.Videocam,
                                    contentDescription = null,
                                    tint = Color.White.copy(alpha = 0.9f),
                                    modifier = Modifier.size(26.dp)
                                )
                            }
                            Text(
                                text = item.file.name,
                                style = MaterialTheme.typography.labelSmall,
                                color = Color.White.copy(alpha = 0.85f),
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier
                                    .align(Alignment.BottomCenter)
                                    .fillMaxWidth()
                                    .background(Color.Black.copy(alpha = 0.45f))
                                    .padding(horizontal = 6.dp, vertical = 3.dp)
                            )
                        }
                        else -> {
                            // 文件：图标 + 文件名两行
                            Column(
                                modifier = Modifier
                                    .fillMaxSize()
                                    .padding(8.dp),
                                horizontalAlignment = Alignment.CenterHorizontally,
                                verticalArrangement = Arrangement.Center
                            ) {
                                Icon(
                                    imageVector = Icons.Filled.InsertDriveFile,
                                    contentDescription = null,
                                    tint = MaterialTheme.colorScheme.primary,
                                    modifier = Modifier.size(28.dp)
                                )
                                Spacer(Modifier.height(2.dp))
                                Text(
                                    text = item.file.name,
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                    modifier = Modifier.fillMaxWidth()
                                )
                            }
                        }
                    }
                    // 上传中：半透明遮罩 + 进度圈；失败：遮罩 + 红色错误角标
                    when (item.uploadState) {
                        MediaUploadState.UPLOADING -> Box(
                            modifier = Modifier
                                .fillMaxSize()
                                .background(Color.Black.copy(alpha = 0.35f)),
                            contentAlignment = Alignment.Center
                        ) {
                            CircularProgressIndicator(
                                color = Color.White,
                                strokeWidth = 2.dp,
                                modifier = Modifier.size(24.dp)
                            )
                        }
                        MediaUploadState.FAILED -> Box(
                            modifier = Modifier
                                .fillMaxSize()
                                .background(Color.Black.copy(alpha = 0.45f)),
                            contentAlignment = Alignment.Center
                        ) {
                            Icon(
                                imageVector = Icons.Filled.ErrorOutline,
                                contentDescription = "上传失败",
                                tint = MaterialTheme.colorScheme.error,
                                modifier = Modifier.size(24.dp)
                            )
                        }
                        MediaUploadState.UPLOADED -> Unit
                    }
                }
                // 右上角 X 移除
                Box(
                    modifier = Modifier
                        .align(Alignment.TopEnd)
                        .offset(x = 6.dp, y = (-6).dp)
                        .size(22.dp)
                        .clip(CircleShape)
                        .background(MaterialTheme.colorScheme.surface)
                        .border(0.8.dp, MaterialTheme.colorScheme.outlineVariant, CircleShape)
                        .clickable { onRemove(item) },
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        imageVector = Icons.Filled.Close,
                        contentDescription = "移除",
                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.size(12.dp)
                    )
                }
            }
        }
    }
}

/** 录音浮层：计时 + 麦克风（取消态变红 + 抖动/缩放提示） */
@Composable
internal fun RecordingOverlay(state: RecordUi, elapsedMs: Long) {
    val willCancel = state == RecordUi.WILL_CANCEL
    val transition = rememberInfiniteTransition(label = "rec")
    val pulse by transition.animateFloat(
        initialValue = 1f,
        targetValue = if (willCancel) 1f else 0.82f,
        animationSpec = infiniteRepeatable(
            animation = tween(700),
            repeatMode = RepeatMode.Reverse
        ),
        label = "recPulse"
    )
    Popup(
        alignment = Alignment.Center,
        properties = PopupProperties(
            focusable = false,
            dismissOnBackPress = false,
            dismissOnClickOutside = false
        )
    ) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(Color.Black.copy(alpha = 0.35f)),
            contentAlignment = Alignment.Center
        ) {
            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                Box(
                    modifier = Modifier
                        .size(108.dp)
                        .clip(CircleShape)
                        .background(Color.Black.copy(alpha = 0.65f)),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        imageVector = if (willCancel) Icons.Filled.Delete else Icons.Filled.Mic,
                        contentDescription = null,
                        tint = if (willCancel) MaterialTheme.colorScheme.error else Color.White,
                        modifier = Modifier
                            .size(46.dp)
                            .scale(pulse)
                    )
                }
                Spacer(Modifier.height(16.dp))
                val totalSec = elapsedMs / 1000
                Text(
                    text = "%d:%02d".format(totalSec / 60, totalSec % 60),
                    color = Color.White,
                    style = MaterialTheme.typography.titleMedium
                )
                Spacer(Modifier.height(8.dp))
                Text(
                    text = if (willCancel) "松开手指，取消发送" else "松开发送 · 上滑取消",
                    color = if (willCancel) MaterialTheme.colorScheme.error else Color.White,
                    style = MaterialTheme.typography.bodyMedium
                )
            }
        }
    }
}

/** 编辑消息横幅（DeepSeek 式）：竖条 + 标题/原文摘要 + 关闭按钮，浮在输入区上方 */
@Composable
private fun EditPreviewBar(seed: EditSeed, onCancel: () -> Unit) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 12.dp, vertical = 6.dp)
            .clip(RoundedCornerShape(10.dp))
            .background(MaterialTheme.colorScheme.surfaceVariant)
            .padding(horizontal = 10.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Box(
            modifier = Modifier
                .width(3.dp)
                .height(28.dp)
                .background(MaterialTheme.colorScheme.primary)
        )
        Spacer(Modifier.width(8.dp))
        Column(Modifier.weight(1f)) {
            Text(
                text = when {
                    seed.resend -> "编辑并重发"
                    seed.isSelf -> "编辑消息"
                    else -> "编辑回答"
                },
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.primary
            )
            Text(
                text = seed.text.ifBlank { "[图片]" },
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1, overflow = TextOverflow.Ellipsis
            )
        }
        Icon(
            imageVector = Icons.Filled.Close,
            contentDescription = "取消编辑",
            tint = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier
                .size(20.dp)
                .clickable(onClick = onCancel)
        )
    }
}

/** 回复引用预览条：竖线 + 回复对象 + 内容摘要 + 取消 */
@Composable
internal fun ReplyPreviewBar(
    message: com.cjhsy.linkzone.data.model.MessageItem,
    onCancel: () -> Unit
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 12.dp, vertical = 6.dp)
            .clip(RoundedCornerShape(10.dp))
            .background(MaterialTheme.colorScheme.surfaceVariant)
            .padding(horizontal = 10.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Box(
            modifier = Modifier
                .width(3.dp)
                .height(28.dp)
                .background(MaterialTheme.colorScheme.primary)
        )
        Spacer(Modifier.width(8.dp))
        Column(Modifier.weight(1f)) {
            Text(
                text = "回复 ${message.senderName.ifBlank { "消息" }}",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.primary
            )
            Text(
                text = message.displayText,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1, overflow = TextOverflow.Ellipsis
            )
        }
        Icon(
            imageVector = Icons.Filled.Close,
            contentDescription = "取消回复",
            tint = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier
                .size(20.dp)
                .clickable(onClick = onCancel)
        )
    }
}

/**
 * 消息首次进入组合时上浮 16dp + 淡入。
 * 低回弹弹簧曲线（dampingRatio 0.86）：末端轻微过冲，比线性缓动更自然跟手。
 * 以消息 id 为 key 的条目 remember 状态在其存活期内只播放一次；
 * 撤回/删除由 LazyColumn 的 animateItemPlacement 负责平滑移动。
 */
@Composable
internal fun Modifier.messageEnter(): Modifier {
    // rememberSaveable：LazyColumn 条目滚出视口回收后再次进入时，
    // 已播过的动画不重复播放（普通 remember 会随回收丢失状态）
    var shown by rememberSaveable { mutableStateOf(false) }
    LaunchedEffect(Unit) { shown = true }
    val progress by animateFloatAsState(
        targetValue = if (shown) 1f else 0f,
        animationSpec = spring(
            dampingRatio = 0.86f,
            stiffness = Spring.StiffnessMediumLow
        ),
        label = "messageEnter"
    )
    val offsetPx = with(LocalDensity.current) { 16.dp.toPx() }
    return this.graphicsLayer {
        alpha = progress
        translationY = (1f - progress) * offsetPx
    }
}

// ============ 编辑重发 / 多模型重答 / 会话内搜索 ============

/** 多模型重答：选择一个模型重新生成回复 */
@Composable
internal fun ModelPickerDialog(
    models: List<ChatModelOption>,
    onPick: (String) -> Unit,
    onDismiss: () -> Unit
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("换模型重答") },
        text = {
            if (models.isEmpty()) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.Center
                ) {
                    CircularProgressIndicator(modifier = Modifier.size(24.dp), strokeWidth = 2.dp)
                }
            } else {
                LazyColumn(
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(max = 360.dp),
                    verticalArrangement = Arrangement.spacedBy(2.dp)
                ) {
                    items(models, key = { it.ref }) { option ->
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(10.dp))
                                .clickable { onPick(option.ref) }
                                .padding(horizontal = 10.dp, vertical = 10.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            AutoAIIcon(name = option.modelId, size = 26.dp)
                            Spacer(Modifier.width(10.dp))
                            Column(Modifier.weight(1f)) {
                                Text(
                                    text = option.label,
                                    style = MaterialTheme.typography.bodyMedium,
                                    fontWeight = FontWeight.SemiBold,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                                Text(
                                    text = option.providerName,
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                        }
                    }
                }
            }
        },
        confirmButton = {},
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("取消") }
        }
    )
}

/** 会话内搜索面板：顶部搜索框 + 结果列表（点击跳转并高亮） */
@OptIn(androidx.compose.material3.ExperimentalMaterial3Api::class)
@Composable
internal fun SearchPanel(
    state: ChatUiState,
    onQueryChange: (String) -> Unit,
    onClose: () -> Unit,
    onJump: (com.cjhsy.linkzone.data.model.MessageItem) -> Unit,
    modifier: Modifier = Modifier
) {
    Column(
        modifier = modifier
            .fillMaxWidth()
            .background(MaterialTheme.colorScheme.background)
            .padding(horizontal = 12.dp, vertical = 8.dp)
    ) {
        // 搜索框
        Surface(
            shape = RoundedCornerShape(24.dp),
            color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.55f),
            modifier = Modifier.fillMaxWidth()
        ) {
            TextField(
                value = state.searchQuery,
                onValueChange = onQueryChange,
                modifier = Modifier.fillMaxWidth(),
                placeholder = { Text("搜索本会话的聊天内容", style = MaterialTheme.typography.bodyMedium) },
                leadingIcon = { Icon(Icons.Filled.Search, contentDescription = null, modifier = Modifier.size(18.dp)) },
                trailingIcon = {
                    if (state.searchQuery.isNotEmpty()) {
                        IconButton(onClick = { onQueryChange("") }) {
                            Icon(Icons.Filled.Close, contentDescription = "清除", modifier = Modifier.size(16.dp))
                        }
                    }
                },
                singleLine = true,
                colors = TextFieldDefaults.colors(
                    focusedContainerColor = Color.Transparent,
                    unfocusedContainerColor = Color.Transparent,
                    disabledContainerColor = Color.Transparent,
                    focusedIndicatorColor = Color.Transparent,
                    unfocusedIndicatorColor = Color.Transparent,
                    disabledIndicatorColor = Color.Transparent
                ),
                textStyle = MaterialTheme.typography.bodyMedium
            )
        }
        Spacer(Modifier.height(6.dp))
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                text = when {
                    state.searching -> "搜索中…"
                    state.searchQuery.isBlank() -> "输入关键词，在本会话内查找"
                    state.searchResults.isEmpty() -> "没有匹配的消息"
                    else -> "${state.searchResults.size} 条结果"
                },
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.weight(1f)
            )
            TextButton(onClick = onClose) { Text("关闭") }
        }

        // 结果列表（时间正序，与对话顺序一致）
        LazyColumn(
            modifier = Modifier
                .fillMaxWidth()
                .weight(1f),
            verticalArrangement = Arrangement.spacedBy(6.dp),
            contentPadding = PaddingValues(vertical = 4.dp)
        ) {
            items(state.searchResults, key = { it.id }) { msg ->
                Surface(
                    shape = RoundedCornerShape(14.dp),
                    color = MaterialTheme.colorScheme.surface,
                    tonalElevation = 1.dp,
                    shadowElevation = 2.dp,
                    modifier = Modifier
                        .fillMaxWidth()
                        .clickable { onJump(msg) }
                ) {
                    Column(modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp)) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text(
                                text = if (msg.isSelf) "你" else msg.senderName.ifBlank { "AI" },
                                style = MaterialTheme.typography.labelSmall,
                                color = if (msg.isSelf) MaterialTheme.colorScheme.onSurfaceVariant
                                else MaterialTheme.colorScheme.primary,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.weight(1f)
                            )
                            Text(
                                text = formatMessageTime(msg.timestamp),
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.7f)
                            )
                        }
                        Spacer(Modifier.height(4.dp))
                        // 消息正文，命中词标色
                        HighlightedSnippet(
                            text = msg.displayText,
                            query = state.searchQuery,
                            style = MaterialTheme.typography.bodyMedium,
                        )
                    }
                }
            }
        }
    }
}

/**
 * 消息摘要 + 命中词标色。
 *
 * 以命中位置为中心截取一段，而不是从头显示：命中词常常在长消息的
 * 后半段，从头截断会让用户看到一段不含关键词的文字，误以为搜错了。
 */
@Composable
private fun HighlightedSnippet(
    text: String,
    query: String,
    style: TextStyle,
) {
    val term = query.trim().split(Regex("\\s+")).firstOrNull { it.isNotEmpty() } ?: ""
    val index = if (term.isBlank()) -1 else text.indexOf(term, ignoreCase = true)
    if (index < 0) {
        Text(text = text, style = style, maxLines = 2, overflow = TextOverflow.Ellipsis)
        return
    }
    val start = (index - 24).coerceAtLeast(0)
    val end = (index + term.length + 60).coerceAtMost(text.length)
    val prefix = if (start > 0) "…" else ""
    val suffix = if (end < text.length) "…" else ""
    val shown = prefix + text.substring(start, end) + suffix
    val hitStart = (index - start) + prefix.length
    val hitEnd = (hitStart + term.length).coerceAtMost(shown.length)

    Text(
        text = buildAnnotatedString {
            append(shown.substring(0, hitStart))
            withStyle(
                SpanStyle(
                    color = MaterialTheme.colorScheme.primary,
                    fontWeight = FontWeight.SemiBold,
                )
            ) { append(shown.substring(hitStart, hitEnd)) }
            append(shown.substring(hitEnd))
        },
        style = style,
        maxLines = 3,
        overflow = TextOverflow.Ellipsis,
    )
}

/**
 * 待办进度条：一行摘要 + 原地展开的完整清单。
 *
 * # 为什么要重写
 *
 * 旧版把「摘要 + 进度条 + 展开列表」全塞进一个 Column，展开时靠
 * `if (expanded)` 直接插入——三件事都有代价：
 *
 *   1. **布局跳**。展开瞬间高度突变，上方聊天列表跟着弹一下。
 *   2. **进度条占一行**。3dp 的细条本来只想给个「还剩多少」的感觉，
 *      却独占一整行纵向空间，让输入区整体变高。
 *   3. **与另外三条不齐**。它自己写圆角 12、padding 12/2、图标 15dp；
 *      目标条写的是同样的数字但组合出了不同的观感（背景色不同），
 *      叠在一起能看出边缘对不齐。
 *
 * 新版对齐 dsh-go 的 `TodoBar`（ui/chat/dock/todo_bar.dart）：
 *
 *   · 收起时是**一根 36 高**的胶囊行，进度条缩成右端的 28dp 小条
 *   · 展开是在**原地**长出清单，走 ExpandReveal，不是跳到另一屏
 *   · 展开时自动滚到「正在做的那一项」
 *   · 第二段文案是「正在：xxx」，停止后变「下一步：xxx」，全完成是「全部完成」
 *
 * # 为什么「正在」和「下一步」要分开
 *
 * 生成中停下来看这一行的人想知道「它现在在干什么」，用「正在」。
 * 生成已结束但清单没做完（撞步数上限、用户中断）时，用户想知道
 * 「还剩什么没做」，用「下一步」。同一句话在这两种时刻读起来是相反的意思。
 */
@Composable
internal fun TodoProgressBar(
    todos: List<com.cjhsy.linkzone.data.ai.TodoItem>,
    modifier: Modifier = Modifier,
    /** 本轮是否仍在生成：决定第二段是「正在」还是「下一步」 */
    running: Boolean = false,
) {
    if (todos.isEmpty()) return
    var expanded by remember { mutableStateOf(false) }

    val total = todos.size
    val done = todos.count { it.isDone }
    val allDone = done == total
    val active = todos.firstOrNull { it.isActive }
    val fraction = if (total == 0) 0f else done.toFloat() / total

    /*
     * 第二段文案。
     *
     * 全完成时固定「全部完成」，否则取当前项：
     *   · 正在做（in_progress 且本轮在跑）→ 「正在：xxx」
     *   · 其余（含已完成但还没停下）→ 「下一步：xxx」
     *
     * 取不到当前项（理论上 total>0 时不会）就退回空串，不编造文案。
     */
    val detail = when {
        allDone -> "全部完成"
        active != null && running -> "正在：${active.content}"
        active != null -> "下一步：${active.content}"
        else -> todos.firstOrNull { !it.isDone }?.content?.let { "下一步：$it" }.orEmpty()
    }

    val muted = MaterialTheme.colorScheme.onSurfaceVariant

    DockBarFrame(modifier = modifier) {
        Column {
            DockRow(
                leading = {
                    DockGlyph(
                        icon = Icons.Filled.Checklist,
                        color = if (allDone) SuccessGreen else MaterialTheme.colorScheme.primary,
                        iconSize = 17.dp,
                    )
                },
                content = {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(
                            text = "$done/$total",
                            style = DockText.title(),
                            modifier = Modifier.padding(end = 6.dp),
                        )
                        DockSwitchingText(
                            text = "· $detail",
                            style = DockText.detail(if (allDone) SuccessGreen else null),
                            modifier = Modifier.weight(1f, fill = false),
                        )
                    }
                },
                accessory = { DockProgressLine(fraction = fraction) },
                trailing = {
                    DockGlyphSlot {
                        Icon(
                            imageVector = Icons.Filled.KeyboardArrowDown,
                            contentDescription = if (expanded) "收起" else "展开",
                            tint = muted.copy(alpha = 0.7f),
                            modifier = Modifier
                                .size(18.dp)
                                .rotate(if (expanded) 180f else 0f),
                        )
                    }
                },
                onClick = { expanded = !expanded },
            )

            /*
             * 展开的清单：在条内原地长出，最多占屏幕三成高。
             *
             * 限高 + 内部滚动而不是无限长：待办可以有十几项，全铺开会把
             * 聊天区挤没。展开时滚到当前项，用户不用自己找。
             */
            AnimatedVisibility(
                visible = expanded,
                enter = expandVertically(tween(180)) + fadeIn(tween(180)),
                exit = shrinkVertically(tween(140)) + fadeOut(tween(120)),
            ) {
                val maxListHeight = (androidx.compose.ui.platform.LocalConfiguration.current.screenHeightDp * 0.3f).dp
                    .coerceAtMost(196.dp)
                val listState = rememberLazyListState()
                val currentIndex = todos.indexOfFirst { it.isActive }
                    .takeIf { it >= 0 }
                    ?: todos.indexOfFirst { !it.isDone }
                // 展开即定位当前项；长清单只组合可见行，不再一次性铺满。
                LaunchedEffect(expanded, currentIndex) {
                    if (expanded && currentIndex > 0) listState.scrollToItem(currentIndex)
                }
                LazyColumn(
                    state = listState,
                    modifier = Modifier
                        .heightIn(max = maxListHeight)
                        .padding(
                            start = DockMetrics.edge,
                            end = DockMetrics.edge,
                            bottom = DockMetrics.edge,
                        ),
                ) {
                    items(count = todos.size) { index ->
                        val item = todos[index]
                        TodoDockRow(item = item)
                    }
                }
            }
        }
    }
}

/**
 * 清单里的一项：图形格与标题行的图形格对齐，正文与标题的字对齐。
 *
 * 已完成的用弱色 + 划线感（这里只用弱色，划线在小字号上会糊），
 * 进行中的加粗——这两个区别足够让人扫一眼就知道进度。
 */
@Composable
private fun TodoDockRow(
    item: com.cjhsy.linkzone.data.ai.TodoItem,
) {
    val muted = MaterialTheme.colorScheme.onSurfaceVariant
    val (icon, color) = when {
        item.isDone -> Icons.Filled.CheckCircle to SuccessGreen
        item.isActive -> Icons.Filled.RadioButtonChecked to MaterialTheme.colorScheme.primary
        else -> Icons.Filled.RadioButtonUnchecked to muted.copy(alpha = 0.5f)
    }
    DockRow(
        modifier = Modifier
            // 清单行不用点击，只借它的对齐
            .heightIn(min = 28.dp),
        leading = { DockGlyph(icon = icon, color = color, iconSize = 15.dp) },
        content = {
            Text(
                text = item.content,
                style = MaterialTheme.typography.bodyMedium.copy(
                    fontWeight = if (item.isActive) FontWeight.SemiBold else FontWeight.Normal,
                    color = if (item.isDone) muted.copy(alpha = 0.65f) else MaterialTheme.colorScheme.onSurface,
                ),
                maxLines = 3,
                overflow = TextOverflow.Ellipsis,
            )
        },
    )
}

/**
 * 会话目标条（`create_goal` 设定的跨轮目标），只在**进行中**时显示。
 *
 * # 和待办条的分工
 *
 * 待办条说「这一轮还剩几步」，目标条说「这段对话要达成什么」。
 * 目标更长久，所以它排在待办之上（离输入框更远），视觉也更安静。
 *
 * # 为什么 done / abandoned 不显示
 *
 * 上一版让目标一直留着（绿色 + 「已完成」）。实际效果是：标完之后上方
 * 永远压着一根绿色胶囊，一直到用户开新目标为止。它不提供任何新信息 ——
 * 「目标完成了」这件事已经由模型那次 `update_goal` 的工具卡在对话里
 * 记下了，那是带上下文的记录；一根常驻的绿条只是重复告示。
 *
 * 而它占的是输入框上方的永久位置，代价是每一屏都少一行对话。
 *
 * 所以这里只画 `active`（过滤在调用方）。完成/放弃的状态回落成：
 * 工具卡在对话里留痕，条本身收走。下一条 `create_goal` 到来时条会重新长出来。
 *
 * # 为什么没有进度
 *
 * 目标是一句话意图，不是可量化的清单。硬造一个百分比只会是假的。
 * 能给的只有「已进行 N 轮」—— 那是客观计数。
 *
 * # 为什么整条可点
 *
 * 目标条是本 App 里唯一「模型设了却没给用户任何操作权」的东西：模型
 * `create_goal` 之后，用户既不能改也不能取消它，只能等模型自己标 done。
 * 而模型可能忘了、可能标错、也可能用户压根不想要这个目标了。
 *
 * 点一下就清除，把控制权还给用户。不做成「编辑」是因为改目标文字等于
 * 替模型重新下指令，那应该在对话框里说，而不是在一个小弹层里改。
 *
 * @param onClear 清除当前目标（用户手势触发，不是模型调用）
 */
@Composable
internal fun GoalBar(
    goal: com.cjhsy.linkzone.data.ai.SessionGoal,
    modifier: Modifier = Modifier,
    onClear: (() -> Unit)? = null,
) {
    val accent = MaterialTheme.colorScheme.primary
    val muted = MaterialTheme.colorScheme.onSurfaceVariant
    var confirmOpen by remember { mutableStateOf(false) }

    DockBarFrame(modifier = modifier) {
        DockRow(
            leading = {
                DockGlyph(icon = Icons.Filled.Flag, color = accent, iconSize = 17.dp)
            },
            content = {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        text = "目标",
                        style = DockText.title(accent),
                        modifier = Modifier.padding(end = 6.dp),
                    )
                    Text(
                        text = goal.text,
                        style = DockText.detail(),
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f, fill = false),
                    )
                }
            },
            // 轮次是客观计数，用等宽数字，避免 9 轮 → 10 轮时行宽跳动。
            // 可清除时让位给清除键：两个右端件会把这一行挤满，
            // 而「能清掉它」比「已经跑了几轮」更有用。
            accessory = if (goal.rounds > 0 && onClear == null) {
                {
                    Text(
                        text = "${goal.rounds} 轮",
                        style = DockText.detail(muted),
                        fontFamily = FontFamily.Monospace,
                    )
                }
            } else null,
            trailing = if (onClear != null) {
                {
                    Box(
                        modifier = Modifier
                            .size(26.dp)
                            .clip(RoundedCornerShape(8.dp))
                            .clickable { confirmOpen = true },
                        contentAlignment = Alignment.Center,
                    ) {
                        Icon(
                            imageVector = Icons.Filled.Close,
                            contentDescription = "清除目标",
                            tint = muted,
                            modifier = Modifier.size(15.dp),
                        )
                    }
                }
            } else null,
        )
    }

    /*
     * 二次确认而不直接清。
     *
     * 目标可能是十几轮工作的锚点，误触一下就把「我在为什么做事」抹掉，
     * 模型下一轮就失去了方向。一个确认框的成本远低于这个损失。
     */
    if (confirmOpen) {
        AlertDialog(
            onDismissRequest = { confirmOpen = false },
            title = { Text("清除目标？") },
            text = { Text("清除后，模型下一轮开始就不再知道这段对话要达成什么。\n\n已完成的记录仍保留在对话里。") },
            confirmButton = {
                TextButton(onClick = {
                    confirmOpen = false
                    onClear?.invoke()
                }) { Text("清除") }
            },
            dismissButton = {
                TextButton(onClick = { confirmOpen = false }) { Text("取消") }
            },
        )
    }
}
