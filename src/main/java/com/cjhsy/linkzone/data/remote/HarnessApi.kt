package com.cjhsy.linkzone.data.remote

import com.cjhsy.linkzone.core.network.ApiEnvelope
import com.cjhsy.linkzone.data.model.EmptyData
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import retrofit2.http.Body
import retrofit2.http.GET
import retrofit2.http.POST
import retrofit2.http.Path
import retrofit2.http.Query

/**
 * 用户级 harness 会话通道（APP「服务端智能体」引擎）。
 *
 * # 和 ChatApi 的区别
 *
 * [ChatApi] 走 LinkZone 适配器的 IM 管线（`/linkzone/chat/...`）：消息是"发给框架"，
 * 由框架决定谁回复。这条路只存消息，不暴露 agent 的推理过程。
 *
 * 这里走的是 harness 内核（`/user/agents/:id/sessions/:conv/...`）：
 * 直接和某个智能体对话，能拿到工具调用、审批、token 用量等完整事件流。
 *
 * # 命令 / 事件分离
 *
 *   POST .../prompts             发消息，立即回执（不等回复）
 *   GET  .../events?from=N       SSE 拉事件（含断线重连的历史重放）
 *   POST .../approvals/:aid      回答工具审批
 *   GET  .../status              会话状态（冷启动判断 running/idle）
 *
 * 回复正文**只能**从 SSE 拿。prompts 的响应里没有文本内容。
 */
interface HarnessApi {

    /**
     * 该用户可用于「服务端智能体」引擎的清单。
     *
     * 走 /agents/harness 而不是 /agents：后者会按 `platforms` 过滤
     * （只留绑定了 linkzone 平台的），那是 IM 管线的约束。harness 是
     * 直连内核、不经渠道适配器，用那个列表会把 qq/telegram 上的智能体
     * 全过滤掉——实测就是一个空数组。
     */
    @GET("api/v1/user/agents/harness")
    suspend fun listAgents(): ApiEnvelope<HarnessAgentListResponse>

    /** 会话状态：state / head / granted_tools / running */
    @GET("api/v1/user/agents/{agentId}/sessions/{conv}/status")
    suspend fun status(
        @Path("agentId") agentId: String,
        @Path("conv") conv: String,
        @Query("kind") kind: String? = null,
    ): ApiEnvelope<HarnessStatus>

    /** 提交一轮输入。返回 accepted 回执，正文走 SSE。 */
    @POST("api/v1/user/agents/{agentId}/sessions/{conv}/prompts")
    suspend fun prompt(
        @Path("agentId") agentId: String,
        @Path("conv") conv: String,
        @Body body: HarnessPromptRequest,
    ): ApiEnvelope<HarnessPromptAck>

    /** 回答一次工具审批 */
    @POST("api/v1/user/agents/{agentId}/sessions/{conv}/approvals/{approvalId}")
    suspend fun approve(
        @Path("agentId") agentId: String,
        @Path("conv") conv: String,
        @Path("approvalId") approvalId: String,
        @Body body: HarnessApprovalRequest,
    ): ApiEnvelope<EmptyData?>
}

@Serializable
data class HarnessAgentListResponse(
    val agents: List<HarnessAgent> = emptyList(),
    val total: Int = 0,
)

@Serializable
data class HarnessAgent(
    val id: String = "",
    val name: String = "",
    val persona: String = "",
    @SerialName("speech_style") val speechStyle: String = "",
    val model: String = "",
    val level: Int = 0,
    @SerialName("is_public") val isPublic: Boolean = false,
    @SerialName("owner_id") val ownerId: String = "",
)

@Serializable
data class HarnessStatus(
    val state: String = "idle",
    val head: Long = 0L,
    @SerialName("granted_tools") val grantedTools: List<String> = emptyList(),
    val running: Boolean = false,
)

@Serializable
data class HarnessPromptRequest(
    val text: String = "",
    val images: List<String> = emptyList(),
    /** group | direct，缺省 direct */
    val kind: String? = null,
    /** 幂等键；为空时服务端生成 */
    @SerialName("request_id") val requestId: String? = null,
)

@Serializable
data class HarnessPromptAck(
    @SerialName("request_id") val requestId: String = "",
)

@Serializable
data class HarnessApprovalRequest(
    /** allowed-once | rejected | cancelled */
    val outcome: String,
    /** once | session */
    val scope: String = "once",
)

/**
 * SSE `session.event` 帧里的单条事件。
 *
 * 服务端已经把 core 的内部结构投影成这个稳定形状（`sessionEventView`），
 * 字段语义见 `internal/service/ai/routes_session.go`。全部 nullable / 有默认值：
 * 不同 kind 只填自己那几个字段，缺省即为空是预期行为。
 */
@Serializable
data class HarnessEvent(
    val seq: Long = 0,
    val kind: String = "",
    val time: Long = 0,
    val turn: Int = 0,
    val step: Int = 0,
    val text: String = "",
    val reasoning: String = "",
    val done: Boolean = false,
    val images: List<String> = emptyList(),
    @SerialName("tool_call_id") val toolCallId: String = "",
    @SerialName("tool_name") val toolName: String = "",
    val input: String = "",
    val output: String = "",
    val state: String = "",
    val error: String = "",
    val calls: List<HarnessCall> = emptyList(),
    @SerialName("approval_id") val approvalId: String = "",
    val reason: String = "",
    val usage: HarnessUsage? = null,
)

@Serializable
data class HarnessCall(
    val id: String = "",
    val name: String = "",
    val input: String = "",
)

@Serializable
data class HarnessUsage(
    val input: Int = 0,
    val output: Int = 0,
    val reasoning: Int = 0,
    val total: Int = 0,
)

/** harness 事件类型（只列 APP 会渲染的；其余静默忽略） */
object HarnessEventKind {
    const val USER_MESSAGE = "user/message"
    const val ASSISTANT_MESSAGE = "assistant/message"
    /**
     * 流式增量（seq=0，不落盘）。
     *
     * 服务端「只推不落盘」：日志只记完整事实，增量是 UI 暂态。
     * 所以断线重连后这些 chunk 不会再回来——客户端必须容忍
     * 「先看到半截流式文本，重连后直接出现完整 assistant/message」。
     */
    const val ASSISTANT_CHUNK = "assistant/chunk"
    const val TOOL_CALL = "tool/call"
    const val TOOL_RESULT = "tool/result"
    const val APPROVAL_ASKED = "approval/asked"
    const val APPROVAL_DECIDED = "approval/decided"
    const val TURN_INTERRUPTED = "turn/interrupted"
}
