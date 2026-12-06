package com.cjhsy.linkzone.ai.exec

import com.cjhsy.linkzone.ai.core.TokenUsage
import com.cjhsy.linkzone.ai.ui.UIMessage
import com.cjhsy.linkzone.ai.ui.UIMessagePart

/**
 * 一次生成过程中对外发出的事件。
 *
 * # 为什么需要它
 *
 * 生成循环原先直接读写 [ChatUiState]（`_state.value = ...` 共 14 处），
 * 于是它只能服务于「当前打开的那一个会话」：同时跑两份就会互相覆盖。
 *
 * 事件是**执行层与 UI 层之间唯一的契约**：
 * - 执行层只 `emit`，不知道谁在听
 * - UI 层拿到事件自己决定怎么写状态
 * - 子代理可以收集同一批事件，只取最后结果
 *
 * # 与 dsh-go 的对应
 *
 * dsh-go 的引擎是独立进程，事件走 HTTP+WS（`$events` 流）。
 * 这里把「进程边界」换成「接口边界」，其余语义一致：
 * 每个世代先发 [Started]，结束时必有一个 [Finished] 或 [Failed]，
 * 中间的 [TextDelta] 等可能为零到多个。
 *
 * # 为什么不用 StreamChunk
 *
 * [com.cjhsy.linkzone.ai.ui.StreamChunk] 是**单个 provider 的原始增量**，
 * 而这里要表达的是**整轮执行**的进度：工具执行、多步循环、用量、中止原因。
 * 两者是不同层级，StreamChunk 在引擎内部被消费掉。
 */
sealed interface ExecutionEvent {

    /**
     * 本次执行开始。承载 UI 需要立刻知道的东西：
     * 助手消息 id（用来在气泡列表里定位）、续写模式的基准文本等。
     */
    data class Started(
        val convId: String,
        val botMessageId: String,
    ) : ExecutionEvent

    /** 正文增量（已聚合的全文，不是 delta）。 */
    data class TextUpdate(val text: String) : ExecutionEvent

    /** 思考过程增量（已聚合的全文）。 */
    data class ThinkingUpdate(val thinking: String) : ExecutionEvent

    /** 联网搜索来源（按 url 去重后累积）。 */
    data class Sources(val sources: List<SourceRef>) : ExecutionEvent

    /**
     * 一步开始了（模型请求即将发出）。
     *
     * # 为什么需要这个事件
     *
     * 轨迹面板要**实时增长**：用户点开「本轮轨迹」时，这一轮可能才跑到第 3 步，
     * 面板上应该已经能看到前两步各花了多久，而不是等整轮结束才有内容。
     *
     * 没有它的话，[StepSpan] 只在一步**结束时**才攒进列表，生成中的面板只能
     * 显示一个空壳 + 一个走秒的总时长，看不出「前两步慢在哪」。
     *
     * # 为什么带 startedAt 而不是让 UI 自己记
     *
     * UI 拿不到「这一步什么时候开始的」——它只看到一堆 chunk。用引擎自己的
     * 时钟（[ExecutionHost.now]）保证和 [StepSpan.durationMs] 同一口径，
     * 中途切会话 / 重建 UI 也不会把起点算错。
     */
    data class StepStarted(
        val step: Int,
        val startedAt: Long,
    ) : ExecutionEvent

    /**
     * 这一步要执行工具了（模型已说完，工具即将开跑）。
     *
     * 引擎里 [StepSpan.durationMs] 是「模型 + 工具」的合计。轨迹面板要分别
     * 显示两者，所以在工具真正开跑前把时刻发出来 —— 面板据此把这一步切成
     * 「模型段」和「工具段」两根条，而不是一根看不出构成的粗条。
     *
     * 参数是即将执行的工具**名字**（可能多个）：并行执行时它们同时跑，
     * 面板画成一段而不是多条。
     */
    data class ToolsStarting(
        val step: Int,
        val startedAt: Long,
        val toolNames: List<String>,
    ) : ExecutionEvent

    /**
     * 工具调用的**中间态**：参数正在流式生成，或已派发等待结果。
     *
     * # 为什么需要它
     *
     * 模型生成工具参数是逐 token 的：写一个 2KB 的 `write_file` 可能要十几秒。
     * 这期间界面上原本什么都没有——用户只看到界面在转圈，不知道模型在凑什么。
     * 等参数生成完、工具执行完，才一次性冒出完整结果。
     *
     * dsh-go 用 `ToolStatus.streaming` 表达同一件事（参数仍在流式），
     * 卡片随参数增长实时变长，用户能看见「它在写」，也能提前发现写错了。
     *
     * # 为什么和 [ToolsPending] 并存
     *
     * [ToolsPending] 只说「要调哪些工具」，是个瞬时提示（一行字）；
     * 这个是**可渲染的卡片内容**（名字 + 已收到的参数片段），
     * 会被 UI 转成 tool 段显示。两者粒度不同，合并会让「只要一行提示」
     * 的场景被迫传完整参数。
     */
    data class ToolsStreaming(val calls: List<ToolPreview>) : ExecutionEvent

    /** 即将调用工具（UI 显示「⚙ 正在调用 xxx」）。 */
    data class ToolsPending(val toolNames: List<String>) : ExecutionEvent

    /** 工具执行完毕，回填了输出。 */
    data class ToolsExecuted(
        val calls: List<UIMessagePart.Tool>,
        /** 本轮产生的图片 url（image_generate 等） */
        val imageUrls: List<String> = emptyList(),
    ) : ExecutionEvent

    /** 单步用量（多步工具循环里每步一条）。 */
    data class Usage(
        val modelId: String,
        val promptTokens: Long,
        val completionTokens: Long,
        val durationMs: Long,
        /**
         * 首 token 延迟（毫秒）；0 = 本步没记到（重试前就失败 / provider 没给 usage）。
         *
         * # 为什么这个字段必须跟着 Usage 一起发
         *
         * 轨迹面板页脚的「首字」是用户最在意的数字（「感觉卡住」几乎全部
         * 来自这一段）。而 Usage 是**唯一**带 `durationMs` 的事件 ——
         * 面板要靠它给当前这一步收尾。如果 ttft 不一起送过来，面板就
         * 没有别的机会拿到它：StepStarted 太早（那时还没出字），
         * ToolsStarting 只覆盖带工具的步。
         *
         * 口径与 [StepSpan.ttftMs] 完全一致：step 开始 → 第一个携带内容的
         * chunk。两处都从引擎的 `firstTokenAt` 取，保证实时轨迹与落库
         * 后的历史轨迹说的是同一个数。
         */
        val ttftMs: Long = 0L,
    ) : ExecutionEvent

    /**
     * 首包前失败，正在重试。
     *
     * # 为什么值得单独一个事件
     *
     * 重试原本是静默的：用户在界面上只看到「卡了一阵子突然出字」，
     * 不知道中间失败过，也没法判断是不是该手动停下。
     * dsh-go 有 `llm/retry` 事件专门表达这件事，这里对齐。
     *
     * @param attempt 第几次重试（从 1 开始）
     * @param maxRetries 最多重试次数
     * @param delayMs 本次退避等待时长
     * @param reason 失败原因（provider 原始文案，UI 侧负责翻译）
     */
    data class Retrying(
        val attempt: Int,
        val maxRetries: Int,
        val delayMs: Long,
        val reason: String,
    ) : ExecutionEvent

    /** 正常结束。 */
    data class Finished(
        /**
         * 中止原因：null = 正常完成。
         * 非 null 时 UI 要显示提示（步数超限 / 生成失败等）。
         */
        val notice: String? = null,
        /** 被用户主动中断 */
        val interrupted: Boolean = false,
    ) : ExecutionEvent

    /** 异常结束（异常已被捕获，调用方不需要再 try/catch）。 */
    data class Failed(val message: String) : ExecutionEvent

    /** 搜索来源的轻量表示（避免把 UIMessageAnnotation 泄漏到 UI 层）。 */
    data class SourceRef(val url: String, val title: String)
}

/**
 * 一步的执行明细。
 *
 * [durationMs] 含该步的模型流式时间 + 工具执行时间；两者分开记没有意义——
 * 用户关心的是「这一步一共花了多久」，而不是「模型想了几秒、工具跑了几秒」。
 */
data class StepSpan(
    /** 第几步（从 1 开始，与 [ExecutionResult.steps] 同口径） */
    val step: Int,
    /** 该步总耗时（毫秒） */
    val durationMs: Long,
    val promptTokens: Long,
    val completionTokens: Long,
    /** 该步触发了几个工具调用（0 = 纯模型步） */
    val toolCalls: Int,
    /**
     * 该步里**工具执行**占用的毫秒数；0 = 没有工具（或未记录）。
     *
     * # 为什么要把工具时间单独存
     *
     * [durationMs] 是「模型 + 工具」的合计。轨迹面板要在历史回放时
     * 也把两者分开画 —— 否则 `fromSpans` 只能把整步算作模型，
     * 面板显示「模型占 100%」，而这正是面板本该帮用户避免的错误结论
     * （「这次慢在模型还是慢在工具」）。
     *
     * 实时轨迹不需要这个字段：它由 StepStarted / ToolsStarting 两个
     * 时刻直接量出来。但历史轨迹只剩这一份落库数据，所以必须在这里存。
     */
    val toolMs: Long = 0L,
    /**
     * 首 token 延迟（毫秒）；0 = 未记录。
     *
     * # 为什么单独记它
     *
     * 用户对「慢」的感知几乎全部集中在**点了发送到开始出字**这一段：
     * prefill 大上下文时这段可能长达几十秒，而出字后反而是流畅的。
     * 只记总时长会把「首包慢」和「工具跑得久」混成一个数字，
     * 排查时无法区分——这正是 dsh-go `TraceSpan.ttft` 存在的理由。
     *
     * 口径：step 开始 → 第一个携带内容的 chunk（含 reasoning）。
     * 重试时取**首次尝试**的值：用户等的是第一次，重试是额外成本。
     */
    val ttftMs: Long = 0L,
)

/**
 * 一次工具调用的可渲染快照（见 [ExecutionEvent.ToolsStreaming]）。
 *
 * [input] 是**可能不完整的**原始 JSON：模型逐字符生成，中途截断在任意位置。
 * UI 按等宽字体原样显示，不做解析——半截 JSON 解析必然失败，
 * 退化成「解析失败」反而比原文更难懂（dsh-go 也是直接显示 raw）。
 */
data class ToolPreview(
    val callId: String,
    /** 工具名；流式早期可能为空（部分 provider 先给 id 后给 name） */
    val name: String,
    /** 截至当前已收到的参数原文（可能不完整） */
    val input: String,
    /**
     * 展示状态：
     * - `streaming` 参数仍在生成
     * - `running` 已派发，等结果
     *
     * 只有这两档：更后面的终态（成功/失败/中断）由 [ExecutionEvent.ToolsExecuted]
     * 和收尾流程用完整 tool 段表达，不需要在这里重复。
     */
    val status: String,
)

/**
 * 事件收集器的极简封装。
 *
 * 用函数类型而不是 `Flow`：执行层是挂起函数，不需要背压与多订阅者，
 * 传一个 lambda 最直接，也让「子代理只取最后结果」的实现变成累加变量。
 */
typealias EventSink = suspend (ExecutionEvent) -> Unit

/**
 * 执行层的最终产出。
 *
 * 为什么事件之外还要返回值：事件是**过程**（用于实时渲染），
 * 这个对象是**结果**（用于落库）。两者不能互相替代——
 * UI 可能因为节流漏掉若干 TextUpdate，但落库必须拿到完整文本。
 */
data class ExecutionResult(
    /** 最终正文（含续写模式的已有部分） */
    val text: String,
    /** 最终思考过程 */
    val thinking: String,
    /**
     * 逐步骤耗时明细（一步 = 一次模型调用 + 它触发的工具执行）。
     *
     * # 为什么放在结果里而不是发事件
     *
     * 它只用于事后回看（会话详情页展开「第 1 步 3.1s …」），
     * 流式过程中没有任何 UI 需要它。发事件只会让 sink 多一个分支，
     * 还得在 UI 侧维护一个临时累加器。放结果里，调用方一次拿到全部。
     */
    val stepSpans: List<StepSpan> = emptyList(),
    /** 已执行的工具调用（按执行顺序） */
    val executedTools: List<UIMessagePart.Tool>,
    /** 生成的图片 url */
    val imageUrls: List<String>,
    /** 搜索来源 */
    val sources: List<ExecutionEvent.SourceRef>,
    /** 思考耗时（毫秒），0 = 未记录 */
    val thinkingMs: Long,
    /** 是否被用户中断 */
    val interrupted: Boolean,
    /** 中止原因（正常完成为 null） */
    val notice: String?,
    /** 步骤数（工具循环轮次） */
    val steps: Int,
    /** 累计用量 */
    val usage: TokenUsage,
    /** 最终的完整消息列表（含工具结果），供调用方落库 */
    val messages: List<UIMessage>,
)
