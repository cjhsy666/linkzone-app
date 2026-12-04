package com.cjhsy.linkzone.ai.exec

import com.cjhsy.linkzone.ai.core.Tool
import com.cjhsy.linkzone.ai.ui.StreamChunk
import com.cjhsy.linkzone.ai.ui.UIMessage
import com.cjhsy.linkzone.ai.ui.UIMessagePart
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch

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
     * 流式空闲超时（毫秒）：超过这么久没收到任何 chunk 就判定连接已死。
     *
     * 为什么需要它：`llm_client` 的 `readTimeout` 必须是 0——正常流式响应里
     * 两次 token 之间的间隔不可预测。代价是 TCP 半开或上游卡死时 `collect`
     * 会永远挂起，表现为「一直在生成、没有输出、点停止也没反应」。
     * 这是在不牺牲长间隔容忍度的前提下唯一能自救的办法。
     */
    val idleTimeoutMs: Long = 180_000L,
    /**
     * 续写模式的已有正文。
     *
     * 续写时 handler 每轮从基底重新开始，新输出只含增量尾部，
     * 所以对外展示的全文 = 这段已有正文 + 新增量。
     */
    val continueFromText: String = "",
    /**
     * 生成中插话（steering）的取件口：每步模型调用前调用一次，
     * 返回本轮运行期间用户新发的消息（已取走，再调返回空）。
     *
     * # 为什么是「拉」而不是「推」
     *
     * 引擎不知道 UI 何时会插入消息，也不该持有 UI 的队列。给一个取件函数，
     * 引擎在**每步开头**主动拉一次，语义就落在「下一个 step 生效」——
     * 与 dsh-go 的 `next-step` inbox 一致。
     *
     * 为什么存在：用户说「等等，改用 Go 写」时，模型可能还在跑第 3 个工具。
     * 没有它，这条纠正只能等整轮结束作为新一轮发出，中间几十秒全白跑。
     *
     * 默认空实现：子代理、单测不需要插话能力。
     */
    val steerProvider: () -> List<UIMessage> = { emptyList() },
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
     * 带空闲超时地消费一次流。
     *
     * 默认实现放在接口里而不是引擎里，是为了让单测可以用假 host 直接覆盖
     * 「不超时」的朴素路径，同时保证两家实现（前台会话 / 子代理）行为一致。
     *
     * @throws java.io.IOException 超过 [idleTimeoutMs] 没有任何 chunk
     */
    suspend fun streamWithIdleTimeout(
        messages: List<UIMessage>,
        tools: List<Tool>,
        idleTimeoutMs: Long,
        onChunk: suspend (StreamChunk) -> Unit,
    ) {
        kotlinx.coroutines.coroutineScope {
            var lastChunkAt = System.currentTimeMillis()
            val watchdog = launch(start = kotlinx.coroutines.CoroutineStart.UNDISPATCHED) {
                // 分片睡眠：直接 delay(idleTimeoutMs) 会让「取消」最多晚一整个超时周期
                val slice = (idleTimeoutMs / 4).coerceIn(100L, 5_000L)
                while (isActive) {
                    kotlinx.coroutines.delay(slice)
                    val idle = System.currentTimeMillis() - lastChunkAt
                    if (idle >= idleTimeoutMs) {
                        throw java.io.IOException(
                            "stream idle timeout: no data received within ${idleTimeoutMs / 1000}s"
                        )
                    }
                }
            }
            try {
                stream(messages, tools).collect { chunk ->
                    lastChunkAt = System.currentTimeMillis()
                    onChunk(chunk)
                }
            } finally {
                watchdog.cancel()
            }
        }
    }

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
