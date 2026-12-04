package com.cjhsy.linkzone.ai.exec

import com.cjhsy.linkzone.ai.core.Tool
import com.cjhsy.linkzone.ai.ui.StreamChunk
import com.cjhsy.linkzone.ai.ui.UIMessage
import com.cjhsy.linkzone.ai.ui.UIMessagePart
import kotlinx.coroutines.flow.Flow

/**
 * 一次执行的全部**可变输入**，以数据形式传入。
 *
 * # 为什么不用 [com.cjhsy.linkzone.data.model.LlmAgent]
 *
 * 引擎不该知道「智能体」这个概念存在——它只需要「温度是多少」「用哪些工具」。
 * 把 30 个字段的实体整个传进来，等于让引擎对产品模型产生依赖，
 * 换个产品形态（比如子代理）就得改引擎。
 *
 * 这里的每个字段都是引擎真正会读的。
 */
data class ExecutionSpec(
    /** 会话 id，只用于事件回传时对号（引擎自己不判断「是不是当前会话」） */
    val convId: String,
    /** 助手消息 id（UI 用来定位气泡） */
    val botMessageId: String,
    /**
     * 本次使用的模型 id。
     *
     * 只用于用量记录。之前引擎在这里传了 [botMessageId]，语义是错的
     * （用量统计里会记成「消息 id 当模型名」），调用方恰好忽略了该字段才没暴露。
     */
    val modelId: String = "",
    /** 初始上下文（已含 system prompt 与历史） */
    val messages: List<UIMessage>,
    /** 本轮可用的工具 */
    val tools: List<Tool> = emptyList(),
    /**
     * 工具循环步数上限。
     *
     * 与 ChatViewModel 的 `MAX_TOOL_STEPS` 保持一致（32）。
     * 这里曾经是 40，而 ChatViewModel 传 32、LlmAgent 的注释又写「默认 32」，
     * 三处不一致——排查「跑到一半停了」时得先猜到底是哪个值生效。
     */
    val maxToolSteps: Int = 32,
    /** 正文/思考的 UI 刷新节流阈值（毫秒） */
    val throttleMs: Long = 40L,
    /**
     * 续写模式的已有正文。
     *
     * 续写时 handler 每轮从基底重新开始，新输出只含增量尾部，
     * 所以对外展示的全文 = 这段已有正文 + 新增量。
     */
    val continueFromText: String = "",
)

/**
 * 引擎执行一次生成所需的外部能力。
 *
 * 三个函数，全部是挂起/lambda：引擎不知道 provider、不知道 Android、
 * 不知道审批卡片。这三点正是它能被单测、能被子代理复用的原因。
 */
interface ExecutionHost {

    /**
     * 发起一次流式请求。
     *
     * 引擎每轮工具循环调用一次（多步工具调用会产生多次）。
     */
    suspend fun stream(
        messages: List<UIMessage>,
        tools: List<Tool>,
    ): Flow<StreamChunk>

    /**
     * 执行一批工具调用。实现方负责审批、超时、错误包装。
     *
     * 返回值必须与入参等长、顺序一致（引擎按 toolCallId 回填）。
     */
    suspend fun executeTools(
        calls: List<UIMessagePart.Tool>,
    ): List<UIMessagePart.Tool>

    /**
     * 记录一步用量。实现方决定存到哪（本地文件/远端/忽略）。
     *
     * 引擎不关心存储，只保证「每步调一次、不重复」。
     */
    suspend fun recordUsage(usage: ExecutionEvent.Usage) {}

    /** 当前时间（毫秒）。抽出来是为了单测能注入假时钟。 */
    fun now(): Long = System.currentTimeMillis()

    /**
     * 用户是否已请求中断。
     *
     * 引擎在收尾时读一次，写进 [ExecutionResult.interrupted]。
     * 之前引擎硬编码 `interrupted = false`，于是结果里的这个字段永远是假话 ——
     * 调用方只能自己再记一份，两边很容易不同步。
     */
    fun isInterrupted(): Boolean = false
}
