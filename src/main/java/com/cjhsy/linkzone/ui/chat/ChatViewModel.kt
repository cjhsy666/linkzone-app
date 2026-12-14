package com.cjhsy.linkzone.ui.chat

import androidx.lifecycle.DefaultLifecycleObserver
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.ProcessLifecycleOwner
import com.cjhsy.linkzone.core.error.ErrorMessages
import com.cjhsy.linkzone.core.error.toUserMessage
import com.cjhsy.linkzone.core.storage.ToolPermission
import com.cjhsy.linkzone.core.storage.ToolPermissionStore
import com.cjhsy.linkzone.data.importer.DeepSeekChatImporter
import com.cjhsy.linkzone.data.importer.ImportedChat
import com.cjhsy.linkzone.data.model.ConvItem
import com.cjhsy.linkzone.data.model.ChatSource
import com.cjhsy.linkzone.data.model.MessageItem
import com.cjhsy.linkzone.data.model.MessageSegment
import com.cjhsy.linkzone.data.model.Segments
import com.cjhsy.linkzone.data.model.displayText
import com.cjhsy.linkzone.data.remote.ChatSocketManager
import com.cjhsy.linkzone.data.repository.ChatRepository
import com.cjhsy.linkzone.data.repository.CloudChatStore
import com.cjhsy.linkzone.data.repository.ImportConversation
import com.cjhsy.linkzone.data.repository.LocalChatStore
import com.cjhsy.linkzone.data.repository.UserRepository
import com.cjhsy.linkzone.ai.core.MessageRole
import com.cjhsy.linkzone.ai.core.TokenUsage
import com.cjhsy.linkzone.ai.core.Tool
import com.cjhsy.linkzone.ai.provider.Model
import com.cjhsy.linkzone.ai.provider.ModelRef
import com.cjhsy.linkzone.ai.provider.ModelType
import com.cjhsy.linkzone.ai.provider.Modality
import com.cjhsy.linkzone.ai.provider.ProviderManager
import com.cjhsy.linkzone.ai.provider.ProviderSetting
import com.cjhsy.linkzone.ai.provider.TextGenerationParams
import com.cjhsy.linkzone.ai.provider.resolveModel
import com.cjhsy.linkzone.ai.provider.supportsTools
import com.cjhsy.linkzone.ai.ui.StreamChunk
import com.cjhsy.linkzone.ai.ui.StreamChunkHandler
import com.cjhsy.linkzone.ai.ui.ToolApprovalState
import com.cjhsy.linkzone.ai.ui.UIMessage
import com.cjhsy.linkzone.ai.ui.UIMessageAnnotation
import com.cjhsy.linkzone.ai.document.DocumentParser
import com.cjhsy.linkzone.ai.ui.UIMessagePart
import com.cjhsy.linkzone.ai.provider.resolveContextWindow
import com.cjhsy.linkzone.ai.provider.resolveInputTokenBudget
import com.cjhsy.linkzone.ai.ui.charBudgetFor
import com.cjhsy.linkzone.ai.ui.clampToolOutputs
import com.cjhsy.linkzone.ai.ui.estimatedChars
import com.cjhsy.linkzone.ai.ui.limitByBudget
import com.cjhsy.linkzone.ai.ui.limitContext
import com.cjhsy.linkzone.data.model.LlmAgent
import com.cjhsy.linkzone.data.model.LlmPromptInjector
import com.cjhsy.linkzone.data.model.LlmLorebook
import com.cjhsy.linkzone.data.model.LlmPrompt
import com.cjhsy.linkzone.data.model.LlmQuickMessage
import com.cjhsy.linkzone.data.model.LlmSkill
import com.cjhsy.linkzone.data.ai.buildGoalPrompt
import com.cjhsy.linkzone.data.ai.buildMemoryPrompt
import com.cjhsy.linkzone.data.ai.buildMemoryTools
import com.cjhsy.linkzone.data.ai.createLocalTools
import com.cjhsy.linkzone.data.ai.createSearchTools
import com.cjhsy.linkzone.data.ai.createSkillTools
import com.cjhsy.linkzone.data.ai.createSkillWriteTools
import com.cjhsy.linkzone.data.ai.createConversationTools
import com.cjhsy.linkzone.data.ai.ConvSummary
import com.cjhsy.linkzone.data.ai.buildImageGenerateTool
import com.cjhsy.linkzone.data.ai.createWorkspaceTools
import com.cjhsy.linkzone.data.ai.applyTimeReminder
import com.cjhsy.linkzone.data.ai.mcp.McpManager
import com.cjhsy.linkzone.data.remote.UpsertMsgRequest
import com.cjhsy.linkzone.data.repository.LlmRepository
import com.cjhsy.linkzone.core.host.HostKind
import com.cjhsy.linkzone.core.host.HostRef
import com.cjhsy.linkzone.ui.drawer.ConversationHostGrouping
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.isActive
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.encodeToJsonElement
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put
import java.time.Instant
import java.time.LocalDateTime
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.withLock
import android.content.Context
import com.cjhsy.linkzone.ai.util.encodeBase64
import com.cjhsy.linkzone.ai.util.registerLocalImage
import com.cjhsy.linkzone.ai.util.resolveLocalFile
import java.io.File
import java.util.UUID

/** 待发送附件（UI 层 → ViewModel 层传递用） */
data class PendingMediaItem(
    val file: File,
    val type: String?,
    /** 选中即预上传完成后的服务端 URL；非空时发送直接引用，跳过重复上传 */
    val remoteUrl: String? = null,
    val remoteSegType: String = "",
    val remoteName: String = "",
    val remoteSize: Long = 0L
)

/** ask_user 追问中的一道问题（模型 ask_user 工具入参的 UI 形态） */
data class AskUserQuestion(
    val id: String,
    val question: String,
    val options: List<String> = emptyList(),
    /** text=自由输入 / single=单选 / multi=多选（均可附自定义文本） */
    val selectionType: String = "text"
)

/** 一次 ask_user 追问（生成挂起中，等待用户作答） */
data class AskUserPrompt(
    val toolCallId: String,
    val questions: List<AskUserQuestion>
)

/** 一次工具调用审批请求（生成挂起中，等待用户批准/拒绝；RikkaHub 式调用前确认） */
data class ToolApprovalRequest(
    val toolCallId: String,
    val toolName: String,
    /** 关键参数摘要（命令/路径等），卡片标题下展示 */
    val summary: String,
    /** 完整入参 JSON（卡片展开查看） */
    val input: String,
)

/** 乐观（未确认）消息 ID 前缀，确认后由服务端同 id 正式消息替换 */
const val LOCAL_PREFIX = "local-"

/**
 * 消息全序比较器（与 Room 的 `ORDER BY timestamp ASC, seq ASC, id ASC` 严格一致）。
 *
 * 内存合并（翻页拼接、appendMessage、乐观气泡替换）必须与数据库用同一个
 * 顺序，否则会出现「翻页后消息顺序跳变」或「同一条消息短暂重复」。
 *
 * tie-break 依次是 seq、id：
 *  - **seq**（本地会话的插入序）才是「谁先写的」的真实答案。同一毫秒插入
 *    两条消息（用户消息 + 助手占位气泡）时 timestamp 完全相同，用 seq 才能
 *    保证用户的话排在回答前面。
 *  - **id** 兜底云端消息：它们没有 seq（恒为 0），且云端本来就按 id 定序。
 */
val MESSAGE_ORDER: Comparator<com.cjhsy.linkzone.data.model.MessageItem> =
    compareBy({ it.timestamp }, { it.seq }, { it.id })

private const val MAX_TOOL_STEPS = 32

/**
 * 工具段落库**不再截断**输入/输出。
 *
 * # 为什么改（原来的 2000 / 1000 是错的）
 *
 * 那两个常量同时想管两件事，但其中一件早有独立的保护：
 *
 *  - **回传上下文的 token 占用** → 由 `clampToolOutputs()`（每条工具 6000 字符，
 *    头 3/4 + 尾 1/4）和 `limitByBudget()`（按模型窗口的字符预算）负责。
 *    这条路本来就不需要 [段里] 预先截断。
 *  - **落库体积** → Room 的 TEXT 列没有上限，这不是问题。
 *
 * 而按字符切 JSON 会**把结构切成两半**：
 *
 *  - `workspace_shell` 的输出是 `{"exit_code":0,"stdout":"…"}`，
 *    在 2000 字符处砍断后 `parseShellOutput` 必然失败 → ANSI 上色、
 *    stderr 分栏、退出码**全部失效**，退化成裸文本。
 *  - `workspace_write_file` / `workspace_edit_file` 的入参是
 *    `{"path":"…","text":"…"}`，写一个稍大的文件入参就超 1000 字符，
 *    于是 diff 视图永远拿不到完整参数。
 *
 * 结论：**存全文，显示时裁剪**。裁剪放在渲染层（`clipLongText`），
 * 那时能按行、按结构、按 ANSI 边界安全地切，而且可以「查看全部」。
 */


/**
 * 流式期间工具参数的最大显示长度。
 *
 * 比终态小得多：参数在生成中会不断被替换，每帧都组装一份 1KB 的字符串
 * 并参与 Compose diff，长参数时开销可观。512 字足够看出「它在写哪个文件、
 * 命令前缀是什么」，超出部分等终态再给全（终态落库不截断）。
 */
private const val TOOL_STREAM_INPUT_MAX = 512

/** 导入聊天记录时每批落库的会话数：限制峰值内存，避免大导出文件 OOM */
private const val IMPORT_BATCH_SIZE = 20

data class ChatUiState(
    val currentConvId: String = "",
    /** 当前会话的 bot_id（= 会话 target_id），发送消息时携带 */
    val currentBotId: String = "",
    val currentName: String = "",
    val messages: List<MessageItem> = emptyList(),
    val loading: Boolean = false,
    val sending: Boolean = false,
    val connected: Boolean = false,
    val hasMore: Boolean = false,
    /** 当前会话是否已打开（可发送消息） */
    val ready: Boolean = false,
    /** 待发送的回复引用（长按消息→回复），发送后自动清除 */
    val replyTo: MessageItem? = null,
    /**
     * 待插入输入框的引用片段（「选择文字」→「引用选中」）。
     *
     * # 为什么与 [replyTo] 分开
     *
     * [replyTo] 引用的是**整条消息**（显示在输入框上方的引用条，发送时
     * 落成 reply 段）。这里是**一段文字**，用途不同：用户选中一句想要
     * 追问，输入框里出现引用块，接着写自己的问题即可。
     *
     * 复用 replyTo 不行——它没有存放片段文本的地方，而把片段塞进
     * MessageItem.content 会让引用条显示出一段并不属于那条消息的文字。
     */
    val quoteSeed: String? = null,
    /** 本地智能体会话正在流式生成中（显示停止按钮） */
    val generating: Boolean = false,
    /** ask_user 追问挂起中（非空时聊天页显示作答卡，提交后生成继续） */
    val askUser: AskUserPrompt? = null,
    /** 工具调用审批挂起中（非空时聊天页显示确认卡片，批准/拒绝后生成继续） */
    val toolApproval: ToolApprovalRequest? = null,
    /** ask_user_for_photo 选图挂起中（非空时聊天页显示选图卡，reason 为给用户的说明） */
    val askPhotoReason: String? = null,
    /** AI 生成的回复建议（首答后生成，点击直接发送） */
    val aiSuggestions: List<String> = emptyList(),
    /** 当前会话绑定的本地智能体（非本地会话为 null）。本地会话中可能是会话级覆盖快照 */
    val currentAgent: LlmAgent? = null,
    /** 当前本地会话存在临时覆盖配置（仅本会话生效，未回写智能体） */
    val agentOverridden: Boolean = false,
    /**
     * 正在编辑的消息目标（非空时输入栏进入编辑模式，DeepSeek 式复用发送框）：
     * - resend=true：编辑重发（用户消息，原消息保留为历史版本并重新生成回复）
     * - resend=false：仅编辑（用户/AI 均可，直接改本条消息内容，不产生版本、不触发回复）
     */
    val editing: EditTarget? = null,
    /** 会话内搜索面板打开中 */
    val searchOpen: Boolean = false,
    val searchQuery: String = "",
    /** 搜索结果（按时间正序，便于从早到晚查看） */
    val searchResults: List<MessageItem> = emptyList(),
    /** 正在全量拉取历史以供搜索 */
    val searching: Boolean = false,
    /** 定位高亮的消息 id（搜索结果点击跳转） */
    val highlightMessageId: String? = null,
    val error: String? = null,
    /**
     * 当前会话的待办清单（模型用 todo_write 维护）。
     *
     * 空列表 = 没有清单（不显示进度条）。放在 UI state 而不是单独 Flow：
     * 它必须和当前会话同时切换，两个数据源分开更新会出现
     * 「切了会话但还显示上一条清单」的瞬间。
     */
     val todos: List<com.cjhsy.linkzone.data.ai.TodoItem> = emptyList(),
     /**
      * 当前会话的目标（`create_goal` 设定，跨轮存活）。
      *
      * 与 [todos] 的区别：待办是这一轮的分步清单，目标是整段工作的意图。
      * 同样必须和当前会话一起切换，否则切会话后会显示上一条目标。
      */
     val goal: com.cjhsy.linkzone.data.ai.SessionGoal? = null,
     /**
      * 本轮生成的开始时间（毫秒）；0 = 未在生成。
      *
      * 单独存时间而不是让 UI 自己计时：切会话/重建时 UI 状态会重置，
      * 但「已经跑了 40 秒」这件事必须以生成为准。
      */
     val generatingStartedAt: Long = 0L,
     /** 本轮已产出的字符数（活动条上显示进度） */
     val generatingChars: Int = 0,
     /**
      * 本轮实时轨迹（生成中逐步增长，结束后收尾）。
      *
      * 放在 UI state 而不是消息段里：轨迹要随生成**实时变**，而消息段是
      * 落库用的终态。两者混在一起会出现「库里存了半截轨迹」这种不一致。
      *
      * 生成结束、气泡落库后这里清空——历史轮次的轨迹由 `sys.turn` 段重建。
      */
     val liveTrace: TurnTrace = TurnTrace(),
     /**
      * 本次会话内是否发生过上下文压缩。
      *
      * 压缩产生的检查点只存在内存（`manualCheckpoint` / 阶梯截断时临时构造），
      * 不落库，所以这个标记重启后归零 —— 详情页据此显示「已压缩」，
      * 而不是去消息里找一个并不存在的段。
      */
     val compressedThisSession: Boolean = false,
 )

/**
 * 消息编辑目标：[resend] = true 走编辑重发（分叉新版本并重新生成回复，仅用户消息）；
 * false = 仅编辑（直接改本条消息内容，用户消息/AI 回答均可，不产生版本、不触发回复）。
 */
data class EditTarget(
    val message: MessageItem,
    val resend: Boolean
)

/** 可选模型项（多模型重答选择器用） */
data class ChatModelOption(
    val providerId: String,
    val modelId: String,
    val label: String,
    /** provider 显示名（副标题） */
    val providerName: String,
    /** 是否支持图片输入（视觉模型） */
    val supportsVision: Boolean = false,
    /** 是否支持工具调用 */
    val supportsTools: Boolean = false,
    /** 是否支持深度思考（reasoning） */
    val supportsReasoning: Boolean = false,
) {
    /** 全局唯一的模型引用：providerId/modelId */
    val ref: String get() = ModelRef.encode(providerId, modelId)
}

/**
 * 聊天 ViewModel —— 与 LinkZone 适配器直连的会话模型。
 *
 * 云端有且只有一个主会话：bot_id 固定为 [MAIN_BOT_ID]（linkzone-bot），
 * conv_id 规则为 conv-{myId}-linkzone-bot；启动时幂等清理其它云端会话。
 * - 发送：经 [ChatSocketManager] WS 发给适配器（receiver_id = 本人），
 *   框架内部如何处理（智能体/插件/不回复）由框架决定，本层不关心
 * - 接收：按 WS payload 的 conv_id 路由——属于当前会话则展示并已读，
 *   属于其他会话只更新列表未读；框架 AI 上下文按 bot_id 天然隔离
 * - 历史/已读/撤回/删除/重命名走 REST（[ChatRepository]）
 *
 * 本地智能体会话（[LocalChatStore.CONV_PREFIX] 前缀）完全脱离服务器：
 * 会话与消息只存本机 Room（[LocalChatStore]），不经 WS/REST，媒体不上传。
 *
 * 本层不包含任何智能体概念；智能体偏好由智能体页面管理。
 */
class ChatViewModel(
    private val chatRepository: ChatRepository,
    private val localStore: LocalChatStore,
    /** 云端会话本地缓存（QQ 式本地为主）：先显缓存秒开，网络与 WS 结果幂等落库 */
    private val cloudStore: CloudChatStore,
    private val userRepository: UserRepository,
    private val socketManager: ChatSocketManager,
    private val llmRepository: LlmRepository,
    private val providerManager: ProviderManager,
    private val mcpManager: McpManager,
    private val workspaceManager: com.cjhsy.linkzone.workspace.WorkspaceManager,
    private val json: Json,
    /** Token 用量统计（本地会话每轮生成完成后记录） */
    private val usageStats: com.cjhsy.linkzone.data.stats.UsageStatsStore,
    /** 服务端智能体（harness）会话：走 SSE，与本地智能体/云端 LinkZone 三足鼎立 */
    private val harnessStore: com.cjhsy.linkzone.data.repository.HarnessChatStore,
    /** 远程 harness 服务器配置（第三宿主：别人的服务器 + admin token） */
    private val remoteServers: com.cjhsy.linkzone.core.host.RemoteServerStore,
    /** 应用级 Context：本地工具（剪贴板/日历）与权限查询使用，不持 UI 引用 */
    private val appContext: Context
) : ViewModel() {

    private val _state = MutableStateFlow(ChatUiState())
    val state: StateFlow<ChatUiState> = _state.asStateFlow()

    /** LLM 功能域偏好（「历史保留工具调用」开关等）：SharedPreferences 同步读写，按需懒加载 */
    private val llmPrefs by lazy { com.cjhsy.linkzone.core.storage.LlmPrefs(appContext, json) }

    /** 待办清单存取（模型用 todo_write 维护，UI 显示进度） */
    private val todoStore by lazy {
        com.cjhsy.linkzone.data.ai.TodoStore(
            com.cjhsy.linkzone.core.storage.LlmPrefs(appContext, json),
            json,
        )
    }

    /**
     * 会话目标存取（`create_goal` / `update_goal`，跨轮持久）。
     *
     * 与 [todoStore] 同样按 convId 寻址：目标是「这段对话要达成什么」，
     * 不同会话可能在做完全不同的事，共享一个目标会让两边都跑偏。
     */
    private val goalStore by lazy {
        com.cjhsy.linkzone.data.ai.GoalStore(
            com.cjhsy.linkzone.core.storage.LlmPrefs(appContext, json),
            json,
        )
    }

    /**
     * 清除当前会话的目标（用户手势，不是模型调用）。
     *
     * # 为什么需要这个入口
     *
     * 目标原本只能由模型改（`create_goal` / `update_goal`）。模型可能
     * 忘了标 done、可能标错、也可能用户压根不想要这个目标了 ——
     * 而界面上没有任何办法把它拿掉，它就一直压在输入框上方，
     * 并且从下一轮起还会被拼进系统提示，持续影响生成。
     *
     * 清除后模型下一轮不再看到它。对话里那工具卡的记录保留：
     * 历史事实不该被抹掉，只是不再约束后续行为。
     */
    fun clearGoal() {
        val convId = _state.value.currentConvId
        if (convId.isBlank()) return
        goalStore.save(convId, null)
        _state.value = _state.value.copy(goal = null)
    }

    /**
     * `working_directory` 的当前目录（相对工作区根）。
     *
     * 按 convId 存内存：这是「这一轮模型站在哪」的临时视角，
     * 跨会话无意义，也不值得落盘。切会话时各自独立。
     */
    private val workingDirs = java.util.concurrent.ConcurrentHashMap<String, String>()

    /**
     * 后台任务表（单例：要活过任意一次生成）。
     *
     * 这里只做两个方向的接线：UI 侧订阅它的版本号变化，
     * 工具侧经 [com.cjhsy.linkzone.data.ai.createWorkspaceJobTools] 直接读写同一份。
     */
    private val jobRegistry: com.cjhsy.linkzone.workspace.JobRegistry
        get() = com.cjhsy.linkzone.workspace.JobRegistry.shared

    /** UI 订阅：任务表的版本号（变了就重新 list 一次） */
    val jobRevision: kotlinx.coroutines.flow.StateFlow<Int> get() = jobRegistry.revision

    /** UI 读：当前所有后台任务 */
    fun backgroundJobs(): List<com.cjhsy.linkzone.workspace.JobRegistry.Job> =
        jobRegistry.list()

    /** UI 操作：中止一个后台任务 */
    fun killBackgroundJob(id: String) {
        jobRegistry.kill(id)
    }

    /** 工具权限档位（允许/每次询问/禁止），按工具名持久化 */
    private val toolPermissions by lazy { ToolPermissionStore(appContext) }

    /** 当前用户资料（消息气泡显示昵称/头像用），直接透传 UserRepository 的流 */
    val userProfile: StateFlow<com.cjhsy.linkzone.data.model.UserProfile?> = userRepository.profile

    /** 服务器会话列表（本地会话由 [localStore] 独立供流，两者合并为 [conversations]） */
    private val serverConvs = MutableStateFlow<List<ConvItem>>(emptyList())

    /** 会话列表 = 服务器会话 + 本地会话（置顶优先按最近时间倒序） */
    val conversations: StateFlow<List<ConvItem>> =
        combine(serverConvs, localStore.observeConversations()) { srv, loc ->
            sortConvs(srv + loc)
        }.stateIn(viewModelScope, SharingStarted.Eagerly, emptyList())

    // ============ 当前宿主（对应 dsh-go 的 activeHost） ============
    //
    // 旧实现里「现在在哪个引擎」靠 currentConvId 的前缀推断。这有三个问题：
    //   1. 没有会话时无从判断（新建对话要选引擎，但此时还没有 convId）
    //   2. 切引擎与开新会话被混为一谈，于是存在 5 条不同的建会话路径
    //   3. 三种会话混在一个列表里，用户看不出「切换引擎」和「切换会话」的区别
    //
    // dsh-go 把 host 当作独立状态：select(host) 换掉整个会话列表，
    // 并清空当前会话（不迁移消息——不同 host 的数据本来就不互通）。
    // 这里照此建模。

    // 默认直接落「本机」通道，与登录态无关。
    //
    // # 为什么不按登录态分默认值
    //
    // 旧实现在登录态下默认进「账号」通道。但它依赖网络：云端不可达时
    // 首页会显示「我是 LinkZone 智能助手」，点建议胶囊才报错——首页
    // 承诺了一件它做不到的事。
    //
    // 本机通道永远可用（消息不出设备、不需要 token），是唯一能保证
    // 「打开就能用」的起点。用户要用云端/远程，点底部胶囊切一次即可。
    private val _activeHost = MutableStateFlow<com.cjhsy.linkzone.core.host.HostRef?>(
        com.cjhsy.linkzone.core.host.HostRef.LocalChannel
    )

    /** 当前宿主；null 表示还没确定（启动引导中） */
    val activeHost: StateFlow<com.cjhsy.linkzone.core.host.HostRef?> = _activeHost.asStateFlow()

    /**
     * 当前宿主的会话列表（抽屉唯一数据源）。
     *
     * 只用 [com.cjhsy.linkzone.core.host.HostRef] 判等：同 kind 同 agentId 即同宿主。
     * 会话的宿主由 [ConversationHostGrouping.hostOf] 判定（用 id + target_id，
     * 因为本地会话的 id 不含 agentId）。
     */
    val activeConversations: StateFlow<List<ConvItem>> =
        combine(conversations, _activeHost) { list, channel ->
            if (channel == null) emptyList()
            // 通道级过滤：id 为 null 时收该通道下**所有智能体**的会话。
            // 这是按智能体分组能起作用的前提（见 HostRef.isChannel 的说明）。
            else list.filter { ConversationHostGrouping.hostOf(it).belongsTo(channel) }
        }.stateIn(viewModelScope, SharingStarted.Eagerly, emptyList())

    /**
     * 全部会话（云端 + 服务端智能体 + 本地智能体），供抽屉按宿主分区渲染。
     *
     * 保留这个导出的用途：调试/统计需要一次看到全部。列表渲染用 [activeConversations]。
     */
    val allConversations: StateFlow<List<ConvItem>> = conversations

    /** 本地智能体列表（抽屉「新建本地对话」选择器用） */
    val localAgents: StateFlow<List<LlmAgent>> = llmRepository.observeAgents()
        .stateIn(viewModelScope, SharingStarted.Eagerly, emptyList())

    // ============ 宿主切换 ============

    /**
     * 切换宿主（dsh-go `ActiveHostController.select` 的等价物）。
     *
     * 三件事，顺序不能反：
     *   1. 收尾正在生成的本地回复（否则它会写进新宿主的状态）
     *   2. 清空当前会话——**不迁移消息**。不同宿主的会话本就互不存在，
     *      把旧消息搬过去会让用户看到一个「凭空多出来」的会话。
     *   3. 持久化，下次启动直接回到这里
     *
     * 之后调用方（UI）按新宿主渲染：会话列表会随 [activeConversations] 自动换掉。
     */
    /**
     * 打开某个智能体：切到它所属的通道，然后打开它最近一条会话（没有则新建）。
     *
     * 选择器点某个智能体走这里。与 [selectHost] 的区别：[selectHost] 只切通道
     * （抽屉换成该通道的全部会话），这里还要落到具体某个智能体上。
     *
     * @param startNew true 表示本次点击的意图是「新建会话」，即使已有历史也直接创建；
     * false 仍是普通的「切换智能体」，打开最近一条会话。
     */
    fun openAgent(target: com.cjhsy.linkzone.core.host.HostRef, startNew: Boolean = false) {
        val channel = target.channel()
        if (_activeHost.value != channel) {
            _activeHost.value = channel
            llmPrefs.putString(KEY_ACTIVE_HOST, channel.encode())
            stopBackgroundStreams()
        }
        viewModelScope.launch {
            // 换宿主（可能换通道）：不是同一通道内的并行，旧任务的会话已不在视图里
            settleAllGenerations()
            val recent = if (startNew) null else conversations.value
                .filter { ConversationHostGrouping.hostOf(it) == target }
                .maxByOrNull { com.cjhsy.linkzone.core.time.toEpochMillis(it.lastTime) }
            if (recent != null) {
                openConv(recent)
            } else {
                createConversationFor(target)
            }
        }
    }

    /** 切换通道（不含智能体）：抽屉列表整体换掉，清空当前会话。 */
    fun selectHost(host: com.cjhsy.linkzone.core.host.HostRef) {
        val channel = host.channel()
        if (_activeHost.value == channel) return
        // 未登录时不允许停在需要账号的通道：UI 已经在选择器里拦了一道
        // （点云端/远程先弹登录），这里是并发/持久化值的兜底——
        // 例如旧版本存下了 Account 通道，而用户已经登出。
        if (guestMode.value && channel.requiresAccount) return
        _activeHost.value = channel
        llmPrefs.putString(KEY_ACTIVE_HOST, channel.encode())
        // 清空会话视图但保留通道：抽屉列表由 activeConversations 自动换掉
        _state.value = ChatUiState()
        harnessJob?.cancel()
        // 换通道时旧通道的后台流全部作废：它们属于另一个通道的会话，
        // 继续收事件只会把数据写进不属于当前视图的会话里。
        stopBackgroundStreams()
        viewModelScope.launch {
            // 换通道：旧通道的会话不再属于当前视图，它们的生成必须全部收尾
            // （不同于切会话——那是同一通道内并行，允许继续跑）
            settleAllGenerations()

            // 云端的实时连接是**按需**的：切到需要账号的通道才建。
            // 本机通道不需要（消息不出设备），切走也不主动断
            // —— 用户可能还要在后台收云端会话的消息。
            if (channel.requiresAccount) socketManager.connect()

            // 新通道下打开最近一条会话；没有则开一个空的
            val recent = conversations.value
                .filter { ConversationHostGrouping.hostOf(it).belongsTo(channel) }
                .maxByOrNull { com.cjhsy.linkzone.core.time.toEpochMillis(it.lastTime) }
            when {
                recent != null -> openConv(recent)
                channel.isCloud -> openMainConversation()
            // 非云端且没历史会话：开一个空的。
            // 不建的话 ready 停在 false（上面刚把 state 重置成 ChatUiState），
            // 输入栏禁用，用户以为切过去就坏了。
            else -> {
                val agent = agentsInChannel(channel).firstOrNull()
                if (agent != null) {
                    createConversationFor(agent)
                } else {
                    // 该通道下没有可用智能体（远程 0 台 / 账号未拉取到）。
                    // 建不出来就显式留一个可读的状态，而不是让界面停在
                    // 「能点但点了没反应」的 ready=false：
                    // 把 ready 置上，输入栏可用，发送时由各路径给出具体原因。
                    _state.value = _state.value.copy(
                        loading = false,
                        ready = true,
                        error = when (channel?.kind) {
                            com.cjhsy.linkzone.core.host.HostKind.Remote ->
                                "还没有可用的远程服务器，请先在设置里添加"
                            com.cjhsy.linkzone.core.host.HostKind.Account ->
                                "没有可用的服务端智能体"
                            else -> null
                        },
                    )
                }
            }
            }
        }
    }

    /** 在指定智能体下新建会话（[openAgent] 找不到历史会话时调用） */
    private suspend fun createConversationFor(target: com.cjhsy.linkzone.core.host.HostRef) {
        when {
            target.isCloud -> openMainConversation()
            target.kind == com.cjhsy.linkzone.core.host.HostKind.Account -> {
                val agentId = target.id ?: return
                val name = _harnessAgents.value.firstOrNull { it.id == agentId }?.name.orEmpty()
                openConv(harnessStore.create(agentId, name))
            }
            target.kind == com.cjhsy.linkzone.core.host.HostKind.Remote -> {
                val agentId = target.id ?: return
                val serverId = target.serverId ?: return
                val name = remoteAgentsFor(serverId).firstOrNull { it.id == agentId }?.name.orEmpty()
                openConv(harnessStore.createRemote(serverId, agentId, name))
            }
            else -> {
                val agentId = target.id ?: return
                val agent = llmRepository.getAgent(agentId) ?: run {
                    _state.value = _state.value.copy(error = "智能体不存在或已被删除")
                    return
                }
                createLocalConversation(agent)
            }
        }
    }

    /**
     * 在当前宿主下新建会话（dsh-go `startSession` 的等价物）。
     *
     * 宿主已经选过了——这里只负责「在这个位置开一个新会话」，
     * 不再弹选择器让用户重选一次。三种宿主的差异：
     *
     *   · Cloud  —— 云端只有一个主会话，直接打开它（不新建）
     *   · Server —— 建一条新的 harness 会话，该 agentId 下
     *   · Local  —— 建一条新的本地会话，该 agentId 下
     *
     * 宿主缺失或对应智能体已删除时给出明确错误，而不是静默什么都不做。
     */
    /**
     * 在当前通道下新建会话。
     *
     * 通道级 activeHost 不含具体智能体，所以这里**返回是否需要用户先选智能体**：
     *   · 云端通道 → 只有一个主会话，直接打开
     *   · 其他通道 → 需要选智能体，返回 true 由界面弹选择器
     */
    /**
     * 在当前通道下新建会话。
     *
     * @return true 表示「该通道下有多个智能体，需要让用户选」，调用方应弹出
     *   只含**该通道**智能体的选择器；false 表示已直接建好/打开。
     *
     * # 为什么从「智能体清单」而不是「已有会话」推断
     *
     * 旧实现遍历 conversations 里出现过的 HostRef。于是本机有 3 个智能体、
     * 但一个会话都没建过时，集合为空 → 返回 true → 弹出**全通道**选择器
     * （含云端与远程），与「本机只在本地智能体里选」的预期不符。
     *
     * 现在直接读通道自己的清单：本机读 llmRepository，账号读已拉取的服务端
     * 智能体，远程按服务器逐台。
     *
     * 需要 suspend：本机用量来自 Room（getAgents 是挂起函数）。
     */
    suspend fun newConversationOnActiveHost(): Boolean {
        val channel = _activeHost.value ?: return true
        if (channel.isCloud) {
            openMainConversation()
            return false
        }
        val agents = agentsInChannel(channel)
        if (agents.size == 1) {
            openAgent(agents.first(), startNew = true)
            return false
        }
        // 0 个（还没拉取/没配置）或多个：交给调用方弹选择器
        return true
    }

    /**
     * 顶栏「+」：用当前智能体再开一个会话。
     *
     * 与 [newConversationOnActiveHost] 的差别：
     *   · 那个是「在当前通道里新建」，多个智能体时还得让用户选
     *   · 这个是「还是这个智能体，再来一条」，不产生任何选择
     *
     * 当前会话绑定的 agent 优先（`currentBotId` 里就是它），
     * 拿不到时退到通道里第一个可用的。
     */
    fun newConversationForCurrentAgent() {
        viewModelScope.launch {
            val s = _state.value
            // 云端只有一个主会话：没有「再来一条」这回事
            if (HostRef.of(s.currentConvId)?.isCloud == true ||
                _activeHost.value?.isCloud == true
            ) {
                openMainConversation()
                return@launch
            }
            // 当前会话的智能体：本机/服务端/远程都从 target_id 或 convId 推
            //
            // 必须用双参 of：单参版本对本地会话只给 (Local, null)，
            // 因为本地会话 id 里不含 agentId —— 它在 botId（bot-local-{agentId}）里。
            // 用单参会让 takeIf 恒失败，于是「点加号永远开第一个智能体的会话」。
            val currentAgent = HostRef.of(s.currentConvId, s.currentBotId)
                ?.takeIf { it.id != null }
                ?: agentsInChannel(_activeHost.value ?: HostRef.LocalChannel).firstOrNull()

            if (currentAgent != null) {
                createConversationFor(currentAgent)
                return@launch
            }

            // 没有任何可用智能体（例如远程未配置）：给出原因，
            // 不退化成「弹选择器」——那不是用户点这个按钮的意思。
            _state.value = _state.value.copy(
                error = when (_activeHost.value?.kind) {
                    HostKind.Remote -> "还没有可用的远程服务器，请先在设置里添加"
                    HostKind.Account -> "账号下还没有可用的服务端智能体"
                    else -> "还没有可用的智能体，请先创建或配置模型"
                }
            )
        }
    }

    /** 某通道下的全部可用宿主（每个智能体一个） */
    private suspend fun agentsInChannel(
        channel: com.cjhsy.linkzone.core.host.HostRef,
    ): List<com.cjhsy.linkzone.core.host.HostRef> = when (channel.kind) {
        com.cjhsy.linkzone.core.host.HostKind.Local ->
            llmRepository.getAgents().map {
                com.cjhsy.linkzone.core.host.HostRef.local(it.id)
            }
        com.cjhsy.linkzone.core.host.HostKind.Account ->
            // 先按已缓存的清单；缓存为空时现拉一次（切通道的第一下要能用，
            // MainScreen 的启动刷新可能与用户点击并发，不能只依赖它）。
            run {
                if (_harnessAgents.value.isEmpty() && !guestMode.value) {
                    harnessStore.listAgents()
                        .takeIf { it.isSuccess }
                        ?.let { _harnessAgents.value = it.data?.agents.orEmpty() }
                }
                _harnessAgents.value.map {
                    com.cjhsy.linkzone.core.host.HostRef.account(it.id)
                }
            }
        com.cjhsy.linkzone.core.host.HostKind.Remote ->
            // 远程按服务器查是网络请求：这里只给「已知的」。
            // 一台服务器时不猜智能体，直接让选择器去拉（选择器里会展开服务器）。
            remoteServers.servers.value
                .filter { it.enabled }
                .mapNotNull { srv ->
                    _remoteAgentNames.value.keys
                        .firstOrNull { it.startsWith("${srv.id}:") }
                        ?.substringAfter(':')
                        ?.let { com.cjhsy.linkzone.core.host.HostRef.remote(srv.id, it) }
                }
    }


    /**
     * 某台远程服务器上的智能体（选择器与命名用）。
     *
     * 不带缓存：远程配置刚改过、或服务器刚启动时，缓存会给出过期的名字。
     * 调用方都是「用户点了某个宿主」这类低频路径，多一次请求不心疼。
     */
    private suspend fun remoteAgentsFor(serverId: String): List<com.cjhsy.linkzone.data.remote.HarnessAgent> {
        val server = remoteServers.servers.value.firstOrNull { it.id == serverId }
            ?: return emptyList()
        val list = harnessStore.listRemoteAgents(server).getOrDefault(emptyList())
        // 顺手更新名字缓存：抽屉的分组标题要用（见 _remoteAgentNames 的说明）
        if (list.isNotEmpty()) {
            _remoteAgentNames.value = _remoteAgentNames.value + list.associate {
                com.cjhsy.linkzone.ui.drawer.ConversationHostGrouping.remoteKey(serverId, it.id) to it.name
            }
        }
        return list
    }

    /** 已启用的远程服务器（通道选择器逐台列出） */
    fun remoteServerList(): List<com.cjhsy.linkzone.core.host.RemoteServerConfig> =
        remoteServers.servers.value.filter { it.enabled }

    /** 已启用的远程服务器数量（抽屉底部「远程」段显示台数，决定是否弹选择器） */
    fun remoteServerCount(): Int = remoteServerList().size

    /** DeepSeek 聊天记录导入的一次性提示（由主界面以 Toast 消费） */
    private val _chatImportNotice = MutableStateFlow<String?>(null)
    val chatImportNotice: StateFlow<String?> = _chatImportNotice.asStateFlow()

    fun consumeChatImportNotice() {
        _chatImportNotice.value = null
    }

    /** 当前会话输入区上方的快捷指令：本地智能体按关联过滤；云端主会话显示独立的云端快捷指令 */
    val quickMessages: StateFlow<List<LlmQuickMessage>> = combine(
        _state,
        llmRepository.observeQuickMessages(),
        llmRepository.observeCloudQuickCommands()
    ) { s, local, cloud ->
        if (isLocalConvId(s.currentConvId)) {
            val ids = s.currentAgent?.quickMessageIds ?: emptySet()
            if (ids.isEmpty()) emptyList() else local.filter { it.id in ids }
        } else {
            // 输入栏 chips 只用到 id/title/content，映射复用 LlmQuickMessage 展示模型
            cloud.map { LlmQuickMessage(id = it.id, title = it.title, content = it.content) }
        }
    }.stateIn(viewModelScope, SharingStarted.Eagerly, emptyList())

    /** 可选模型列表（多模型重答选择器，打开选择器时加载） */
    private val _chatModels = MutableStateFlow<List<ChatModelOption>>(emptyList())
    val chatModels: StateFlow<List<ChatModelOption>> = _chatModels.asStateFlow()

    /** 全部技能（扩展面板勾选 enabledSkills） */
    val skills: StateFlow<List<LlmSkill>> = llmRepository.observeSkills()
        .stateIn(viewModelScope, SharingStarted.Eagerly, emptyList())

    /** 全部提示词模式 / 世界书 / 快捷指令（扩展面板关联多选用全量清单） */
    val allPrompts: StateFlow<List<LlmPrompt>> = llmRepository.observePrompts()
        .stateIn(viewModelScope, SharingStarted.Eagerly, emptyList())
    val allLorebooks: StateFlow<List<LlmLorebook>> = llmRepository.observeLorebooks()
        .stateIn(viewModelScope, SharingStarted.Eagerly, emptyList())
    val allQuickMessages: StateFlow<List<LlmQuickMessage>> = llmRepository.observeQuickMessages()
        .stateIn(viewModelScope, SharingStarted.Eagerly, emptyList())

    /** 全部 MCP 服务器（扩展面板勾选 mcpServers） */
    val mcpServers: StateFlow<List<com.cjhsy.linkzone.data.ai.mcp.McpServerConfig>> =
        llmRepository.observeMcpServers()
            .stateIn(viewModelScope, SharingStarted.Eagerly, emptyList())

    /** MCP 连接状态（配置 id → 状态） */
    val mcpStatus: StateFlow<Map<String, com.cjhsy.linkzone.data.ai.mcp.McpStatus>> =
        mcpManager.syncingStatus

    /** 搜索请求句柄：每次输入都取消上一次，避免旧结果覆盖新关键词 */
    private var searchJob: Job? = null

    /** 会话打开序号：收尾等待期间用户又点了别的会话时，只让最后一次生效 */
    private var openConvToken = 0

    /**
     * 生成中用户又发了消息的会话集合：这些会话当前轮结束后再跑一轮。
     * 按会话存：A 会话排队不能被 B 会话消费掉。
     */
    private val pendingDispatchConvs = java.util.concurrent.ConcurrentHashMap.newKeySet<String>()

    /**
     * 生成中插话队列（per 会话）：用户在本轮运行期间又发了消息时，
     * 消息本身照常落库/上屏，同时把这条「纠正文」塞进这里，
     * 引擎在**下一个 step 开头**取走并追加进上下文。
     *
     * # 为什么需要
     *
     * 模型跑工具调用的那几十秒里，用户常常发现方向错了（「别用 Python，改用 Go」）。
     * 没有这个队列，这句话只能等整轮结束作为新一轮发出，前面跑的工具全白费。
     *
     * # 为什么用队列而不是单个变量
     *
     * 一步之内用户可能连发两条（「等等」+「改用 Go」）。单变量会丢掉第一条。
     * 引擎每步 `remove` 一次取走全部，顺序即发送顺序。
     */
    private val steerQueues =
        java.util.concurrent.ConcurrentHashMap<String, java.util.concurrent.ConcurrentLinkedQueue<String>>()

    private fun steerQueueFor(convId: String) =
        steerQueues.getOrPut(convId) { java.util.concurrent.ConcurrentLinkedQueue() }

    /** 取走某会话当前累积的全部插话（引擎每步调用一次） */
    private fun drainSteers(convId: String): List<String> {
        val q = steerQueues[convId] ?: return emptyList()
        val out = mutableListOf<String>()
        while (true) {
            out += q.poll() ?: break
        }
        return out
    }

    /**
     * 本地会话自动标题跟踪：在集合中 = 标题仍是自动命名（首条消息截断），
     * AI 标题生成后仍可覆盖；用户手动重命名即移除锁定，AI 不再改标题。
     */
    private val autoTitledConvs = mutableSetOf<String>()

    /**
     * ask_user 挂起中的应答通道，**按会话**存。
     *
     * 并行生成时 A 会话在等作答、B 会话也在等，用单个变量会让后者的 finally
     * 把前者的通道清空（表现为「点了提交没反应」）。UI 只显示当前会话的那一个。
     */
    private val pendingAskUsers = java.util.concurrent.ConcurrentHashMap<String, CompletableDeferred<JsonElement>>()

    /** 工具审批挂起中的决定通道，按会话存（理由同上） */
    private val pendingToolApprovals = java.util.concurrent.ConcurrentHashMap<String, CompletableDeferred<Boolean>>()

    /**
     * 正在等待审批的请求内容，按会话存。
     *
     * # 为什么不能只放在 ChatState.toolApproval 里
     *
     * `pendingToolApprovals` 持有的是唤醒通道，但通道本身不含任何可展示内容。
     * 用户切到别的会话时 `toolApproval` 会被清掉（那是「当前会话」的字段），
     * 切回来若只从通道里读，拿不到工具名和参数——卡片就恢复不了。
     *
     * 一旦卡片恢复不了，`deferred.await()` 又没有超时，这个协程就再没有任何
     * 入口能被唤醒：界面永远停在「生成中」，耗时一直涨、字数不动。
     * 这正是用户看到的那个 bug 的成因。
     */
    private val pendingApprovalRequests = java.util.concurrent.ConcurrentHashMap<String, ToolApprovalRequest>()

    /**
     * 构造 ask_user 桥。**必须按会话构造**：桥挂起时用户可能已切到别的会话，
     * 用 `_state.value.currentConvId` 会把卡片挂到别人的会话上，也会把
     * 待确认角标记错会话。
     */
    private fun askUserBridgeFor(convId: String) =
        com.cjhsy.linkzone.data.ai.AskUserBridge { questions ->
            val deferred = CompletableDeferred<JsonElement>()
            pendingAskUsers[convId] = deferred
            setPending(convId, true, PendingSource.LOCAL_ASK)
            if (_state.value.currentConvId == convId) {
                _state.value = _state.value.copy(askUser = parseAskUserQuestions(questions))
            }
            try {
                deferred.await()
            } finally {
                pendingAskUsers.remove(convId)
                setPending(convId, false, PendingSource.LOCAL_ASK)
                if (_state.value.currentConvId == convId) {
                    _state.value = _state.value.copy(askUser = null)
                }
            }
        }

    /** 解析 ask_user 工具入参为 UI 模型（宽松解析：缺 id 自动补序号） */
    private fun parseAskUserQuestions(args: JsonElement): AskUserPrompt? {
        val items = runCatching { args.jsonObject["questions"]?.jsonArray }.getOrNull()
            ?: return null
        val questions = items.mapIndexedNotNull { idx, el ->
            runCatching {
                val obj = el.jsonObject
                val id = obj["id"]?.jsonPrimitive?.let { if (it is JsonNull) null else it.content }?.takeIf { it.isNotBlank() }
                    ?: "q$idx"
                val question = obj["question"]?.jsonPrimitive?.let { if (it is JsonNull) null else it.content }?.takeIf { it.isNotBlank() }
                    ?: return@runCatching null
                AskUserQuestion(
                    id = id,
                    question = question,
                    options = obj["options"]?.jsonArray
                        ?.mapNotNull { it.jsonPrimitive.let { p -> if (p is JsonNull) null else p.content } }
                        .orEmpty(),
                    selectionType = obj["selection_type"]?.jsonPrimitive?.let { if (it is JsonNull) null else it.content } ?: "text"
                )
            }.getOrNull()
        }
        if (questions.isEmpty()) return null
        return AskUserPrompt(toolCallId = "", questions = questions)
    }

    /** 提交追问答案：{问题id: 答案}（多选/自定义文本以「、」拼接） */
    fun submitAskUser(answers: Map<String, String>) {
        val payload = buildJsonObject {
            answers.forEach { (id, answer) -> put(id, answer) }
        }
        pendingAskUsers[_state.value.currentConvId]?.complete(payload)
    }

    /** 跳过追问：以提示语作答，模型可据此继续或改述 */
    fun skipAskUser() {
        pendingAskUsers[_state.value.currentConvId]?.complete(buildJsonObject {
            put("_skipped", "The user skipped these questions. Continue with reasonable assumptions.")
        })
    }

    /**
     * 工具调用审批（RikkaHub 式调用前确认）：置入 UI 状态并挂起，等用户点「批准/拒绝」。
     *
     * # 为什么审批请求存在 map 里而不是只存 [ChatState.toolApproval]
     *
     * 用户可能切到别的会话。旧实现只把审批写进 `_state.toolApproval`，
     * 而 `_state` 是**单个当前会话**的状态——切走就被下一个会话覆盖，
     * 切回来也找不回。
     *
     * 后果比「卡丢了」严重：`deferred.await()` 没有超时，而清除 `toolApproval`
     * 的 finally 里有 `if (currentConvId == convId)` 守卫。切走之后这个守卫不成立，
     * 界面上的卡片不会消失（它属于新会话的状态，本来就不该有），
     * 但**那个会话的协程永久挂起** → `isGenerating` 恒为 true →
     * 生成永远不结束，界面上一直转圈、字数不动、耗时却还在涨。
     *
     * 现在请求按 convId 存在 [pendingApprovalRequests]：切回该会话时从 map 恢复卡片，
     * 与「生成中的气泡」用同一套机制（[generatingBubbles]）。
     *
     * # 用户停止生成
     *
     * 协程取消 → `await` 抛 CancellationException → 工具链路向上传播 → 走收尾。
     * 所以「停止」按钮始终能解开这个挂起，不会因为审批而卡死。
     */
    private suspend fun awaitToolApproval(convId: String, call: UIMessagePart.Tool): Boolean {
        val deferred = CompletableDeferred<Boolean>()
        val request = ToolApprovalRequest(
            toolCallId = call.toolCallId,
            toolName = call.toolName,
            summary = summarizeToolInput(call.toolName, call.input),
            input = call.input,
        )
        pendingToolApprovals[convId] = deferred
        // 按会话存：切走再切回来，卡片还在
        pendingApprovalRequests[convId] = request
        setPending(convId, true, PendingSource.LOCAL_APPROVAL)
        if (_state.value.currentConvId == convId) {
            _state.value = _state.value.copy(toolApproval = request)
        }
        try {
            return deferred.await()
        } finally {
            pendingToolApprovals.remove(convId)
            pendingApprovalRequests.remove(convId)
            setPending(convId, false, PendingSource.LOCAL_APPROVAL)
            // 只清当前会话的卡片。别的会话那张属于它自己，
            // 由它切回来时从 pendingApprovalRequests 恢复。
            if (_state.value.currentConvId == convId) {
                _state.value = _state.value.copy(toolApproval = null)
            }
        }
    }

    /** 批准/拒绝待执行的工具调用；alwaysAllow=记住该工具为「允许」，后续不再询问 */
    fun resolveToolApproval(approved: Boolean, alwaysAllow: Boolean = false) {
        // harness 会话：审批在服务端，必须 POST 回传而不是唤醒本地挂起的工具
        if (currentHost()?.isServer == true) {
            resolveHarnessApproval(approved, alwaysAllow)
            return
        }
        val convId = _state.value.currentConvId
        if (approved && alwaysAllow) {
            _state.value.toolApproval?.toolName?.let {
                toolPermissions.set(it, ToolPermission.Allow)
            }
        }
        pendingToolApprovals[convId]?.complete(approved)
    }

    /**
     * 回答一次服务端工具的审批请求。
     *
     * `alwaysAllow` 映射到 scope=session：服务端会记住「本会话内同名工具不再询问」。
     * 批准后服务端从事件日志续跑（[brain.Decide]），正文继续走同一条 SSE。
     */
    private fun resolveHarnessApproval(approved: Boolean, alwaysAllow: Boolean) {
        val req = _state.value.toolApproval ?: return
        val convId = _state.value.currentConvId
        val isRemote = com.cjhsy.linkzone.data.repository.HarnessChatStore.isRemoteConvId(convId)
        // 卡片和 map 一起清：只清 `_state` 会在切走后留下一条旧请求，
        // 下次进这个会话又弹一张已经点过的卡（点了没反应，因为服务端已裁决）。
        pendingApprovalRequests.remove(convId)
        _state.value = _state.value.copy(toolApproval = null, generating = true)
        viewModelScope.launch {
            val outcome = if (approved) "allowed-once" else "rejected"
            val scope = if (approved && alwaysAllow) "session" else "once"
            if (isRemote) {
                runCatching {
                    harnessStore.remoteApprove(convId, req.toolCallId, outcome, scope)
                }.onFailure { e ->
                    _state.value = _state.value.copy(
                        error = e.message ?: "审批提交失败",
                        generating = false,
                    )
                }
                return@launch
            }
            val (agentId, conv) = com.cjhsy.linkzone.data.repository.HarnessChatStore
                .splitConvId(convId) ?: return@launch
            val env = harnessStore.approve(agentId, conv, req.toolCallId, outcome, scope)
            if (!env.isSuccess) {
                _state.value = _state.value.copy(
                    error = env.message ?: "审批提交失败",
                    generating = false,
                )
            }
        }
    }

    /** 工具入参 → 审批卡片的一句话摘要（命令/路径等关键参数）；解析失败回退原始入参截断 */
    private fun summarizeToolInput(toolName: String, input: String): String = runCatching {
        val obj = json.parseToJsonElement(input).jsonObject
        fun str(key: String): String? =
            (obj[key] as? JsonPrimitive)?.let { if (it is JsonNull) null else it.content }
        when (toolName) {
            "workspace_shell" -> str("command")
            "workspace_write_file" -> buildString {
                append(str("path") ?: "?")
                str("text")?.let { append("（写入 ${it.length} 字符）") }
            }
            "workspace_edit_file" -> str("path")
            else -> obj.entries.take(3).joinToString("  ") { (k, v) ->
                "$k=${v.toString().take(60)}"
            }
        }?.ifBlank { null }
    }.getOrNull() ?: input.take(120)

    /** ask_user_for_photo 挂起中的应答通道，按会话存（理由同 [pendingAskUsers]） */
    private val pendingAskPhotos = java.util.concurrent.ConcurrentHashMap<String, CompletableDeferred<JsonElement>>()

    /** 按会话构造选图桥（理由同 [askUserBridgeFor]） */
    private fun askPhotoBridgeFor(convId: String) =
        com.cjhsy.linkzone.data.ai.AskPhotoBridge { reason ->
            val deferred = CompletableDeferred<JsonElement>()
            pendingAskPhotos[convId] = deferred
            setPending(convId, true, PendingSource.LOCAL_PHOTO)
            if (_state.value.currentConvId == convId) {
                _state.value = _state.value.copy(askPhotoReason = reason)
            }
            try {
                deferred.await()
            } finally {
                pendingAskPhotos.remove(convId)
                setPending(convId, false, PendingSource.LOCAL_PHOTO)
                if (_state.value.currentConvId == convId) {
                    _state.value = _state.value.copy(askPhotoReason = null)
                }
            }
        }

    /**
     * 用户在 Photo Picker 选完图：拷贝到缓存后以 file:// 回传工具。
     * 在 IO 线程拷贝，避免大图卡主线程。
     */
    fun submitAskPhoto(uri: android.net.Uri) {
        val convId = _state.value.currentConvId
        val deferred = pendingAskPhotos[convId] ?: return
        viewModelScope.launch(kotlinx.coroutines.Dispatchers.IO) {
            val payload = runCatching { copyPickedPhotoToCache(uri) }
                .map { file ->
                    buildJsonObject {
                        put("url", "file://${file.absolutePath}")
                        put("display_name", file.name)
                    }
                }
                .getOrElse {
                    buildJsonObject { put("cancelled", true) }
                }
            if (_state.value.currentConvId == convId) {
                _state.value = _state.value.copy(askPhotoReason = null)
            }
            pendingAskPhotos.remove(convId)
            deferred.complete(payload)
        }
    }

    /** 用户跳过选图 */
    fun cancelAskPhoto() {
        pendingAskPhotos[_state.value.currentConvId]?.complete(buildJsonObject { put("cancelled", true) })
    }

    /** Photo Picker 的 content:// 拷进应用缓存，返回真实文件（vision/OCR 链路统一走 file://） */
    private fun copyPickedPhotoToCache(uri: android.net.Uri): java.io.File {
        val resolver = appContext.contentResolver
        val name = runCatching {
            resolver.query(uri, arrayOf(android.provider.OpenableColumns.DISPLAY_NAME), null, null, null)
                ?.use { c -> if (c.moveToFirst()) c.getString(0) else null }
        }.getOrNull()
        val ext = (name?.substringAfterLast('.', "")
            ?: resolver.getType(uri)?.substringAfter("image/", ""))
            .orEmpty()
            .takeIf { it.length in 2..5 } ?: "jpg"
        val dir = java.io.File(appContext.cacheDir, "photo_asks").apply { mkdirs() }
        val target = java.io.File(dir, "pick_${System.currentTimeMillis()}.$ext")
        resolver.openInputStream(uri)?.use { input ->
            target.outputStream().use { output -> input.copyTo(output) }
        } ?: error("Cannot open picked photo: $uri")
        return target
    }

    /** 上传中被用户删除的媒体消息 clientId（不含 local- 前缀），上传完成后放弃发送 */
    private val cancelledUploads = java.util.Collections.synchronizedSet(HashSet<String>())

    /** 本人 linkzone_id（判定消息归属 + 生成会话 id） */
    private var myId: String = ""

    /**
     * App 前后台监听：回前台时探活 WS + HTTP 增量同步。
     * 后台期间系统会挂起网络/CPU，WS 必断或假死——
     * 消息不会丢（回复已落库），回前台这里把断连期间的消息/未读补回来。
     */
    /**
     * App 是否在前台。
     *
     * 只在「生成结束时要不要弹通知」这一处用到：用户正看着屏幕时
     * 消息已经在眼前，再弹一条只会挡视线。
     */
    @Volatile
    private var appInForeground = true

    /** 完成提醒的偏好（设备级，不随登出清空） */
    private val notifyPrefs by lazy {
        com.cjhsy.linkzone.core.storage.NotifyPrefs(appContext)
    }

    private val appLifecycleObserver = object : DefaultLifecycleObserver {
        override fun onStart(owner: androidx.lifecycle.LifecycleOwner) {
            appInForeground = true
            // 回到前台时收掉「回复已完成」：用户已经看到了
            com.cjhsy.linkzone.service.TurnDoneNotifier.clear(appContext)
            // 游客模式没有 WS 连接，也没有云端会话可补拉：直接跳过。
            // 否则每次回到前台都会打一次注定 401 的 loadConversations，
            // 在无网络/无账号时表现为「一直转圈」。
            if (guestMode.value) return
            socketManager.resume()
            syncAfterReconnect()
        }

        override fun onStop(owner: androidx.lifecycle.LifecycleOwner) {
            appInForeground = false
        }
    }

    /**
     * 生成结束时的完成提醒。
     *
     * 三条件同时满足才弹：用户开了开关、App 在后台、这轮不是被用户主动
     * 中断（主动停止的人知道自己停了，不需要通知）。
     */
    private fun notifyTurnDoneIfNeeded(convName: String, interrupted: Boolean) {
        if (appInForeground) return
        if (interrupted) return
        if (!notifyPrefs.notifyOnTurnDone) return
        com.cjhsy.linkzone.service.TurnDoneNotifier.notifyDone(appContext, convName)
    }

    /**
     * 游客模式（未登录）。
     *
     * 本地智能体是 BYO-API-Key 的纯本机功能，和「有没有 LinkZone 账号」
     * 毫无关系。旧实现在拿不到 linkzone_id 时直接 `return@launch`，
     * 于是不注册就用不了本地 AI——等于把免登录的本地能力锁在注册墙后面。
     *
     * 必须在 `init` 之前声明：Kotlin 按声明顺序初始化属性，
     * 声明在 init 之后会被读到 null。
     */
    private val guestMode = MutableStateFlow(false)

    /** 是否游客模式（未登录、只用本地智能体）。UI 用它隐藏云端入口。 */
    val isGuest: StateFlow<Boolean> = guestMode.asStateFlow()

    init {
        ProcessLifecycleOwner.get().lifecycle.addObserver(appLifecycleObserver)
        viewModelScope.launch {
            socketManager.events.collect { event ->
                // 单个事件处理异常绝不能杀死收集协程：一旦死掉，回显/回复/重连事件全部失联，
                // 表现为「发送成功但气泡一直转圈，只能手动刷新」（发送走 socket 不受影响）
                runCatching { handleSocketEvent(event) }
            }
        }
        viewModelScope.launch {
            // 本地智能体不依赖账号：先建默认智能体，游客也能立刻开聊。
            // 顺序不能反——旧实现把它放在「拿不到 myId 就 return」之后，
            // 没登录时连一个默认智能体都不会被创建。
            runCatching { llmRepository.ensureDefaultAgent() }

            // 优先用其他页面已拉取的 profile 缓存，避免启动重复请求。
            //
            // 没有 token 时**绝不能发请求**：服务端会回 401，EnvelopeSupport 见到
            // auth 错误就 markExpired()，把 sessionExpired 永久置为 true。
            // 游客态本就没有会话，这个「失效」是伪造的——但它是全局标志，
            // 用户随后进设置页/我的页就会看到「登录已过期」并被弹到登录页。
            val profile = userRepository.profile.value
                ?: if (userRepository.isLoggedIn()) userRepository.loadProfile().getOrNull() else null
            myId = profile?.linkzoneId ?: userRepository.currentUserId()

            if (myId.isBlank()) {
                // 无账号 → 游客模式：只跑本地智能体，不碰云端任何东西
                guestMode.value = true
                myId = GUEST_SENDER_ID
                // 启动装配整体兜住：bootstrap 内部有 Room 写入、会话恢复、
                // 云端拉列表。任何一步在断网/脏数据时抛异常，都不会再冒到
                // 主线程把进程打死（见 SafeCoroutineScope 的说明）。
                //
                // 失败时必须把 loading 复位：否则输入栏永久转圈、无法使用。
                runCatching {
                    restoreActiveHost()
                    bootstrapGuestConversations()
                }.onFailure { e ->
                    android.util.Log.e("LZC-boot", "游客模式启动装配失败", e)
                    _state.value = _state.value.copy(
                        loading = false,
                        error = e.toUserMessage("加载本地会话失败"),
                    )
                }
                return@launch
            }
            // 同上：整段兜住，失败也要把 loading 复位。
            runCatching {
                restoreActiveHost()
                bootstrapConversations()
            }.onFailure { e ->
                android.util.Log.e("LZC-boot", "启动装配失败", e)
                _state.value = _state.value.copy(
                    loading = false,
                    error = e.toUserMessage("加载会话失败"),
                )
            }
            // 只在本机以外才连云端：默认通道现在是本机，
            // 打开 App 就建 WS 会让「只想用本机」的人白耗电和流量。
            runCatching {
                if (_activeHost.value?.requiresAccount == true) socketManager.connect()
            }
        }
    }

    /**
     * 恢复上次使用的宿主（启动时调用一次）。
     *
     * 与 dsh-go 一致：activeHost 持久化，下次启动直接回到上次的宿主。
     * 恢复失败（智能体已删除 / 未登录时选了云端）时退回默认。
     */
    /**
     * 恢复上次使用的宿主（启动时调用一次）。
     *
     * 与 dsh-go 一致：activeHost 持久化，下次启动回到上次的通道。
     * 没有任何历史值时（首次安装 / 存储被清）**一律落本机**，
     * 不看登录态——见 [_activeHost] 的说明。
     */
    private fun restoreActiveHost() {
        val saved = com.cjhsy.linkzone.core.host.HostRef.decode(llmPrefs.getString(KEY_ACTIVE_HOST))
        val fallback = com.cjhsy.linkzone.core.host.HostRef.LocalChannel
        // 统一成通道形态：旧版本存的是带 agentId 的完整形态，
        // 这里 channel() 一次，避免「升级后列表只剩一个智能体」。
        val host = (saved ?: fallback).channel()
        // 游客态不允许停在需要账号的通道上
        val safe = if (guestMode.value && host.requiresAccount) fallback else host
        _activeHost.value = safe
    }

    // ============ 会话管理 ============

    /**
     * 游客模式的启动引导：只碰本机数据，一条网络请求都不发。
     *
     * 和 [bootstrapConversations] 的差别只在「有没有云端这一步」：
     * 有会话就打开最近那个；一个都没有时**不报错**（旧逻辑会写
     * "会话不可用"，游客看到会以为是故障），而是留空，
     * 由界面引导「新建对话 / 配置 API」。
     */
    private suspend fun bootstrapGuestConversations() {
        _state.value = _state.value.copy(loading = true, error = null)
        // 进程上次死在生成中：库里留着的 sys.pending 占位气泡要改写成「已中断」。
        // 必须在加载消息之前做，否则用户先看到一条永远转圈的气泡。
        runCatching {
            val n = localStore.settleStalePending()
            if (n > 0) android.util.Log.d("LZC-recover", "settled $n stale pending bubble(s)")
        }
        if (_state.value.currentConvId.isBlank()) {
            val latest = localStore.getConversations()
                .maxByOrNull { com.cjhsy.linkzone.core.time.toEpochMillis(it.lastTime) }
            if (latest != null) {
                openConv(latest)
            }
        }
        // 一条会话都没有时也要开一个空的。
        //
        // # 为什么必须建
        //
        // ready 只在 openConv 里被置 true，而输入栏与空态的建议胶囊都读它。
        // 首次安装（游客 + 本机通道 + 零会话）如果不建，界面会停在
        // ready=false：输入框禁用、建议点不动，用户面对一个死页面。
        //
        // 旧实现能跑是因为默认通道是「账号」，bootstrapConversations 里的
        // ensureConversation 会建出云端主会话。改成默认本机后就露出来了。
        //
        // 直接建 + openConv，而不是调 createLocalConversation：后者内部
        // 又起了一个协程，本函数随后的 loading=false 会先执行，造成竞争。
        if (_state.value.currentConvId.isBlank()) {
            val agent = llmRepository.getAgents().firstOrNull()
            if (agent != null) {
                openConv(localStore.createConversation(agent))
            }
            // agent 为 null 说明默认智能体还没建好（ensureDefaultAgent 失败）：
            // 此时留空但不报错，界面会引导去配置。
        }
        _state.value = _state.value.copy(loading = false)
    }

    /**
     * 启动引导：离线优先，先秒开缓存/本地会话，再做云端主会话引导。
     *
     * 云端有且只有一个主会话（conv-{myId}-linkzone-bot，bot=linkzone-bot）。
     * 连不上云端时不能卡在加载态，也不能把用户从本地智能体会话里拽走：
     * 1. 先用本地缓存直接开会话（云端主会话缓存优先，其次最近的本地会话），不等待网络；
     * 2. 网络引导限时执行（清理遗留会话 + ensure 主会话）；
     * 3. 只有用户仍停在自动打开的云端会话（或还没打开任何会话）时才切到主会话，
     *    用户在本地智能体会话里聊天时绝不跳转。
     */
    private suspend fun bootstrapConversations() {
        _state.value = _state.value.copy(loading = true, error = null)
        // 同 bootstrapGuestConversations：进程死在生成中时，库里的占位气泡要改写成「已中断」
        runCatching {
            val n = localStore.settleStalePending()
            if (n > 0) android.util.Log.d("LZC-recover", "settled $n stale pending bubble(s)")
        }
        // 冷启动先显缓存：会话列表立即有内容，离线也能打开主会话看到消息
        if (serverConvs.value.isEmpty()) {
            serverConvs.value = sortConvs(cloudStore.getConversations())
        }
        // 已经打开会话（如手动重试）就不抢，尊重用户当前所在会话
        if (_state.value.currentConvId.isBlank()) {
            // _activeHost 初始就是 LocalChannel，不再有「宿主未确定」的阶段，
            // 所以这里只需按通道挑最近一条。
            val channel = _activeHost.value
            val cachedTarget = conversations.value
                .filter { ConversationHostGrouping.hostOf(it).belongsTo(channel) }
                .maxByOrNull { com.cjhsy.linkzone.core.time.toEpochMillis(it.lastTime) }
            if (cachedTarget != null) openConv(cachedTarget)
        }
        // 本机通道下一条会话都没有时开一个空的。
        //
        // ready 只在 openConv 里置 true；不建的话输入栏永久禁用。默认通道
        // 改成「本机」后，登录用户若从没在本机聊过就会撞上这个状态。
        // 云端通道不在这里建：主会话由下面的 ensureConversation 负责。
        if (_state.value.currentConvId.isBlank() && _activeHost.value?.isLocal == true) {
            val agent = llmRepository.getAgents().firstOrNull()
            if (agent != null) openConv(localStore.createConversation(agent))
        }
        val autoOpenedConvId = _state.value.currentConvId

        // 网络引导限时：离线/服务不可达时最多等 5s，之后照常使用本地智能体
        val main = withTimeoutOrNull(BOOTSTRAP_TIMEOUT_MS) {
            chatRepository.deleteAllConversations(keepMain = true)
            chatRepository.ensureConversation(myId, MAIN_BOT_ID, MAIN_CONV_NAME).getOrNull()
        }
        if (main != null) {
            refreshConvList()
            val current = _state.value.currentConvId
            // 只有当前宿主是云端、且用户仍停在自动打开的会话（或没打开会话）时才切主会话。
            // 用户在本地/服务端宿主的会话里聊天时绝不跳转——那是切宿主才能做的事。
            val onCloudHost = _activeHost.value?.isCloud != false
            val maySwitch = onCloudHost && (
                current.isBlank() ||
                    (current == autoOpenedConvId && !isLocalConvId(current))
                )
            if (maySwitch && current != main.id) openConv(main)
        } else {
            // 离线分支：只在**云端通道**下才报错。
            //
            // 原来这里无条件写 CHAT_CONV_UNAVAILABLE，于是用户停在本机/远程
            // 通道时，只要云端不可达就会在聊天页顶部弹出红色错误条——
            // 而那条路径上本地智能体完全可用。这不是「提示」，是误报。
            val onCloudHost = _activeHost.value?.isCloud != false
            if (onCloudHost && _state.value.currentConvId.isBlank()) {
                _state.value = _state.value.copy(
                    loading = false,
                    error = ErrorMessages.CHAT_CONV_UNAVAILABLE
                )
            } else {
                _state.value = _state.value.copy(loading = false)
            }
        }
    }

    /**
     * 会话列表排序：置顶优先，其余按最近时间倒序。
     *
     * 必须归一化时间戳再比较：`lastTime` 混着毫秒（新建本地会话
     * `System.currentTimeMillis()`）与微秒（`touch(msg.timestamp)`、服务端 `UnixMicro`）。
     * 直接比原始值会让微秒值恒大于毫秒值 —— 刚建的本地会话会被排到一年前的
     * 服务端会话后面。见 [com.cjhsy.linkzone.core.time.toEpochMillis]。
     */
    private fun sortConvs(convs: List<ConvItem>): List<ConvItem> =
        convs.sortedWith(
            compareByDescending<ConvItem> { it.pinned }
                .thenByDescending { com.cjhsy.linkzone.core.time.toEpochMillis(it.lastTime) }
        )

    /**
     * 打开唯一云端主会话：列表里已有则直接切换；缺失（被清理/未创建）则重新 ensure 后打开。
     * 已在主会话时为 no-op，避免重复加载。云端不再支持"新建对话"，一切云端入口都汇聚到此。
     */
    fun openMainConversation() {
        // 游客模式没有云端主会话：明确拒绝而不是发一个必然失败的请求。
        if (guestMode.value) {
            _state.value = _state.value.copy(error = ErrorMessages.GUEST_NO_CLOUD)
            return
        }
        viewModelScope.launch {
            switchHostSilently(HostRef.Cloud)
            val existing = serverConvs.value.firstOrNull { isMainConv(it.id) }
            if (existing != null) {
                if (existing.id != _state.value.currentConvId) openConv(existing)
                return@launch
            }
            chatRepository.ensureConversation(myId, MAIN_BOT_ID, MAIN_CONV_NAME).onSuccess { conv ->
                refreshConvList()
                openConv(conv)
            }.onFailure { e ->
                _state.value = _state.value.copy(error = e.toUserMessage("打开云端对话失败"))
            }
        }
    }

    /**
     * 新建本地智能体会话（引擎选择器「本地智能体」）：
     * 完全脱离服务器——会话/消息只存本机 Room（[LocalChatStore]），
     * 智能体回复由本机流式生成后直接落本地库。
     */
    /**
     * 新建「服务端智能体」会话（harness 引擎）。
     *
     * 与 [createLocalConversation] 的区别只在数据源：
     *   · 本地智能体：消息由本机 providerManager 生成，落 Room
     *   · 服务端智能体：消息由服务端 harness 生成，经 SSE 推来再落 Room
     *
     * 会话 id 前缀 `harness-`，与 `local-conv-` / `conv-` 三者互不误判。
     */
    fun createHarnessConversation(agentId: String, agentName: String) {
        viewModelScope.launch {
            val conv = harnessStore.create(agentId, agentName)
            // 新建会话即切到该服务端智能体：会话列表随 activeHost 换成它的历史
            switchHostSilently(com.cjhsy.linkzone.core.host.HostRef.account(agentId))
            // 新会话立刻出现在抽屉：会话列表来自 localStore 的 Flow，
            // upsert 后自动发射新值，这里不需要手动触发。
            openConv(conv)
        }
    }

    /**
     * 切换宿主但不重开会话（调用方随后自己 openConv）。
     *
     * 与 [selectHost] 的差别只在「要不要自动打开会话」。这里同样必须先收尾—— 
     * 新建会话的场景下旧宿主可能正在生成，不收尾会让流式回包写进新会话。
     * 但调用方（createLocalConversation 等）本身已在协程里，所以这里不用
     * 再起协程，直接挂起调用方即可。
     */
    private suspend fun switchHostSilently(host: HostRef) {
        if (_activeHost.value == host) return
        _activeHost.value = host
        llmPrefs.putString(KEY_ACTIVE_HOST, host.encode())
        settleAllGenerations()
    }

    /** 服务端可用智能体列表（抽屉「服务端智能体」分组用） */
    private val _harnessAgents = MutableStateFlow<List<com.cjhsy.linkzone.data.remote.HarnessAgent>>(emptyList())
    val harnessAgents: StateFlow<List<com.cjhsy.linkzone.data.remote.HarnessAgent>> = _harnessAgents.asStateFlow()

    /**
     * 远程智能体名缓存：`serverId:agentId → 名称`。
     *
     * # 为什么要缓存
     *
     * 抽屉给远程会话分组时要显示智能体名。名字只能从各台服务器拉
     * （`/admin/agents`），而抽屉每秒可能重组多次——不能每次都发请求。
     *
     * # 什么时候失效
     *
     * 不主动失效。智能体改名是低频动作，而这里只影响分组标题；
     * 用户切到该通道或重启 App 时自然刷新。为它加定时器不值得。
     */
    private val _remoteAgentNames = MutableStateFlow<Map<String, String>>(emptyMap())
    val remoteAgentNames: StateFlow<Map<String, String>> = _remoteAgentNames.asStateFlow()

    /** 拉取服务端智能体清单（登录后进引擎选择器时调用） */
    fun refreshHarnessAgents() {
        if (guestMode.value) return
        viewModelScope.launch {
            harnessStore.listAgents()
                .let { env ->
                    if (env.isSuccess) _harnessAgents.value = env.data?.agents.orEmpty()
                }
        }
    }

    /**
     * 发送一条消息到服务端智能体会话。
     *
     * 与本地生成不同，这里**不等待回复**：
     *   · prompt 只返回 accepted 回执
     *   · 正文经 SSE 的 assistant/message 事件到达，由 [startHarnessStream] 落库
     *
     * 所以发送后气泡会先出现用户消息，AI 气泡要等几秒（模型调用时间）。
     */
    fun sendHarness(text: String): Boolean {
        val s = _state.value
        if (!s.ready || text.isBlank()) return false
        if (com.cjhsy.linkzone.core.host.HostRef.of(s.currentConvId)?.isServer != true) return false
        val convId = s.currentConvId
        val isRemote = com.cjhsy.linkzone.data.repository.HarnessChatStore.isRemoteConvId(convId)
        // 我的账号通道才需要 (agentId, conv)；远程通道从 convId 里拆 serverId
        val parts = if (isRemote) null else com.cjhsy.linkzone.data.repository.HarnessChatStore
            .splitConvId(convId)
        if (!isRemote && parts == null) return false

        // 先落用户气泡：SSE 回放会带来同 seq 的 user/message，
        // 但用户发完立刻要看到自己的消息，不能等回放。
        val now = System.currentTimeMillis()
        val msg = MessageItem(
            id = UUID.randomUUID().toString(),
            convId = convId,
            senderId = myId,
            senderName = "我",
            segments = listOf(Segments.text(text)),
            content = text,
            isSelf = true,
            timestamp = now * 1000,
        )
        appendMessage(msg)
        clearCompletedTodosForNewTurn(convId)
        _state.value = _state.value.copy(error = null, generating = true)
        viewModelScope.launch { localStore.insertMessage(msg); localStore.touch(convId, text.take(40), now * 1000) }

        viewModelScope.launch {
            if (isRemote) {
                // 远程通道：走那台服务器的 admin 端点
                runCatching { harnessStore.remotePrompt(convId, text, emptyList()) }
                    .onFailure { e ->
                        _state.value = _state.value.copy(
                            error = e.message ?: "发送失败",
                            generating = false,
                        )
                    }
                    .onSuccess {
                        markRunning(convId = convId, running = true, source = RuntimeSource.HARNESS_FOREGROUND)
                    }
                return@launch
            }
            val (agentId, conv) = parts!!
            val env = harnessStore.prompt(agentId, conv, text, emptyList())
            if (!env.isSuccess) {
                _state.value = _state.value.copy(
                    error = env.message ?: "发送失败",
                    generating = false,
                )
            } else {
                // 已受理：服务端开始跑本轮（抽屉据此显示「运行中」）
                markRunning(convId = convId, running = true, source = RuntimeSource.HARNESS_FOREGROUND)
            }
        }
        return true
    }

    /**
     * 生成中的占位气泡（按会话）：切回仍在生成的会话时用于重建气泡。
     */
    private val generatingBubbles = java.util.concurrent.ConcurrentHashMap<String, MessageItem>()

    /**
     * 仍在流式生成的消息 id。
     *
     * 流式快照会节流落库（见 [persistStreamingSnapshot]）；收尾时从这里移除，
     * 避免一个延迟的落库任务把最终内容覆盖回半截快照。置为并发集合是因为
     * 收尾在 NonCancellable 里、落库在 viewModelScope 里，两边会并发访问。
     */
    private val streamingMsgIds: MutableSet<String> =
        java.util.Collections.newSetFromMap(
            java.util.concurrent.ConcurrentHashMap<String, Boolean>()
        )

    /** 每条消息上次流式快照落库的时间（毫秒），用于节流 */
    private val lastStreamPersistAt = java.util.concurrent.ConcurrentHashMap<String, Long>()

    /**
     * 切回仍在生成的会话时，把后台生成中的占位气泡补回消息流。
     *
     * 后台生成时 `appendMessage(placeholder)` 被 isCurrent 守卫跳过（那时用户
     * 在别的会话），气泡只存在于 [pendingBotPlaceholders]。不补的话，切回来
     * 会看到「停止按钮 + 没有正在更新的回复」。
     */
    private fun restoreGeneratingBubble(convId: String) {
        if (_state.value.currentConvId != convId) return
        val msg = generatingBubbles[convId]
            ?: pendingBotPlaceholders.values.lastOrNull { it.convId == convId }
            ?: return
        if (_state.value.messages.any { it.id == msg.id }) return
        appendMessage(msg)
    }

    /** 当前会话的 harness 事件流 Job（切会话时取消，避免多连接） */
    private var harnessJob: kotlinx.coroutines.Job? = null

    /** 上一条前台 harness 会话（切换时据此把它转入后台流） */
    private var previousHarnessConvId: String? = null

    /**
     * 后台会话的 SSE 流（真正的并发）。
     *
     * # 为什么这层是必要的
     *
     * 服务端本来就支持多会话并发：`SessionHub.begin` 按 SessionKey 各自加锁，
     * 每条连接独立订阅。但客户端只有一个 [harnessJob]，切会话就 cancel，
     * 于是「让它在后台跑着，我去问另一个」变成不可能——轮次还在服务端执行，
     * 事件却没人收了。
     *
     * 这里给**每个非当前会话**维护一条流，事件直接落 Room（[HarnessChatStore.ingest]），
     * 不碰 `_state.messages`。用户回到该会话时由 `openConv` 的
     * `reloadHarnessMessages` 从库读出来，所以不需要任何「后台缓冲」。
     *
     * 本地智能体不在此列：它的流式生成直接改 `_state.messages`
     * （只有 showStreamingBubble 带 convId 守卫），并发需要给 385 行加守卫，
     * 收益不抵风险。
     */
    private val backgroundStreams = mutableMapOf<String, kotlinx.coroutines.Job>()

    /**
     * 会话运行态（运行中 / 待确认）的唯一事实源。
     *
     * 本地生成、harness 前台流、harness 后台流是三个独立的「持有者」，
     * 各自用 [RuntimeSource] 标记持有；只有全部释放才会真正变空闲。
     * 这样 `stopBackgroundStreams()` 只释放 harness 来源，不会误清
     * 仍在跑的本机会话。
     */
    private val runtime = com.cjhsy.linkzone.core.host.ConvRuntimeRegistry()

    /** 每个会话的活动状态（抽屉筛选与角标的数据源） */
    val convActivities: StateFlow<Map<String, Set<com.cjhsy.linkzone.core.host.ConvActivity>>> =
        combine(activeConversations, runtime.runningIds, runtime.pendingIds) { convs, running, pending ->
            com.cjhsy.linkzone.core.host.ConvActivityState.of(convs, running, pending)
        }.stateIn(viewModelScope, SharingStarted.Eagerly, emptyMap())

    /**
     * 为指定会话维持一条后台事件流（幂等）。
     *
     * 仅用于**非当前**会话：当前会话走 [startHarnessStream]，
     * 因为它要更新 `_state.messages` 做流式渲染。
     */
    private fun ensureBackgroundStream(convId: String) {
        if (backgroundStreams[convId]?.isActive == true) return
        val isRemote = com.cjhsy.linkzone.data.repository.HarnessChatStore.isRemoteConvId(convId)
        // 远程会话不需要 (agentId, conv)：remoteEvents 自己从 convId 拆
        val (agentId, conv) = if (isRemote) {
            ("" to "")
        } else {
            com.cjhsy.linkzone.data.repository.HarnessChatStore
                .splitConvId(convId) ?: return
        }
        val agentName = conversations.value.firstOrNull { it.id == convId }?.name.orEmpty()

        backgroundStreams[convId] = viewModelScope.launch {
            runCatching {
                // 远程会话走另一台服务器（admin 端点 + 那台的 token）
                val src = if (isRemote) harnessStore.remoteEvents(convId, from = 0L)
                          else harnessStore.events(agentId, conv, from = 0L)
                src.collect { ev ->
                    if (ev is com.cjhsy.linkzone.data.remote.HarnessStreamEvent.Event) {
                        handleBackgroundHarnessEvent(convId, agentName, ev)
                    } else if (ev is com.cjhsy.linkzone.data.remote.HarnessStreamEvent.Failed) {
                        // 后台流断开：不重连（服务端日志是权威，下次进会话会全量回放）
                        markRunning(convId, false, RuntimeSource.HARNESS_BACKGROUND)
                    }
                }
            }
        }
    }

    /**
     * 后台会话收到一条事件：只落库 + 打状态标记，不碰 UI 状态。
     *
     * 未读的判定放在这里而不是界面层：只有「不是当前会话」才可能是未读，
     * 而本函数只会被后台流调用。
     */
    private suspend fun handleBackgroundHarnessEvent(
        convId: String,
        agentName: String,
        ev: com.cjhsy.linkzone.data.remote.HarnessStreamEvent.Event,
    ) {
        val e = ev.event
        when (e.kind) {
            com.cjhsy.linkzone.data.remote.HarnessEventKind.ASSISTANT_MESSAGE -> {
                harnessStore.ingest(convId, agentName, e)
                markRunning(convId, false, RuntimeSource.HARNESS_BACKGROUND)
                localStore.bumpUnread(convId)
            }
            com.cjhsy.linkzone.data.remote.HarnessEventKind.USER_MESSAGE -> {
                harnessStore.ingest(convId, agentName, e)
            }
            com.cjhsy.linkzone.data.remote.HarnessEventKind.TURN_INTERRUPTED -> {
                markRunning(convId, false, RuntimeSource.HARNESS_BACKGROUND)
            }
            com.cjhsy.linkzone.data.remote.HarnessEventKind.APPROVAL_ASKED -> {
                setPending(convId, true, PendingSource.HARNESS)
                localStore.bumpUnread(convId)
                /*
                 * 把审批请求按会话存下来。
                 *
                 * # 旧实现只打 pending 标记，后果是「切回来什么都没有」
                 *
                 * 用户切到别的会话（或 App 进后台），这条后台流收到
                 * APPROVAL_ASKED 时只调了 setPending —— 抽屉里能看到「待确认」
                 * 小点，但点进来**卡片不出现**：审批请求本身没存，`_state` 里
                 * 也没有它（后台流不碰 UI 状态）。
                 *
                 * 而这张卡是唯一的入口：annotation 在服务端等着回传，
                 * 界面上没有任何按钮能让它继续 —— 用户看到的就是「说要点我，
                 * 点进来却什么都没有」，这一轮永远停住。
                 *
                 * 存进 pendingApprovalRequests 后，openConv 的服务端分支
                 * 会像本地分支那样把它放回 `_state.toolApproval`。
                 */
                pendingApprovalRequests[convId] = ToolApprovalRequest(
                    toolCallId = e.approvalId,
                    toolName = e.toolName.ifBlank { "工具调用" },
                    summary = e.reason.ifBlank { e.input.take(120) },
                    input = e.input,
                )
            }
            com.cjhsy.linkzone.data.remote.HarnessEventKind.APPROVAL_DECIDED -> {
                setPending(convId, false, PendingSource.HARNESS)
                // 服务端已裁决（可能超时自动放行/拒绝）：本地这份请求作废，
                // 否则切回来会弹一张点了没反应的旧卡。
                pendingApprovalRequests.remove(convId)
            }
            else -> Unit
        }
    }

    /**
     * 运行态来源。同一条会话可能被多个来源同时持有，
     * 只有全部释放才真正变为空闲（详见 [com.cjhsy.linkzone.core.host.ConvRuntimeRegistry]）。
     */
    private object RuntimeSource {
        /** 本机 / 本地智能体的流式生成 */
        const val LOCAL = "local"

        /** harness 当前前台流（正在屏幕上跑的那个会话） */
        const val HARNESS_FOREGROUND = "harness-fg"

        /** harness 后台流（用户切走、轮次仍在服务端跑） */
        const val HARNESS_BACKGROUND = "harness-bg"
    }

    /**
     * 待确认来源。
     *
     * 三个本地挂起点各用一个 key：同一轮里可能先挂工具审批、批准后又挂
     * ask_user 追问。共用一个 key 会「后一个挂上、前一个结束就清掉」，
     * 表现为抽屉「待确认」闪一下就没了。
     */
    private object PendingSource {
        const val LOCAL_ASK = "local-ask"
        const val LOCAL_APPROVAL = "local-approval"
        const val LOCAL_PHOTO = "local-photo"
        const val HARNESS = "harness"
    }

    private fun markRunning(
        convId: String,
        running: Boolean,
        source: String = RuntimeSource.LOCAL,
    ) = runtime.markRunning(convId, source, running)

    private fun setPending(
        convId: String,
        pending: Boolean,
        source: String = PendingSource.LOCAL_ASK,
    ) = runtime.markPending(convId, source, pending)

    /**
     * 停掉所有后台流（离开主界面 / 切换宿主时调用）。
     *
     * 服务端轮次不受影响：断开 SSE 只是不再收事件，日志仍在追加。
     *
     * 只释放 harness 来源的运行态：本机会话的生成是另一条命，仍在跑，
     * 无差别清空会让抽屉「运行中」整个消失（旧实现的事故）。
     */
    private fun stopBackgroundStreams() {
        backgroundStreams.values.forEach { it.cancel() }
        backgroundStreams.clear()
        runtime.releaseSource(RuntimeSource.HARNESS_BACKGROUND)
        runtime.releaseSource(RuntimeSource.HARNESS_FOREGROUND)
        runtime.releaseSource(PendingSource.HARNESS)
    }


    /**
     * 打开当前 harness 会话的事件流。
     *
     * from=0：每次进会话都从头回放。服务端日志是 append-only 的权威源，
     * 回放几页就够（服务端一次最多 20 页 × 200 条）；本地 Room 只是缓存，
     * 用 seq 派生 id 幂等覆盖，重复回放不会产生重复气泡。
     *
     * # 三类事件的渲染策略
     *
     * - **落盘事件**（user/assistant/tool/result）→ 写 Room，刷新列表。
     * - **chunk**（seq=0，不落盘）→ 只更新内存里的「流式中气泡」。
     *   服务端明确「chunk 只推不落盘」，所以断连后这些不会再回来；
     *   重连时会直接收到完整的 assistant/message，用 seq 派生 id 落库，
     *   流式气泡随之被真实消息替换（[streamingId] 与 [msgId] 不同，
     *   所以要在拿到最终消息时主动移除流式气泡）。
     * - **approval/asked** → 弹审批卡，用户点击后 POST 回服务端。
     */
    private fun startHarnessStream() {
        val s = _state.value
        if (com.cjhsy.linkzone.core.host.HostRef.of(s.currentConvId)?.isServer != true) return
        val convId = s.currentConvId
        val isRemote = com.cjhsy.linkzone.data.repository.HarnessChatStore.isRemoteConvId(convId)
        // 我的账号通道需要 (agentId, conv)；远程通道从 convId 拆，事件流走远程客户端
        val (agentId, conv) = if (isRemote) {
            ("" to "")
        } else {
            com.cjhsy.linkzone.data.repository.HarnessChatStore
                .splitConvId(convId) ?: return
        }
        val agentName = s.currentName
        // 切走前把旧会话转成后台流：它的轮次还在服务端跑，直接 cancel 会让
        // 事件无人接收（用户回来才补，期间抽屉看不到「运行中」）。
        harnessJob?.let { old ->
            val oldConvId = previousHarnessConvId
            if (old.isActive && !oldConvId.isNullOrBlank() && oldConvId != convId) {
                ensureBackgroundStream(oldConvId)
            }
            old.cancel()
        }
        previousHarnessConvId = convId
        // 当前会话不再需要后台流（否则同一会话双连接，事件重复落库）
        backgroundStreams.remove(convId)?.cancel()

        // 流式累积器：本轮（turn）内的文本/思考/工具/审批，跨事件共享
        var streamText = StringBuilder()
        var streamReasoning = StringBuilder()
        var streamTools = mutableListOf<com.cjhsy.linkzone.data.repository.ToolTrace>()
        var streamStartTs = 0L
        /**
         * 上一次真正刷新过气泡的内容指纹。
         *
         * 服务端通道每收到一个 token 就推一个 ASSISTANT_CHUNK 事件，
         * 而 showStreamingBubble 会重建三个段 + 复制整条消息列表。
         * 本地通道有 40~140ms 节流，这条路径**一点都没有**——同样是流式，
         * 「我的账号」通道比本机更卡，原因就在这里。
         *
         * 用「文本长度 + 思考长度 + 工具数」当指纹：这三项任一变化才重建，
         * 同时把刷新间隔按 streamThrottleMs 分档，长回答自动降频。
         */
        var lastBubbleAt = 0L
        var lastBubbleKey = ""

        harnessJob = viewModelScope.launch {
            val src = if (isRemote) harnessStore.remoteEvents(convId, from = 0L)
                      else harnessStore.events(agentId, conv, from = 0L)
            src.collect { ev ->
                if (_state.value.currentConvId != convId) return@collect
                when (ev) {
                    is com.cjhsy.linkzone.data.remote.HarnessStreamEvent.Event -> {
                        val e = ev.event
                        when (e.kind) {
                            com.cjhsy.linkzone.data.remote.HarnessEventKind.ASSISTANT_CHUNK -> {
                                // seq=0：不落库，只更新内存气泡
                                if (streamStartTs == 0L) streamStartTs = System.currentTimeMillis() * 1000
                                streamText.append(e.text)
                                streamReasoning.append(e.reasoning)
                                // 节流 + 脏检查：见 lastBubbleKey 的说明
                                val now = System.currentTimeMillis()
                                val key = "${streamText.length}:${streamReasoning.length}:${streamTools.size}"
                                if (key != lastBubbleKey &&
                                    now - lastBubbleAt >=
                                    com.cjhsy.linkzone.ai.exec.streamThrottleMs(streamText.length)
                                ) {
                                    lastBubbleKey = key
                                    lastBubbleAt = now
                                    showStreamingBubble(
                                        convId, agentName, streamText, streamReasoning, streamTools, streamStartTs
                                    )
                                }
                            }

                            com.cjhsy.linkzone.data.remote.HarnessEventKind.TOOL_CALL -> {
                                e.calls.forEach { c ->
                                    if (streamTools.none { it.callId == c.id }) {
                                        streamTools.add(
                                            com.cjhsy.linkzone.data.repository.ToolTrace(
                                                callId = c.id, name = c.name, input = c.input,
                                            )
                                        )
                                    }
                                }
                                if (streamStartTs == 0L) streamStartTs = System.currentTimeMillis() * 1000
                                showStreamingBubble(convId, agentName, streamText, streamReasoning, streamTools, streamStartTs)
                            }

                            com.cjhsy.linkzone.data.remote.HarnessEventKind.TOOL_RESULT -> {
                                val idx = streamTools.indexOfFirst { it.callId == e.toolCallId }
                                if (idx >= 0) {
                                    streamTools[idx] = streamTools[idx].copy(
                                        output = e.output,
                                        ok = e.state != "failed" && e.state != "denied",
                                    )
                                }
                                showStreamingBubble(convId, agentName, streamText, streamReasoning, streamTools, streamStartTs)
                            }

                            com.cjhsy.linkzone.data.remote.HarnessEventKind.APPROVAL_ASKED -> {
                                setPending(convId, true, PendingSource.HARNESS)
                                // 审批卡挂在界面上，不进历史。带上 approvalId 供回传。
                                //
                                // 同时写进 pendingApprovalRequests：这张卡可能
                                // 因为用户切走而被清掉（`_state` 是当前会话的），
                                // 存一份才能在切回来时恢复。后台流走的是同一个
                                // map，两条路径的恢复逻辑才对得上。
                                val req = ToolApprovalRequest(
                                    toolCallId = e.approvalId,
                                    toolName = e.toolName.ifBlank { "工具调用" },
                                    summary = e.reason.ifBlank { e.input.take(120) },
                                    input = e.input,
                                )
                                pendingApprovalRequests[convId] = req
                                _state.value = _state.value.copy(toolApproval = req)
                            }

                            com.cjhsy.linkzone.data.remote.HarnessEventKind.APPROVAL_DECIDED -> {
                                setPending(convId, false, PendingSource.HARNESS)
                                pendingApprovalRequests.remove(convId)
                                _state.value = _state.value.copy(toolApproval = null)
                            }

                            else -> {
                                // user/message、assistant/message、turn/interrupted 等：落库
                                harnessStore.ingest(convId, agentName, e, streamTools.toList())
                                if (e.kind == com.cjhsy.linkzone.data.remote.HarnessEventKind.ASSISTANT_MESSAGE ||
                                    e.kind == com.cjhsy.linkzone.data.remote.HarnessEventKind.TURN_INTERRUPTED
                                ) {
                                    // 本轮结束：清空累积器，移除临时流式气泡
                                    markRunning(convId, false, RuntimeSource.HARNESS_FOREGROUND)
                                    streamText = StringBuilder()
                                    streamReasoning = StringBuilder()
                                    streamTools = mutableListOf()
                                    streamStartTs = 0L
                                    // 复位节流状态：下一轮的首个 chunk 必须立刻上屏，
                                    // 否则会等上一轮残留的时间戳，看起来像「卡住不动」
                                    lastBubbleAt = 0L
                                    lastBubbleKey = ""
                                    clearStreamingBubble()
                                }
                                reloadHarnessMessages(convId)
                            }
                        }
                    }

                    is com.cjhsy.linkzone.data.remote.HarnessStreamEvent.Ready -> {
                        // 回放结束：若服务端 head 为 0，说明这是全新会话，无历史可显
                        if ((_state.value.currentConvId == convId) && _state.value.messages.isEmpty()) {
                            _state.value = _state.value.copy(loading = false)
                        }
                    }

                    is com.cjhsy.linkzone.data.remote.HarnessStreamEvent.Failed -> {
                        if (_state.value.currentConvId == convId) {
                            _state.value = _state.value.copy(
                                error = ev.message ?: "服务端智能体连接中断",
                                generating = false,
                            )
                        }
                    }

                    is com.cjhsy.linkzone.data.remote.HarnessStreamEvent.Closed -> Unit
                    is com.cjhsy.linkzone.data.remote.HarnessStreamEvent.Status -> Unit
                    is com.cjhsy.linkzone.data.remote.HarnessStreamEvent.ApprovalRaw -> Unit
                }
            }
        }
    }

    /** 把流式累积内容渲染成一条临时气泡（不落库，替换同 id 的旧值） */
    private fun showStreamingBubble(
        convId: String,
        agentName: String,
        text: StringBuilder,
        reasoning: StringBuilder,
        tools: List<com.cjhsy.linkzone.data.repository.ToolTrace>,
        timestamp: Long,
    ) {
        if (_state.value.currentConvId != convId) return
        val bubble = harnessStore.buildStreaming(
            convId = convId,
            agentName = agentName,
            text = text.toString(),
            reasoning = reasoning.toString(),
            tools = tools,
            timestamp = if (timestamp > 0) timestamp else System.currentTimeMillis() * 1000,
        )
        val id = bubble.id
        val list = _state.value.messages.filterNot { it.id == id } + bubble
        _state.value = _state.value.copy(messages = list, generating = true)
    }

    private fun clearStreamingBubble() {
        val id = harnessStore.streamingId(_state.value.currentConvId)
        val list = _state.value.messages.filterNot { it.id == id }
        _state.value = _state.value.copy(messages = list, generating = false)
    }

    private suspend fun reloadHarnessMessages(convId: String) {
        val (items, _) = localStore.loadMessagesPage(convId, before = null)
        if (_state.value.currentConvId == convId) {
            _state.value = _state.value.copy(messages = items, loading = false)
        }
    }

    fun createLocalConversation(agent: LlmAgent) {
        viewModelScope.launch {
            val conv = localStore.createConversation(agent)
            // 新建会话后**保持通道级** host（Local, id=null）。
            //
            // 之前这里是 HostRef(Local, agent.id)：智能体级 host 会让
            // activeConversations 的 belongsTo 只放行「这一个智能体」的会话，
            // 抽屉里其他智能体的历史全部消失，必须手动切一次引擎才回来。
            //
            // 用户点「+」的意思是「再开一条」，不是「只看这个智能体」。
            // 抽屉按智能体分组，本来就要求列表里有多个智能体的会话。
            switchHostSilently(HostRef.LocalChannel)
            // 预设对话（RikkaHub presetMessages）：新建会话时注入为用户/助手消息
            if (agent.presetMessages.isNotEmpty()) {
                val baseTs = System.currentTimeMillis() * 1000
                agent.presetMessages.forEachIndexed { i, preset ->
                    val isUser = preset.role.equals("user", ignoreCase = true)
                    localStore.insertMessage(
                        MessageItem(
                            id = UUID.randomUUID().toString(),
                            convId = conv.id,
                            senderId = if (isUser) "me" else LOCAL_BOT_PREFIX + agent.id,
                            senderName = if (isUser) "" else agent.name.ifBlank { "AI" },
                            segments = listOf(Segments.markdown(preset.content)),
                            content = preset.content,
                            isSelf = isUser,
                            timestamp = baseTs + i
                        )
                    )
                }
                localStore.touch(conv.id, agent.presetMessages.last().content.take(NAME_MAX_LEN), baseTs)
            }
            openConv(conv)
        }
    }

    /**
     * 导入 DeepSeek 聊天记录（JSON / JSONL / ZIP）。
     * 自动查找名为「DeepSeek」的本地智能体，不存在则新建；会话全部挂到该智能体下。
     * 会话 id 由来源稳定生成，重复导入同一文件时跳过已有会话。
     */
    fun importDeepSeekChats(uri: android.net.Uri) {
        viewModelScope.launch {
            try {
                val fileName = withContext(Dispatchers.IO) {
                    runCatching {
                        appContext.contentResolver.query(
                            uri,
                            arrayOf(android.provider.OpenableColumns.DISPLAY_NAME),
                            null, null, null
                        )?.use { cursor -> if (cursor.moveToFirst()) cursor.getString(0) else null }
                    }.getOrNull()
                } ?: uri.lastPathSegment.orEmpty()

                val agent = ensureDeepSeekAgent()
                var importedCount = 0
                var skipped = 0
                var latest: ConvItem? = null

                // 流式逐会话解析 + 分批落库：峰值内存只保留一批会话，大导出文件不再 OOM
                withContext(Dispatchers.IO) {
                    val batch = mutableListOf<ImportConversation>()
                    suspend fun flushBatch() {
                        if (batch.isEmpty()) return
                        val result = localStore.importConversations(agent, batch.toList())
                        importedCount += result.imported.size
                        skipped += result.skipped
                        result.imported.maxByOrNull { it.lastTime }?.let { c ->
                            val prev = latest
                            if (prev == null || c.lastTime > prev.lastTime) latest = c
                        }
                        batch.clear()
                    }

                    val input = appContext.contentResolver.openInputStream(uri)
                        ?: error("无法读取所选文件")
                    input.use { stream ->
                        for (chat in DeepSeekChatImporter.parseStreaming(fileName, stream)) {
                            toImportConversation(chat, agent)?.let { conv ->
                                batch += conv
                                if (batch.size >= IMPORT_BATCH_SIZE) flushBatch()
                            }
                        }
                    }
                    flushBatch()
                }

                if (importedCount == 0 && skipped == 0) {
                    error("没有解析到可导入的会话，请确认是 DeepSeek 导出的 JSON / ZIP 文件")
                }
                _chatImportNotice.value = buildString {
                    append("已导入 $importedCount 个会话到「${agent.name}」")
                    if (skipped > 0) append("，跳过 $skipped 个已导入会话")
                }
                // 打开最近导入的会话，便于立即确认结果
                latest?.let { openConv(it) }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                _chatImportNotice.value = "导入失败：${e.toUserMessage("未知错误")}"
            }
        }
    }

    /** 按名称复用/新建 DeepSeek 智能体（名称大小写不敏感） */
    private suspend fun ensureDeepSeekAgent(): LlmAgent {
        llmRepository.getAgents()
            .firstOrNull { it.name.trim().equals("DeepSeek", ignoreCase = true) }
            ?.let { return it }
        val agent = LlmAgent(
            name = "DeepSeek",
            avatarEmoji = "🐋",
            systemPrompt = "你是 DeepSeek 智能助手，请用简体中文友好、准确地回答用户的问题。",
            createdAt = System.currentTimeMillis(),
        )
        llmRepository.upsertAgent(agent)
        return agent
    }

    /** 解析结果 → 本地会话实体参数（会话/消息 id 稳定，时间补齐为严格递增） */
    private fun toImportConversation(chat: ImportedChat, agent: LlmAgent): ImportConversation? {
        if (chat.messages.isEmpty()) return null
        val sourceKey = chat.sourceId?.takeIf { it.isNotBlank() }
            ?: "${chat.title}|${chat.createdAt ?: 0L}|${chat.messages.first().content.take(120)}"
        val convId = LOCAL_CONV_PREFIX + "dsim-" +
            UUID.nameUUIDFromBytes(sourceKey.toByteArray(Charsets.UTF_8)).toString()
        val explicitTimes = chat.messages.mapNotNull { it.timestamp?.takeIf { t -> t > 0 } }
        val anchor = listOfNotNull(chat.createdAt, explicitTimes.minOrNull()).minOrNull()
            ?: System.currentTimeMillis()
        var previous = 0L
        val messages = chat.messages.mapIndexed { index, msg ->
            val raw = msg.timestamp?.takeIf { it > 0 } ?: (anchor + index * 1000L)
            val timestamp = if (previous > 0 && raw <= previous) previous + 1 else raw
            previous = timestamp
            val isSelf = msg.role == "user"
            MessageItem(
                id = "$convId-m$index",
                convId = convId,
                senderId = if (isSelf) "me" else LOCAL_BOT_PREFIX + agent.id,
                senderName = if (isSelf) "" else agent.name,
                segments = listOf(Segments.markdown(msg.content)),
                content = msg.content,
                isSelf = isSelf,
                timestamp = timestamp,
            )
        }
        val last = messages.last()
        return ImportConversation(
            id = convId,
            name = chat.title.trim().ifBlank { "DeepSeek 对话" }.take(RENAME_MAX_LEN),
            createdAt = chat.createdAt ?: messages.first().timestamp,
            lastTime = last.timestamp,
            lastMsg = last.content.take(NAME_MAX_LEN),
            messages = messages,
        )
    }

    /** bot-local-{agentId}（或旧格式 bot-local-{agentId}:{suffix}）→ agentId */
    private fun extractAgentId(botId: String): String =
        botId.removePrefix(LOCAL_BOT_PREFIX).substringBefore(':')

    /** 切换到指定会话 */
    fun switchConversation(convId: String) {
        val conv = conversations.value.firstOrNull { it.id == convId } ?: return
        if (conv.id == _state.value.currentConvId) return
        viewModelScope.launch { openConv(conv) }
    }

    /**
     * 删除会话（长按抽屉会话项）。
     *
     * 三类会话都能删，但方式不同：
     *   · 本地 / 服务端 / 远程 → 本地 Room（消息缓存 + 会话行）
     *   · 云端 → 后端 + 本地缓存（后端是权威）
     *
     * 原来这里一刀切 `if (!isLocalConvId) return`，于是云端与服务端智能体的
     * 会话在长按菜单里能看到「删除」，点了却弹「云端对话不可删除」——
     * 菜单允许、执行拒绝，是最让人困惑的组合。
     */
    fun deleteConversation(convId: String) {
        if (convId.isBlank()) return
        viewModelScope.launch {
            val wasCurrent = _state.value.currentConvId == convId
            // 删除会话：先停掉它自己的生成任务（不影响其他会话）
            settleGeneration(convId)
            val host = com.cjhsy.linkzone.core.host.HostRef.of(convId)
            if (host?.isCloud == true) {
                // 云端：后端删除失败就不动本地缓存，否则界面显示已删、刷新又回来
                val res = chatRepository.deleteConversation(convId)
                if (res.isFailure) {
                    _state.value = _state.value.copy(
                        error = res.exceptionOrNull()?.toUserMessage("删除云端会话失败")
                            ?: "删除云端会话失败"
                    )
                    return@launch
                }
                // 本地缓存镜像：只保留后端仍存在的
                val kept = serverConvs.value.filterNot { it.id == convId }
                serverConvs.value = sortConvs(kept)
                cloudStore.pruneConversations(kept.map { it.id })
            } else {
                // 本地 / 服务端 / 远程：消息缓存与会话行都在 Room
                localStore.deleteConversation(convId)
            }
            // 清掉这个 id 的活动标记与它的后台流。
            // 不能用 stopBackgroundStreams()：那会停掉其他会话的流并清空
            // 全部 running 标记（别的会话可能还在跑）。
            // 删除会话：释放它的全部运行态持有者（不能只按某个来源释放，
            // 否则别的来源残留会让已删会话仍出现在「运行中」里）
            runtime.releaseConv(convId)
            backgroundStreams.remove(convId)?.cancel()
            if (wasCurrent) {
                // 优先切到同通道里剩下的会话；一个都没有就开一个空的。
                // 留空会让 ready 停在 false（输入栏禁用），所以宁可新建。
                val remaining = conversations.value
                    .filter { it.id != convId }
                    // 用与抽屉分组同一个判定（hostOf 是双参版，能从 target_id
                    // 还原本地会话的 agentId）。单参 HostRef.of(id) 对本地会话
                    // 只给 (Local, null)，跨智能体的比较会失效。
                    .filter { ConversationHostGrouping.hostOf(it).belongsTo(_activeHost.value) }
                val next = remaining.maxByOrNull { it.lastTime }
                if (next != null) {
                    openConv(next)
                } else {
                    val channel = _activeHost.value
                    if (channel?.isCloud == true) {
                        openMainConversation()
                    } else {
                        channel?.let { ch -> agentsInChannel(ch).firstOrNull() }
                            ?.let { createConversationFor(it) }
                    }
                }
            }
        }
    }

    /**
     * 清空云端主会话聊天记录（保留会话本身）。
     * 清空后当前消息列表置空，会话列表该会话摘要复位。
     */
    fun clearMainConversation() {
        val convId = serverConvs.value.firstOrNull { isMainConv(it.id) }?.id
            ?: _state.value.currentConvId.takeIf { isMainConv(it) }
            ?: return
        viewModelScope.launch {
            chatRepository.clearMessages(convId)
                .onSuccess {
                    cloudStore.clearMessages(convId)
                    cloudStore.resetConversationMeta(convId)
                    if (_state.value.currentConvId == convId) {
                        _state.value = _state.value.copy(messages = emptyList())
                    }
                    updateConvInList(convId) { it.copy(last_msg = "", unread = 0) }
                }
                .onFailure { _state.value = _state.value.copy(error = it.toUserMessage(ErrorMessages.CHAT_CLEAR_FAIL)) }
        }
    }

    /** 打开会话：切换当前状态 + 加载历史 + 已读 + 刷新列表未读 */
    private suspend fun openConv(conv: ConvItem) {
        val token = ++openConvToken
        // 切会话**不再中断**本机生成：用户在 A 会话的问题可以继续跑，
        // 他去看 B 会话即可（抽屉「运行中」就是为此存在的）。
        // 只把界面状态切过去；A 的流式刷新由 updateLocalBotBubble 的 convId 守卫拦住。
        if (token != openConvToken) return
        if (com.cjhsy.linkzone.core.host.HostRef.of(conv.id)?.isServer == true) {
            // 服务端智能体会话：本地只存消息缓存，权威在服务端事件日志。
            _state.value = _state.value.copy(
                currentConvId = conv.id,
                currentBotId = conv.target_id,
                currentName = conv.name.ifBlank { NEW_CONV_NAME },
                currentAgent = null,
                agentOverridden = false,
                messages = emptyList(),
                loading = true,
                ready = true,
                hasMore = false,
                generating = isGenerating(conv.id),
                /*
                 * 切回一个「服务端在等你审批」的会话：卡片必须恢复。
                 *
                 * 漏了这句就是用户报的那个 bug —— 后台流收到了 APPROVAL_ASKED
                 * （抽屉也打了「待确认」点），但审批请求只进了 map、没进
                 * `_state`，于是切进来看到的是一张空界面：没有卡片，也就没有
                 * 任何按钮能让服务端那一轮继续。
                 *
                 * 这里与本地分支用同一个 map、同一句恢复，两条路径不再有分叉。
                 */
                toolApproval = pendingApprovalRequests[conv.id],
                error = null,
                todos = todoStore.load(conv.id),
                /*
                 * 轨迹跟着会话走：不清的话，切到 B 会话点开轨迹会看到
                 * A 会话的段落（或上一轮那根已经封口的条）。这和 todos/goal
                 * 是同一类状态 —— 它们都必须与 currentConvId 同时切换。
                 *
                 * 本地生成中切走再切回：轨迹会从空重新长（引擎事件按
                 * convId 过滤，切回来时已经错过前半段）。这是可接受的有损：
                 * 宁可少一段，也不能显示别的会话的数据冒充这一轮。
                 */
                liveTrace = TurnTrace(),
                goal = goalStore.load(conv.id),
            )
            // 先显本地缓存（秒开），再开 SSE 回放覆盖
            reloadHarnessMessages(conv.id)
            startHarnessStream()
            localStore.clearUnread(conv.id)
            return
        }
        if (isLocalConvId(conv.id)) {
            // 本地会话：加载绑定的 Agent，并叠加会话级覆盖配置（仅本会话生效）
            val localAgent = llmRepository.getAgent(extractAgentId(conv.target_id))
            val overrideAgent = localAgent?.let { base ->
                localStore.getAgentOverrideJson(conv.id)?.let { raw ->
                    runCatching {
                        json.decodeFromString(LlmAgent.serializer(), raw).copy(id = base.id)
                    }.getOrNull()
                }
            }
            _state.value = _state.value.copy(
                currentConvId = conv.id,
                currentBotId = conv.target_id,
                currentName = conv.name.ifBlank { NEW_CONV_NAME },
                currentAgent = overrideAgent ?: localAgent,
                agentOverridden = overrideAgent != null,
                messages = emptyList(),
                loading = true,
                ready = true,
                hasMore = false,
                // 该会话可能在后台继续生成：切回来时停止按钮要还在
                generating = isGenerating(conv.id),
                generatingStartedAt = if (isGenerating(conv.id)) System.currentTimeMillis() else 0L,
                // 切回一个「正在等你审批」的会话：卡片必须恢复。
                //
                // 丢掉这张卡不是「少个提示」——`awaitToolApproval` 里的
                // `deferred.await()` 没有超时，卡片不见就意味着没有任何入口能
                // 唤醒它，协程永久挂起，界面上永远停在「生成中」。
                // 这正是「生成中 6:31 一直在走、字数却不动」的成因。
                toolApproval = pendingApprovalRequests[conv.id],
                error = null,
                todos = todoStore.load(conv.id),
                /*
                 * 轨迹跟着会话走：不清的话，切到 B 会话点开轨迹会看到
                 * A 会话的段落（或上一轮那根已经封口的条）。这和 todos/goal
                 * 是同一类状态 —— 它们都必须与 currentConvId 同时切换。
                 *
                 * 本地生成中切走再切回：轨迹会从空重新长（引擎事件按
                 * convId 过滤，切回来时已经错过前半段）。这是可接受的有损：
                 * 宁可少一段，也不能显示别的会话的数据冒充这一轮。
                 */
                liveTrace = TurnTrace(),
                goal = goalStore.load(conv.id),
            )
            loadHistory()
            // 切回一个仍在后台生成的会话：把占位气泡放回去，否则用户只看到
            // 停止按钮，正文却停在切走前的那一刻（流式刷新还在继续，只是
            // updateLocalBotBubble 找不到目标消息而静默丢弃）。
            if (isGenerating(conv.id)) restoreGeneratingBubble(conv.id)
            localStore.clearUnread(conv.id)
            return
        }
        _state.value = _state.value.copy(
            currentConvId = conv.id,
            currentBotId = conv.target_id,
            currentName = conv.name.ifBlank { NEW_CONV_NAME },
            currentAgent = null,
            messages = emptyList(),
            loading = true,
            ready = true,
            hasMore = false,
            generating = false,
            error = null,
            todos = todoStore.load(conv.id),
            /*
             * 轨迹跟着会话走：不清的话，切到 B 会话点开轨迹会看到
             * A 会话的段落（或上一轮那根已经封口的条）。这和 todos/goal
             * 是同一类状态 —— 它们都必须与 currentConvId 同时切换。
             *
             * 本地生成中切走再切回：轨迹会从空重新长（引擎事件按
             * convId 过滤，切回来时已经错过前半段）。这是可接受的有损：
             * 宁可少一段，也不能显示别的会话的数据冒充这一轮。
             */
            liveTrace = TurnTrace(),
            goal = goalStore.load(conv.id),
        )
        // QQ 式本地为主：缓存有消息则零等待渲染（不转圈），网络回来后静默覆盖
        val cached = cloudStore.loadMessagesPage(conv.id, before = null)
        if (_state.value.currentConvId != conv.id) return
        if (cached.first.isNotEmpty()) {
            _state.value = _state.value.copy(
                loading = false,
                messages = cached.first,
                hasMore = cached.second
            )
        }
        loadHistory()
        chatRepository.markRead(conv.id)
        // 本地列表立即清未读，后台再同步一次
        updateConvInList(conv.id) { it.copy(unread = 0) }
        cloudStore.clearUnread(conv.id)
        refreshConvList()
    }

    private suspend fun refreshConvList() {
        // 游客模式没有云端会话：跳过请求，否则每次进会话都打一次注定 401 的调用
        if (guestMode.value) return
        chatRepository.loadConversations().onSuccess { convs ->
            val list = convs.filter { it.type == "private" }
            serverConvs.value = sortConvs(list)
            // 刷新结果镜像进缓存（幂等），并清掉服务端已不存在的残留会话
            cloudStore.upsertConversations(list)
            cloudStore.pruneConversations(list.map { it.id })
        }
    }

    // ============ WS 事件 ============

    private fun handleSocketEvent(event: ChatSocketManager.Event) {
        when (event) {
            is ChatSocketManager.Event.Connected -> {
                _state.value = _state.value.copy(connected = true)
                syncAfterReconnect()
            }

            is ChatSocketManager.Event.Disconnected -> {
                _state.value = _state.value.copy(connected = false)
            }

            is ChatSocketManager.Event.ChatMessage -> {
                if (event.senderId.isEmpty()) return
                if (event.receiverId != myId) return
                // 自己消息的服务端回显：用于替换 local- 乐观气泡（确认送达），
                // 不做未读累加
                val isSelfEcho = event.senderId == myId

                // conv_id 缺失（旧服务端/异常推送）：按用户唯一云端主会话规则推导，
                // 而不是碰运气塞进当前打开的会话（会把别的会话的消息串进来）
                val convId = event.convId.ifEmpty { "conv-$myId-$MAIN_BOT_ID" }
                // 本地会话不产生服务器事件：防御性跳过
                if (isLocalConvId(convId)) return
                val preview = event.text.ifBlank {
                    extractPreview(event.segments)
                }

                if (convId != _state.value.currentConvId) {
                    // 自己消息的回显不属于当前会话：说明本地气泡在别的会话，
                    // 跳过即可（切过去时全量历史会拿到正式消息）
                    if (isSelfEcho) return
                    // 其他会话的回复：仅累加未读/预览，不插入消息流
                    val known = serverConvs.value.any { it.id == convId }
                    updateConvInList(convId) { c ->
                        c.copy(
                            unread = c.unread + 1,
                            last_msg = preview.ifBlank { c.last_msg },
                            lastTime = event.timestamp.takeIf { it > 0 } ?: c.lastTime
                        )
                    }
                    // 列表里没有该会话（可能在其他设备创建）：刷新列表而不是丢消息
                    if (!known && convId.isNotBlank()) {
                        viewModelScope.launch { refreshConvList() }
                    }
                    return
                }

                val msg = MessageItem(
                    id = event.messageId,
                    convId = convId,
                    senderId = event.senderId,
                    senderName = event.senderName,
                    segments = event.segments,
                    content = event.text,
                    isSelf = isSelfEcho,
                    timestamp = event.timestamp
                )

                if (convId != _state.value.currentConvId) {
                    // 自己消息的回显不属于当前会话：说明本地气泡在别的会话，
                    // 跳过即可（切过去时全量历史会拿到正式消息）
                    if (isSelfEcho) return
                    // 其他会话的回复：仅累加未读/预览，不插入消息流
                    val known = serverConvs.value.any { it.id == convId }
                    updateConvInList(convId) { c ->
                        c.copy(
                            unread = c.unread + 1,
                            last_msg = preview.ifBlank { c.last_msg },
                            lastTime = event.timestamp.takeIf { it > 0 } ?: c.lastTime
                        )
                    }
                    // 消息与预览落缓存：下次进会话秒显（QQ 式本地为主）
                    viewModelScope.launch {
                        // 空消息 id 无法定位唯一记录，不落缓存（内存仍按原逻辑展示）
                        if (event.messageId.isNotBlank()) cloudStore.insertMessages(listOf(msg))
                        if (preview.isNotBlank() && event.timestamp > 0) {
                            cloudStore.touch(convId, preview, event.timestamp)
                        }
                    }
                    // 列表里没有该会话（可能在其他设备创建）：刷新列表而不是丢消息
                    if (!known && convId.isNotBlank()) {
                        viewModelScope.launch { refreshConvList() }
                    }
                    return
                }

                appendMessage(msg)
                // 消息落缓存：下次进会话秒显（QQ 式本地为主）
                viewModelScope.launch {
                    cloudStore.insertMessages(listOf(msg))
                    if (preview.isNotBlank() && event.timestamp > 0) {
                        cloudStore.touch(convId, preview, event.timestamp)
                    }
                }
                if (!isSelfEcho) markRead()
                updateConvInList(convId) { c ->
                    c.copy(
                        unread = 0,
                        last_msg = preview.ifBlank { c.last_msg },
                        lastTime = event.timestamp.takeIf { it > 0 } ?: c.lastTime
                    )
                }
            }

            is ChatSocketManager.Event.Recalled -> {
                // 撤回状态同步进缓存（按消息 id 全局标记，与内存行为一致）
                viewModelScope.launch { cloudStore.setRecalled(event.messageId) }
                // 本地会话不产生服务器事件：防御性跳过
                if (isLocalConvId(_state.value.currentConvId)) return@handleSocketEvent
                // 服务端定向投递且携带 conv_id：只标记本会话；
                // convId 为空兼容旧服务端（退化为按 message_id 全局标记）
                if (event.convId.isNotEmpty() && event.convId != _state.value.currentConvId) return@handleSocketEvent
                _state.value = _state.value.copy(
                    messages = _state.value.messages.map {
                        if (it.id == event.messageId) it.copy(recalled = true) else it
                    }
                )
            }
        }
    }

    /** 上次增量同步时间（elapsedRealtime），Connected 与回前台可能同时触发，节流 1s */
    @Volatile
    private var lastSyncAt = 0L

    /** local- 乐观气泡等待服务端回显的兜底任务：clientId -> Job */
    private val confirmJobs = java.util.concurrent.ConcurrentHashMap<String, Job>()

    /**
     * 发送确认兜底：WS 回显因僵尸连接/服务重启/事件异常丢失时，
     * 超时仍未把 local- 乐观气泡替换掉，就走 HTTP 增量拉取强制确认。
     */
    private fun scheduleSendConfirmFallback(clientId: String) {
        confirmJobs[clientId]?.cancel()
        confirmJobs[clientId] = viewModelScope.launch {
            delay(SEND_CONFIRM_TIMEOUT_MS)
            confirmJobs.remove(clientId)
            val s = _state.value
            if (isLocalConvId(s.currentConvId)) return@launch
            // 已被回显/同步替换（id 不再带 local- 前缀）则无需补拉
            if (s.messages.none { it.id == LOCAL_PREFIX + clientId }) return@launch
            incrementalSyncNow()
        }
    }

    /**
     * 重连 / 回前台后的增量同步（带 1s 节流）。
     */
    private fun syncAfterReconnect() {
        val now = android.os.SystemClock.elapsedRealtime()
        if (now - lastSyncAt < 1_000L) return
        lastSyncAt = now
        incrementalSyncNow()
    }

    /**
     * 增量同步本体（无节流）。
     *
     * 后台期间 WS 必断或假死，但智能体回复在服务端已落库（数据库即持久消息队列，
     * 不丢消息、不怕服务端重启），所以这里走 HTTP 把断连期间的数据补回来：
     * 1. 刷新会话列表：各会话 unread / last_msg / last_time 全部补回（红点 + 最新预览）
     * 2. 当前打开的会话以「本地最新已确认消息时间戳」为锚点 after 增量补拉，
     *    只追加缺失消息——不做全量替换，保留用户已向上翻页加载的历史。
     *    锚点只取服务端消息（非 local-），不受手机时钟偏差影响。
     * 3. 补拉到的服务端正式版会把同 id 的 local- 乐观气泡替换为已确认状态（停止转圈）。
     */
    private fun incrementalSyncNow() {
        // 游客模式：本地会话不参与任何增量同步
        if (guestMode.value) return
        viewModelScope.launch {
            refreshConvList()

            val convId = _state.value.currentConvId
            if (!_state.value.ready || convId.isBlank()) return@launch
            // 本地会话不经服务器：消息只存本机，重连无需补拉
            if (isLocalConvId(convId)) return@launch

            // 锚点只取服务端消息：排除 local- 乐观气泡，也排除本地生成中的
            // bot 占位气泡（bot-local-msg-，时间戳是“现在”，会把锚点推到未来，
            // 导致最后一条真实消息与占位之间的服务端消息被跳过）
            val anchor = _state.value.messages
                .filter { !it.id.startsWith(LOCAL_PREFIX) && !it.id.startsWith(BOT_LOCAL_MSG_PREFIX) }
                .maxOfOrNull { it.timestamp }
                ?: return@launch // 本地没有任何已确认消息：首次 openConv/bootstrap 已全量拉过

            // 断连很久可能积压多页，逐页补拉（每页 100，最多 3 页防极端流量）
            var after = anchor
            var fetched = emptyList<MessageItem>()
            var pages = 0
            while (pages < 3) {
                val resp = chatRepository.loadSince(convId, after = after, limit = 100).getOrNull()
                    ?: break
                if (resp.items.isEmpty()) break
                fetched = fetched + resp.items
                after = resp.items.maxOf { it.timestamp }
                pages++
                if (!resp.hasMore) break
            }
            if (fetched.isEmpty()) return@launch
            // 补拉结果落库：缓存与内存同步补全（幂等 upsert）
            cloudStore.insertMessages(fetched)
            if (_state.value.currentConvId != convId) return@launch

            // fetched 在前：同一条消息若本地有 local- 乐观版、服务端有正式版，
            // distinctBy 保留先出现者——优先采用服务端正式版（含远端 URL）
            val merged = (fetched + _state.value.messages)
                .distinctBy { cleanId(it.id) }
                .sortedWith(MESSAGE_ORDER)
            _state.value = _state.value.copy(messages = merged)

            // 正在看该会话：补拉回来的回复视为已读，清掉红点
            chatRepository.markRead(convId)
            updateConvInList(convId) { it.copy(unread = 0) }
            cloudStore.clearUnread(convId)
            refreshConvList()
        }
    }

    override fun onCleared() {
        super.onCleared()
        ProcessLifecycleOwner.get().lifecycle.removeObserver(appLifecycleObserver)
    }

    // ============ 历史消息 ============

    private fun loadHistory() {
        val convId = _state.value.currentConvId
        if (convId.isBlank()) return
        viewModelScope.launch {
            if (com.cjhsy.linkzone.core.host.HostRef.of(convId)?.isServer == true) {
                // 服务端智能体：本地 Room 只是缓存，SSE 回放才是权威。
                // 这里只负责把缓存读出来（进会话秒开），后续覆盖由 startHarnessStream 完成。
                reloadHarnessMessages(convId)
                return@launch
            }
            if (isLocalConvId(convId)) {
                val (items, hasMore) = localStore.loadMessagesPage(convId, before = null)
                // 响应返回期间用户已切走，丢弃过期结果，防止覆盖新会话
                if (_state.value.currentConvId != convId) return@launch
                _state.value = _state.value.copy(
                    loading = false,
                    messages = items,
                    hasMore = hasMore
                )
                return@launch
            }
            val result = chatRepository.loadHistory(convId)
            // 响应返回期间用户已切走，丢弃过期结果，防止覆盖新会话
            if (_state.value.currentConvId != convId) return@launch
            result.onSuccess { resp ->
                // 全量拉取结果落库（幂等覆盖），下次进会话缓存秒显；
                // 服务端已清空则同步清缓存，避免残留旧消息
                cloudStore.insertMessages(resp.items)
                if (resp.items.isEmpty() && !resp.hasMore) cloudStore.clearMessages(convId)
                _state.value = _state.value.copy(
                    loading = false,
                    messages = resp.items.sortedWith(MESSAGE_ORDER),
                    hasMore = resp.hasMore
                )
            }.onFailure {
                // 离线回退：保留已有消息（缓存已在前一步加载），只提示错误
                _state.value = _state.value.copy(
                    loading = false,
                    error = it.toUserMessage(ErrorMessages.CHAT_LOAD_HISTORY)
                )
            }
        }
    }

    /** 向上翻页加载更早的消息 */
    fun loadMore() {
        val s = _state.value
        if (!s.ready || !s.hasMore || s.loading) return
        val oldest = s.messages.firstOrNull() ?: return
        _state.value = s.copy(loading = true)
        viewModelScope.launch {
            if (isLocalConvId(s.currentConvId)) {
                val (items, hasMore) = localStore.loadMessagesPage(s.currentConvId, before = oldest)
                if (_state.value.currentConvId != s.currentConvId) {
                    _state.value = _state.value.copy(loading = false)
                    return@launch
                }
                val merged = (items + _state.value.messages).sortedWith(MESSAGE_ORDER)
                _state.value = _state.value.copy(messages = merged, hasMore = hasMore, loading = false)
                return@launch
            }
            val result = chatRepository.loadHistory(s.currentConvId, before = oldest.timestamp)
            if (_state.value.currentConvId != s.currentConvId) {
                // 用户已切走，恢复 loading 防止下次进不来
                _state.value = _state.value.copy(loading = false)
                return@launch
            }
            result.onSuccess { resp ->
                // 翻页结果落库，缓存随浏览逐步补全
                cloudStore.insertMessages(resp.items)
                val merged = (resp.items + _state.value.messages)
                    .distinctBy { cleanId(it.id) }
                    .sortedWith(MESSAGE_ORDER)
                _state.value = _state.value.copy(messages = merged, hasMore = resp.hasMore, loading = false)
            }.onFailure {
                // 离线回退：缓存里还有更早的就继续读缓存（QQ 式本地为主）
                val (items, hasMore) = cloudStore.loadMessagesPage(s.currentConvId, before = oldest.timestamp)
                if (_state.value.currentConvId != s.currentConvId) {
                    _state.value = _state.value.copy(loading = false)
                    return@launch
                }
                if (items.isEmpty()) {
                    _state.value = _state.value.copy(loading = false, error = it.toUserMessage(ErrorMessages.CHAT_LOAD_MORE))
                } else {
                    val merged = (items + _state.value.messages)
                        .distinctBy { cleanId(it.id) }
                        .sortedWith(MESSAGE_ORDER)
                    _state.value = _state.value.copy(
                        messages = merged, hasMore = hasMore, loading = false, error = null
                    )
                }
            }
        }
    }

    // ============ 发送 ============

    /**
     * 发送文本到 LinkZone 适配器（消息发给框架，框架内部决定如何响应）。
     * @return 是否已进入发送通道；false 时 UI 应保留输入内容供用户重试
     */
    fun sendMessage(text: String): Boolean {
        val s = _state.value
        if (!s.ready || s.currentConvId.isBlank()) return false
        val content = text.trim()
        if (content.isEmpty()) return false
        // 服务端智能体会话走 SSE：prompt + assistant/message 事件，
        // 与本地生成（providerManager）和云端（WS）都不是同一条路。
        if (currentHost()?.isServer == true) {
            return sendHarness(content)
        }
        return dispatch(listOf(Segments.text(content)), content)
    }

    /**
     * 附件选中即预上传（DeepSeek/豆包式）：输入栏附件入列后立即调用，
     * 完成后回调结果；发送时 remoteUrl 非空直接引用，免二次上传。
     *
     * # 为什么整段包 runCatching
     *
     * `onDone` 是 UI 层回调，里面会更新附件列表状态、可能抛 NPE 或
     * Compose 相关异常。这跑在 `viewModelScope.launch` 里——没有
     * CoroutineExceptionHandler，异常会冒到主线程 uncaught handler
     * 直接把进程打死（参见 SafeCoroutineScope）。
     *
     * 一个「附件预上传」失败绝不该让整个 App 闪退，所以这里兜住并把
     * 失败结果照常交给回调；回调自身抛的异常也只记日志。
     */
    fun uploadPending(file: File, onDone: (Result<com.cjhsy.linkzone.data.model.UploadResponse>) -> Unit) {
        viewModelScope.launch {
            val result = runCatching { chatRepository.uploadFile(file) }
                .getOrElse { e ->
                    android.util.Log.w("LZC-media", "pre-upload threw for ${file.name}", e)
                    Result.failure(e)
                }
            runCatching { onDone(result) }
                .onFailure { android.util.Log.e("LZC-media", "pre-upload callback threw", it) }
        }
    }

    /**
     * 组合发送（豆包式）：文字 + 多个附件合并为**单条多段消息**。
     * 先乐观上屏（本地 file:// 地址立即可见），后台逐个上传，
     * 全部上传完成后经 WS 发送完整段列表，服务端确认后回显替换。
     */
    fun sendCombined(text: String, attachments: List<PendingMediaItem>) {
        val s = _state.value
        if (!s.ready || s.currentConvId.isBlank()) return
        val trimmed = text.trim()
        if (trimmed.isEmpty() && attachments.isEmpty()) return
        // 用户开始输入新消息：清掉上一轮的回复建议
        _state.value = s.copy(aiSuggestions = emptyList())

        val clientId = UUID.randomUUID().toString()

        // 构建本地段（file:// 直接可预览）
        val localSegs = mutableListOf<MessageSegment>()
        if (trimmed.isNotEmpty()) localSegs.add(Segments.text(trimmed))
        for (att in attachments) {
            val type = att.type ?: guessSegType(att.file)
            localSegs.add(buildMediaSeg(type, "file://" + att.file.absolutePath, att.file.name, att.file.length(), 0L))
        }

        // 回复引用
        val replySeg = s.replyTo?.let {
            Segments.reply(messageId = it.id, senderId = it.senderId, senderName = it.senderName, preview = it.displayText.take(40))
        }
        val allLocal = if (replySeg != null) listOf(replySeg) + localSegs else localSegs
        val preview = extractPreview(allLocal)

        // 本地会话：不经 WS，直接落本地库
        if (isLocalConvId(s.currentConvId)) {
            // 无附件：纯文本直接落库
            if (attachments.isEmpty()) {
                val isFirst = s.messages.none { it.isSelf }
                val msg = MessageItem(
                    id = UUID.randomUUID().toString(),
                    convId = s.currentConvId,
                    senderId = myId,
                    senderName = "我",
                    segments = activeBranchConstraints() + allLocal,
                    content = preview,
                    isSelf = true,
                    timestamp = System.currentTimeMillis() * 1000
                )
                appendMessage(msg)
                if (isFirst || s.currentName == NEW_CONV_NAME) maybeNameConversation(preview)
                viewModelScope.launch {
                    persistAndSyncSeq(msg)
                    localStore.touch(s.currentConvId, preview, msg.timestamp)
                }
                if (replySeg != null) _state.value = _state.value.copy(replyTo = null)
                // 生成中发消息 = 插话：引擎下一步就带上这句，不再是「等这轮跑完」
                maybeDispatchLocal(justSentText = trimmed)
                return
            }

            // 有附件：先 file:// 上屏预览，后台上传服务端拿 URL 后替换段再发 AI。
            // 落库存服务端 URL，AI 上下文直接拿到可访问的图片链接（不再 base64）。
            val clientId = UUID.randomUUID().toString()
            val isFirst = s.messages.none { it.isSelf }
            appendMessage(MessageItem(
                id = clientId,
                convId = s.currentConvId,
                senderId = myId,
                senderName = "我",
                segments = activeBranchConstraints() + allLocal,
                content = preview,
                isSelf = true,
                timestamp = System.currentTimeMillis() * 1000,
                uploading = true
            ))
            if (isFirst || s.currentName == NEW_CONV_NAME) maybeNameConversation(preview)
            if (replySeg != null) _state.value = _state.value.copy(replyTo = null)

            viewModelScope.launch {
                // 逐个处理附件：**先试上传，失败就降级为 file://**。
                //
                // # 为什么本地会话不再「上传失败就整条放弃」
                //
                // 旧实现在上传失败时 `break` 并置 error，于是：
                //   - 连不上服务器 → 图片消息永远卡在 uploading 状态
                //   - 整条消息不落库、不派发给 AI → **本地模型完全收不到图**
                //
                // 但本地会话根本不需要服务器：`encodeBase64` 支持 file://，
                // 直接读本地文件压缩编码发给模型。上传只是「顺便让换设备后
                // 也能看到图」的增强，失败不该影响能不能发。
                //
                // 降级后图片只在这台机器可见——这与本地会话「只存本机」的
                // 定位是一致的，不是功能缺陷。
                val uploadedSegs = mutableListOf<MessageSegment>()
                if (replySeg != null) uploadedSegs.add(replySeg)
                if (trimmed.isNotEmpty()) uploadedSegs.add(Segments.text(trimmed))
                var degraded = false
                for (att in attachments) {
                    // 预上传已完成：直接引用服务端 URL，跳过重复上传
                    if (att.remoteUrl != null) {
                        val segType = att.type ?: att.remoteSegType.ifBlank { guessSegType(att.file) }
                        registerLocalImage(att.remoteUrl, att.file.absolutePath)
                        uploadedSegs.add(buildMediaSeg(
                            segType, att.remoteUrl,
                            att.remoteName.ifBlank { att.file.name }, att.remoteSize, 0L,
                            localPath = att.file.absolutePath
                        ))
                        continue
                    }
                    val segType = att.type ?: guessSegType(att.file)
                    val upload = chatRepository.uploadFile(att.file).getOrNull()
                    if (upload != null) {
                        registerLocalImage(upload.url, att.file.absolutePath)
                        uploadedSegs.add(buildMediaSeg(
                            segType, upload.url, upload.name, upload.size, 0L,
                            localPath = att.file.absolutePath
                        ))
                    } else {
                        // 降级：直接用本地 file://，模型侧由 encodeBase64 读文件
                        degraded = true
                        android.util.Log.w(
                            "LZC-media",
                            "upload failed, fallback to file:// conv=${s.currentConvId} file=${att.file.name}"
                        )
                        uploadedSegs.add(buildMediaSeg(
                            segType, "file://" + att.file.absolutePath,
                            att.file.name, att.file.length(), 0L,
                            localPath = att.file.absolutePath
                        ))
                    }
                }
                // 无论上传成功与否都要落库 + 派发：降级也必须能发出去。
                val finalSegs = activeBranchConstraints() + uploadedSegs
                _state.value = _state.value.copy(
                    messages = _state.value.messages.map { m ->
                        if (m.id == clientId) m.copy(
                            segments = finalSegs,
                            uploading = false,
                            uploadFailed = false
                        ) else m
                    }
                )
                val finalPreview = extractPreview(uploadedSegs)
                val msg = _state.value.messages.firstOrNull { it.id == clientId } ?: return@launch
                localStore.insertMessage(msg)
                localStore.touch(s.currentConvId, finalPreview, msg.timestamp)
                maybeDispatchLocal()
                // 降级是「能发但图不跨设备」，属于提醒而非错误：
                // 用 Log 记录而不是弹 error，否则用户会以为消息没发出去。
                if (degraded) {
                    android.util.Log.i("LZC-media", "local conv saved with local-only media")
                }
            }
            return
        }

        // 乐观上屏
        val isFirst = s.messages.none { it.isSelf }
        appendMessage(MessageItem(
            id = LOCAL_PREFIX + clientId,
            convId = s.currentConvId,
            senderId = myId,
            senderName = "我",
            segments = allLocal,
            content = preview,
            isSelf = true,
            timestamp = System.currentTimeMillis() * 1000,
            uploading = attachments.isNotEmpty()
        ))
        if (isFirst || s.currentName == NEW_CONV_NAME) maybeNameConversation(preview)
        updateConvInList(s.currentConvId) { c -> c.copy(last_msg = preview, lastTime = System.currentTimeMillis() * 1000) }
        if (replySeg != null) _state.value = _state.value.copy(replyTo = null)

        // 无附件时直接发文字
        if (attachments.isEmpty()) {
            val ok = socketManager.sendSegments(allLocal, s.currentConvId, myId, myId, s.currentBotId, clientId)
            if (!ok) {
                _state.value = _state.value.copy(error = ErrorMessages.CHAT_SEND_OFFLINE)
                socketManager.connect()
                return
            }
            scheduleSendConfirmFallback(clientId)
            return
        }

        // 有附件：后台上传，全部完成后替换本地段为服务端 URL 并发送
        viewModelScope.launch {
            val remoteSegs = mutableListOf<MessageSegment>()
            if (replySeg != null) remoteSegs.add(replySeg)
            if (trimmed.isNotEmpty()) remoteSegs.add(Segments.text(trimmed))

            var allOk = true
            for (att in attachments) {
                if (clientId in cancelledUploads) {
                    cancelledUploads.remove(clientId)
                    return@launch
                }
                // 预上传已完成：直接引用服务端 URL，跳过重复上传
                if (att.remoteUrl != null) {
                    val segType = att.type ?: att.remoteSegType.ifBlank { guessSegType(att.file) }
                    registerLocalImage(att.remoteUrl, att.file.absolutePath)
                    remoteSegs.add(buildMediaSeg(
                        segType, att.remoteUrl,
                        att.remoteName.ifBlank { att.file.name }, att.remoteSize, 0L
                    ))
                    continue
                }
                val result = chatRepository.uploadFile(att.file)
                if (result.isFailure) {
                    allOk = false
                    markMediaStatus(clientId, failed = true)
                    _state.value = _state.value.copy(error = result.exceptionOrNull()?.toUserMessage("上传失败") ?: "上传失败")
                    break
                }
                val upload = result.getOrThrow()
                val segType = att.type ?: upload.segType.ifBlank { guessSegType(att.file) }
                registerLocalImage(upload.url, att.file.absolutePath)
                remoteSegs.add(buildMediaSeg(segType, upload.url, upload.name, upload.size, 0L))
            }
            if (!allOk) return@launch

            val ok = socketManager.sendSegments(remoteSegs, s.currentConvId, myId, myId, s.currentBotId, clientId)
            if (!ok) {
                markMediaStatus(clientId, failed = true)
                _state.value = _state.value.copy(error = ErrorMessages.CHAT_SEND_OFFLINE)
                socketManager.connect()
                return@launch
            }
            scheduleSendConfirmFallback(clientId)
            // 上传完成：本地段替换为服务端 URL
            replaceLocalSegments(clientId, remoteSegs)
        }
    }

    /**
     * 发送图片 / 视频 / 语音 / 音频 / 文件（QQ 式）：
     * 1. 立即把本地文件以 file:// 地址插入消息流，界面马上可见可播；
     * 2. 后台上传，上传成功后替换为服务端 URL 并经 WS 发送（clientId 与乐观消息一致，
     *    服务端确认后走原有 local- 替换流程）；
     * 3. 上传失败消息保留并标红，可删除重发。
     *
     * @param file 已选中的本地文件
     * @param forcedType 强制段类型（"image"|"video"|"voice"|"file"），null 时按扩展名预判
     * @param durationSec 语音/视频时长（秒），无时长信息传 0
     */
    fun sendMedia(file: File, forcedType: String? = null, durationSec: Long = 0L) {
        val s = _state.value
        if (!s.ready || s.currentConvId.isBlank()) return

        // 本地会话：先 file:// 上屏预览，后台上传服务端拿 URL 后替换段再发 AI。
        // 落库存服务端 URL，AI 上下文直接拿到可访问的图片链接（不再 base64）。
        if (isLocalConvId(s.currentConvId)) {
            if (file.length() > MAX_UPLOAD_BYTES) {
                _state.value = _state.value.copy(error = ErrorMessages.FILE_TOO_LARGE)
                return
            }
            val clientId = UUID.randomUUID().toString()
            val localType = forcedType ?: guessSegType(file)
            val localSeg = buildMediaSeg(localType, "file://" + file.absolutePath, file.name, file.length(), durationSec)
            val replySeg = s.replyTo?.let {
                Segments.reply(
                    messageId = it.id,
                    senderId = it.senderId,
                    senderName = it.senderName,
                    preview = it.displayText.take(40)
                )
            }
            val localSegs = if (replySeg != null) listOf(replySeg, localSeg) else listOf(localSeg)
            val preview = localSeg.display
            val isFirst = s.messages.none { it.isSelf }
            appendMessage(MessageItem(
                id = clientId,
                convId = s.currentConvId,
                senderId = myId,
                senderName = "我",
                segments = activeBranchConstraints() + localSegs,
                content = preview,
                isSelf = true,
                timestamp = System.currentTimeMillis() * 1000,
                uploading = true
            ))
            if (isFirst || s.currentName == NEW_CONV_NAME) maybeNameConversation(preview)
            if (replySeg != null) {
                _state.value = _state.value.copy(replyTo = null)
            }

            viewModelScope.launch {
                // 先试上传（让图片跨设备可见），失败则降级为 file://。
                // 与 sendCombined 的本地分支同一策略：本地会话不该因为
                // 服务器不可达就发不出图——模型侧 encodeBase64 能直接读本地文件。
                val upload = chatRepository.uploadFile(file).getOrNull()
                val segType: String
                val mediaUrl: String
                val mediaName: String
                val mediaSize: Long
                if (upload != null) {
                    segType = forcedType ?: upload.segType.ifBlank { localType }
                    mediaUrl = upload.url
                    mediaName = upload.name
                    mediaSize = upload.size
                } else {
                    android.util.Log.w(
                        "LZC-media",
                        "sendMedia upload failed, fallback to file:// conv=${s.currentConvId} file=${file.name}"
                    )
                    segType = localType
                    mediaUrl = "file://" + file.absolutePath
                    mediaName = file.name
                    mediaSize = file.length()
                }
                val remoteSeg = buildMediaSeg(segType, mediaUrl, mediaName, mediaSize, durationSec, localPath = file.absolutePath)
                val remoteSegs = if (replySeg != null) listOf(replySeg, remoteSeg) else listOf(remoteSeg)
                val finalSegs = activeBranchConstraints() + remoteSegs
                _state.value = _state.value.copy(
                    messages = _state.value.messages.map { m ->
                        if (m.id == clientId) m.copy(segments = finalSegs, uploading = false, uploadFailed = false) else m
                    }
                )
                val msg = _state.value.messages.firstOrNull { it.id == clientId } ?: return@launch
                persistAndSyncSeq(msg)
                localStore.touch(s.currentConvId, remoteSeg.display, msg.timestamp)
                maybeDispatchLocal()
            }
            return
        }

        // 客户端预检：超过服务端 20MB 限制就不必白传一遍
        if (file.length() > MAX_UPLOAD_BYTES) {
            _state.value = _state.value.copy(error = "文件过大，限制 20MB")
            return
        }

        val clientId = UUID.randomUUID().toString()
        val localType = forcedType ?: guessSegType(file)
        val localUrl = "file://" + file.absolutePath
        val localSeg = buildMediaSeg(localType, localUrl, file.name, file.length(), durationSec)

        val replySeg = s.replyTo?.let {
            Segments.reply(
                messageId = it.id,
                senderId = it.senderId,
                senderName = it.senderName,
                preview = it.displayText.take(40)
            )
        }
        val localSegs = if (replySeg != null) listOf(replySeg, localSeg) else listOf(localSeg)
        val preview = localSeg.display

        // ① 立即上屏：本地文件直接渲染（Coil / ExoPlayer / MediaPlayer 均支持 file://）
        val isFirst = s.messages.none { it.isSelf }
        appendMessage(
            MessageItem(
                id = LOCAL_PREFIX + clientId,
                convId = s.currentConvId,
                senderId = myId,
                senderName = "我",
                segments = localSegs,
                content = preview,
                isSelf = true,
                timestamp = System.currentTimeMillis() * 1000,
                uploading = true
            )
        )
        if (isFirst || s.currentName == NEW_CONV_NAME) maybeNameConversation(preview)
        updateConvInList(s.currentConvId) { c ->
            c.copy(last_msg = preview, lastTime = System.currentTimeMillis() * 1000)
        }
        if (replySeg != null) {
            _state.value = _state.value.copy(replyTo = null)
        }

        // ② 后台上传 + WS 发送；不阻塞继续发其他消息
        viewModelScope.launch {
            val result = chatRepository.uploadFile(file)
            // 上传期间用户已删除该消息：放弃后续发送
            if (clientId in cancelledUploads) {
                cancelledUploads.remove(clientId)
                return@launch
            }
            if (result.isFailure) {
                markMediaStatus(clientId, failed = true)
                _state.value = _state.value.copy(
                    error = result.exceptionOrNull()?.toUserMessage("上传失败") ?: "上传失败"
                )
                return@launch
            }
            val upload = result.getOrThrow()
            val segType = forcedType ?: upload.segType.ifBlank { localType }
            val remoteSeg = buildMediaSeg(segType, upload.url, upload.name, upload.size, durationSec)
            val remoteSegs = if (replySeg != null) listOf(replySeg, remoteSeg) else listOf(remoteSeg)

            val ok = socketManager.sendSegments(
                segments = remoteSegs,
                convId = s.currentConvId,
                senderId = myId,
                receiverId = myId,
                botId = s.currentBotId,
                messageId = clientId
            )
            if (!ok) {
                markMediaStatus(clientId, failed = true)
                _state.value = _state.value.copy(error = ErrorMessages.CHAT_SEND_OFFLINE)
                socketManager.connect()
                return@launch
            }
            scheduleSendConfirmFallback(clientId)
            // ③ 已进入发送通道：本地消息替换为服务端 URL（防止缓存文件被清理后裂图），
            //    保持 local- id 直到服务端确认消息到达
            replaceLocalSegments(clientId, remoteSegs)
        }
    }

    /** 按扩展名预判媒体段类型（与服务端上传归类保持一致） */
    private fun guessSegType(file: File): String {
        val ext = file.extension.lowercase()
        return when (ext) {
            "jpg", "jpeg", "png", "gif", "webp", "bmp", "heic", "heif" -> "image"
            "mp4", "mov", "mkv", "avi", "3gp", "webm", "m4v" -> "video"
            "mp3", "aac", "wav", "flac", "ogg", "m4a" -> "audio"
            else -> "file"
        }
    }

    /** 构造媒体消息段（本地预览与远端发送共用同一套字段）；localPath 仅 file 段使用：上传替换为服务端 URL 后文档解析仍按本机副本取内容 */
    private fun buildMediaSeg(
        segType: String,
        url: String,
        name: String,
        size: Long,
        durationSec: Long,
        localPath: String = ""
    ): MessageSegment = when (segType) {
        "image" -> Segments.image(url, name, size = size)
        "flash" -> Segments.flash(url, name)
        "video" -> Segments.video(url, durationSec)
        "voice" -> Segments.voice(url, durationSec)
        "audio" -> Segments.audio(url, title = name)
        else -> Segments.file(url, name, size, localPath)
    }

    /** 更新上传中媒体消息的状态（找不到对应消息时忽略，可能已切换会话） */
    private fun markMediaStatus(clientId: String, failed: Boolean) {
        val localId = LOCAL_PREFIX + clientId
        _state.value = _state.value.copy(
            messages = _state.value.messages.map { m ->
                if (m.id == localId) {
                    m.copy(uploading = !failed, uploadFailed = failed)
                } else m
            }
        )
    }

    /** 上传完成后用服务端段替换本地段 */
    private fun replaceLocalSegments(clientId: String, segments: List<MessageSegment>) {
        val localId = LOCAL_PREFIX + clientId
        _state.value = _state.value.copy(
            messages = _state.value.messages.map { m ->
                if (m.id == localId) {
                    m.copy(segments = segments, content = segments.displayText(), uploading = false)
                } else m
            }
        )
    }

    /**
 * 发送面板构造的任意消息段（位置/名片/音乐/投票/骰子等）。
     */
    fun sendSegments(segments: List<MessageSegment>, preview: String = "") {
        val s = _state.value
        if (!s.ready || s.currentConvId.isBlank() || segments.isEmpty()) return
        dispatch(segments, preview.ifBlank { segments.joinToString("") { it.display } })
    }

    /**
     * 统一发送通道：
     * - 若处于回复状态，自动前置 reply 段（发送后清除引用）
     * - WS 发送 → 乐观追加 → 首消息命名 → 会话预览更新
     */
    private fun dispatch(segments: List<MessageSegment>, preview: String): Boolean {
        val s = _state.value
        // 游客态只能发本机与远程：后者用自己的 admin token，不需要本站账号。
        // 云端/服务端会调 socketManager.sendSegments，无 token 时只会返回 false
        // 并弹「连接已断开」——对游客是误导性的错误文案。
        if (guestMode.value) {
            val host = com.cjhsy.linkzone.core.host.HostRef.of(s.currentConvId)
            val allowed = isLocalConvId(s.currentConvId) || host?.kind ==
                com.cjhsy.linkzone.core.host.HostKind.Remote
            if (!allowed) {
                _state.value = s.copy(error = ErrorMessages.GUEST_NO_CLOUD)
                return false
            }
        }
        // 用户发送新消息：清掉上一轮的 AI 回复建议
        if (s.aiSuggestions.isNotEmpty()) {
            _state.value = s.copy(aiSuggestions = emptyList())
        }
        val isLocalConv = isLocalConvId(s.currentConvId)
        val replySeg = s.replyTo?.let {
            Segments.reply(
                messageId = it.id,
                senderId = it.senderId,
                senderName = it.senderName,
                preview = it.displayText.take(40)
            )
        }
        val all = if (replySeg != null) listOf(replySeg) + segments else segments

        // 客户端生成消息 ID：云端乐观气泡与服务端落库共用同一 ID，
        // 重连对齐时按 id 去重，不会出现「本地一条 + 服务端一条」的重复消息；
        // 本地会话无确认流程，该 ID 即最终 ID
        val clientId = UUID.randomUUID().toString()

        if (isLocalConv) {
            // 本地会话：不经 WS/服务器，直接落本地库；
            // 挂上当前分支约束（sys.br），切上游版本时新尾巴随分支切换
            val isFirst = s.messages.none { it.isSelf }
            val msg = MessageItem(
                id = clientId,
                convId = s.currentConvId,
                senderId = myId,
                senderName = "我",
                segments = activeBranchConstraints() + all,
                content = preview,
                isSelf = true,
                timestamp = System.currentTimeMillis() * 1000
            )
            appendMessage(msg)
            if (isFirst || s.currentName == NEW_CONV_NAME) maybeNameConversation(preview)
            viewModelScope.launch {
                persistAndSyncSeq(msg)
                localStore.touch(s.currentConvId, preview, msg.timestamp)
            }
            if (replySeg != null) {
                _state.value = _state.value.copy(replyTo = null)
            }
            maybeDispatchLocal(justSentText = preview)
            return true
        }

        val ok = socketManager.sendSegments(
            segments = all,
            convId = s.currentConvId,
            senderId = myId,
            receiverId = myId,
            botId = s.currentBotId,
            messageId = clientId
        )
        if (!ok) {
            // 基于最新状态写错误（不能复用入口快照 s，期间状态可能已变化）
            _state.value = _state.value.copy(
                sending = false,
                error = ErrorMessages.CHAT_SEND_OFFLINE
            )
            socketManager.connect()
            return false
        }

        val isFirst = s.messages.none { it.isSelf }
        appendMessage(
            MessageItem(
                id = LOCAL_PREFIX + clientId,
                convId = s.currentConvId,
                senderId = myId,
                senderName = "我",
                segments = all,
                content = preview,
                isSelf = true,
                timestamp = System.currentTimeMillis() * 1000
            )
        )
        // 当前仍是默认名就重命名（首条消息，或历史遗留的未命名会话）
        if (isFirst || s.currentName == NEW_CONV_NAME) maybeNameConversation(preview)
        updateConvInList(s.currentConvId) { c ->
            c.copy(last_msg = preview, lastTime = System.currentTimeMillis() * 1000)
        }
        if (replySeg != null) {
            _state.value = _state.value.copy(replyTo = null)
        }
        scheduleSendConfirmFallback(clientId)
        return true
    }

    // ============ 本地智能体流式生成 ============
    //
    // # 为什么按会话存任务，而不是一个 generatingJob
    //
    // 旧实现只有一个 generatingJob，切换会话时 `settleLocalGeneration()` 直接
    // cancel 掉——于是「让它跑着，我去问另一个」在本机通道不可能实现，抽屉的
    // 「运行中 / 未读」在本机永远是空的（服务端 SSE 才有后台流）。
    //
    // 现在每个会话各有一条生成任务：切走不打断，用户在别的会话发消息也不会
    // 互相覆盖。代价是状态全部要按 convId 寻址，不能读 `_state.value.currentConvId`。

    /** 会话 → 在途生成任务。任务结束时由自身移除，不依赖调用方清理。 */
    private val generationJobs = java.util.concurrent.ConcurrentHashMap<String, Job>()

    /**
     * 会话 → 最近一次「用户主动停止」的标记。
     *
     * 必须是 per-conv：并行时 A 会话被用户停止，不能把 B 会话也标成「已中断」。
     */
    private val interruptedConvs = java.util.concurrent.ConcurrentHashMap.newKeySet<String>()

    /**
     * 生成中的占位气泡快照（按消息 id）：切换会话后收尾仍能拿到时间戳/版本段，
     * 保证旧会话回复不丢失、也不串进新会话。仅内存，不落库。
     */
    private val pendingBotPlaceholders = java.util.concurrent.ConcurrentHashMap<String, MessageItem>()

    /** 某会话是否正在生成（UI 用；只有当前会话的 generating 会显示在聊天页） */
    private fun isGenerating(convId: String): Boolean = generationJobs[convId]?.isActive == true

    /** 用户主动停止生成（只停当前会话；别的会话在后台继续跑） */
    fun stopGenerating() {
        val convId = _state.value.currentConvId
        if (convId.isBlank()) return
        stopGeneration(convId)
    }

    /** 停止指定会话的生成；不影响其他会话 */
    private fun stopGeneration(convId: String) {
        val job = generationJobs.remove(convId) ?: return
        pendingDispatchConvs.remove(convId)
        if (job.isActive) {
            interruptedConvs.add(convId)
            job.cancel()
            return
        }
        // 任务已经结束，但界面仍显示「生成中」——说明复位那条路径被跳过了
        // （例如收尾时用户不在这个会话，`isCurrentNow` 为 false）。
        // 用户此刻按停止，唯一合理的响应是把状态真的复位，而不是静默 return
        // 让他继续盯着一根永远不消失的进度条。
        if (_state.value.currentConvId == convId) {
            _state.value = _state.value.copy(
                generating = false,
                generatingStartedAt = 0L,
                generatingChars = 0,
            )
        }
    }

    /**
     * 收尾指定会话的在途生成（删除会话/退出通道时用）。
     * 最多等 1.5s（云端 upsert 可能网络慢），剩余收尾由 NonCancellable 继续完成。
     */
    private suspend fun settleGeneration(convId: String) {
        val job = generationJobs[convId] ?: return
        if (!job.isActive) {
            generationJobs.remove(convId)
            return
        }
        interruptedConvs.add(convId)
        pendingDispatchConvs.remove(convId)
        job.cancel()
        withTimeoutOrNull(1500) { job.join() }
        generationJobs.remove(convId)
    }

    /** 收尾当前会话的在途生成 */
    private suspend fun settleLocalGeneration() {
        val convId = _state.value.currentConvId
        if (convId.isNotBlank()) settleGeneration(convId)
    }

    /** 停掉全部本地生成（换通道时用：旧通道的会话不属于新视图） */
    private suspend fun settleAllGenerations() {
        val convIds = generationJobs.keys.toList()
        convIds.forEach { settleGeneration(it) }
    }

    /**
     * 所有本地生成的唯一入口。
     *
     * 同一会话已在生成时：**先尝试插话**（steer），插不进去才排队。
     *
     * # 为什么默认是插话而不是排队
     *
     * 「生成中又发一条」的意图几乎都是纠正方向（「等等，改成用 Go 写」），
     * 而不是「等我这条答完再问下一个」。排队意味着这句纠正要等几十秒的工具
     * 循环跑完才生效——那时方向早就跑偏了。
     *
     * 插话消息本身已经落库上屏（在发送入口处完成），所以不需要再走一轮生成；
     * 引擎会在下一步把它追加进上下文，模型随即调整。
     *
     * 只有插话队列不可用（本轮已进入收尾）时才退回排队。
     */
    private fun startGeneration(
        convId: String,
        botId: String,
        continueMode: Boolean = false,
        overrideModelId: String? = null,
        trimTrailingAssistant: Boolean = false,
        versionAnchorId: String? = null,
        versionIdx: Int = 0,
        versionAnchorTs: Long = 0L,
        drainQueue: Boolean = true,
        /** 本次要作为插话注入的文本；null = 普通新一轮 */
        steerText: String? = null,
    ) {
        if (convId.isBlank()) return
        if (isGenerating(convId)) {
            if (steerText.isNullOrBlank()) {
                pendingDispatchConvs.add(convId)
            } else {
                steerQueueFor(convId).add(steerText)
            }
            return
        }
        // 先建 Job 再挂到 map：协程体可能极快跑完（模型配置缺失直接 return），
        // 那时 finally 里的 `generationJobs[convId] === job` 必须已经有值。
        lateinit var job: Job
        job = viewModelScope.launch {
            try {
                runLocalGeneration(
                    convId = convId,
                    botId = botId,
                    overrideModelId = overrideModelId,
                    trimTrailingAssistant = trimTrailingAssistant,
                    versionAnchorId = versionAnchorId,
                    versionIdx = versionIdx,
                    versionAnchorTs = versionAnchorTs,
                    continueMode = continueMode,
                )
                // 当前轮结束：若期间有新消息入队，再跑一轮（直到队列清空）
                if (drainQueue) {
                    while (true) {
                        if (!currentCoroutineContext().isActive) break
                        // 插话队列里可能还有没被引擎取走的消息：用户在最后一步之后
                        // 才发的（引擎已经跑完最后一步、不再调用 steerProvider）。
                        // 这些消息**已经落库上屏**，用户看到自己的话却没有回应，
                        // 比什么都不做更糟。这里把它们取走并再跑一轮——
                        // 上下文从库里重建，已经包含这条消息，所以不能重复注入。
                        val leftover = drainSteers(convId)
                        val queued = pendingDispatchConvs.remove(convId)
                        if (leftover.isEmpty() && !queued) break
                        runLocalGeneration(convId = convId, botId = botId)
                    }
                }
            } finally {
                // 只在自己仍是「当前任务」时移除：期间可能已被 stop/替换
                if (generationJobs[convId] === job) {
                    generationJobs.remove(convId)
                }
                pendingDispatchConvs.remove(convId)
                interruptedConvs.remove(convId)
                steerQueues.remove(convId)
                markRunning(convId, false)
            }
        }
        generationJobs[convId] = job
        markRunning(convId, true)
        // 前台服务保活/释放成对出现：在 job 生命周期内持有
        com.cjhsy.linkzone.service.ChatGenerationForegroundService.acquire(appContext, convId)
        job.invokeOnCompletion {
            // invokeOnCompletion 在协程线程执行，release 是线程安全的原子计数
            com.cjhsy.linkzone.service.ChatGenerationForegroundService.release(appContext)
            /*
             * 无条件复位「生成中」界面态——这是底部活动条不消失的根因修复。
             *
             * # 旧行为
             *
             * 复位只写在 runLocalGeneration 的 finally 里，且带 `if (isCurrentNow)`
             * 守卫。看起来覆盖了所有路径，实际有三个洞：
             *
             *  1. finally 之前就 return 的路径（模型未配置、会话不存在等）——
             *     `generating = true` 已经设了，但根本没进 try。
             *  2. `finalizeLocalBotMessage` 内部抛异常虽然被 runCatching 兜住，
             *     但那是包在 withContext(NonCancellable) 里的一段——若它整体
             *     被取消，后面的复位代码根本不执行。
             *  3. 用户在生成中切走再切回，`isCurrentNow` 恰好为 false 时跳过，
             *     回到该会话仍看到转圈。
             *
             * 结果就是用户报的「底部的流程一直显示，不会消失」。
             *
             * # 为什么放在这里是对的
             *
             * job 完成 = 这一轮真的结束了，不可能再有更新。
             * 而 `generationJobs[convId] === job` 的检查保证：如果用户已经
             * 重新发起了一轮（旧 job 被替换），不会把新一轮的转圈关掉。
             */
            if (generationJobs[convId] === job || generationJobs[convId] == null) {
                if (_state.value.currentConvId == convId) {
                    _state.value = _state.value.copy(
                        generating = false,
                        generatingStartedAt = 0L,
                        generatingChars = 0,
                    )
                }
            }
        }
    }

    /**
     * 用户消息已入会话后触发本地生成；同一会话正在生成时**作为插话注入**
     * （不是排队等本轮结束，见 [startGeneration] 的说明）。
     *
     * @param justSentText 刚发出的用户文本。生成中时作为插话来喂给引擎；
     *   非生成中时忽略（走正常新一轮，上下文从库里读，已含这条）。
     */
    private fun maybeDispatchLocal(justSentText: String? = null) {
        if (!isLocalConv()) return
        val convId = _state.value.currentConvId
        startGeneration(
            convId = convId,
            botId = _state.value.currentBotId,
            steerText = justSentText?.trim()?.takeIf { it.isNotBlank() && isGenerating(convId) },
        )
    }

    /** 对齐 dshgo：上一轮已完成的清单不随新一轮继续展示。 */
    private fun clearCompletedTodosForNewTurn(convId: String) {
        val previous = todoStore.load(convId)
        if (previous.isEmpty() || previous.any { !it.isDone }) return
        todoStore.clear(convId)
        if (_state.value.currentConvId == convId) {
            _state.value = _state.value.copy(todos = emptyList())
        }
    }

    /**
     * 本地智能体回复生成：
     * 组装 system + 上下文 → ProviderManager 流式请求 → 80ms 节流刷新气泡 →
     * 结束后（正常/停止/异常）把已生成文本以 markdown 段经 REST upsert 落库同步。
     *
     * @param overrideModelId 非空时用指定模型生成（多模型重答），忽略 Agent 绑定模型
     * @param trimTrailingAssistant 生成前从上下文末尾剔除 bot 回复（重生成/换模型重答
     *   保留原回复上屏为旧版本，但不参与本次上下文，避免模型对着旧答案复述）
     * @param versionAnchorId 非空时本次回复作为该节点的新版本（携带 sys.ver 段、
     *   时间戳 = 锚点 + versionIdx，版本聚集在锚点位置，‹ n/m › 可切换）
     * @param continueMode 续写模式：在现有最后一条 bot 回复基础上继续生成（用户中断后点「继续生成」），
     *   上下文末尾保留已有回复并提示模型接着写
     */
    private suspend fun runLocalGeneration(
        convId: String,
        botId: String,
        overrideModelId: String? = null,
        trimTrailingAssistant: Boolean = false,
        versionAnchorId: String? = null,
        versionIdx: Int = 0,
        versionAnchorTs: Long = 0L,
        continueMode: Boolean = false
    ) {
        // 所有状态读写都按 convId 寻址：本函数可能正在为**非当前**会话运行
        // （用户切走了，生成继续）。读 `_state.value.messages` 会读到别人的消息，
        // 那是并行改造前最危险的坑。
        fun isCurrent() = _state.value.currentConvId == convId
        // 当前会话的智能体快照（含会话级覆盖配置）；非当前会话回退数据库
        val baseAgentId = extractAgentId(botId)
        val agent = (if (isCurrent()) _state.value.currentAgent else null)
            ?.takeIf { it.id == baseAgentId }
            ?: llmRepository.getAgent(baseAgentId)
        if (agent == null) {
            if (isCurrent()) _state.value = _state.value.copy(error = "智能体不存在或已被删除")
            return
        }
        val resolved = if (overrideModelId != null) resolveChatModelById(overrideModelId) else null
        val (setting, model) = resolved ?: (resolveChatModel(agent) ?: run {
            if (isCurrent()) _state.value = _state.value.copy(error = ErrorMessages.MODEL_UNCONFIGURED)
            return
        })

        clearCompletedTodosForNewTurn(convId)
        val startedAt = System.currentTimeMillis()
        if (isCurrent()) {
            _state.value = _state.value.copy(
                generating = true,
                generatingStartedAt = startedAt,
                generatingChars = 0,
                // 新一轮：清掉上一轮的轨迹。不清的话面板会先显示上一轮的
                // 段落，再被新事件覆盖——看起来像「这轮一开始就跑了 30 秒」。
                liveTrace = TurnTrace(),
            )
        }

        /*
         * 目标轮次 +1：每跑一轮，目标的「已进行 N 轮」就该涨一次。
         *
         * # 为什么在生成开始时记，而不是结束时
         *
         * 用户看到轮次增长，是「这一轮开始了」的信号。放到结束时记，
         * 长任务运行中数字一直不动，看起来像没在推进。
         *
         * # 为什么只对 active 目标累加
         *
         * done / abandoned 的目标不该再涨——它们已经结束了，涨数字
         * 会让用户以为又被重新激活。
         *
         * # 为什么写库但不一定写 UI
         *
         * 非当前会话（后台生成）的轮次也要累加，否则切回来数字是错的。
         * UI 只在当前会话时更新。
         */
        goalStore.load(convId)?.takeIf { it.isActive }?.let { g ->
            val bumped = g.copy(rounds = g.rounds + 1)
            goalStore.save(convId, bumped)
            if (isCurrent()) {
                _state.value = _state.value.copy(goal = bumped)
            }
        }
        // 前台服务与 running 标记由 startGeneration 统一持有，这里不再重复 acquire

        // 收尾（finally）要用到的状态：必须在 try 之外声明，否则异常路径里取不到。
        var botMsgId = ""
        // 署名在 finally 里要用（落库），必须在 try 之外声明
        val senderName = agent.name.ifBlank { "AI" } +
            if (overrideModelId != null) " · " + model.displayName.ifBlank { model.modelId } else ""
        var uiMessages: List<UIMessage> = emptyList()
        var latestText = ""
        var latestThinking = ""
        var thinkingMs = 0L
        // 中止原因：由 Finished(notice) 或引擎返回值填充。
        var abortNotice: String? = null
        // 本轮步数（模型调用次数），由引擎返回值填充，用于气泡脚注「用时 · 步数」
        var turnSteps = 0
        // 逐步明细（第 N 步耗时/token/工具数），落进 sys.turn 段的 spans 字段
        var resultStepSpans: List<com.cjhsy.linkzone.ai.exec.StepSpan> = emptyList()
        // 本轮发生的上下文压缩（非空时写进气泡的 sys.compact 段）
        var compactInfo: CompactOutcome? = null
        val generatedImageUrls = mutableListOf<String>()
        val sourceMap = LinkedHashMap<String, String>()
        /**
         * 流式中的工具卡（按 callId 保序累积）。
         *
         * LinkedHashMap：既要按 id 覆盖（同一调用参数在长），又要保持首次出现的顺序
         * （并行工具调用的先后是模型决定的，不该被 map 重排）。
         */
        val liveToolCards = LinkedHashMap<String, MessageSegment>()

        try {
            // 在插入占位气泡前组装上下文（此时消息流末尾是刚发送的用户消息）。
            // 上下文组装含 PDF/文档解析与图片压缩编码（CPU+IO 密集），必须离开主线程。
            //
            // 注意这里**不能**把 continueMode 也当成 trimTrailingAssistant：
            // 续写的语义是「接着上一条助手回复写」，那条回复必须在上下文里。
            val context = withContext(Dispatchers.IO) {
                buildLocalContext(convId, agent, model, trimTrailingAssistant)
            }
            // 压缩事实要带到气泡上：否则用户只在「AI 忘了前面的事」时才发现
            compactInfo = context.compact
            // 后续逻辑都按「消息列表」用（systemPrompt / mergeSystemPrompt / spec.messages）。
            // 续写提示不能在这里加——它最后要拼在正文侧（见下方 baseContext），
            // 而 systemPrompt 需要的是不含续写指令的原始上下文。
            val contextMessages = context.messages

            // 工具集：记忆（memory_tool）+ 联网搜索（search_web/scrape_web）+ 技能（use_skill）
            // + MCP 服务器工具（mcp__{服务器}__{工具}），按需注入工具循环
            val memoryAgentId = if (agent.useGlobalMemory) {
                LlmRepository.MEMORY_GLOBAL_ID
            } else {
                agent.id
            }
            val memories = if (agent.enableMemory) {
                llmRepository.getMemoriesOfAgent(memoryAgentId)
            } else {
                emptyList()
            }
            val searchOptions = if (agent.enableWebSearch) llmRepository.getSelectedSearchOptions() else null
            val tools = buildLocalTools(convId, agent, model, searchOptions, memoryAgentId)
            // 记忆与工具索引拼进系统提示（顺序对齐 RikkaHub：记忆块在前、工具索引在后）
            val memoryPrompt = if (agent.enableMemory) buildMemoryPrompt(memories) else ""
            /*
             * 目标：跨轮意图，必须每轮都让模型看到。
             *
             * 之前这里只拼了 memory / chart / tool 三块 —— 目标三件套虽然
             * 注入了工具，但模型不知道有目标存在，不会去调 get_goal，
             * 「跨轮存活」完全落空，目标条退化成纯装饰。
             */
            val goalPrompt = buildGoalPrompt(goalStore.load(convId))
            val toolPrompt = tools.joinToString("\n") { it.systemPrompt(model, contextMessages) }.trim()
            // ```chart 围栏图表：模型无法凭训练数据得知该约定，需注入简短语法说明
            val chartPrompt = """
                # Chart rendering
                To present data as a chart (numeric comparison, trend, distribution), output a ```chart fenced code block containing a JSON object:
                {"style":"bar","title":"Title","x_axis":{"title":"X","data":["A","B"]},"y_axis":{"title":"Y"},"series":[{"name":"S1","values":[10,20]}]}
                style: bar | line | scatter. For scatter use "points":[{"x":1,"y":2}] instead of "values". Multiple series compare side by side.
                Do NOT use charts for ordinary prose; skip the fence when a chart adds nothing.
            """.trimIndent()
            val extraPrompt = listOf(goalPrompt.trim(), memoryPrompt.trim(), chartPrompt, toolPrompt)
                .filter { it.isNotBlank() }
                .joinToString("\n")
            val baseContext = (if (extraPrompt.isNotBlank()) mergeSystemPrompt(contextMessages, extraPrompt) else contextMessages)
                .let { ctx ->
                    if (continueMode) {
                        // 续写：末尾附"请继续"提示，让模型接着上一条回复写
                        ctx + UIMessage.user("（请从上一条回复中断处继续，接着写完，不要重复已有内容）")
                    } else ctx
                }
            uiMessages = baseContext

            // 会话消息：非当前会话从 Room 读（它的界面状态不在 _state.messages 里）
            val convMessages: List<MessageItem> = if (isCurrent()) {
                _state.value.messages
            } else {
                localStore.loadAllMessages(convId)
            }

            // 占位气泡：首个 delta 到达前显示 ……
            // 续写模式：复用最后一条 bot 消息（清除中断标记），不新建占位气泡；
            // 起始文本取已有正文，流式在其后追加
            val continueFromMsg = if (continueMode) {
                convMessages.lastOrNull { !it.isSelf && it.senderId == botId }
            } else null
            latestText = continueFromMsg?.content ?: ""
            if (continueFromMsg != null) {
                botMsgId = continueFromMsg.id
                // 清掉中断标记段，保持纯正文继续追加
                val cleared = continueFromMsg.copy(
                    segments = continueFromMsg.segments?.filter { it.type != "sys.stop" }
                )
                // 快照留存：切走会话后收尾仍能拿到时间戳/版本段
                pendingBotPlaceholders[botMsgId] = cleared
                generatingBubbles[convId] = cleared
                // 续写同样接受流式快照落库（消息 id 复用，进程被杀后保留续写内容）
                streamingMsgIds.add(botMsgId)
                if (isCurrent()) {
                    _state.value = _state.value.copy(
                        messages = _state.value.messages.map { m ->
                            if (m.id == botMsgId) cleared else m
                        }
                    )
                }
            } else {
                botMsgId = "bot-local-msg-" + UUID.randomUUID()
                val placeholderSegs = buildList {
                    if (versionAnchorId != null) {
                        // 版本化生成：继承锚点**当前选中版本**的分支约束（嵌套分支）+ sys.ver 段
                        convMessages.toMessageNodes()
                            .firstOrNull { it.anchorId == versionAnchorId }
                            ?.selected?.branchConstraints()
                            ?.forEach { add(branchSegment(it.first, it.second)) }
                        add(versionSegment(versionAnchorId, versionIdx, versionIdx, System.currentTimeMillis() * 1000))
                    } else {
                        // 普通追加：挂到当前可见分支（切上游版本时新尾巴随分支切换）
                        // 注意用本会话的消息算分支，不能用 _state.value.messages——
                        // 非当前会话时那是别人的消息。
                        convMessages.toMessageNodes().resolveVisible()
                            .filter { it.versions.size > 1 }
                            .forEach { node -> add(branchSegment(node.anchorId, node.selectedIndex)) }
                    }
                    add(Segments.markdown("…"))
                }
                // 落库时的段：带 sys.pending 标记。进程若死在生成中，
                // 这一行会留在库里，由启动时的 settleStalePending 改成「已中断」。
                // 正常收尾会整条覆盖（见 finalizeLocalBotMessage），标记自然消失。
                val persistedSegs = placeholderSegs + Segments.pending()
                val placeholder = MessageItem(
                    id = botMsgId,
                    convId = convId,
                    senderId = botId,
                    senderName = senderName,
                    segments = placeholderSegs,
                    content = "…",
                    isSelf = false,
                    timestamp = if (versionAnchorId != null) versionAnchorTs + versionIdx
                    else System.currentTimeMillis() * 1000
                )
                // 快照留存：切走会话后收尾仍能拿到时间戳/版本段
                pendingBotPlaceholders[botMsgId] = placeholder
                // 按会话存一份：切回仍在生成的会话时用它重建气泡
                generatingBubbles[convId] = placeholder
                // 开始接受流式快照落库（进程被杀后至少保留最近一次内容）
                streamingMsgIds.add(botMsgId)
                // 落库占位（带 pending 标记）：这是「进程被杀后能知道这轮没跑完」
                // 的唯一凭据。非当前会话也要写——它同样可能在后台被杀。
                //
                // 落库会分配 seq，必须把它写回内存对象：内存里 seq=0 而库里是 N，
                // 两者排序不一致会让「刚发出的消息」排到会话最前面。
                val persisted = runCatching {
                    if (localStore.getConversation(convId) != null) {
                        val seq = localStore.insertMessage(placeholder.copy(segments = persistedSegs))
                        placeholder.copy(segments = persistedSegs, seq = seq)
                    } else null
                }.getOrNull()
                if (isCurrent()) {
                    // 占位必须真正进入消息流：只做 map 对「还不存在的消息」是空操作，
                    // 后续所有流式刷新都会因为找不到 msgId 被丢弃，最终整条回复不显示。
                    val shown = persisted ?: placeholder
                    _state.value = _state.value.copy(
                        messages = if (_state.value.messages.any { it.id == botMsgId }) {
                            _state.value.messages.map {
                                if (it.id == botMsgId) it.copy(seq = shown.seq) else it
                            }
                        } else {
                            _state.value.messages + shown
                        }
                    )
                }
                if (persisted != null) {
                    pendingBotPlaceholders[botMsgId] = persisted
                    generatingBubbles[convId] = persisted
                }
            }

            // 生成循环交给引擎：它只发事件、返回结果，不碰 UI 状态。
            val engine = com.cjhsy.linkzone.ai.exec.LocalExecutionEngine()

            val host = com.cjhsy.linkzone.ai.exec.ViewModelExecutionHost(
                streamFn = { messages, toolList ->
                    providerManager.getProviderByType(setting).streamText(
                        providerSetting = setting,
                        messages = messages,
                        params = TextGenerationParams(
                            model = model,
                            temperature = agent.temperature,
                            topP = agent.topP,
                            maxTokens = agent.maxTokens,
                            tools = toolList,
                            reasoningLevel = agent.reasoningLevel,
                            customHeaders = setting.customHeaders + agent.customHeaders,
                            customBody = agent.customBodies,
                        )
                    )
                },
                executeFn = { calls ->
                    executeToolCalls(convId, tools, calls) { tool, newStatus ->
                        // 审批挂起/批准时刷新卡片状态。
                        //
                        // 只改内存卡片、不落库：awaiting/running 都是过程态，
                        // 落库后重启会永久停在「等你确认」。终态由收尾覆盖。
                        //
                        // 用已有的 liveToolCards 全量重建，而不是就地改某个元素：
                        // Segments.tool 返回的是不可变对象，就地改不会触发 Compose 重组。
                        liveToolCards[tool.toolCallId] = Segments.tool(
                            callId = tool.toolCallId,
                            name = tool.toolName.ifBlank { "工具" },
                            input = previewText(tool.input, TOOL_STREAM_INPUT_MAX),
                            output = "",
                            ok = true,
                            status = newStatus,
                        )
                        updateLocalBotBubble(
                            convId, botMsgId, latestText, latestThinking,
                            toolSegs = liveToolCards.values.toList(),
                        )
                    }
                },
                usageFn = { u ->
                    runCatching {
                        usageStats.record(
                            modelId = model.modelId,
                            promptTokens = u.promptTokens,
                            completionTokens = u.completionTokens,
                            durationMs = u.durationMs,
                        )
                    }
                    /*
                     * 实时轨迹：这一步的 token 数到了。
                     *
                     * Usage 事件在一步结束时发出（引擎在清空消息上的 usage 前
                     * 抓一次），所以这里同时知道「这一步结束了」和「它用了多少
                     * token」。把该步最后一个还没收尾的 MODEL 段补上 token 与
                     * 结束时刻——面板上那一行才会从「进行中」变成「13 秒 · 2.2k」。
                     *
                     * 为什么用 durationMs 而不是当前时刻来收尾：引擎的
                     * durationMs 是它对「这一步花了多久」的权威口径（含工具
                     * 执行）。用 now 会把事件排队/节流的延迟算进去，偏大。
                     */
                    if (isCurrent()) {
                        _state.value = _state.value.copy(
                            liveTrace = finishStep(
                                _state.value.liveTrace,
                                promptTokens = u.promptTokens.toLong(),
                                completionTokens = u.completionTokens.toLong(),
                                durationMs = u.durationMs,
                                ttftMs = u.ttftMs,
                            ),
                        )
                    }
                },
                // 中断标记按会话读取：并行时 A 会话停止不能影响 B 会话
                interruptedFn = { convId in interruptedConvs },
            )

            val spec = com.cjhsy.linkzone.ai.exec.ExecutionSpec(
                convId = convId,
                botMessageId = botMsgId,
                modelId = model.modelId,
                messages = baseContext,
                tools = tools,
                maxToolSteps = agent.maxToolSteps.takeIf { it > 0 }?.coerceAtMost(200)
                    ?: MAX_TOOL_STEPS,
                continueFromText = continueFromMsg?.content.orEmpty(),
                // 插话取件口：引擎每步开头调用一次，取走本轮运行期间用户新发的消息
                steerProvider = {
                    drainSteers(convId).map { text ->
                        UIMessage.user(text)
                    }
                },
            )

            val result = engine.run(spec, host) { event ->
                when (event) {
                    /*
                     * 实时轨迹：这一步开始了。
                     *
                     * 开一段 MODEL，起点用引擎的时钟。为什么不等这一步结束再记：
                     * 生成中的面板要能看到「当前这步已经跑了 12 秒」，等结束
                     * 才记就等于面板永远是空的（这一轮只有最后一步会显示）。
                     */
                    is com.cjhsy.linkzone.ai.exec.ExecutionEvent.StepStarted -> {
                        if (isCurrent()) {
                            _state.value = _state.value.copy(
                                liveTrace = appendTrace(
                                    _state.value.liveTrace,
                                    TraceSeg(
                                        step = event.step,
                                        kind = TraceSeg.Kind.MODEL,
                                        startAt = event.startedAt,
                                    ),
                                ).let { if (it.startAt > 0L) it else it.copy(startAt = event.startedAt) },
                            )
                        }
                    }
                    /*
                     * 实时轨迹：这一步要说完了，工具即将开跑。
                     *
                     * 把当前 MODEL 段在工具开跑处**截断**（它实际只跑到这里），
                     * 再单开一段 TOOL。这样面板上「模型 13 秒 / 工具 0.1 秒」
                     * 才是真的分开，而不是把两步的合计摊一半。
                     *
                     * 注意此刻还收不到 token 数（Usage 事件在这一步结束才来），
                     * token 由后面的 Usage/StepSpan 补进对应段。
                     */
                    is com.cjhsy.linkzone.ai.exec.ExecutionEvent.ToolsStarting -> {
                        if (isCurrent()) {
                            _state.value = _state.value.copy(
                                liveTrace = splitAtTools(
                                    _state.value.liveTrace,
                                    step = event.step,
                                    at = event.startedAt,
                                    toolNames = event.toolNames,
                                ),
                            )
                        }
                    }
                    is com.cjhsy.linkzone.ai.exec.ExecutionEvent.TextUpdate -> {
                        latestText = event.text
                        if (isCurrent()) {
                            _state.value = _state.value.copy(generatingChars = event.text.length)
                        }
                        updateLocalBotBubble(convId, botMsgId, latestText, latestThinking)
                    }
                    is com.cjhsy.linkzone.ai.exec.ExecutionEvent.ThinkingUpdate -> {
                        latestThinking = event.thinking
                        updateLocalBotBubble(convId, botMsgId, latestText, latestThinking)
                    }
                    is com.cjhsy.linkzone.ai.exec.ExecutionEvent.ToolsStreaming -> {
                        /*
                         * 「每次调用整理一次」：只为**新出现的工具**和**状态跃迁**
                         * 建卡，参数增长本身不重建。
                         *
                         * # 旧实现为什么卡
                         *
                         * 引擎在参数生成期每 40ms 推一帧 ToolsStreaming（参数在变长）。
                         * 旧实现每帧都重建工具段 + 整条气泡：
                         *
                         *     Segments.tool(input = previewText(t.input, 512))   ← 每帧造新段
                         *     updateLocalBotBubble(toolSegs = 全量)               ← 每帧写 _state
                         *     → remember(message.segments) 失效
                         *     → visibleSegments() 重跑
                         *     → 整条消息重组，Markdown 重渲染
                         *
                         * 一个 3KB 的参数能推送几十帧，等于几十次全量重建。这就是
                         * 「一调用工具就卡」的直接原因。
                         *
                         * # 现在的粒度
                         *
                         * 一次工具调用只产生 3 次卡片更新：
                         *
                         *     参数开始生成 → 建卡（streaming，参数截断预览）
                         *     开始执行     → 改 status（running）
                         *     执行完成     → 终态（ToolsExecuted 分支）
                         *
                         * 中间参数怎么长都不碰 UI。用户看到的仍然是「它在写哪个
                         * 文件」，只是不再逐字刷新那一行 —— 而那一行本来也读不过来。
                         */
                        var dirty = false
                        event.calls.forEach { t ->
                            val prev = liveToolCards[t.callId]
                            // 已建过卡、且状态没变：保持原段不动。
                            // 这里刻意不刷新 input —— 参数在终态（ToolsExecuted）
                            // 会拿到完整版本，中间态的半截参数没有更新价值。
                            if (prev != null && prev.get("status") == t.status) return@forEach
                            liveToolCards[t.callId] = Segments.tool(
                                callId = t.callId,
                                name = t.name.ifBlank { "工具" },
                                input = previewText(t.input, TOOL_STREAM_INPUT_MAX),
                                output = "",
                                ok = t.status != "failed",
                                status = t.status,
                            )
                            dirty = true
                        }
                        // 纯参数增长（没有新工具、没有状态跃迁）：本帧不必刷新界面
                        if (dirty) {
                            updateLocalBotBubble(
                                convId, botMsgId, latestText, latestThinking,
                                toolSegs = liveToolCards.values.toList(),
                            )
                        }
                    }
                    is com.cjhsy.linkzone.ai.exec.ExecutionEvent.ToolsPending -> {
                        // 即时提示只在还没有可视卡片时兜底（例如 provider 不逐块给参数，
                        // 于是 ToolsStreaming 从未触发）。有卡片时由卡片表达进度。
                        if (liveToolCards.isEmpty()) {
                            updateLocalBotBubble(
                                convId, botMsgId, latestText, latestThinking,
                                statusHint = "⚙ 正在调用 ${event.toolNames.joinToString("、")} …"
                            )
                        }
                    }
                    is com.cjhsy.linkzone.ai.exec.ExecutionEvent.ToolsExecuted -> {
                        generatedImageUrls.clear()
                        generatedImageUrls.addAll(event.imageUrls)
                        // 已执行完的卡转为终态：ok 由输出判定，status 清掉
                        // （终态不该再显示「执行中」）
                        event.calls.forEach { c ->
                            liveToolCards[c.toolCallId] = c.toToolSegment()
                        }
                        updateLocalBotBubble(
                            convId, botMsgId, latestText, latestThinking,
                            toolSegs = liveToolCards.values.toList(),
                        )
                    }
                    is com.cjhsy.linkzone.ai.exec.ExecutionEvent.Sources -> {
                        event.sources.forEach { sourceMap.putIfAbsent(it.url, it.title) }
                    }
                    is com.cjhsy.linkzone.ai.exec.ExecutionEvent.Retrying -> {
                        // 重试原本是静默的：用户只看到「卡了一阵子突然出字」。
                        // 用 statusHint 显示，下一个 TextUpdate 会把它顶掉——
                        // 正是想要的：重试成功后提示自然消失，不留痕。
                        //
                        // 原因也要翻译：provider 给的是 "429 Too Many Requests" 这类原始文案。
                        updateLocalBotBubble(
                            convId, botMsgId, latestText, latestThinking,
                            statusHint = "⚠ ${event.reason.toUserMessage(ErrorMessages.CHAT_GENERATE)}，" +
                                "正在重试（${event.attempt}/${event.maxRetries}）…"
                        )
                    }
                    is com.cjhsy.linkzone.ai.exec.ExecutionEvent.Failed -> {
                        // 引擎抛出的是 provider/网关的原始英文，必须过一遍翻译
                        if (isCurrent()) {
                            _state.value = _state.value.copy(
                                error = event.message.toUserMessage(ErrorMessages.CHAT_GENERATE)
                            )
                        }
                    }
                    is com.cjhsy.linkzone.ai.exec.ExecutionEvent.Finished -> {
                        // 有 notice 才记。null 是正常完成，不该在气泡尾部留痕。
                        event.notice?.takeIf { it.isNotBlank() }?.let { abortNotice = it }
                    }
                    else -> Unit
                }
            }
            // 引擎的返回值是权威结果：事件可能因节流漏掉若干条
            uiMessages = result.messages
            latestText = result.text
            latestThinking = result.thinking
            thinkingMs = result.thinkingMs
            if (abortNotice.isNullOrBlank()) {
                result.notice?.takeIf { it.isNotBlank() }?.let { abortNotice = it }
            }
            turnSteps = result.steps
            resultStepSpans = result.stepSpans
            /*
             * 用权威 StepSpan 校正实时轨迹。
             *
             * 这一步兜的是「provider 不返回 usage」的情况：那种步不会发
             * Usage 事件，于是 finishStep 从没被调用过，MODEL 段永远 open。
             * 不校正的话，面板会把它一直显示成「进行中」并在生成结束后
             * 继续走秒，整条时间轴被无限拉长。
             */
            if (isCurrent()) {
                _state.value = _state.value.copy(
                    liveTrace = reconcileTrace(_state.value.liveTrace, result.stepSpans),
                )
            }
            sourceMap.clear()
            result.sources.forEach { sourceMap[it.url] = it.title }
            generatedImageUrls.clear()
            generatedImageUrls.addAll(result.imageUrls)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            if (isCurrent()) {
                _state.value = _state.value.copy(error = e.toUserMessage(ErrorMessages.CHAT_GENERATE))
            }
            abortNotice = abortNotice ?: e.toUserMessage(ErrorMessages.CHAT_GENERATE)
        } finally {
            // 停止/异常/正常结束统一收尾；NonCancellable 保证取消后仍能落库
            withContext(NonCancellable) {
                val wasInterrupted = interruptedConvs.remove(convId)
                val isCurrentNow = isCurrent()
                // finalize 内部异常（如落库失败）不得中断收尾
                runCatching {
                    val executedToolParts = uiMessages.lastOrNull()
                        ?.takeIf { it.role == MessageRole.ASSISTANT }
                        ?.parts?.filterIsInstance<UIMessagePart.Tool>()
                        ?.filter { it.isExecuted }
                        .orEmpty()
                    finalizeLocalBotMessage(
                        convId, botId, agent, model, botMsgId, senderName,
                        latestText, latestThinking, generatedImageUrls, executedToolParts,
                        thinkingMs = thinkingMs,
                        sources = sourceMap.map { (url, title) -> ChatSource(title = title, url = url) },
                        interrupted = wasInterrupted,
                        abortNotice = abortNotice,
                        turnSteps = turnSteps,
                        turnDurationMs = System.currentTimeMillis() - startedAt,
                        stepSpans = resultStepSpans,
                        compactInfo = compactInfo,
                        liveToolSegs = liveToolCards.values.toList(),
                    )
                }
                // 完成提醒：用户可能在锁屏等待。只有当前不在该会话时才值得提醒
                // （正在看着它的人不需要通知）。
                if (!isCurrentNow) {
                    runCatching {
                        notifyTurnDoneIfNeeded(
                            convName = conversations.value.firstOrNull { it.id == convId }?.name
                                ?: _state.value.currentName,
                            interrupted = wasInterrupted,
                        )
                    }
                }
                // 后台答完：记未读（用户没在看这个会话）
                if (!isCurrentNow && latestText.isNotBlank() && !wasInterrupted) {
                    runCatching { localStore.bumpUnread(convId) }
                }
                // 气泡已落库，内存快照可以释放
                generatingBubbles.remove(convId)
                // 只有当前会话才复位界面上的生成态
                if (isCurrentNow) {
                    /*
                     * 轨迹封口，但**不清空**。
                     *
                     * 用户点开活动条是为了「刚才那轮到底慢在哪」——这个诉求
                     * 在生成结束后依然存在，甚至更常发生（生成中他多半在看
                     * 回复正文）。清空会让面板在结束那一刻突然变空。
                     *
                     * 保留到下一轮开始（runLocalGeneration 开头会重置）。
                     * 历史轮次的轨迹另由 sys.turn 段的 spans 重建，两者不冲突。
                     */
                    _state.value = _state.value.copy(
                        generating = false,
                        generatingStartedAt = 0L,
                        generatingChars = 0,
                        liveTrace = sealTrace(_state.value.liveTrace, System.currentTimeMillis()),
                    )
                }
            }
        }
    }

    /** 回复署名：换模型重答时附带模型名，便于区分同问多答 */
    private fun senderNameFor(agent: LlmAgent, model: Model, overrideModelId: String?): String =
        agent.name.ifBlank { "AI" } +
            if (overrideModelId != null) " · " + model.displayName.ifBlank { model.modelId } else ""


    /** 点击「继续生成」：在现有回复基础上续写（Deepseek 式） */
    fun continueGeneration() {
        if (!isLocalConv()) return
        val convId = _state.value.currentConvId
        if (isGenerating(convId)) return
        startGeneration(convId, _state.value.currentBotId, continueMode = true)
    }

    /** 生成结束：无内容移除占位，有内容刷新气泡并落库（本地 Room / 云端 upsert） */
    private suspend fun finalizeLocalBotMessage(
        convId: String,
        botId: String,
        agent: LlmAgent,
        model: Model,
        botMsgId: String,
        senderName: String,
        text: String,
        thinking: String = "",
        imageUrls: List<String> = emptyList(),
        /** 本轮已执行的工具调用：落库为 tool 段（输入/输出截断），UI 折叠卡片展示 */
        toolParts: List<UIMessagePart.Tool> = emptyList(),
        /** 思考耗时（毫秒）：落库后折叠面板显示「已思考 N 秒」 */
        thinkingMs: Long = 0L,
        /** 联网搜索来源：落库为 sources 段，AI 回复下方显示来源摘要 */
        sources: List<ChatSource> = emptyList(),
        /** 本轮被用户主动中断：气泡尾部追加 sys.stop 段，保留正文并允许续写 */
        interrupted: Boolean = false,
        /**
         * 引擎上报的中止原因（步数超限 / 生成失败等）。
         *
         * 非空时在气泡尾部追加 sys.abort 段。这原本是被丢掉的：
         * `Finished(notice)` 落在 sink 的 `else -> Unit` 里，主流程也从不读
         * `result.notice`，于是「跑到一半停下」在界面上完全没有痕迹——
         * 用户只能截图问「为什么停了」。
         */
        abortNotice: String? = null,
        /** 本轮工具循环步数（模型调用次数）；0 = 未记录，不显示脚注 */
        turnSteps: Int = 0,
        /** 本轮总耗时（毫秒），用于脚注「用时」 */
        turnDurationMs: Long = 0L,
        /** 逐步明细（展开脚本流可看到每步耗时） */
        stepSpans: List<com.cjhsy.linkzone.ai.exec.StepSpan> = emptyList(),
        /** 本轮发生过的上下文压缩（非空时追加 sys.compact 段） */
        compactInfo: CompactOutcome? = null,
        /**
         * 流式期间累积的工具卡。
         *
         * 只在 [toolParts] 为空时兜底使用：正常结束时有执行完的工具，
         * 以引擎返回值（[toolParts]）为权威；中断/失败时无执行完的工具，
         * 但参数可能已生成大半，用这里的卡片保留可见性。
         */
        liveToolSegs: List<MessageSegment> = emptyList(),
    ) {
        // 切换会话后占位气泡已不在当前消息流：用切换前保存的快照兜底，
        // 保证旧会话的回复照常落库，也不会写进新会话
        val snapshot = pendingBotPlaceholders.remove(botMsgId)
        // 收尾开始：立即停止接受流式快照，否则延迟的节流落库会覆盖最终内容
        streamingMsgIds.remove(botMsgId)
        lastStreamPersistAt.remove(botMsgId)
        val placeholderItem = _state.value.messages
            .takeIf { _state.value.currentConvId == convId }
            ?.firstOrNull { it.id == botMsgId }
            ?: snapshot
        // 中止原因：引擎给的是 provider/网关原始英文，落库前必须过一遍翻译。
        // 旧实现把原文直接写进 sys.abort（"stream timeout: no data received…"），
        // 用户看到的是一段内部日志。翻译放在这里而不是事件处理处：
        // 步数超限这类中文 notice 会被 translator 原样放过，两种来源不必分开处理。
        val abortText = abortNotice?.takeIf { it.isNotBlank() }
            ?.let { runCatching { it.toUserMessage(it) }.getOrDefault(it) }
        val trimmed = text.trim()
        // 剥离正文中的 <think> 标签（部分模型把思考过程写进正文而非 reasoning 通道）
        val (thinkFromText, cleanText) = extractThinkTags(trimmed)
        val finalText = cleanText.trim()
        val finalThinking = (thinking + thinkFromText).trim()
        // 续写时若本轮没有新工具调用，沿用气泡上已落库的 tool 段，避免被整体重建冲掉
        val placeholderSegs = placeholderItem?.segments
        val toolSegs = if (toolParts.isNotEmpty()) {
            toolParts.map { it.toToolSegment() }
        } else if (liveToolSegs.isNotEmpty()) {
            // 中断/失败时没有执行完的工具（`isExecuted == false` 已被过滤掉），
            // 但参数可能已经生成了大半。直接丢掉会让用户看着「明明写了命令，
            // 一停就没了」。这里用流式期间累积的卡片兜底。
            //
            // 状态改成 `interrupted` 而不是 `failed`：工具根本没跑过，
            // 说「失败」是在陈述一件没发生的事。`interrupted` 渲染为「已中断」。
            //
            // 这是**唯一**会带 status 落库的路径，且只有这一个值：
            // 其它状态（streaming/running）都是过程态，落库后重启会永久停在
            // 「生成参数中」——所以正常的 toToolSegment 从不写 status。
            liveToolSegs.map { seg ->
                MessageSegment(
                    type = seg.type,
                    data = seg.data + (
                        "status" to kotlinx.serialization.json.JsonPrimitive("interrupted")
                        ),
                )
            }
        } else {
            placeholderSegs?.filter { it.type == "tool" }.orEmpty()
        }
        // 用户中断时即使正文还没开始（只有思考过程），也保留气泡：思考内容可回看，
        // 且下方需要出现「继续生成」按钮；无思考无正文（刚发就停）才移除占位
        val keepThinkingOnly = interrupted && finalThinking.isNotBlank()
        // 有中止原因时必须保留气泡：否则「跑到步数上限但一句正文都没写」
        // 这种情况会把整条消息删掉，连「已终止：工具调用步数超过 32」都看不到——
        // 这正是用户看到「突然停了、什么都没有」的最坏情况。
        val keepForAbort = !abortText.isNullOrBlank()
        if (finalText.isEmpty() && imageUrls.isEmpty() && toolSegs.isEmpty() &&
            !keepThinkingOnly && !keepForAbort
        ) {
            if (_state.value.currentConvId == convId) {
                _state.value = _state.value.copy(
                    messages = _state.value.messages.filterNot { it.id == botMsgId }
                )
            }
            // 占位已落库（带 pending 标记）：删气泡必须连带删库，
            // 否则留下一条永远停在「生成中」的孤儿消息，下次启动被误判为中断。
            runCatching { localStore.deleteMessages(listOf(botMsgId)) }
            return
        }
        // 版本化生成的消息：保留占位气泡携带的版本/分支元数据段（sys.ver / sys.br）
        val sysSegs = placeholderSegs
            ?.filter { it.type == VERSION_SEG || it.type == BRANCH_SEG }.orEmpty()
        // 续写时若本轮没有新的联网来源，沿用气泡上已有的 sources 段
        val sourceSeg = if (sources.isNotEmpty()) Segments.sources(sources)
        else placeholderSegs?.firstOrNull { it.type == "sources" }
        /*
         * 段顺序由 [assembleAnswerSegments] 统一给出：元数据 → 思考 → 正文 → 工具卡 → 尾部。
         *
         * 与 buildStreamingSegments 用的是**同一个函数**，所以不会再出现
         * 「流式一个顺序、收尾另一个顺序」导致结束时整条消息重排。
         */
        val segments = assembleAnswerSegments(
            metaSegs = sysSegs,
            thinkingSeg = if (finalThinking.isNotBlank()) Segments.thinking(finalThinking, thinkingMs) else null,
            bodySeg = if (finalText.isNotBlank()) Segments.markdown(finalText) else null,
            // 交付文件卡：插在正文之后、工具卡之前。
            //
            // # 为什么在工具卡之前
            //
            // present 的产物是**答案的一部分**，工具卡是过程。用户读完正文
            // 最想看到的就是「东西在哪」，再往下才是「它做了哪些步骤」。
            // 若放在工具卡之后，一长串工具行会把卡片推到屏幕外。
            presentedSeg = presentToolFiles(toolSegs),
            toolSegs = toolSegs,
            trailing = buildList {
                imageUrls.forEach { url -> add(Segments.image(url = url)) }
                sourceSeg?.let { add(it) }
                // 用户主动中断：在尾部追加"已中断"标记（正文保留不撤回），
                // 消息行上会出现「继续生成」按钮；落库后重启仍可见
                if (interrupted) {
                    add(
                        MessageSegment(
                            type = "sys.stop",
                            data = mapOf("reason" to JsonPrimitive("user"))
                        )
                    )
                }
                // 中止原因（步数超限等）：渲染为「已终止：<原因>」，与用户中断区分开。
                // 两者可以同时存在——用户中断后引擎也会带 interrupted 标记。
                abortText?.let { reason ->
                    add(Segments.abort(reason))
                }
                // 上下文压缩：先于执行摘要出现——它改变的是「这一轮看到了什么」，
                // 解释了后续为什么可能「不记得」更早的内容。
                // 降级（summary 为空）也要写，并明确标出是硬截断。
                compactInfo?.let { c ->
                    add(
                        Segments.compact(
                            count = c.count,
                            summary = if (c.degraded) "" else c.summary,
                        )
                    )
                    if (c.degraded) {
                        add(Segments.abort("上下文压缩失败，已直接截断早期消息"))
                    }
                }
                // 执行摘要（用时 · 步数）：始终追加。
                // 不只在"异常"时加——正常答完也需要，否则无法区分
                // 「模型认为做完了」和「撞步数上限被掐断」。
                if (turnSteps > 0) {
                    add(Segments.turnMeta(steps = turnSteps, durationMs = turnDurationMs, spans = stepSpans))
                }
            },
        )
        if (_state.value.currentConvId == convId) {
            _state.value = _state.value.copy(
                messages = _state.value.messages.map { m ->
                    if (m.id == botMsgId) m.copy(segments = segments, content = finalText) else m
                }
            )
            // 占位气泡已被用户删除/重新生成清掉：本地都不在了，不再落库陈旧内容
            if (_state.value.messages.none { it.id == botMsgId }) return
        }
        if (isLocalConvId(convId)) {
            // 会话已被删除（收尾超时后才完成）：不再写入，避免留下孤儿消息
            if (localStore.getConversation(convId) == null) return
            // 本地会话：占位气泡即最终消息（同 id），直接落本地库；
            // 版本化生成的消息沿用占位气泡的锚点时间戳，保证版本聚集
            val timestamp = placeholderItem?.timestamp ?: System.currentTimeMillis() * 1000
            // seq 沿用占位气泡的：它是这条消息在会话里的位置锚点。
            // store 层也会按 id 查库回填，但内存对象可能已被清（用户切走），
            // 显式带上更稳妥。
            localStore.insertMessage(
                MessageItem(
                    id = botMsgId,
                    convId = convId,
                    senderId = botId,
                    senderName = senderName,
                    segments = segments,
                    content = finalText,
                    isSelf = false,
                    timestamp = timestamp,
                    seq = placeholderItem?.seq ?: 0L
                )
            )
            localStore.touch(
                convId,
                finalText.ifBlank { if (imageUrls.isNotEmpty()) "[图片]" else "[思考中断]" }.take(NAME_MAX_LEN),
                // 会话排序用真实当前时间（旧消息重生成后会话应置顶）；
                // 消息自身时间戳沿用锚点聚集值，仅用于版本排序/分页
                System.currentTimeMillis() * 1000
            )
            // 首答完成：AI 生成会话标题（失败回退首条消息）+ 回复建议。
            // 放到独立的 launch 里：这两件事都要再发一次模型请求，
            // 在收尾的 NonCancellable 里等它们会把「生成结束」推迟几十秒
            // （前台服务通知与 generating 复位都卡在后面）。
            if (finalText.isNotBlank()) {
                val userTextNow = if (_state.value.currentConvId == convId) {
                    _state.value.messages.firstOrNull { it.isSelf }?.content.orEmpty()
                } else null
                viewModelScope.launch {
                    val userText = userTextNow
                        ?: localStore.loadAllMessages(convId).firstOrNull { it.isSelf }?.content.orEmpty()
                    maybeGenerateLlmTitle(
                        convId = convId,
                        agent = agent,
                        userText = userText,
                        aiText = finalText
                    )
                    // 回复建议只对当前正在看的会话生成，避免切走后覆盖新会话的建议
                    if (_state.value.currentConvId == convId) {
                        maybeGenerateSuggestions(agent, model, finalText)
                    }
                }
            }
            return
        }
        // 云端 upsert 是网络请求（readTimeout 30s）。收尾跑在 NonCancellable 里，
        // 在这里 await 它会让停止按钮/前台服务释放一起被拖住 → 用户看到
        // 「模型早就答完了，界面还在转圈」。UI 已经用本地占位消息渲染完毕，
        // 服务端回包只用于把占位替换成正式 id，异步做即可。
        val payload = UpsertMsgRequest(
            id = UUID.randomUUID().toString(),
            segments = json.encodeToJsonElement(ListSerializer(MessageSegment.serializer()), segments),
            content = finalText,
            senderId = botId,
            senderName = senderName,
            isSelf = false,
            timestamp = System.currentTimeMillis() * 1000
        )
        viewModelScope.launch {
            chatRepository.upsertMessage(convId, payload).onSuccess { saved ->
                // 服务端正式消息（其他设备可经增量同步拿到）替换本地占位；
                // 已切到别的会话时不再改当前消息流
                if (_state.value.currentConvId == convId) {
                    _state.value = _state.value.copy(
                        messages = _state.value.messages.map { if (it.id == botMsgId) saved else it }
                    )
                }
            }
        }
    }

    /** 刷新本地生成中的 bot 气泡文本（空文本显示 …）；thinking 非空时前置思考过程段；保留 sys.ver 版本段 */
    private fun updateLocalBotBubble(
        convId: String,
        msgId: String,
        text: String,
        thinking: String = "",
        /** 非空时在正文尾部追加工具执行状态行（不覆盖正文），流式恢复后自动消失 */
        statusHint: String? = null,
        /**
         * 流式中的工具卡（参数正在生成 / 已在执行）。
         *
         * # 为什么每次全量传入
         *
         * 工具卡是**累积**的：一轮可能有多个工具调用，先出来的卡片不能因为
         * 后一个变化而消失。让调用方维护完整列表并整份传入，比在这里增量合并
         * 简单得多——增量合并要处理「同 id 更新 / 新增 / 顺序」三件事，
         * 而这里只有 3~5 个元素，全量重建的开销可以忽略。
         *
         * 收尾时由 finalizeLocalBotMessage 用完整 tool 段覆盖，不依赖这里。
         */
        toolSegs: List<MessageSegment> = emptyList(),
    ) {
        val (thinkFromText, clean) = extractThinkTags(text)
        val mergedThinking = (thinking + thinkFromText).trim()
        val md = clean.ifBlank { if (statusHint != null) "" else "…" }
        // 已切到别的会话：气泡不在当前消息流，跳过界面刷新避免串进新会话，
        // 但必须把最新进度「连同 segments」记进 generatingBubbles——
        // 切回来时 restoreGeneratingBubble 是按 segments 渲染的，只更新 content
        // 会让用户看到一条只有「…」的气泡（正文明明已经生成过）。
        if (_state.value.currentConvId != convId) {
            val base = generatingBubbles[convId] ?: pendingBotPlaceholders[msgId] ?: return
            val segments = buildStreamingSegments(base.segments, mergedThinking, toolSegs, md)
            generatingBubbles[convId] = base.copy(
                segments = segments,
                content = listOf(md, statusHint).filterNotNull()
                    .filter { it.isNotBlank() }.joinToString(" "),
            )
            persistStreamingSnapshot(convId, msgId, segments, md)
            return
        }
        // 内容没变就什么都不做。
        //
        // 事件层已经按 40~140ms 节流，但节流是按时间放行的，不保证内容真的变了：
        // 工具执行期间每帧都会重发同一份正文 + 同一批工具卡。每次写 `_state`
        // 都会让下游 `remember(messages)` 失效、`toMessageNodes()` 重跑、
        // Markdown 重新解析——纯属白烧主线程。
        val target = _state.value.messages.firstOrNull { it.id == msgId } ?: return
        // 思考内容也要参与「是否变化」：只更新 thinking 时 md 不变，
        // 旧判断会直接 return，导致思考块在流式期间一直停在上一次内容。
        val sameThinking = target.segments
            ?.firstOrNull { it.type == "thinking" }?.get("text").orEmpty() == mergedThinking
        val alreadySame = target.content == md &&
            sameThinking &&
            target.segments?.any { it.type == "markdown" && it.get("content") == md } == true &&
            target.segments?.filter { it.type == "tool" }.orEmpty() == toolSegs
        if (alreadySame) return
        val segments = buildStreamingSegments(target.segments, mergedThinking, toolSegs, md, statusHint)
        val content = listOf(md, statusHint).filterNotNull()
            .filter { it.isNotBlank() }.joinToString(" ")
        _state.value = _state.value.copy(
            // 只替换目标那条，其余保持原引用——`.map` 出来的新列表元素虽然相等，
            // 但下游 LazyColumn 的条目会认为自己变了。
            messages = _state.value.messages.map { m ->
                if (m.id == msgId) {
                    m.copy(segments = segments, content = content)
                } else m
            }
        )
        // 节流落库：进程被杀时库里至少留着最近一次快照（带 sys.pending），
        // 重启后 settleStalePending 会显示「已中断 + 半截正文」，而不是空「…」。
        //
        // 复用上面已经算好的 `segments`：旧实现在这里又调了一次
        // `buildStreamingSegments(同参数)`，等于每帧白做一份完全相同的列表
        // （含 filter + buildList 分配）。statusHint 那个参数在落库时不带，
        // 所以只在有 statusHint 时重建。
        persistStreamingSnapshot(
            convId,
            msgId,
            if (statusHint == null) segments
            else buildStreamingSegments(target.segments, mergedThinking, toolSegs, md),
            md,
        )
    }

    /**
     * 流式气泡的段结构：保留版本/分支元数据段，思考 → 正文 → 工具卡。
     * 当前会话与「已切走」两条刷新路径共用，保证切回来看到的内容一致。
     *
     * # 为什么工具卡在正文**之后**（旧实现在前）
     *
     * 旧顺序 `thinking → tool → markdown` 让工具卡长在消息顶部。一次工具有
     * 几十帧参数更新，每帧都可能把顶部撑高，于是用户看到的是「内容在跳」，
     * 而末尾的正文反而被推得看不见。
     *
     * 工具卡是**过程**，不是答案。放在正文之后有两个好处：
     *
     *   · 正文永远从消息顶部开始写，流式时只是「往下长」，不会推走已读内容
     *   · 工具卡按执行顺序堆在下面，读法变成「先看它答了什么，再看它做了什么」
     *
     * 与 dsh-go 的语义一致：它的 `foldTurns` 也是把工具折进正文之后的过程区。
     */
    private fun buildStreamingSegments(
        baseSegs: List<MessageSegment>?,
        thinking: String,
        toolSegs: List<MessageSegment>,
        markdown: String,
        statusHint: String? = null,
    ): List<MessageSegment> = assembleAnswerSegments(
        metaSegs = baseSegs?.filter {
            it.type == VERSION_SEG || it.type == BRANCH_SEG
        }.orEmpty(),
        thinkingSeg = if (thinking.isNotBlank()) Segments.thinking(thinking) else null,
        bodySeg = if (markdown.isNotBlank()) Segments.markdown(markdown) else null,
        toolSegs = toolSegs,
        trailing = if (!statusHint.isNullOrBlank()) listOf(Segments.markdown(statusHint)) else emptyList(),
    )

    /**
     * 流式快照节流落库（约 1 秒一次）。
     *
     * # 为什么不等收尾再落
     *
     * 生成中只更新内存，进程被系统杀掉后库里只剩占位「…」——用户回来看到的
     * 是「已终止：应用被关闭」，正文全部消失。节流落库把损失压到最多 1 秒。
     *
     * 只在 [streamingMsgIds] 仍包含该消息时写：收尾会先把 id 移除再写最终内容，
     * 因此延迟的落库任务不会覆盖最终结果。
     */
    private fun persistStreamingSnapshot(
        convId: String,
        msgId: String,
        segments: List<MessageSegment>,
        content: String,
    ) {
        if (content.isBlank() || !isLocalConvId(convId)) return
        val now = System.currentTimeMillis()
        if (now - (lastStreamPersistAt[msgId] ?: 0L) < 1_000L) return
        lastStreamPersistAt[msgId] = now
        viewModelScope.launch {
            runCatching {
                if (!streamingMsgIds.contains(msgId)) return@runCatching
                // 保留 pending 标记：进程真死时 settleStalePending 靠它识别这一轮没跑完
                localStore.updateMessageContent(msgId, segments + Segments.pending(), content)
            }
        }
    }

    /**
     * 模型是否能看图：自身显式声明优先；只声明了 TEXT 或未声明时查 ModelRegistry 默认能力。
     * 用于按模型能力裁剪视觉类工具（不支持时不给 ask_user_for_photo 白忙一场）。
     */
    private fun supportsVision(m: Model): Boolean {
        val registryInput = com.cjhsy.linkzone.ai.registry.ModelRegistry.MODEL_INPUT_MODALITIES.getData(m.modelId)
        return Modality.IMAGE in m.inputModalities ||
            (m.inputModalities.size == 1 && m.inputModalities.first() == Modality.TEXT && Modality.IMAGE in registryInput) ||
            (m.inputModalities.isEmpty() && Modality.IMAGE in registryInput)
    }

    /** 解析 Agent 绑定的模型；未绑定时回退第一个可用 Provider 的首个 CHAT 模型 */
    private suspend fun resolveChatModel(agent: LlmAgent): Pair<ProviderSetting, Model>? {
        val providers = llmRepository.getProviders().filter { it.enabled }
        // chatModelId 存的是「providerId/modelId」复合引用：同一 modelId 出现在多个
        // 服务商下时也能精确命中用户选的那一个
        providers.resolveModel(agent.chatModelId)?.let { return it }
        providers.forEach { p ->
            p.models.firstOrNull { it.type == ModelType.CHAT }?.let { return p to it }
        }
        return null
    }

    /** 按复合引用精确解析模型（多模型重答用）；找不到返回 null 回退默认解析 */
    private suspend fun resolveChatModelById(modelRef: String): Pair<ProviderSetting, Model>? =
        llmRepository.getProviders().filter { it.enabled }.resolveModel(modelRef)

    /**
     * 解析图片生成模型：优先智能体指定的 imageModelId，否则取第一个 IMAGE 类型模型。
     * 指定的 id 匹配时不限制模型类型（用户可能把图像接口模型标成 CHAT）。
     */
    private suspend fun resolveImageModel(agent: LlmAgent): Pair<ProviderSetting, Model>? {
        val providers = llmRepository.getProviders().filter { it.enabled }
        providers.resolveModel(agent.imageModelId)?.let { return it }
        providers.forEach { p ->
            p.models.firstOrNull { it.type == ModelType.IMAGE }?.let { return p to it }
        }
        return null
    }

    /** 解析 OCR 视觉模型：优先 ocrModelId，否则取第一个支持 IMAGE 输入的 CHAT 模型 */
    private suspend fun resolveVisionChatModel(preferredRef: String?): Pair<ProviderSetting, Model>? {
        val providers = llmRepository.getProviders().filter { it.enabled }
        providers.resolveModel(preferredRef)?.let { return it }
        providers.forEach { p ->
            p.models.firstOrNull {
                it.type == ModelType.CHAT && Modality.IMAGE in it.inputModalities
            }?.let { return p to it }
        }
        return null
    }
    /**
     * 组装本地生成要注入的工具集（记忆 / 搜索 / 技能 / 本地 / 会话 / 出图 / 工作区 / MCP）。
     *
     * # 为什么单独抽出来
     *
     * 这段原本嵌在 [runLocalGeneration] 里，占 74 行。它与流式收发、状态机都无关——
     * 输入是「智能体配置 + 模型」，输出是「一组 Tool」，是个纯装配函数。
     * 留在主流程里让那个函数长到 377 行，读代码时要在「调用模型」和「拼工具」之间反复跳。
     *
     * @param searchOptions 联网搜索配置；null 表示未启用
     * @param memoryAgentId 记忆归属 id（全局记忆或本智能体）
     */
    private suspend fun buildLocalTools(
        convId: String,
        agent: LlmAgent,
        model: Model,
        searchOptions: com.cjhsy.linkzone.data.search.SearchServiceOptions?,
        memoryAgentId: String,
        /**
         * 当前委派深度（主代理 = 0）。
         *
         * 子代理构建自己的工具集时传 1，这样 `subagent` 工具的 depth 是 1、
         * 而它内部的 runner 再建工具时传 2 …… 到了 maxDepth 工具就不注入，
         * 递归自然终止。没有这个参数会无限套娃：子代理建工具 → 又拿到
         * subagent 工具 → 又能派子代理。
         */
        depth: Int = 0,
    ): List<Tool> = buildList {
            // 待办清单：多步任务时模型用它规划进度，UI 在输入栏上方显示。
            // 会话按 convId 寻址：并行生成时不能把 B 会话的待办写进 A 会话
            // 无论是否绑定工作区都提供 —— 它是「任务管理」而不是「文件操作」。
            add(
                com.cjhsy.linkzone.data.ai.buildTodoWriteTool { todos ->
                    // 会话按 convId 寻址：并行生成时不能把 B 会话的待办写进 A 会话
                    todoStore.save(convId, todos)
                    if (_state.value.currentConvId == convId) {
                        _state.value = _state.value.copy(todos = todos)
                    }
                }
            )
            /*
             * 目标三件套：create_goal / get_goal / update_goal。
             *
             * 和 todo_write 一样无条件提供——它是「任务管理」而不是「文件操作」，
             * 不依赖工作区。会话级：并存两个会话各自的目标互不影响。
             */
            addAll(
                com.cjhsy.linkzone.data.ai.buildGoalTools(
                    load = { goalStore.load(convId) },
                    save = { goal ->
                        goalStore.save(convId, goal)
                        if (_state.value.currentConvId == convId) {
                            _state.value = _state.value.copy(goal = goal)
                        }
                    },
                )
            )
            if (agent.enableMemory) {
                addAll(
                    buildMemoryTools(
                        json = json,
                        onCreation = { content -> llmRepository.addMemory(memoryAgentId, content) },
                        onUpdate = { id, content -> llmRepository.updateMemoryContent(id, content) },
                        onDelete = { id -> llmRepository.deleteMemory(id) },
                        // list 只在记忆被预算裁剪时才有额外价值；提供成本极低，
                        // 而它同时修掉了「描述里教模型 search 但枚举里没有」的问题。
                        onList = { llmRepository.getMemoriesOfAgent(memoryAgentId) },
                    )
                )
            }
            addAll(createSearchTools(searchOptions))
            // 联网开关同时注入直连抓取：没有配置搜索服务商时也能读用户给出的链接
            if (agent.enableWebSearch) {
                add(com.cjhsy.linkzone.data.ai.buildWebFetchTool())
            }
            addAll(createSkillTools(agent.enabledSkills, llmRepository.getSkills()))
            // skill 创作工具：对话中创建/优化本地 skill（对齐 skill-creator 的对话驱动体验）
            addAll(createSkillWriteTools(
                getSkills = { llmRepository.getSkills() },
                upsertSkill = { llmRepository.upsertSkill(it) }
            ))
            // 本地工具：时间感知/剪贴板/追问/日历/TTS，按智能体开关启用
            addAll(createLocalTools(
                appContext, agent.localTools,
                askUserBridgeFor(convId), askPhotoBridgeFor(convId),
                supportsImageInput = supportsVision(model)
            ))
            // 会话查询工具：让模型按需检索历史会话（仅本地会话可见）
            if (agent.enableConversationTools) {
                addAll(createConversationTools(
                    loadConversations = {
                        localStore.getConversations().map {
                            ConvSummary(it.id, it.name, it.last_msg, it.lastTime)
                        }
                    },
                    loadAllMessages = { convId -> localStore.loadAllMessages(convId) }
                ))
            }
            // 图片生成：模型按用户要求主动出图，结果直接渲染进回复气泡
            if (agent.enableImageGeneration) {
                resolveImageModel(agent)?.let { (imgSetting, imgModel) ->
                    add(buildImageGenerateTool(appContext, providerManager, imgSetting, imgModel))
                }
            }
            // 代码工作区：本地 / SSH 同一种工作区，统一注入 workspace_* 四工具。
            // workspaceId 优先（新绑定总是只写一个字段）；sshWorkspaceId 兼容旧数据。
            val wsBackend: com.cjhsy.linkzone.workspace.WorkspaceBackend? = run {
                val localId = agent.workspaceId
                if (localId != null) {
                    workspaceManager.get(localId)?.let {
                        com.cjhsy.linkzone.workspace.LocalWorkspaceBackend(
                            workspace = it,
                            runner = com.cjhsy.linkzone.workspace.WorkspaceShellRunner
                                .select(appContext)
                        )
                    }
                } else {
                    agent.sshWorkspaceId?.let { sshId ->
                        llmRepository.getSshWorkspace(sshId)?.takeIf { it.enabled }?.let { cfg ->
                            com.cjhsy.linkzone.data.ai.SshSessionManager.init(appContext.filesDir)
                            com.cjhsy.linkzone.workspace.SshWorkspaceBackend(cfg)
                        }
                    }
                }
            }
            wsBackend?.let { addAll(createWorkspaceTools(it)) }
            /*
             * 工作区增强工具：读图 / 交付文件 / 工作目录。
             *
             * 与上面 createWorkspaceTools 分开是因为它们各有前提：
             *
             *   · read_image 需要模型支持图像输入（否则 provider 收到 Image
             *     part 会直接 400）。这里用 supportsVision 判断
             *   · present 需要能校验路径存在，所以同样挂在后端上
             *   · working_directory 只读后端元信息，无需额外条件
             */
            wsBackend?.let { backend ->
                if (supportsVision(model)) {
                    add(com.cjhsy.linkzone.data.ai.buildReadImageTool(backend))
                }
                add(com.cjhsy.linkzone.data.ai.buildPresentTool())
                add(com.cjhsy.linkzone.data.ai.buildWorkingDirectoryTool(
                    backend = backend,
                    current = { workingDirs[convId].orEmpty() },
                    setCurrent = { workingDirs[convId] = it },
                ))
            }
            mcpManager.getAllAvailableTools(agent.mcpServers).forEach { (serverId, serverName, tool) ->
                add(
                    Tool(
                        name = "mcp__${serverName}__${tool.name}",
                        description = tool.description ?: "",
                        parameters = { tool.inputSchema },
                        needsApproval = { tool.needsApproval },
                        execute = { args -> mcpManager.callTool(serverId, tool.name, args.jsonObject) },
                    )
                )
            }
            // 子代理：把「读很多文件才答得上」的任务委派出去，主上下文只收结论。
            // 只读 —— 子代理后台运行没有 UI 挂审批卡，写类工具进不来。
            if (agent.enableSubagent) {
                val maxDepth = agent.subagentMaxDepth.coerceIn(1, 5)
                // depth = 当前这一层的层级（主代理 = 0）；maxDepth = 允许的最大层级。
                // depth < maxDepth 才注入：maxDepth=1 时主代理可派一次（子代理在 1 层），
                // 但 1 层的子代理不再能派（1 < 1 为假）。
                if (depth < maxDepth) {
                    add(
                        com.cjhsy.linkzone.ai.exec.buildSubagentTool(
                            runner = subagentRunner(depth + 1, maxDepth),
                            depth = depth,
                            maxDepth = maxDepth,
                        )
                    )
                }
            }
    }

    /** 子代理可用的工具：只保留只读的，且不含「问用户」这类会挂起的。 */
    private val subagentAllowedTools = setOf(
        "workspace_read_file", "workspace_glob", "workspace_grep",
        /*
         * 读图进白名单：子代理常需要看截图/图表才能答对。
         * 不加 present —— 它把文件推给**用户**，子代理的产物应回到主代理，
         * 由主代理统一交付。不加 goal —— 目标是主会话的意图，
         * 子代理改它会污染跨轮状态。
         */
        "workspace_read_image", "working_directory",
        "recent_chats", "conversation_search",
        "memory_tool", "use_skill",
        "get_time_info", "device_info", "get_location",
        "contacts_query", "sms_query", "call_log_query", "calendar_query",
        "photo_query", "usage_stats",
        "search_web", "scrape_web", "web_fetch", "http_request",
        "todo_write",
    )

    /**
     * 子代理执行器。
     *
     * 复用同一个 [LocalExecutionEngine]，只把工具集换成只读白名单、
     * 状态回调写成空（子代理不碰 UI）。这就是把生成循环抽出来的回报 ——
     * 不需要再写一遍循环，也不需要第二套消息流。
     */
    private fun subagentRunner(
        childDepth: Int,
        maxDepth: Int,
    ): com.cjhsy.linkzone.ai.exec.SubagentRunner =
        object : com.cjhsy.linkzone.ai.exec.SubagentRunner {
            override suspend fun run(
                request: com.cjhsy.linkzone.ai.exec.SubagentRequest,
                onProgress: (String) -> Unit,
            ): com.cjhsy.linkzone.ai.exec.SubagentOutcome {
                val agent = _state.value.currentAgent
                    ?: return com.cjhsy.linkzone.ai.exec.SubagentOutcome(
                        ok = false, text = "", error = "没有可用的智能体"
                    )
                val resolved = runCatching {
                    if (request.modelId != null) resolveChatModelById(request.modelId)
                    else resolveChatModel(agent)
                }.getOrNull()
                    ?: return com.cjhsy.linkzone.ai.exec.SubagentOutcome(
                        ok = false, text = "", error = "模型未配置"
                    )
                val (setting, model) = resolved

                // 子代理的上下文：只有任务本身，不带主对话历史。
                // 这正是它存在的意义 —— 读完几十个文件也不污染主上下文。
                val messages = buildList {
                    add(UIMessage.system(renderSystemPrompt(agent, model)))
                    add(UIMessage.user(request.prompt))
                }
                // 传 childDepth：子代理若还有余量，自己也能再派一层
                // 子代理有独立 convId：它的 todo / 追问不能写进主会话
                val subConvId = "subagent-${System.nanoTime()}"
                val tools = buildLocalTools(subConvId, agent, model, null, agent.id, childDepth)
                    .filter { it.name in subagentAllowedTools || it.name == "subagent" }

                val host = com.cjhsy.linkzone.ai.exec.ViewModelExecutionHost(
                    streamFn = { msgs, toolList ->
                        providerManager.getProviderByType(setting).streamText(
                            providerSetting = setting,
                            messages = msgs,
                            params = TextGenerationParams(
                                model = model,
                                temperature = agent.temperature,
                                topP = agent.topP,
                                maxTokens = agent.maxTokens,
                                tools = toolList,
                                reasoningLevel = agent.reasoningLevel,
                                customHeaders = setting.customHeaders + agent.customHeaders,
                                customBody = agent.customBodies,
                            ),
                        )
                    },
                    executeFn = { calls -> executeToolCalls(subConvId, tools, calls) },
                )
                val spec = com.cjhsy.linkzone.ai.exec.ExecutionSpec(
                    convId = subConvId,
                    botMessageId = "subagent",
                    modelId = model.modelId,
                    messages = messages,
                    tools = tools,
                    maxToolSteps = request.maxSteps,
                )
                return try {
                    val result = com.cjhsy.linkzone.ai.exec.LocalExecutionEngine()
                        .run(spec, host) { event ->
                            when (event) {
                                is com.cjhsy.linkzone.ai.exec.ExecutionEvent.ToolsPending ->
                                    event.toolNames.firstOrNull()?.let(onProgress)
                                else -> Unit
                            }
                        }
                    val text = result.text.trim()
                    val notice = result.notice
                    when {
                        text.isNotEmpty() -> com.cjhsy.linkzone.ai.exec.SubagentOutcome(
                            ok = true, text = text, steps = result.steps
                        )
                        notice != null -> com.cjhsy.linkzone.ai.exec.SubagentOutcome(
                            ok = false, text = "", steps = result.steps, error = notice
                        )
                        else -> com.cjhsy.linkzone.ai.exec.SubagentOutcome(
                            ok = false, text = "", steps = result.steps,
                            error = "子代理没有产出任何内容"
                        )
                    }
                } catch (e: kotlinx.coroutines.CancellationException) {
                    throw e
                } catch (e: Exception) {
                    com.cjhsy.linkzone.ai.exec.SubagentOutcome(
                        ok = false, text = "", error = e.message ?: e.javaClass.simpleName
                    )
                }
            }
        }


    /** 组装 LLM 请求消息：system（prompt 变量替换）+ 历史上下文（阶梯式截断）+ 提示词注入 */
    private suspend fun buildLocalContext(
        convId: String,
        agent: LlmAgent,
        model: Model,
        trimTrailingAssistant: Boolean = false
    ): ContextBuild {
        // 会话消息按 convId 取：本函数可能为**非当前**会话组装上下文（并行生成）
        val convMessages: List<MessageItem> = if (_state.value.currentConvId == convId) {
            _state.value.messages
        } else {
            localStore.loadAllMessages(convId)
        }
        val messages = mutableListOf<UIMessage>()
        val systemPrompt = renderSystemPrompt(agent, model)
        if (systemPrompt.isNotBlank()) {
            messages += UIMessage.system(systemPrompt)
        }
        // 上下文源：按版本节点取每个节点当前选中的版本（旧版本不进上下文）
        val selected = convMessages.toMessageNodes().selectedMessages()
        val source = if (trimTrailingAssistant) {
            // 重生成/换模型重答：剔除末尾的 bot 回复（保留在界面为旧版本，但不进本次上下文）
            selected.dropLastWhile { !it.isSelf }.ifEmpty { selected }
        } else {
            selected
        }
        // 手动压缩检查点是按会话存的：别的会话的检查点不能拿来截断这一轮
        val convKey = convId
        val history = buildList {
            for (msg in source) {
                if (msg.recalled || msg.uploadFailed) continue
                msg.toLlmUIMessage()?.let { ui ->
                    // 非视觉正则：仅修改 Text part 的文本（进上下文），Image 等其他 part 完整保留
                    val scope = if (msg.isSelf) "user" else "assistant"
                    val newParts = ui.parts.map { part ->
                        if (part is com.cjhsy.linkzone.ai.ui.UIMessagePart.Text) {
                            com.cjhsy.linkzone.ai.ui.UIMessagePart.Text(
                                applyAgentRegexes(agent, part.text, scope, visual = false)
                            )
                        } else part
                    }
                    // 调试：确认图片是否真的进了上下文
                    val imgParts = newParts.filterIsInstance<com.cjhsy.linkzone.ai.ui.UIMessagePart.Image>()
                    if (imgParts.isNotEmpty()) {
                        android.util.Log.d("LZC-image", "buildLocalContext userMsg images=${imgParts.size} urls=${imgParts.map { it.url }}")
                    }
                    add(ui.copy(parts = newParts))
                }
            }
        }
        // 上下文压缩：手动检查点优先（用户从扩展面板主动触发），其次自动压缩
        //（RikkaHub CompressPrompt 思路：把将被截断的旧消息总结为检查点，保留近期消息）
        val manual = manualCheckpoint
            ?.takeIf { it.first == convKey && history.size > manualCheckpointCovered }
        // 压缩元信息：本轮若发生压缩，要带到气泡的 sys.compact 段上。
        // 只在压缩真的发生（count > 0）时才有值，且只作用于本会话的这一轮。
        val compactOutcome: CompactOutcome? = when {
            manual != null -> null  // 手动压缩已在 compressContextNow 里提示过，不重复
            agent.enableContextCompression && agent.contextMessageLimit > 0 &&
                history.size > agent.contextMessageLimit ->
                compressContext(history, agent.contextMessageLimit, agent, model)
            else -> null
        }
        val compressed = when {
            manual != null -> listOf(manual.second) + history.drop(manualCheckpointCovered)
            compactOutcome != null -> compactOutcome.messages
            else -> history.limitContext(agent.contextMessageLimit)
        }
        messages += compressed
            // 先把单条工具结果压到 6KB（本轮刚跑完的是 32KB 级原文），
            // 再按字符预算截断。顺序不能反：先截窗口会把刚跑的工具结果整条丢掉。
            .clampToolOutputs()
            // 第二道闸：按字符预算截断，预算取自**该模型**的上下文窗口。
            // 条数限制治不了「一条 workspace_shell 结果 32KB」这种情况，
            // 实测出现过单轮 47 万 prompt tokens → 服务端 prefill 一分多钟
            // → 任何上游超时都先于首个 token 触发（表现为"流式一直超时"）。
            .limitByBudget(charBudgetFor(model.resolveInputTokenBudget()))
            .let {
                if (agent.enableTimeReminder) {
                    applyTimeReminder(it, agent.timeReminderIntervalMinutes)
                } else it
            }
            // 非视觉模型：图片必须转文本（启用 OCR 时用视觉模型识别，否则降级占位）
            .let { applyOcrTransform(agent, model, it) }
            // 发送前把 file:// 图片统一预编码为 data: URL（fail-loud：
            // 读不到文件立即报错上屏，杜绝 Provider 静默丢图只剩"[图片]"占位）
            .let { ensureImagesEncoded(it) }

        // 提示词注入：模式注入 + 世界书（Lorebook）关键词触发
        val hasPromptRefs = agent.promptIds.isNotEmpty() || agent.lorebookIds.isNotEmpty()
        val result = if (!hasPromptRefs) {
            messages
        } else {
            val prompts = llmRepository.getPrompts()
            val lorebooks = llmRepository.getLorebooks()
            LlmPromptInjector.apply(messages, prompts, lorebooks, agent.promptIds, agent.lorebookIds)
        }
        android.util.Log.d("LZC-ctx", "context built: msgs=${result.size} " +
            "chars=${result.sumOf { it.estimatedChars() }} " +
            "budget=${charBudgetFor(model.resolveInputTokenBudget())} " +
            "window=${model.resolveContextWindow()} model=${model.modelId} " +
            "toolOutputs=${result.sumOf { m -> m.parts.filterIsInstance<UIMessagePart.Tool>().size }}")
        return ContextBuild(messages = result, compact = compactOutcome?.takeIf { it.count > 0 })
    }

    /**
     * 一次上下文构建的产物。
     *
     * 除了消息本身，还带上「这一轮发生了压缩吗」——
     * 压缩的提示要写进气泡的 `sys.compact` 段，而消息列表里没有位置放这件事
     * （检查点 SYSTEM 消息不进 UI）。
     */
    private data class ContextBuild(
        val messages: List<UIMessage>,
        val compact: CompactOutcome? = null,
    )

    /**
     * 上下文压缩：把超过 [limit] 的旧消息用 LLM 总结为一条检查点 SYSTEM 消息，
     * 保留近期 [limit] 条。总结失败时退化为纯截断（limitContext）。
     *
     * 返回值带上「压了多少条 / 摘要是什么 / 是否降级」——UI 需要把它写进
     * `sys.compact` 段，否则压缩对用户完全不可见（只在「AI 忘了前面的事」时才被察觉）。
     */
    private suspend fun compressContext(
        history: List<UIMessage>,
        limit: Int,
        agent: LlmAgent,
        model: Model
    ): CompactOutcome {
        if (history.size <= limit) return CompactOutcome(history, 0)
        val dropCount = history.size - limit
        val toSummarize = history.take(dropCount)
        val summary = runCatching {
            val (setting, _) = resolveChatModel(agent) ?: return@runCatching null
            val content = toSummarize.joinToString("\n") { msg ->
                val role = when (msg.role) {
                    MessageRole.USER -> "用户"
                    MessageRole.ASSISTANT -> "助手"
                    MessageRole.SYSTEM -> "系统"
                    else -> "未知"
                }
                "$role：${msg.toText().take(400)}"
            }
            val result = providerManager.getProviderByType(setting).generateText(
                providerSetting = setting,
                messages = listOf(
                    UIMessage.user(
                        """
                        Below is an earlier part of a conversation. Summarize it concisely,
                        preserving key facts, decisions, user preferences, and any unfinished tasks.
                        Write the summary in the same language as the conversation.
                        Do not add commentary.

                        $content
                        """.trimIndent()
                    )
                ),
                params = TextGenerationParams(
                    model = model,
                    temperature = 0.2f,
                    maxTokens = 400
                )
            )
            result.message.parts
                .filterIsInstance<UIMessagePart.Text>()
                .joinToString("") { it.text }
                .trim()
        }.getOrNull().orEmpty()

        if (summary.isBlank()) {
            // 降级：摘要调用失败（网络/模型/超时）。仍然截断以保住上下文窗口，
            // 但必须让用户知道「这次是硬截断，不是总结」——两者的信息损失差别很大。
            return CompactOutcome(
                messages = history.limitContext(limit),
                count = dropCount,
                summary = "",
                degraded = true,
            )
        }
        val checkpoint = UIMessage.system(
            "<context_summary>\n$summary\n</context_summary>"
        ).copy(isContextCheckpoint = true)
        return CompactOutcome(
            messages = listOf(checkpoint) + history.drop(dropCount),
            count = dropCount,
            summary = summary,
        )
    }

    /** 一次压缩的结果：消息列表 + 供 UI 展示的元信息。 */
    private data class CompactOutcome(
        val messages: List<UIMessage>,
        /** 被折叠的消息条数；0 = 没有压缩 */
        val count: Int,
        /** 摘要正文；空 = 降级为纯截断 */
        val summary: String = "",
        /** 摘要失败、退化为硬截断 */
        val degraded: Boolean = false,
    )

    // ---- 手动压缩（扩展面板入口） ----
    /** 手动压缩检查点（内存态）：convId to checkpoint；进程重启后丢失，自动压缩兜底 */
    private var manualCheckpoint: Pair<String, UIMessage>? = null
    /** 检查点覆盖的消息条数（buildMessages 时 drop 掉这部分历史） */
    private var manualCheckpointCovered: Int = 0

    /** 当前会话智能体绑定的代码工作区名（扩展面板入口显示用） */
    fun boundWorkspaceName(): String? =
        _state.value.currentAgent?.workspaceId?.let { workspaceManager.get(it)?.name }

    /**
     * 手动触发上下文压缩：把较早消息总结为检查点并在后续每轮请求复用
     * （内存态，跨会话/进程重启失效）。生成中忽略。
     */
    fun compressContextNow() {
        if (_state.value.generating) return
        val convId = _state.value.currentConvId
        val agent = _state.value.currentAgent ?: return
        viewModelScope.launch {
            val (_, model) = resolveChatModel(agent) ?: run {
                _state.value = _state.value.copy(error = "未配置可用模型，无法压缩")
                return@launch
            }
            val selected = _state.value.messages.toMessageNodes().selectedMessages()
            // 文档解析（PDF/DOCX 等）是重 IO/CPU，离开主线程避免压缩前界面冻结
            val history = withContext(Dispatchers.IO) {
                buildList {
                    for (msg in selected) {
                        if (msg.recalled || msg.uploadFailed) continue
                        msg.toLlmUIMessage()?.let { add(it) }
                    }
                }
            }
            val keep = agent.contextMessageLimit.takeIf { it > 0 } ?: 20
            if (history.size <= keep + 4) {
                _state.value = _state.value.copy(error = "当前消息不多，无需压缩")
                return@launch
            }
            val before = history.size
            val checkpoint = compressContext(history, keep, agent, model)
                .messages
                .firstOrNull { it.isContextCheckpoint }
            if (checkpoint == null) {
                _state.value = _state.value.copy(error = "压缩失败（模型未返回摘要），可稍后重试")
            } else {
                manualCheckpoint = convId to checkpoint
                manualCheckpointCovered = before - keep
                _state.value = _state.value.copy(
                    error = null,
                    compressedThisSession = true,
                )
                _manualCompressNotice.value = "已压缩：早期 ${before - keep} 条消息已总结为检查点"
            }
        }
    }

    /** 手动压缩结果提示（一次性事件流，UI 侧 Toast） */
    private val _manualCompressNotice = MutableStateFlow<String?>(null)
    val manualCompressNotice: StateFlow<String?> = _manualCompressNotice.asStateFlow()

    fun consumeCompressNotice() {
        _manualCompressNotice.value = null
    }

    /** OCR 结果进程内缓存（图片 URL → 识别文本），同图多轮对话只识别一次 */
    private val ocrCache = android.util.LruCache<String, String>(50)

    /**
     * OCR 输入变换器（移植 RikkaHub OcrTransformer）：
     * 当前对话模型不支持图片输入时，把消息中的本地图片 part 替换为文本——
     * 智能体启用 OCR 且存在视觉模型时，用视觉模型识别/描述图片；否则降级为 "[图片]" 占位，
     * 避免把 image part 发给纯文本模型导致接口报错。
     */
    private suspend fun applyOcrTransform(
        agent: LlmAgent,
        chatModel: Model,
        messages: List<UIMessage>
    ): List<UIMessage> {
        // 只有用户明确开启 OCR 时才做图片→文本替换；否则始终传图给 API，
        // 即使模型没在 registry 标 visionInput()——主流模型大多实际支持，
        // API 层报错比静默替换成 [图片] 让 AI 看不到好
        if (!agent.enableOcr) return messages
        val vision = resolveVisionChatModel(agent.ocrModelId) ?: return messages
        return messages.map { m ->
            m.copy(
                parts = m.parts.map { part ->
                    if (part is UIMessagePart.Image) {
                        val text = performOcr(part.url, vision.first, vision.second)
                        UIMessagePart.Text(text)
                    } else part
                }
            )
        }
    }

    /** file:// 与自托管相对路径（/public/...）图片预编码缓存：url → data: URL（避免每轮生成重复压缩/下载） */
    private val imageEncodeCache = android.util.LruCache<String, String>(32)

    /**
     * 发送前预编码（fail-loud）：把上下文里所有本地图片统一转成 data: URL，
     * 三个 Provider 的编码器对 data: 均原样透传，等于在唯一入口完成读图。
     *
     * 处理两类本地来源：
     * - file://：相册/文件选择器缓存的原文件，直接压缩编码；
     * - /public/...：服务端自托管相对路径。本地智能体可能直连第三方代理/官方 API，
     *   对方访问不到该地址，必须在端上内联（优先读上传时缓存的原文件，否则回源下载），
     *   与 RikkaHub「请求构建阶段内联 base64」的做法一致，与所用端点无关。
     *
     * 文件丢失/解码失败时：①聊天页立即报错（不再让 AI 答"只看到占位符"）；
     * ②该图替换为显式文本标记，模型与用户都能明确看到哪张图没传上。
     */
    private suspend fun ensureImagesEncoded(messages: List<UIMessage>): List<UIMessage> =
        withContext(Dispatchers.IO) {
            var firstError: String? = null
            val out = messages.map { m ->
                if (m.parts.none { it is UIMessagePart.Image }) return@map m
                m.copy(parts = m.parts.map { part ->
                    if (part !is UIMessagePart.Image) return@map part
                    val url = part.url
                    // http(s)/data: 由 Provider 原样透传，无需本地处理
                    val isLocalSource = url.startsWith("file://") || url.startsWith("/")
                    if (!isLocalSource) return@map part
                    imageEncodeCache.get(url)?.let { return@map UIMessagePart.Image(it) }
                    val result = part.encodeBase64(withPrefix = true)
                    result.onSuccess { encoded ->
                        imageEncodeCache.put(url, encoded.base64)
                        android.util.Log.d("LZC-image", "pre-encode ok url=$url bytes=${encoded.base64.length}")
                    }
                    result.onFailure { e ->
                        android.util.Log.w("LZC-image", "pre-encode FAILED url=$url", e)
                        if (firstError == null) firstError = e.toUserMessage("未知错误")
                    }
                    result.getOrNull()?.let { UIMessagePart.Image(it.base64) }
                        ?: UIMessagePart.Text("[图片读取失败：${url.substringAfterLast('/')}]")
                })
            }
            firstError?.let {
                _state.value = _state.value.copy(error = "${ErrorMessages.IMAGE_ENCODE_FAIL}：$it")
            }
            out
        }

    /** 调视觉模型识别单张图片，带缓存；失败返回错误占位文本 */
    private suspend fun performOcr(
        imageUrl: String,
        setting: ProviderSetting,
        visionModel: Model
    ): String {
        ocrCache.get(imageUrl)?.let { return it }
        val result = runCatching {
            providerManager.getProviderByType(setting).generateText(
                providerSetting = setting,
                messages = listOf(
                    UIMessage.system(OCR_PROMPT),
                    UIMessage(
                        role = MessageRole.USER,
                        parts = listOf(UIMessagePart.Image(imageUrl))
                    )
                ),
                params = TextGenerationParams(
                    model = visionModel,
                    temperature = 0.2f,
                    maxTokens = 800
                )
            )
        }.getOrElse { return "[ERROR, OCR failed: ${it.toUserMessage("未知错误")}]" }
        val content = result.message.parts
            .filterIsInstance<UIMessagePart.Text>()
            .joinToString("") { it.text }
            .trim()
            .ifBlank { return "[ERROR, OCR failed]" }
        val wrapped = """
            <image_file_ocr>
            $content
            </image_file_ocr>
            * The image_file_ocr tag contains a description of an image that the user uploaded to you, not the user's prompt.
        """.trimIndent()
        ocrCache.put(imageUrl, wrapped)
        return wrapped
    }

    /** 把工具系统提示（技能索引等）追加进首条 SYSTEM 消息 */
    private fun mergeSystemPrompt(        messages: List<UIMessage>,
        extra: String
    ): List<UIMessage> {
        if (messages.isEmpty()) return listOf(UIMessage.system(extra).copy(isSynthetic = true))
        val first = messages.first()
        if (first.role != MessageRole.SYSTEM) {
            return listOf(UIMessage.system(extra).copy(isSynthetic = true)) + messages
        }
        val original = first.parts.filterIsInstance<UIMessagePart.Text>().joinToString("") { it.text }
        return listOf(first.copy(parts = listOf(UIMessagePart.Text("$original\n$extra")))) + messages.drop(1)
    }

    /**
     * 执行工具调用并回填输出；单个工具失败以 error JSON 作为输出继续（对齐 RikkaHub）。
     * 标记了 needsApproval 的工具（写文件/改文件/shell/日历写删等）先在聊天里挂确认卡片，
     * 用户批准才执行；拒绝则以 error JSON 告知模型「用户拒绝」，不中断整轮生成。
     */
    /**
     * 执行一批工具调用。
     *
     * @param onStatus 卡片状态回调：审批挂起时把卡片从「执行中」改成「等你确认」。
     *
     * # 为什么必须回调
     *
     * 引擎在 `executeTools` **之前**就发了 `status="running"`——那时它只知道
     * 「派发了」。真正可能卡住的是审批：写文件、shell 这类工具会挂起等你回答。
     * 不回调的话界面会出现自相矛盾的一幕：卡片写着「执行中」，底部却在问
     * 「要执行吗？」——同一个工具，一边说在跑一边问要不要跑。
     *
     * 子代理调用不传这个参数（没有界面），默认 null 即可。
     */
    private suspend fun executeToolCalls(
        convId: String,
        tools: List<Tool>,
        calls: List<UIMessagePart.Tool>,
        onStatus: ((UIMessagePart.Tool, String) -> Unit)? = null,
    ): List<UIMessagePart.Tool> {
        /*
         * 结果按位置回填，最后按原始顺序拼回。
         *
         * 引擎按 toolCallId 回填，但返回值必须与入参等长且同序 ——
         * 并发跑完的完成顺序不是入参顺序，所以不能靠 append。
         */
        val results = arrayOfNulls<UIMessagePart.Tool>(calls.size)

        /*
         * 分批：连续的「只读且免审批」调用合成一段并发跑，遇到写类调用断开。
         *
         * # 为什么不是「整批先分两类再各跑一遍」
         *
         * 那样会破坏顺序依赖。模型完全可能在同一个批次里发出
         *
         *     workspace_write_file(a.txt)  →  workspace_grep("x", a.txt)
         *
         * 若把两个读、写拆开分组，grep 会与写并发执行，读到的是旧内容 ——
         * 模型会看到「刚写的字不在文件里」，然后开始胡乱重试。
         *
         * 按「连续段」切分则天然保持相对顺序：一段并发的只读调用整体
         * 落在前一个写之后、后一个写之前。
         *
         * # 为什么并发上限是 4
         *
         * 一次 20 个 grep 全放出去会把线程池和磁盘 IO 打满，而收益递减
         * （设备上的瓶颈本来就是存储和 SSH 延迟）。4 够快，也不会让
         * 单个慢工具把整段拖住太久。
         */
        var index = 0
        while (index < calls.size) {
            if (!canRunConcurrently(tools, calls[index])) {
                results[index] = executeOne(convId, tools, calls[index], onStatus)
                index++
                continue
            }
            val start = index
            while (index < calls.size && canRunConcurrently(tools, calls[index])) index++
            val segment = (start until index).toList()

            if (segment.size == 1) {
                results[start] = executeOne(convId, tools, calls[start], onStatus)
            } else {
                segment.chunked(MAX_CONCURRENT_TOOLS).forEach { chunk ->
                    coroutineScope {
                        chunk
                            .map { i ->
                                async(Dispatchers.IO) {
                                    i to executeOne(convId, tools, calls[i], onStatus)
                                }
                            }
                            .awaitAll()
                            .forEach { (i, result) -> results[i] = result }
                    }
                }
            }
        }
        return results.mapIndexed { i, r -> r ?: calls[i] }
    }

    /**
     * 这个调用能否与相邻的调用并发跑。
     *
     * 判据是工具自己声明的风险位：`needsApproval == false` 表示它不改状态。
     * 再叠加用户权限档位（必须是「允许」，否则会挂审批卡）。
     *
     * # 为什么还要一张黑名单
     *
     * 有些工具 `needsApproval` 是 false 但**不能并发**，理由各不相同：
     *   · ask_user / ask_user_for_photo：挂起等用户回答，两个同时挂会抢同一个提问位
     *   · memory_tool：自增 id，并发创建拿到的顺序不确定
     *   · subagent / image_generate：单次代价太大，并发只会互相抢算力和配额
     *   · clipboard_tool：全局剪贴板，后写的赢，并发等于随机
     */
    private fun canRunConcurrently(tools: List<Tool>, call: UIMessagePart.Tool): Boolean {
        if (call.toolName in nonConcurrentTools) return false
        val def = tools.firstOrNull { it.name == call.toolName } ?: return false
        val args = runCatching { json.parseToJsonElement(call.input.ifBlank { "{}" }) }
            .getOrElse { buildJsonObject {} }
        // 读不到风险位时按「需要审批」处理：宁可串行，也不要猜错
        val askByDefault = runCatching { def.needsApproval(args) }.getOrDefault(true)
        if (askByDefault) return false
        return toolPermissions.policyFor(call.toolName, false) == ToolPermission.Allow
    }

    /** 执行单个工具调用（原 [executeToolCalls] 的主体，移出来供并发复用）。 */
    private suspend fun executeOne(
        convId: String,
        tools: List<Tool>,
        call: UIMessagePart.Tool,
        onStatus: ((UIMessagePart.Tool, String) -> Unit)? = null,
    ): UIMessagePart.Tool {
        val def = tools.firstOrNull { it.name == call.toolName }
            ?: return call.copy(output = listOf(UIMessagePart.Text(errorJson("工具 '${call.toolName}' 不存在"))))
        val args = runCatching { json.parseToJsonElement(call.input.ifBlank { "{}" }) }
            .getOrElse { buildJsonObject {} }
        // 权限档位（RikkaHub 式）：允许=直接执行，每次询问=挂确认卡片，禁止=拒绝并告知模型。
        // 用户点「总是允许」后该工具长期免询问；等待期间停止生成 → 协程取消 → CCE 正常传播
        val askByDefault = runCatching { def.needsApproval(args) }.getOrDefault(false)
        val approvalState = when (toolPermissions.policyFor(call.toolName, askByDefault)) {
            ToolPermission.Allow -> call.approvalState
            ToolPermission.Deny -> return call.copy(
                output = listOf(UIMessagePart.Text(errorJson("工具 '${call.toolName}' 已被用户禁用，未执行。"))),
                approvalState = ToolApprovalState.Denied("已禁用")
            )
            // 审批等待要如实反映在卡片上：这期间工具一步都没跑。
            // 引擎在 executeTools 之前已把卡片置为 running，若不改回来，
            // 界面会出现「卡片说执行中、底部问要不要执行」的自相矛盾。
            ToolPermission.Ask -> {
                onStatus?.invoke(call, "awaiting")
                when (awaitToolApproval(convId, call)) {
                    true -> {
                        // 批准后工具才真正开始跑，卡片跟着切回「执行中」
                        onStatus?.invoke(call, "running")
                        ToolApprovalState.Approved
                    }
                    false -> return call.copy(
                        output = listOf(UIMessagePart.Text(errorJson("用户拒绝了本次工具调用，未执行。"))),
                        approvalState = ToolApprovalState.Denied("用户拒绝")
                    )
                }
            }
        }
        val output = runCatching {
            // 工具执行统一切 IO：shell 命令等待/文件读写/联系人短信查询等均为阻塞调用，
            // 在主线程跑满 5s 即触发 ANR 被系统查杀（三次实测 ANR 堆栈均指向此处）
            withContext(Dispatchers.IO) { def.execute(args) }
        }.getOrElse { e ->
            if (e is CancellationException) throw e
            listOf(UIMessagePart.Text(errorJson(e.toUserMessage("工具调用失败"))))
        }
        // 空输出必须补占位：`isExecuted` 的定义是 output.isNotEmpty()，
        // 工具成功但确实没有返回值时（清理类、通知类 MCP 工具）会被判成
        // 「未执行」，下一轮又被捞出来重复执行，且 tool_call / tool_result
        // 的配对会被拆散（上游直接 400）。
        val nonEmptyOutput = output.ifEmpty {
            listOf(UIMessagePart.Text("{\"success\":true,\"output\":\"\"}"))
        }
        return call.copy(output = nonEmptyOutput, approvalState = approvalState)
    }

    /** 并发执行的上限（每个连续只读段内部） */
    private val MAX_CONCURRENT_TOOLS = 4

    /**
     * 不能并发的工具：`needsApproval` 声明为 false，但并发会出问题。
     *
     * 逐项理由见 [canRunConcurrently] 的注释。这里是保守名单：
     * 少并发一个工具最多慢一点，并发错一个工具会丢数据或卡住界面。
     */
    private val nonConcurrentTools = setOf(
        "ask_user", "ask_user_for_photo",
        "memory_tool",
        "create_skill", "update_skill",
        "subagent", "image_generate",
        "clipboard_tool",
        "present",
        "job_kill",
    )

    /**
     * 记录「要在工作区打开的文件」，供工作区页进入时读取。
     *
     * 交付文件卡（`present`）点击后调用。跨页通道用 SharedPreferences：
     * 两个页面各有自己的 ViewModel，中间隔着一次导航，没有共享状态可传。
     */
    fun requestOpenWorkspaceFile(path: String) {
        if (path.isBlank()) return
        llmPrefs.putPendingWorkspaceFile(path)
    }

    /**
     * 从工具段里提取 `present` 声明的交付文件，变成一张产物卡。
     *
     * # 为什么从工具段派生
     *
     * 工具只能返回 [com.cjhsy.linkzone.ai.ui.UIMessagePart]，没法直接造消息段。
     * 而 present 的入参本身就是文件清单，收尾时解析一次即可——
     * 不需要额外的传输通道，历史消息重放时也能重建。
     *
     * # 为什么读 input 而不是 output
     *
     * output 只有 `{success, count}` 这样的回执；文件清单在 **input** 里
     * （模型提交的 `files` 数组）。读 output 拿不到路径。
     *
     * # 失败的不算交付
     *
     * `ok=false` 的 present（路径不存在、被拒绝）不该画卡片——用户点开
     * 会发现文件不存在，比不显示更糟。
     */
    private fun presentToolFiles(toolSegs: List<MessageSegment>): MessageSegment? {
        val files = mutableListOf<Pair<String, String>>()
        toolSegs.forEach { seg ->
            if (seg.get("name") != "present") return@forEach
            // 注意：Segments.tool 的 ok=true 时 seg() 会**省略**该字段
            // （见 ChatModels 里 tool() 的注释「ok=false 时字段被 seg() 省略」）。
            // 所以这里不能直接 getBool —— 那会把成功判成失败，
            // 卡片永远不出现。显式排除失败态即可。
            if (seg.get("status") == "denied") return@forEach
            val okField = seg.data["ok"]
            if (okField != null && !seg.getBool("ok")) return@forEach
            val raw = seg.get("input")
            val arr = runCatching {
                json.parseToJsonElement(raw).jsonObject["files"]
                    ?.jsonArray
            }.getOrNull() ?: return@forEach
            arr.forEach { el ->
                val o = el as? kotlinx.serialization.json.JsonObject ?: return@forEach
                val path = o["path"]?.jsonPrimitive?.contentOrNull?.trim()
                if (path.isNullOrBlank()) return@forEach
                val note = o["description"]?.jsonPrimitive?.contentOrNull?.trim().orEmpty()
                files.add(path to note)
            }
        }
        return Segments.present(files)
    }

    /*
     * ---------- 实时轨迹的累积 ----------
     *
     * 为什么不写成一个可变对象：_state 是 immutable 的 snapshot，每次更新
     * 都整体替换。轨迹的累积也必须走同一条路，否则「界面上显示的轨迹」与
     * 「state 里的轨迹」会分叉（一个改了、一个没改），下次重组就跳回去。
     *
     * 三个函数各管一个事件，职责单一：
     *   appendTrace  ← StepStarted（开新 MODEL 段）
     *   splitAtTools ← ToolsStarting（截断 MODEL、开 TOOL 段）
     *   finishStep   ← Usage（收尾该步、回填 token）
     */

    /**
     * 开一段新 MODEL 段。
     *
     * 同一 step 已经有 MODEL 段时替换而不是追加：理论上 StepStarted 每步
     * 只发一次，但「引擎重启/重试」时同一 step 可能重来。追加会让面板上
     * 出现两根同一步的模型条，看着像跑了两次。
     */
    private fun appendTrace(trace: TurnTrace, seg: TraceSeg): TurnTrace {
        val kept = trace.segs.filterNot { it.step == seg.step && it.kind == TraceSeg.Kind.MODEL }
        return trace.copy(
            segs = kept + seg,
            // startAt 记**本轮**起点，不是这一步：时间轴要从第一次开跑铺起
            startAt = if (trace.startAt > 0L) trace.startAt else seg.startAt,
        )
    }

    /**
     * 模型说完了，工具即将开跑：把当前 MODEL 段在 [at] 截断，另开 TOOL 段。
     *
     * # 为什么必须截断
     *
     * MODEL 段的 startAt 是这一步开始。若不截断，它会在 finishStep 时被
     * 一直算到「这一步整体结束」——包含了工具那段时间。面板上就会看到
     * 「模型 13 秒」，而实际上模型只想了 12.9 秒、工具跑了 0.1 秒，且总
     * 时间轴被重复计算（模型段和工具段重叠）。
     *
     * 找到该 step 最后一个还没收尾的 MODEL 段来截断（正常只有一个）。
     */
    private fun splitAtTools(
        trace: TurnTrace,
        step: Int,
        at: Long,
        toolNames: List<String>,
    ): TurnTrace {
        val segs = trace.segs.toMutableList()
        // 从后往前找该步最后一个仍开放的 MODEL 段
        val idx = segs.indexOfLast {
            it.step == step && it.kind == TraceSeg.Kind.MODEL && it.open
        }
        if (idx >= 0) {
            val m = segs[idx]
            // 截断点不能早于起点（时钟回拨/事件乱序时保护）
            segs[idx] = m.copy(endAt = at.coerceAtLeast(m.startAt))
        }
        segs += TraceSeg(
            step = step,
            kind = TraceSeg.Kind.TOOL,
            startAt = at,
            toolName = toolNames.firstOrNull().orEmpty(),
            toolCount = toolNames.size,
        )
        return trace.copy(segs = segs)
    }

    /**
     * 这一步跑完：收尾该步所有仍未结束的段，并把 token 回填到 MODEL 段。
     *
     * [durationMs] 是引擎给的「这一步花了多久」（模型 + 工具合计）。用它
     * 反推结束时刻，而不是用 now：事件是排队消费的，now 会比真实结束晚
     * 几十毫秒到几百毫秒（重试退避时更夸张），会让时间轴尾部长出一截空白。
     */
    private fun finishStep(
        trace: TurnTrace,
        promptTokens: Long,
        completionTokens: Long,
        durationMs: Long,
        ttftMs: Long = 0L,
    ): TurnTrace {
        val openStep = trace.segs.lastOrNull { it.open }?.step ?: return trace
        val stepStart = trace.segs
            .filter { it.step == openStep }
            .minOfOrNull { it.startAt } ?: return trace
        val stepEnd = stepStart + durationMs

        val segs = trace.segs.map { s ->
            if (s.step != openStep) return@map s
            val closed = if (s.open) s.copy(endAt = stepEnd.coerceAtLeast(s.startAt)) else s
            // token 与首字只回填到 MODEL 段：工具步没有这两个概念
            if (closed.kind == TraceSeg.Kind.MODEL) {
                closed.copy(
                    promptTokens = promptTokens,
                    completionTokens = completionTokens,
                    // 首字：引擎给的权威值（step 开始 → 第一个带内容的 chunk）。
                    // 页脚「首字」那一格靠它，0 时 UI 不显示该格。
                    ttftMs = ttftMs.takeIf { it > 0L } ?: closed.ttftMs,
                )
            } else {
                closed
            }
        }
        return trace.copy(segs = segs)
    }

    /** 本轮结束时给轨迹封口（Finished / 异常 / 中断都走这里） */
    private fun sealTrace(trace: TurnTrace, now: Long): TurnTrace {
        if (!trace.running) return trace
        return trace.copy(
            segs = trace.segs.map { if (it.open) it.copy(endAt = now) else it },
            endAt = now,
        )
    }

    /**
     * 用引擎的权威 [StepSpan] 校正实时轨迹，并给所有仍未收尾的段封口。
     *
     * # 为什么必须有这一步
     *
     * `finishStep` 只在 `Usage` 事件里被调用，而 `Usage` 只在 provider
     * **返回了 usage** 时才发。部分中转服务、部分开源模型压根不返回 usage ——
     * 这时那一步的 MODEL 段 `endAt` 永远是 0，面板会一直把它显示成
     * 「进行中」并在生成结束后继续走秒，整条时间轴被无限拉长。
     *
     * `StepSpan` 不依赖 usage：引擎每步结束**一定**记一条。所以它是
     * 「这一步到底花了多久」的唯一权威口径，用它来兜底。
     *
     * # 为什么按「该步最早开始 + span.durationMs」算结束
     *
     * 实时轨迹的段是按引擎时刻排的；span.durationMs 是同一口径的时长。
     * 该步最早那段（MODEL）的 startAt 就是这一步的起点，加上时长即为终点。
     * 这样带工具的步也能正确收尾（MODEL 已截断，TOOL 段收到同一点）。
     *
     * # 只收 open 的段
     *
     * 已收尾的段不动：`Usage` 给的结束时刻比 span 更精确（它就在那一步
     * 结束时发出），覆盖只会让它变差。
     */
    private fun reconcileTrace(
        trace: TurnTrace,
        spans: List<com.cjhsy.linkzone.ai.exec.StepSpan>,
    ): TurnTrace {
        if (trace.segs.isEmpty() || spans.isEmpty()) return trace
        val spanByStep = spans.associateBy { it.step }

        val segs = trace.segs.map { s ->
            if (!s.open) return@map s
            val span = spanByStep[s.step] ?: return@map s
            // 这一步的起点：该 step 所有段里最早的 startAt
            val stepStart = trace.segs
                .filter { it.step == s.step }
                .minOfOrNull { it.startAt } ?: s.startAt
            val stepEnd = (stepStart + span.durationMs).coerceAtLeast(s.startAt)
            s.copy(
                endAt = stepEnd,
                // 首字与 token 一并补上：没 usage 的步只能从这里拿
                ttftMs = s.ttftMs.takeIf { it > 0L } ?: span.ttftMs,
                promptTokens = s.promptTokens.takeIf { it > 0L } ?: span.promptTokens,
                completionTokens = s.completionTokens.takeIf { it > 0L } ?: span.completionTokens,
            )
        }
        return trace.copy(segs = segs)
    }

    private fun errorJson(message: String): String =
        json.encodeToString(
            kotlinx.serialization.json.JsonObject.serializer(),
            buildJsonObject { put("error", message) }
        )

    /**
     * 截断用于实时预览的文本。
     *
     * 与落库的截断分开：这里要保留「末尾」而不是「开头」的截断标记，
     * 因为流式参数的关键信息往往在后面（例如 `{"path":"a/b","content":"..."}`
     * 里真正在长的是 content）。但为了不让卡片高度跳动，仍只显示开头一段
     * 并给出省略号——用户要的是「它在动」，不是「完整内容」。
     */
    private fun previewText(raw: String, max: Int): String =
        if (raw.length <= max) raw else raw.take(max) + "…"

    /**
     * 已执行工具 part → tool 消息段（落库用）。
     *
     * **输入/输出原样落库，不做截断**——理由见上方 TOOL_INPUT_MAX 删除处的注释：
     * 上下文体积由 clampToolOutputs / limitByBudget 独立管辖，而按字符切会把
     * JSON 结构切断（tool 输出与入参都是 JSON 字符串），让渲染层的结构化解析
     * 全部失效。显示时由 `clipLongText` 头尾裁剪。
     */
    private fun UIMessagePart.Tool.toToolSegment(): MessageSegment {
        val outText = output.filterIsInstance<UIMessagePart.Text>()
            .joinToString("\n") { it.text }.trim()
        // 用户拒绝 ≠ 工具失败。
        //
        // 拒绝路径产出的也是 `{"error":"用户拒绝了…"}`，靠 isFailureOutput 判定
        // 会渲染成红色的「失败」——什么都没失败，是用户做的决定。渲染成失败
        // 会让人以为工具坏了，甚至去排查环境问题。
        //
        // 这里把「审批被拒」单独标成 denied，UI 用中性色显示「已拒绝」。
        val denied = approvalState is ToolApprovalState.Denied
        return Segments.tool(
            callId = toolCallId,
            name = toolName,
            input = input,
            output = outText,
            ok = denied || !isFailureOutput(outText),
            status = if (denied) "denied" else null,
        )
    }

    /**
     * 工具输出是否为失败。
     *
     * 旧实现是 `!outText.trimStart().startsWith("{\"error\"")`，有三个洞：
     *   1. 序列化结果只要多一个空格（`{ "error"`）就判不出来
     *   2. `{"success":false,"error":"NO_CLOCK_APP"}` 这种以 success 开头的
     *      失败结果会被当成成功
     *   3. 工具自身返回的 `{"error":null,"data":...}` 会被误判为失败
     *
     * 现在按结构判断：解析成 JSON 对象后，看 `error` 字段是否**非 null**。
     * 解析不了就当成功——工具返回纯文本错误（如 `[ERROR] ...`）的情况
     * 目前只有 read_file 的越界提示，那条本身不改变任何状态。
     */
    private fun isFailureOutput(text: String): Boolean {
        val trimmed = text.trimStart()
        if (!trimmed.startsWith("{")) return false
        return runCatching {
            val obj = json.parseToJsonElement(trimmed).jsonObject
            val err = obj["error"]
            err != null && err !is kotlinx.serialization.json.JsonNull
        }.getOrDefault(false)
    }

    /**
     * 剥离正文中的 `<think>...</think>` 块，把思考内容合并进 thinking 段。
     * 兼容流式输出中 `<think>` 未闭合的情况（末尾残缺标签当思考处理）。
     * 返回 (思考文本, 清理后的正文)。
     */
    private val thinkTagRegex = Regex("(?s)<think>(.*?)</think>")
    private fun extractThinkTags(text: String): Pair<String, String> {
        if (!text.contains("<think>", ignoreCase = true)) return "" to text
        val think = StringBuilder()
        val clean = thinkTagRegex.replace(text) { m ->
            think.append(m.groupValues[1].trim()).append('\n')
            ""
        }
        // 处理未闭合的 <think>（流式半截）：把其后所有内容归为思考
        val openIdx = clean.indexOf("<think>", ignoreCase = true)
        val finalClean = if (openIdx >= 0) {
            think.append(clean.substring(openIdx + "<think>".length).trim()).append('\n')
            clean.substring(0, openIdx)
        } else clean
        return think.toString().trim() to finalClean.trim()
    }

    /** 提取 UIMessage 纯文本（拼接所有 Text part） */
    private fun UIMessage.toText(): String =
        parts.filterIsInstance<UIMessagePart.Text>().joinToString("") { it.text }

    /**
     * 消息段 → UIMessage（借鉴 RikkaHub 输入变换器思路）：
     * - text/markdown → 文本 part
     * - image（http/file://）→ 视觉 part
     * - file（本地 file:// 文档）→ 解析 PDF/DOCX/PPTX/XLSX/EPUB/文本/HTML，
     *   包装为 <UploadFile> prompt 块插到 parts 最前面（进程内缓存，多轮对话只解析一次）
     * - tool → 还原为 Tool part（含调用与结果），Provider 层按原生 tool_use/tool_result 回传；
     *   受「历史保留工具调用」开关控制，关闭则跳过以节省 token
     */
    private suspend fun MessageItem.toLlmUIMessage(): UIMessage? {
        val parts = mutableListOf<UIMessagePart>()
        val docs = StringBuilder()
        // 「历史保留工具调用」开关：默认开启，关闭后历史 tool 段不回传给 AI
        val keepTools = llmPrefs.getBoolean(com.cjhsy.linkzone.core.storage.LlmPrefs.KEY_HISTORY_KEEP_TOOLS, true)
        segments?.forEach { seg ->
            when (seg.type) {
                "text" -> seg.get("text").takeIf { it.isNotBlank() }
                    ?.let { parts += UIMessagePart.Text(it) }
                "markdown" -> seg.get("content").takeIf { it.isNotBlank() }
                    ?.let { parts += UIMessagePart.Text(it) }
                "tool" -> if (keepTools) {
                    // 还原已执行工具调用：调用 id/名称/入参/结果完整回传，
                    // Provider 层（ProviderMessageUtils）会转成各平台原生 tool 消息
                    val name = seg.get("name")
                    if (name.isNotBlank()) {
                        parts += UIMessagePart.Tool(
                            toolCallId = seg.get("call_id").ifBlank { "hist-tool-$id" },
                            toolName = name,
                            input = seg.get("input"),
                            output = listOf(UIMessagePart.Text(seg.get("output")))
                        )
                    }
                }
                "image" -> {
                    // 服务端上传后段里存的是自托管相对路径（/public/...）：
                    // 非空即保留为图片 part；真正发送前由 ensureImagesEncoded
                    // 在端上内联为 base64（本地智能体可能直连第三方代理/官方 API，
                    // 端点无关），空地址才丢弃
                    val url = seg.mediaUrl
                    if (url.isNotBlank()) {
                        parts += UIMessagePart.Image(url)
                    } else {
                        android.util.Log.w("LZC-image", "image seg DROPPED (blank url) id=$id data=${seg.data}")
                    }
                }
                "file" -> {
                    val url = seg.mediaUrl
                    val name = seg.get("name", "title").ifBlank { "attachment" }
                    // 上传后 url 已替换为服务端地址，解析以随段落库的 local_path（本机附件副本）为准；
                    // 兼容旧数据：file:// 地址或进程内「远端URL→本地文件」映射
                    val localPath = seg.get("local_path").ifBlank {
                        when {
                            url.startsWith("file://") -> url.removePrefix("file://")
                            else -> resolveLocalFile(url).orEmpty()
                        }
                    }
                    val docFile = localPath.takeIf { it.isNotBlank() }?.let { File(it) }
                    if (docFile != null && docFile.exists()) {
                        val text = DocumentParser.parse(docFile, name)
                        android.util.Log.d("LZC-image", "file parsed name=$name chars=${text.length}")
                        docs.append(DocumentParser.wrapAsPrompt(name, text)).append('\n')
                    } else {
                        // fail-loud：文件丢失时让模型明确说出"没读到内容"，而不是只剩文件名占位
                        android.util.Log.w("LZC-image", "file seg DROPPED (missing): id=$id url=$url local=$localPath")
                        docs.append(DocumentParser.wrapAsPrompt(name, "[ERROR, 文件不存在或已被清理：$name]")).append('\n')
                    }
                }
            }
        }
        if (docs.isNotEmpty()) parts.add(0, UIMessagePart.Text(docs.toString()))
        if (parts.isEmpty() && content.isNotBlank()) {
            // 触发此分支 = 媒体段全部丢失，AI 只会看到 "[图片]"/"[文件:x]" 占位文本
            android.util.Log.w("LZC-image", "CONTENT FALLBACK: id=$id segs=${segments?.map { it.type }} content=$content")
            parts += UIMessagePart.Text(content)
        }
        if (parts.isEmpty()) return null
        return UIMessage(
            role = if (senderId == myId) MessageRole.USER else MessageRole.ASSISTANT,
            parts = parts,
            // 携带原始时间戳：applyTimeReminder 按消息间隔注入时间提醒
            createdAt = Instant.ofEpochMilli(timestamp / 1000)
                .atZone(ZoneId.systemDefault()).toLocalDateTime()
        )
    }

    /** 应用智能体 regexes（RikkaHub AssistantRegex）：对文本做正则查找替换
     * @param scope "user" / "assistant"；visualOnly=true 只改显示不进上下文
     */
    private fun applyAgentRegexes(agent: LlmAgent, text: String, scope: String, visual: Boolean): String {
        if (text.isBlank() || agent.regexes.isEmpty()) return text
        return agent.regexes.fold(text) { acc, r ->
            if (!r.enabled || r.visualOnly != visual || scope !in r.affectingScope) return@fold acc
            if (r.findRegex.isBlank()) return@fold acc
            // 编译缓存：这段对每条历史消息的每个 Text part 都要跑一次，
            // 每次 new Regex(pattern) 是纯浪费（长会话里上千次编译）。
            val pattern = compiledRegexCache.getOrPut(r.findRegex) { Regex(r.findRegex) }
            runCatching { acc.replace(pattern, r.replaceString) }.getOrElse { acc }
        }
    }

    /** 智能体正则的编译缓存（按 pattern 字符串复用 Regex 实例，上限 64 条） */
    private val compiledRegexCache = object : LinkedHashMap<String, Regex>(64, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, Regex>?): Boolean =
            size > 64
    }

    /** prompt 变量替换（对齐 RikkaHub PlaceholderTransformer）：
     * {{model}} 模型显示名 / {{model_id}} 模型 ID / {{time}} 当前时间 / {{date}} 当前日期 /
     * {{user}} 用户昵称（个人资料）/ {{char}} 智能体名 / {{locale}} 系统语言 /
     * {{timezone}} 时区 / {{device_info}} 机型 / {{system_version}} 系统版本 / {{battery}} 电量
     */
    private fun renderSystemPrompt(agent: LlmAgent, model: Model): String {
        if (agent.systemPrompt.isBlank()) return ""
        val now = LocalDateTime.now()
        val nickname = userRepository.profile.value?.username?.ifBlank { "用户" } ?: "用户"
        val battery = runCatching {
            val bm = appContext.getSystemService(android.content.Context.BATTERY_SERVICE) as android.os.BatteryManager
            bm.getIntProperty(android.os.BatteryManager.BATTERY_PROPERTY_CAPACITY)
        }.getOrDefault(-1)
        return agent.systemPrompt
            .replace("{{model}}", model.displayName.ifBlank { model.modelId })
            .replace("{{model_id}}", model.modelId)
            .replace("{{time}}", now.format(DateTimeFormatter.ofPattern("HH:mm")))
            .replace("{{date}}", now.format(DateTimeFormatter.ofPattern("yyyy-MM-dd")))
            .replace("{{weekday}}", now.format(DateTimeFormatter.ofPattern("EEEE", java.util.Locale.CHINESE)))
            .replace("{{user}}", nickname)
            .replace("{{char}}", agent.name.ifBlank { "智能体" })
            .replace("{{locale}}", java.util.Locale.getDefault().displayName)
            .replace("{{timezone}}", java.util.TimeZone.getDefault().id)
            .replace("{{device_info}}", "${android.os.Build.BRAND} ${android.os.Build.MODEL}")
            .replace("{{system_version}}", "Android ${android.os.Build.VERSION.RELEASE} (SDK ${android.os.Build.VERSION.SDK_INT})")
            .replace("{{battery}}", if (battery >= 0) "$battery%" else "未知")
    }

    /** 长按消息 → 回复：记录引用并聚焦输入 */
    fun setReplyTo(message: MessageItem) {
        _state.value = _state.value.copy(replyTo = message)
    }

    fun clearReplyTo() {
        _state.value = _state.value.copy(replyTo = null)
    }

    /**
     * 「选择文字」→「引用选中」：把选中片段交给输入框。
     *
     * 输入栏消费后会调 [consumeQuoteSeed] 清掉，避免下次进入时重复插入。
     */
    fun setQuoteSeed(text: String) {
        if (text.isBlank()) return
        _state.value = _state.value.copy(quoteSeed = text)
    }

    fun consumeQuoteSeed() {
        _state.value = _state.value.copy(quoteSeed = null)
    }

    /** 首条消息后用消息摘要重命名会话（豆包式）：默认标题 = 首条用户消息截断，本地/云端同规则。
     *  云端主会话是固定入口，名字不随消息变化，跳过重命名。
     *  可命名条件：名称为空（新建未命名）或仍是「新对话」兜底。 */
    private fun maybeNameConversation(firstText: String) {
        val s = _state.value
        if (s.currentName.isNotBlank() && !s.currentName.startsWith(NEW_CONV_NAME)) return
        if (isMainConv(s.currentConvId)) return
        val name = firstText.take(NAME_MAX_LEN)
        if (name.isBlank()) return
        if (isLocalConvId(s.currentConvId)) {
            // 本地会话：默认标题 = 首条用户消息截断（AI 可在后升级为总结标题，用户可手动改名锁定）
            autoTitledConvs.add(s.currentConvId)
            viewModelScope.launch {
                localStore.rename(s.currentConvId, name)
                if (_state.value.currentConvId == s.currentConvId) {
                    _state.value = _state.value.copy(currentName = name)
                }
            }
            return
        }
        viewModelScope.launch {
            chatRepository.updateConversation(s.currentConvId, name = name)
            _state.value = _state.value.copy(currentName = name)
            updateConvInList(s.currentConvId) { it.copy(name = name) }
        }
    }

    /**
     * 手动重命名本地会话（抽屉长按菜单「重命名」）。
     * 改的是当前会话时同步顶部标题；同时锁定标题，AI 不再自动覆盖。
     */
    /**
     * 归档 / 取消归档本地会话。
     *
     * 归档不删除、不改变 pinned —— 它只让会话从默认列表里消失，
     * 归到抽屉的「已归档」折叠区。云端会话没有归档（服务端有 archive 接口，
     * 但那是跨设备的服务端状态，与本地这份 UI 状态语义不同）。
     */
    fun archiveConversation(convId: String, archived: Boolean) {
        if (!isLocalConvId(convId)) return
        viewModelScope.launch {
            localStore.setArchived(convId, archived)
            // 归档了正在看的会话：切到同通道下一条，否则界面停在一个
            // 已经不在列表里的会话上
            if (archived && _state.value.currentConvId == convId) {
                val next = conversations.value
                    .firstOrNull { it.id != convId && ConversationHostGrouping.hostOf(it).belongsTo(_activeHost.value) }
                if (next != null) openConv(next)
            }
        }
    }

    /**
     * 已归档的会话 id（StateFlow）。
     *
     * 抽屉要用它把归档项从主列表剔除，所以必须可观察 ——
     * 归档后列表要立刻少一行。直接转发 DAO 的观察查询：
     * 不叠加到 conversations 上，因为那条链每次变更都要重新过滤整表。
     */
    val archivedIds: StateFlow<Set<String>> =
        localStore.observeArchivedIds()
            .stateIn(viewModelScope, SharingStarted.Eagerly, emptySet())

    fun renameConversation(convId: String, name: String) {
        if (!isLocalConvId(convId)) return
        val trimmed = name.trim().take(RENAME_MAX_LEN)
        if (trimmed.isBlank()) return
        autoTitledConvs.remove(convId)
        viewModelScope.launch {
            localStore.rename(convId, trimmed)
            if (_state.value.currentConvId == convId) {
                _state.value = _state.value.copy(currentName = trimmed)
            }
        }
    }

    /**
     * 本地会话首答完成后用 LLM 生成短标题（DeepSeek 式）。
     * 仅当标题仍是自动命名（未被手动改名）时执行一次；
     * 生成失败/无模型时静默保留首条用户消息标题（回退）。
     */
    private fun maybeGenerateLlmTitle(
        convId: String,
        agent: LlmAgent,
        userText: String,
        aiText: String
    ) {
        if (!autoTitledConvs.remove(convId)) return
        viewModelScope.launch {
            val title = runCatching {
                val (setting, model) = resolveChatModel(agent) ?: return@runCatching null
                val result = providerManager.getProviderByType(setting).generateText(
                    providerSetting = setting,
                    messages = listOf(
                        UIMessage.user(
                            """
                            请根据下面的对话内容，生成一个简短的会话标题。要求：
                            1. 标题语言与用户使用的语言保持一致（中文对话就用中文）
                            2. 6 到 12 个汉字，概括对话的核心主题，不要照抄原句
                            3. 不要使用任何标点符号、引号、 emoji 或特殊符号
                            4. 不要出现"对话""聊天""咨询"这类无信息量的词
                            5. 只输出标题文本本身，不要输出任何解释、序号或前缀

                            对话内容：
                            用户：${userText.take(500)}
                            助手：${aiText.take(500)}
                            """.trimIndent()
                        )
                    ),
                    params = TextGenerationParams(
                        model = model,
                        temperature = 0.3f,
                        maxTokens = 60
                    )
                )
                result.message.parts
                    .filterIsInstance<UIMessagePart.Text>()
                    .joinToString("") { it.text }
            }.getOrNull().orEmpty()
                .lineSequence().firstOrNull { it.isNotBlank() }.orEmpty()
                .removePrefix("标题：").removePrefix("标题:")
                .trim('"', '\'', '「', '」', '『', '』', '：', ':', '。', '.', ' ', '\t', '\n', '*', '#')
                .take(NAME_MAX_LEN)
            if (title.isBlank()) return@launch
            localStore.rename(convId, title)
            if (_state.value.currentConvId == convId) {
                _state.value = _state.value.copy(currentName = title)
            }
        }
    }

    /**
     * 根据刚生成的助手回复，调用 LLM 产出 2~3 条建议追问（RikkaHub Suggestion 思路），
     * 显示在输入区上方供用户一键发送。失败/超时则不显示建议。
     */
    private fun maybeGenerateSuggestions(agent: LlmAgent, model: Model, aiText: String) {
        if (aiText.isBlank()) return
        viewModelScope.launch {
            val suggestions = runCatching {
                val (setting, _) = resolveChatModel(agent) ?: return@runCatching emptyList()
                val result = providerManager.getProviderByType(setting).generateText(
                    providerSetting = setting,
                    messages = listOf(
                        UIMessage.user(
                            """
                            Based on the assistant's reply below, generate 3 short suggested
                            follow-up questions the user might want to ask next.
                            Each suggestion must be on its own line, no numbering, no quotes, no punctuation at the end.
                            Use the same language as the reply. Keep each under 20 characters.

                            Assistant reply:
                            ${aiText.take(1000)}
                            """.trimIndent()
                        )
                    ),
                    params = TextGenerationParams(
                        model = model,
                        temperature = 0.7f,
                        maxTokens = 120
                    )
                )
                result.message.parts
                    .filterIsInstance<UIMessagePart.Text>()
                    .joinToString("") { it.text }
                    .lineSequence()
                    .map { it.trim().trimStart { c -> c.isDigit() || c in ".、)\"'「」『』" }.trim() }
                    .filter { it.length in 2..30 }
                    .take(3)
                    .toList()
            }.getOrNull().orEmpty()
            if (suggestions.isNotEmpty()) {
                _state.value = _state.value.copy(aiSuggestions = suggestions)
            }
        }
    }

    /** 去掉乐观前缀，用于同一条消息的 local- 版与服务端版去重 */
    private fun cleanId(id: String): String = id.removePrefix(LOCAL_PREFIX)

    /**
     * 追加消息；自动处理 local- 乐观消息与服务端确认消息的替换：
     * - 若收到服务端版（无 local-）且本地存在对应乐观版 → 替换
     * - 若 id 已存在（含乐观/正式） → 忽略
     */
    /**
     * 落库并回写 seq。
     *
     * # 为什么必须回写
     *
     * store 层在插入时分配会话内 seq。若只落库不回写内存对象，
     * 内存里这条消息 seq=0 而库内是 N，两者排序不一致：
     * 从库重新加载后消息顺序会「跳一下」，翻页游标也会错位
     * （`seq < 0` 永远不成立）。
     */
    private suspend fun persistAndSyncSeq(msg: MessageItem) {
        val seq = runCatching { localStore.insertMessage(msg) }.getOrNull() ?: return
        if (seq == msg.seq) return
        _state.value = _state.value.copy(
            messages = _state.value.messages.map {
                if (it.id == msg.id) it.copy(seq = seq) else it
            }
        )
    }

    private fun appendMessage(msg: MessageItem) {
        val s = _state.value
        if (msg.id.isNotBlank()) {
            val clean = cleanId(msg.id)
            val existingLocal = s.messages.firstOrNull { cleanId(it.id) == clean && it.id.startsWith(LOCAL_PREFIX) }
            if (existingLocal != null && !msg.id.startsWith(LOCAL_PREFIX)) {
                // 服务端确认到达：替换乐观气泡，保留其他状态（recalled 等由后续事件处理）
                confirmJobs.remove(clean)?.cancel()
                _state.value = s.copy(
                    messages = s.messages.map { if (it.id == existingLocal.id) msg else it }
                        .sortedWith(MESSAGE_ORDER),
                    sending = false,
                    error = null
                )
                return
            }
            if (s.messages.any { it.id == msg.id }) return
        }
        _state.value = s.copy(
            messages = (s.messages + msg).sortedWith(MESSAGE_ORDER),
            sending = false,
            error = null
        )
    }

    /** 更新服务器会话列表项并重排；会话不存在/本地会话时忽略（本地走 localStore） */
    private fun updateConvInList(convId: String, transform: (ConvItem) -> ConvItem) {
        if (convId.isBlank() || isLocalConvId(convId)) return
        val list = serverConvs.value
        if (list.none { it.id == convId }) return
        serverConvs.value = sortConvs(list.map { if (it.id == convId) transform(it) else it })
    }

    private fun extractPreview(segments: List<MessageSegment>): String =
        segments.firstOrNull()?.display ?: ""

    // ============ 消息操作 ============

    fun markRead() {
        val convId = _state.value.currentConvId
        if (convId.isBlank()) return
        if (isLocalConvId(convId)) {
            viewModelScope.launch { localStore.clearUnread(convId) }
            return
        }
        viewModelScope.launch {
            chatRepository.markRead(convId)
            // 已读状态同步进缓存，离线冷启动不再弹旧红点
            cloudStore.clearUnread(convId)
        }
    }

    fun recall(message: MessageItem) {
        val convId = _state.value.currentConvId
        if (convId.isBlank()) return
        if (isLocalConvId(convId)) {
            viewModelScope.launch {
                localStore.setRecalled(message.id)
                _state.value = _state.value.copy(
                    messages = _state.value.messages.map {
                        if (it.id == message.id) it.copy(recalled = true) else it
                    }
                )
            }
            return
        }
        if (message.id.startsWith(LOCAL_PREFIX)) return
        viewModelScope.launch {
            chatRepository.recall(convId, message.id).onSuccess {
                cloudStore.setRecalled(message.id)
                _state.value = _state.value.copy(
                    messages = _state.value.messages.map {
                        if (it.id == message.id) it.copy(recalled = true) else it
                    }
                )
            }
        }
    }

    fun deleteMessage(message: MessageItem) {
        // 本地会话：消息只存本机，直接删本地库（生成中的占位气泡删除后，
        // finalize 检测到气泡已不在会放弃落库）
        if (isLocalConvId(message.convId.ifBlank { _state.value.currentConvId })) {
            _state.value = _state.value.copy(
                messages = _state.value.messages.filterNot { it.id == message.id }
            )
            viewModelScope.launch { localStore.deleteMessages(listOf(message.id)) }
            return
        }
        // 仅存在于本地的乐观消息（发送时未确认/已离线）：直接本地移除，
        // 不调 REST——服务端根本没有这条消息，调用必然 404/失败
        if (message.id.startsWith(LOCAL_PREFIX)) {
            // 媒体仍在后台上传：登记取消，上传完成后不再发 WS
            val target = _state.value.messages.firstOrNull { it.id == message.id }
            if (target?.uploading == true) {
                cancelledUploads.add(message.id.removePrefix(LOCAL_PREFIX))
            }
            _state.value = _state.value.copy(
                messages = _state.value.messages.filterNot { it.id == message.id }
            )
            return
        }
        val convId = _state.value.currentConvId
        if (convId.isBlank()) return
        viewModelScope.launch {
            chatRepository.deleteMessage(convId, message.id).onSuccess {
                cloudStore.deleteMessage(message.id)
                _state.value = _state.value.copy(
                    messages = _state.value.messages.filterNot { it.id == message.id }
                )
            }
        }
    }

    fun retryInit() {
        if (_state.value.loading) return
        // 游客模式没有可重试的云端引导；本地会话由 openConv 自行加载
        if (guestMode.value) return
        if (myId.isBlank()) return
        viewModelScope.launch { bootstrapConversations() }
    }

    // ============ 消息操作扩展（对齐 RikkaHub：编辑重发/重新生成/多模型重答） ============

    /** 是否本地智能体会话（发送落库/重新生成/多模型重答/编辑重发仅本地会话可用） */
    private fun isLocalConv(): Boolean = isLocalConvId(_state.value.currentConvId)

    /** 是否服务端智能体会话（harness，SSE） */
    private fun isHarnessConv(): Boolean =
        com.cjhsy.linkzone.core.host.HostRef.of(_state.value.currentConvId)?.isServer == true

    /** 当前会话的宿主（三种之一；id 未知时为 null）。集中判定点。 */
    private fun currentHost(): com.cjhsy.linkzone.core.host.HostRef? =
        com.cjhsy.linkzone.core.host.HostRef.of(
            _state.value.currentConvId,
            _state.value.currentBotId,
        )

    /** 当前登录用户的云端唯一主会话判定（conv-{myId}-linkzone-bot） */
    private fun isMainConv(convId: String): Boolean = isMainConvId(myId, convId)

    /** 消息可编辑文本（text/markdown 段拼接，回退 content）；纯媒体消息返回空 */
    private fun editableText(m: MessageItem): String {
        val fromSegs = m.segments
            ?.filter { it.type == "text" || it.type == "markdown" }
            ?.map { it.get("text", "content") }
            ?.filter { it.isNotBlank() }
            ?.joinToString("\n")
            .orEmpty()
        return fromSegs.ifBlank { if (m.segments.isNullOrEmpty()) m.content else "" }.trim()
    }

    /** 长按消息 → 编辑重发：输入栏预填原文进入编辑态（用户消息，确认后分叉新版本并重新生成） */
    fun startEditMessage(m: MessageItem) {
        _state.value = _state.value.copy(editing = EditTarget(m, resend = true))
    }

    /** 长按消息 → 仅编辑：直接修改本条消息内容（用户消息/AI 回答均可，不重发、不产生版本） */
    fun startModifyMessage(m: MessageItem) {
        _state.value = _state.value.copy(editing = EditTarget(m, resend = false))
    }

    fun cancelEditMessage() {
        _state.value = _state.value.copy(editing = null)
    }

    /**
     * 确认编辑（仅本地会话，RikkaHub 式版本链）：
     * 在原消息所在节点追加一个新版本，旧版本完整保留、‹ n/m › 可切换；
     * 旧尾巴钉到旧版本分支（切回旧版本时整条换回），随后以新版本为末尾重新生成。
     * 云端会话不提供编辑功能。
     */
    fun confirmEditMessage(
        newText: String,
        keptImages: List<MessageSegment> = emptyList(),
        addedImages: List<PendingMediaItem> = emptyList()
    ) {
        val editTarget = _state.value.editing ?: return
        if (!editTarget.resend) return
        val target = editTarget.message
        val content = newText.trim()
        // 原有图片段：编辑时保留的（可逐张删除）；新增图片段：从上传结果取服务端 URL
        val kept = keptImages.filter { it.type == "image" || it.type == "flash" }
        if (content.isEmpty() && kept.isEmpty() && addedImages.isEmpty()) return
        _state.value = _state.value.copy(editing = null)
        // 生成进行中忽略：快速连点会让两个占位气泡拿到相同 version idx，版本链永久错乱
        if (isGenerating(_state.value.currentConvId)) return
        viewModelScope.launch {
            stopGeneratingAndWait()
            val s = _state.value
            if (!isLocalConvId(s.currentConvId)) return@launch
            val segs = buildList {
                if (content.isNotEmpty()) add(Segments.text(content))
                addAll(kept)
                addedImages.forEach { att ->
                    val url = att.remoteUrl ?: return@forEach
                    add(
                        buildMediaSeg(
                            "image",
                            url,
                            att.remoteName.ifBlank { att.file.name },
                            att.remoteSize,
                            0L
                        )
                    )
                }
            }
            forkUserVersion(target, segs, content.takeIf { it.isNotEmpty() })
            maybeDispatchLocal()
        }
    }

    /**
     * 确认「仅编辑」（仅本地会话）：直接覆盖本条消息的内容段，
     * 不产生新版本、不触发重新生成。用户消息与 AI 回答通用：
     * - 保留 sys.ver/sys.br/thinking 段（版本链元数据与 AI 思考过程不动）
     * - 文本段：用户消息为 text、AI 回答为 markdown；图片段可保留/删除/新增
     * - 编辑的是版本节点中的当前这一条具体消息，其他历史版本不受影响
     */
    fun confirmModifyMessage(
        newText: String,
        keptImages: List<MessageSegment> = emptyList(),
        addedImages: List<PendingMediaItem> = emptyList()
    ) {
        val editTarget = _state.value.editing ?: return
        if (editTarget.resend) return
        val target = editTarget.message
        val content = newText.trim()
        val kept = keptImages.filter { it.type == "image" || it.type == "flash" }
        if (content.isEmpty() && kept.isEmpty() && addedImages.isEmpty()) return
        _state.value = _state.value.copy(editing = null)
        viewModelScope.launch {
            val s = _state.value
            if (!isLocalConvId(s.currentConvId)) return@launch
            // 等待上传完成（与编辑重发一致：未拿到 URL 的图片直接丢弃）
            val newSegs = buildList {
                if (content.isNotEmpty()) {
                    add(if (target.isSelf) Segments.text(content) else Segments.markdown(content))
                }
                addAll(kept)
                addedImages.forEach { att ->
                    val url = att.remoteUrl ?: return@forEach
                    add(
                        buildMediaSeg(
                            "image",
                            url,
                            att.remoteName.ifBlank { att.file.name },
                            att.remoteSize,
                            0L
                        )
                    )
                }
            }
            if (newSegs.isEmpty()) return@launch
            // 保留内部段：版本/分支元数据 + AI 思考过程；正文与图片整体替换
            val internalSegs = target.segments.orEmpty().filter {
                it.type == VERSION_SEG || it.type == BRANCH_SEG || it.type == "thinking"
            }
            val updated = target.copy(
                segments = internalSegs + newSegs,
                content = content.ifBlank { if (kept.isNotEmpty() || addedImages.isNotEmpty()) "[图片]" else "" }
            )
            localStore.insertMessage(updated)
            _state.value = _state.value.copy(
                messages = _state.value.messages.map { if (it.id == updated.id) updated else it }
            )
            // 改的是会话最后一条时刷新预览/置顶时间（微秒，与消息时间戳单位一致）
            if (s.messages.lastOrNull()?.id == target.id) {
                localStore.touch(
                    s.currentConvId,
                    updated.content.take(NAME_MAX_LEN),
                    System.currentTimeMillis() * 1000
                )
            }
        }
    }

    /**
     * 在用户消息节点追加一个新版本（RikkaHub 式分叉，非破坏式）：
     * - [newSegments] 非空 → 新版本使用编辑后的内容段（文本 + 图片，编辑重发）
     * - [newSegments] 为空 → 克隆原消息全部内容段（防御性兜底，目前无调用入口）
     * 这是**唯一**会创建用户版本支线的操作（仅「编辑重发」触发）。
     * 旧尾巴钉到旧版本分支完整保留（历史版本可见切换）；新版本时间戳仍聚集在锚点
     * （排序/分页稳定），真实重发时间记录在 sys.ver 的 ts 字段供 UI 展示。
     */
    private suspend fun forkUserVersion(
        target: MessageItem,
        newSegments: List<MessageSegment>?,
        displayText: String? = null
    ) {
        val s = _state.value
        val node = s.messages.toMessageNodes().nodeOf(target.id)
        if (node == null) {
            _state.value = _state.value.copy(error = ErrorMessages.CHAT_NOT_EXIST)
            return
        }
        // 旧尾巴钉到当前选中版本（作为旧分支完整保留，切回旧版本时整条换回）
        pinTailToVersion(node.anchorId, node.selectedIndex)
        val newIdx = node.versions.size
        val source = node.selected
        val contentSegs = if (newSegments != null) {
            newSegments
        } else {
            // 克隆原文：剔除版本/分支/思考/中断等内部段，保留 text/image/file 等全部内容段
            source.segments.orEmpty().filter {
                it.type != VERSION_SEG && it.type != BRANCH_SEG &&
                    it.type != "thinking" && it.type != "sys.stop"
            }.ifEmpty { listOf(Segments.text(source.content)) }
        }
        val displayContent = displayText ?: source.content
        val now = System.currentTimeMillis() * 1000
        val edited = MessageItem(
            id = UUID.randomUUID().toString(),
            convId = s.currentConvId,
            senderId = source.senderId.ifBlank { myId },
            senderName = source.senderName,
            segments = source.branchConstraints()
                .map { branchSegment(it.first, it.second) } +
                listOf(versionSegment(node.anchorId, newIdx, newIdx, now)) +
                contentSegs,
            content = displayContent,
            isSelf = true,
            // 排序时间聚集在锚点（+idx 微秒），真实时间放 sys.ver.ts
            timestamp = node.anchorTs + newIdx
        )
        appendMessage(edited)
        localStore.insertMessage(edited)
        localStore.touch(s.currentConvId, displayContent, now)
    }

    /**
     * 切换消息节点显示版本（仅本地会话）：‹ n/m › 切换器回调。
     * 把该节点所有版本消息的 sys.ver 段同步为 sel=index 并回写 Room。
     */
    fun selectVersion(anchorId: String, index: Int) {
        if (!isLocalConv()) return
        val s = _state.value
        val node = s.messages.toMessageNodes().firstOrNull { it.anchorId == anchorId } ?: return
        if (index !in node.versions.indices || index == node.selectedIndex) return
        val updated = node.versions.map { v ->
            val meta = v.versionMeta() ?: return@map v
            v.copy(segments = v.segments?.map { seg ->
                // 只重写 sel，保留 node/idx 与该版本自身的生成时间 ts
                if (seg.type == VERSION_SEG) versionSegment(anchorId, meta.idx, index, meta.displayTs) else seg
            })
        }
        val byId = updated.associateBy { it.id }
        _state.value = s.copy(
            messages = s.messages.map { byId[it.id] ?: it }
        )
        viewModelScope.launch { localStore.insertMessages(updated) }
    }

    /** 停止生成并等待收尾完成（防止旧任务 finalize 延迟落库陈旧内容） */
    private suspend fun stopGeneratingAndWait() {
        val convId = _state.value.currentConvId
        if (convId.isBlank()) return
        val job = generationJobs.remove(convId)
        job?.cancelAndJoin()
    }

    /**
     * 把锚点之后、尚未标记该锚点分支归属的消息钉到指定版本（sys.br 约束）。
     * 在创建新版本前调用：旧尾巴完整保留为旧版本的分支，切换版本时整条换回。
     *
     * 注意：只处理**当前可见分支**上的节点（resolveVisible 后）。绝不能用全量节点——
     * 隐藏在其他分支里的消息若被钉上当前锚点的约束，会变成任何分支都不满足的
     * 孤儿消息（表现为分支切换后消息丢失/错乱）。
     */
    private suspend fun pinTailToVersion(anchorId: String, versionIdx: Int) {
        val s = _state.value
        val nodes = s.messages.toMessageNodes().resolveVisible()
        val idx = nodes.indexOfFirst { it.anchorId == anchorId }
        if (idx < 0) return
        val toUpdate = nodes.drop(idx + 1).flatMap { it.versions }
            .filter { m -> m.branchConstraints().none { it.first == anchorId } }
            .map { m -> m.copy(segments = listOf(branchSegment(anchorId, versionIdx)) + m.segments.orEmpty()) }
        if (toUpdate.isEmpty()) return
        val byId = toUpdate.associateBy { it.id }
        _state.value = s.copy(messages = s.messages.map { byId[it.id] ?: it })
        localStore.insertMessages(toUpdate)
    }

    /** 当前可见分支上所有多版本节点的分支约束（新消息/新尾巴挂到当前选中分支） */
    private fun activeBranchConstraints(): List<MessageSegment> =
        _state.value.messages.toMessageNodes().resolveVisible()
            .filter { it.versions.size > 1 }
            .map { branchSegment(it.anchorId, it.selectedIndex) }

    /**
     * 从某条消息重新生成（仅本地会话）：
     * - bot 回复（仅最后一条 AI 回复上有入口）：**当前线路重发**——旧回复作为历史版本保留
     *   但不占线，新回复原地成为该节点当前版本，后续消息仍留在当前线路可见
     * - 用户消息：**截断重来**——删除当前可见分支上这条消息之后的全部消息，
     *   以这条用户消息为最后一轮重新回答（ChatGPT 式）。用户消息本身保留不动；
     *   其他历史版本分支上的隐藏消息不在删除范围，切版本时仍完整保留。
     *   想保留旧答案改问法应走「编辑重发」（显式分叉、可切回旧版）。
     */
    fun regenerateAt(message: MessageItem) {
        if (!isLocalConv()) return
        // 生成进行中直接忽略：并发重生成会产生相同 version idx 的占位，版本链错乱
        if (isGenerating(_state.value.currentConvId)) return
        viewModelScope.launch {
            stopGeneratingAndWait()
            val allNodes = _state.value.messages.toMessageNodes()
            val node = allNodes.nodeOf(message.id) ?: return@launch
            if (node.isSelf) {
                // 截断：删除**当前可见分支**上该用户消息节点之后的全部节点（回复 + 后续轮次）。
                // 只按 resolveVisible 后的可见节点定位——其他版本分支上的隐藏消息保留，
                // 切到对应历史版本时旧分支仍然完整；用全量节点会误删隐藏分支导致版本链错乱。
                val visible = allNodes.resolveVisible()
                val startIdx = visible.indexOfFirst { it.anchorId == node.anchorId }
                if (startIdx < 0) return@launch
                val toDeleteIds = visible.drop(startIdx + 1).flatMap { n ->
                    n.versions.map { it.id }
                }
                if (toDeleteIds.isNotEmpty()) {
                    localStore.deleteMessages(toDeleteIds)
                    val deleteSet = toDeleteIds.toHashSet()
                    _state.value = _state.value.copy(
                        messages = _state.value.messages.filterNot { it.id in deleteSet }
                    )
                }
                // 会话预览回到这条用户消息（lastTime 单位为微秒，与消息时间戳一致）
                val preview = node.selected.content.take(60)
                localStore.touch(
                    _state.value.currentConvId,
                    preview,
                    System.currentTimeMillis() * 1000
                )
                // 上下文自然以该用户消息结尾，普通补发一轮即可
                maybeDispatchLocal()
                return@launch
            }
            val newIdx = node.versions.size
            startGeneration(
                convId = _state.value.currentConvId,
                botId = _state.value.currentBotId,
                trimTrailingAssistant = true,
                versionAnchorId = node.anchorId,
                versionIdx = newIdx,
                versionAnchorTs = node.anchorTs,
            )
        }
    }

    /** 加载全部启用 Provider 的 CHAT 模型（多模型重答选择器数据源）。
     *
     * 能力判断走两层：
     * 1. 模型自身显式声明（inputModalities / abilities）——用户手动配置的覆盖项
     * 2. ModelRegistry 查表 —— 内置已知模型的默认能力，或自定义模型的安全 fallback
     *    （registry 未匹配时 resolveModalities 默认 IMAGE+TEXT，MODEL_ABILITIES 默认工具全开）
     */
    fun loadChatModels() {
        viewModelScope.launch {
            _chatModels.value = llmRepository.getProviders()
                .filter { it.enabled }
                .flatMap { p ->
                    p.models.filter { it.type == ModelType.CHAT }.map { m ->
                        // 优先用模型自身显式声明；未声明时走 ModelRegistry 查表
                        val registryInput = com.cjhsy.linkzone.ai.registry.ModelRegistry.MODEL_INPUT_MODALITIES.getData(m.modelId)
                        val registryAbilities = com.cjhsy.linkzone.ai.registry.ModelRegistry.MODEL_ABILITIES.getData(m.modelId)
                        val vision = Modality.IMAGE in m.inputModalities ||
                                (m.inputModalities.size == 1 && m.inputModalities.first() == Modality.TEXT && Modality.IMAGE in registryInput) ||
                                (m.inputModalities.isEmpty() && Modality.IMAGE in registryInput)
                        val reasoning = com.cjhsy.linkzone.ai.provider.ModelAbility.REASONING in m.abilities ||
                                (m.abilities.isEmpty() && com.cjhsy.linkzone.ai.provider.ModelAbility.REASONING in registryAbilities)
                        ChatModelOption(
                            providerId = p.id,
                            modelId = m.modelId,
                            label = m.displayName.ifBlank { m.modelId },
                            providerName = p.name,
                            supportsVision = vision,
                            supportsTools = m.supportsTools(),
                            supportsReasoning = reasoning,
                        )
                    }
                }
                // 同一服务商下允许用户把同一个模型加两次（列表 key 为「providerId/modelId」），
                // 不去重会让选择器 LazyColumn 抛 duplicate key 崩溃
                .distinctBy { it.providerId to it.modelId }
        }
    }

    /** 更新本地智能体默认模型：聊天页内改模型只写入本会话覆盖（不影响原智能体全局配置） */
    fun setLocalAgentModel(agent: LlmAgent, modelRef: String) {
        if (agent.chatModelId == modelRef) return
        updateCurrentAgent { it.copy(chatModelId = modelRef) }
        recordRecentModel(modelRef)
    }

    /**
     * 更新当前会话的智能体配置（模型/参数/扩展开关/工具/工作区等全部字段）。
     * 统一写入**会话级覆盖**（llm_local_conversation.agentOverrideJson），
     * 只在本会话生效，不回写 llm_agent 表，不影响智能体本身和其他会话；云端会话忽略。
     */
    fun updateCurrentAgent(transform: (LlmAgent) -> LlmAgent) {
        val current = _state.value.currentAgent ?: return
        val convId = _state.value.currentConvId
        if (!isLocalConvId(convId)) return
        val updated = transform(current)
        if (updated == current) return
        _state.value = _state.value.copy(currentAgent = updated, agentOverridden = true)
        viewModelScope.launch {
            localStore.setAgentOverrideJson(
                convId,
                json.encodeToString(LlmAgent.serializer(), updated)
            )
        }
    }

    /** 清除本会话的全部临时配置，恢复为原智能体当前配置 */
    fun resetAgentOverride() {
        val convId = _state.value.currentConvId
        val agentId = _state.value.currentAgent?.id ?: return
        if (!isLocalConvId(convId)) return
        viewModelScope.launch {
            localStore.setAgentOverrideJson(convId, null)
            val base = llmRepository.getAgent(agentId)
            _state.value = _state.value.copy(currentAgent = base, agentOverridden = false)
        }
    }

    /** 会话内绑定/解绑本地工作区（SSH 绑定字段同时清空，保持单一绑定点） */
    fun bindWorkspace(workspaceId: String?) {
        updateCurrentAgent { it.copy(workspaceId = workspaceId, sshWorkspaceId = null) }
    }

    /** 会话内绑定/解绑 SSH 工作区 */
    fun bindSshWorkspace(sshWorkspaceId: String?) {
        updateCurrentAgent { it.copy(sshWorkspaceId = sshWorkspaceId, workspaceId = null) }
    }

    /** 会话内新建工作区并立即绑定到本会话 */
    fun createAndBindWorkspace(name: String) {
        val ws = workspaceManager.create(name)
        updateCurrentAgent { it.copy(workspaceId = ws.id, sshWorkspaceId = null) }
    }

    // ---- 最近使用模型（SharedPreferences，模型选择器「最近使用」分组） ----
    private val recentPrefs = appContext.getSharedPreferences("recent_models", android.content.Context.MODE_PRIVATE)

    private val _recentModelIds = MutableStateFlow(loadRecentModelIds())
    val recentModelIds: StateFlow<List<String>> = _recentModelIds.asStateFlow()

    private fun loadRecentModelIds(): List<String> = runCatching {
        json.parseToJsonElement(recentPrefs.getString(KEY_RECENT, null) ?: "[]")
            .jsonArray.map { it.jsonPrimitive.content }
    }.getOrDefault(emptyList())

    private fun recordRecentModel(modelRef: String) {
        val list = recentModelIds.value.toMutableList().apply {
            remove(modelRef)
            add(0, modelRef)
        }.take(8)
        recentPrefs.edit()
            .putString(KEY_RECENT, kotlinx.serialization.json.JsonArray(list.map { kotlinx.serialization.json.JsonPrimitive(it) }).toString())
            .apply()
        _recentModelIds.value = list
    }

    /**
     * 多模型重答（仅本地会话，对齐 RikkaHub 换模型重新生成）：
     * 用指定模型对最后一个 AI 节点重新生成一个**新版本**（旧版本保留可切换）；
     * 新回复署名带模型名，旧回复不参与本次上下文。
     */
    fun regenerateWithModel(modelRef: String) {
        if (!isLocalConv()) return
        if (isGenerating(_state.value.currentConvId)) return
        viewModelScope.launch {
            stopGeneratingAndWait()
            val node = _state.value.messages.toMessageNodes().resolveVisible()
                .lastOrNull { !it.isSelf } ?: return@launch
            // 旧尾巴钉到旧版本分支，新版本从空白尾巴重新长
            pinTailToVersion(node.anchorId, node.selectedIndex)
            startGeneration(
                convId = _state.value.currentConvId,
                botId = _state.value.currentBotId,
                overrideModelId = modelRef,
                trimTrailingAssistant = true,
                versionAnchorId = node.anchorId,
                versionIdx = node.versions.size,
                versionAnchorTs = node.anchorTs,
            )
        }
    }

    /** 把上下文消息回放到新本地会话（引擎切换分叉用）：仅保留文本/markdown 内容 */
    private suspend fun replayContextInto(convId: String, context: List<MessageItem>) {
        for (m in context) {
            val text = editableText(m)
            if (text.isBlank()) continue
            val isSelf = m.senderId == myId
            val segs = listOf(if (isSelf) Segments.text(text) else Segments.markdown(text))
            localStore.insertMessage(
                MessageItem(
                    id = UUID.randomUUID().toString(),
                    convId = convId,
                    senderId = m.senderId,
                    senderName = m.senderName,
                    segments = segs,
                    content = text,
                    isSelf = isSelf,
                    timestamp = m.timestamp
                )
            )
        }
    }

    // ============ 对话引擎切换（顶栏 chip） ============

    /**
     * 顶栏引擎切换 → 本地智能体：
     * - 当前已是绑定该智能体的本地会话：忽略；
     * - 当前会话没有可用历史：直接新建该智能体的空本地会话；
     * - 有历史（云端或其他智能体的本地会话）：分叉——新建绑定该智能体的
     *   本地会话，并把当前会话消息回放为上下文（原会话保留不动）。
     */
    fun switchEngineToLocal(agent: LlmAgent) {
        val s = _state.value
        if (!s.ready) return
        // 已在该智能体的会话中：无会话覆盖时刷新 currentAgent（防止编辑后 state 滞留旧快照）；
        // 存在会话覆盖时保留本会话的临时配置，不被全局编辑冲掉
        if (isLocalConvId(s.currentConvId) && extractAgentId(s.currentBotId) == agent.id) {
            if (!s.agentOverridden) _state.value = s.copy(currentAgent = agent)
            return
        }
        viewModelScope.launch {
            val context = s.messages.toMessageNodes().selectedMessages()
                .filter { !it.recalled && editableText(it).isNotBlank() }
            if (context.isEmpty()) {
                createLocalConversation(agent)
                return@launch
            }
            val baseName = s.currentName
            val name = if (baseName.isBlank() || baseName == NEW_CONV_NAME) {
                agent.name.ifBlank { "AI 对话" }
            } else {
                "$baseName · ${agent.name.ifBlank { "智能体" }}"
            }
            val conv = localStore.createConversation(agent, name)
            replayContextInto(conv.id, context)
            openConv(conv)
        }
    }

    /** 置顶/取消置顶会话：仅本地会话支持（云端主会话固定在抽屉最上面，不可置顶） */
    fun pinConversation(convId: String, pinned: Boolean) {
        if (!isLocalConvId(convId)) return
        viewModelScope.launch { localStore.setPinned(convId, pinned) }
    }

    // ============ 全局搜索 ============

    /**
     * 打开搜索面板。
     *
     * 从「只搜当前会话」改成「搜全部本地会话」：
     *
     * 用户想找的是「那句话在哪儿说过」，而不是「这句话在这次对话里
     * 有没有出现」—— 后者在消息流里往上翻就行，不需要搜索框。
     * 而且只搜当前会话时，点结果是在同一个列表里滚动，几乎看不出
     * 发生了什么；跨会话搜索时点结果会**换到另一个会话**，这才是
     * 一个搜索该有的作用。
     *
     * 不做预加载：结果在用户输入时才查库，避免打开面板就扫全表。
     */
    fun openSearch() {
        _state.value = _state.value.copy(
            searchOpen = true,
            searchQuery = "",
            searchResults = emptyList(),
            searching = false,
        )
    }

    fun closeSearch() {
        _state.value = _state.value.copy(
            searchOpen = false, searchQuery = "", searchResults = emptyList(),
            searching = false, highlightMessageId = null
        )
    }

    fun updateSearchQuery(query: String) {
        _state.value = _state.value.copy(searchQuery = query, highlightMessageId = null)
        // 每次输入都取消上一次查询：快速打字时旧结果可能后到，
        // 会覆盖掉新关键词的结果。
        searchJob?.cancel()
        val q = query.trim()
        val convId = _state.value.currentConvId
        if (q.isEmpty() || convId.isBlank()) {
            _state.value = _state.value.copy(searchResults = emptyList(), searching = false)
            return
        }
        _state.value = _state.value.copy(searching = true)
        searchJob = viewModelScope.launch {
            val hits = runCatching { localStore.searchInConversation(convId, q) }
                .getOrDefault(emptyList())
            // 输入或会话已经变了就丢弃这次结果
            if (_state.value.searchQuery.trim() != q) return@launch
            if (_state.value.currentConvId != convId) return@launch
            _state.value = _state.value.copy(searchResults = hits, searching = false)
        }
    }

    /** 点搜索结果：关闭面板并定位到那条消息（始终在本会话内）。 */
    fun jumpToSearchResult(m: MessageItem) {
        _state.value = _state.value.copy(
            searchOpen = false,
            searchQuery = "",
            searching = false,
            highlightMessageId = m.id,
        )
    }

    fun clearHighlight() {
        _state.value = _state.value.copy(highlightMessageId = null)
    }

    fun clearError() {
        _state.value = _state.value.copy(error = null)
    }

    companion object {
        const val NEW_CONV_NAME = "新对话"

        /** 云端唯一主会话固定 bot id（会话 id 规则 conv-{ownerId}-linkzone-bot） */
        const val MAIN_BOT_ID = "linkzone-bot"
        /** 云端唯一主会话固定名称（固定入口，不随消息自动命名） */
        const val MAIN_CONV_NAME = "LinkZone 对话"
        /** 云端发送后等待服务端回显的超时：超时未确认走增量拉取强制确认 */
        private const val SEND_CONFIRM_TIMEOUT_MS = 4_000L

        /** 主会话 id 判定（UI 层可用）：conv-{ownerId}-linkzone-bot */
        fun isMainConvId(ownerId: String, convId: String): Boolean =
            convId == "conv-$ownerId-$MAIN_BOT_ID"

        /** SharedPreferences 键：最近使用的聊天模型 id 列表 */
        private const val KEY_RECENT = "recent_chat_model_ids"

        /** SharedPreferences 键：当前宿主（dsh-go activeHost 的等价物） */
        private const val KEY_ACTIVE_HOST = "active_host"

        /** OCR 视觉模型的系统提示：要求逐字提取文字并描述画面（对齐 RikkaHub OcrPrompt） */
        private const val OCR_PROMPT =
            "You are an OCR and image description engine. Extract all readable text from the image " +
                "verbatim (preserve layout with line breaks where possible), and briefly describe the " +
                "non-text visual content. Reply in the same language as the text in the image."
        /** 本地智能体会话 bot_id 前缀（bot-local-{agentId}） */
        const val LOCAL_BOT_PREFIX = LocalChatStore.BOT_PREFIX
        /** 本地会话 id 前缀（会话归属判定的唯一依据） */
        const val LOCAL_CONV_PREFIX = LocalChatStore.CONV_PREFIX

        /**
         * 是否本地会话（UI 层判定用；旧服务器 bot-local- 会话属云端，不算本地）。
         *
         * 委托给 [com.cjhsy.linkzone.core.host.HostRef]：宿主判定从此只有一个
         * 实现。这个方法保留是为了不改 37 处调用点——下一步会逐批替换成
         * `HostRef.of(convId)?.isLocal`，那时可以删掉它。
         */
        fun isLocalConvId(convId: String): Boolean =
            com.cjhsy.linkzone.core.host.HostRef.of(convId)?.isLocal == true

        /**
         * 游客模式下的「自己」。
         *
         * 本地消息的 senderId 就填它，这样：
         * - `senderId == myId` 的角色判定（[MessageItem.toLlmUIMessage]）仍然成立
         * - 但它不可能等于任何真实 LinkZoneID（10 位纯数字），
         *   所以绝不会误匹配云端会话 id（conv-{myId}-linkzone-bot）
         */
        const val GUEST_SENDER_ID = "__guest__"

        /** 本地智能体回复占位气泡 id 前缀（本地会话中该 id 即最终消息 id） */
        private const val BOT_LOCAL_MSG_PREFIX = "bot-local-msg-"
        /** 启动引导的云端网络等待上限：超时直接进入离线可用状态 */
        private const val BOOTSTRAP_TIMEOUT_MS = 5_000L

        // 自适应节流已移入 LocalExecutionEngine.streamThrottleMs。
        // 原先定义在这里却从未被调用——引擎用的是固定 40ms，长回答因此刷爆主线程。
        // 留在原处会让人以为「自适应已经生效」，实际是死代码。
        private const val NAME_MAX_LEN = 12
        /** 手动重命名标题上限（抽屉长按「重命名」） */
        private const val RENAME_MAX_LEN = 50
        /** 与服务端 handleUpload 限制一致（20MB） */
        private const val MAX_UPLOAD_BYTES = 20L * 1024 * 1024
    }
}
