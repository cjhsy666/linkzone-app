package com.cjhsy.linkzone.data.repository

import com.cjhsy.linkzone.data.model.ConvItem
import com.cjhsy.linkzone.data.remote.HarnessApi
import com.cjhsy.linkzone.data.remote.HarnessEvent
import com.cjhsy.linkzone.data.remote.HarnessEventKind
import com.cjhsy.linkzone.data.remote.HarnessStreamClient
import com.cjhsy.linkzone.data.remote.HarnessStreamEvent
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map

/**
 * 服务端智能体会话（harness）的本地镜像。
 *
 * # 为什么要本地存一份
 *
 * 服务端是权威（append-only 事件日志），但每次进会话都要等一整个 SSE 回放
 * 才能显示内容，冷启动体验很差。这里把**已渲染的消息**缓存进 Room：
 *
 *   · 进会话先用本地缓存秒开
 *   · SSE 回放到相同 seq 时按 id 幂等覆盖
 *
 * 这与云端 LinkZone 会话（[CloudChatStore]）是同一套思路，区别只在数据源：
 * 那个是 HTTP 拉取 + WS 推送，这个是 SSE 回放 + SSE 实时。
 *
 * # 会话 id 规则
 *
 * `harness-<agentId>-<localConvId>`。前缀独立于 `local-conv-` 和 `conv-`，
 * 三套会话在同一个列表里不会互相误判（[ChatViewModel.isLocalConvId] 等
 * 判定都靠前缀）。
 *
 * 真正的服务端会话名（URL 里的 `conv`）是 localConvId 去掉前缀后的 uuid：
 * 服务端还会再拼上 userID 做隔离（见 `brain.UserConvID`），所以客户端
 * 这一层不需要关心用户身份。
 */
class HarnessChatStore(
    private val local: LocalChatStore,
    private val api: HarnessApi,
    private val stream: HarnessStreamClient,
    private val remoteClient: com.cjhsy.linkzone.data.remote.RemoteHarnessClient,
    private val remoteServers: com.cjhsy.linkzone.core.host.RemoteServerStore,
) {

    companion object {
        /** 会话 id 前缀（判定归属：harness 会话不是本地智能体会话） */
        const val CONV_PREFIX = com.cjhsy.linkzone.core.host.HostPrefixes.SERVER_CONV

        /** bot_id 前缀（UI 图标判定用） */
        const val BOT_PREFIX = com.cjhsy.linkzone.core.host.HostPrefixes.SERVER_BOT

        fun isHarnessConvId(convId: String): Boolean = convId.startsWith(CONV_PREFIX)

        /** 是否远程 harness 会话（`rem-` 前缀，走另一台服务器 + admin token） */
        fun isRemoteConvId(convId: String): Boolean =
            convId.startsWith(com.cjhsy.linkzone.core.host.HostPrefixes.REMOTE_CONV)

        /** 是否任一 harness 会话（我的账号 或 远程） */
        fun isAnyHarnessConvId(convId: String): Boolean =
            isHarnessConvId(convId) || isRemoteConvId(convId)

        /**
         * 从会话 id 拆出 (agentId, 服务端 conv 名)。
         *
         * 委托给 [com.cjhsy.linkzone.core.host.HostRef.serverAgentIdOf]：
         * 那边同时处理新（`:`）旧（`-`）两种格式，这里不重复实现切分规则。
         */
        fun splitConvId(convId: String): Pair<String, String>? {
            if (!isHarnessConvId(convId)) return null
            val rest = convId.removePrefix(CONV_PREFIX)
            val colon = rest.indexOf(':')
            if (colon > 0 && colon < rest.length - 1) {
                return rest.substring(0, colon) to rest.substring(colon + 1)
            }
            // 旧格式：harness-{agentId}-{conv}。按首个 '-' 切，
            // 与历史行为一致（含 '-' 的 agentId 会被截断，这是既有缺陷，
            // 但不修它以免改变已存在的会话归属）。
            val dash = rest.indexOf('-')
            if (dash <= 0 || dash == rest.length - 1) return null
            return rest.substring(0, dash) to rest.substring(dash + 1)
        }

        /**
         * 构造会话 id：`harness-{agentId}:{localConvId}`。
         *
         * 用 `:` 而不是 `-`：既有 13 个 agent 里有 4 个的 id 含 `-`
         * （linkzone-cs / lz-butler / plugin-developer / smartedu-service），
         * 用 `-` 会让 agentId 被错误截断。详见 HostRef.serverAgentIdOf 的注释。
         */
        fun buildConvId(agentId: String, localConvId: String): String =
            CONV_PREFIX + agentId + ":" + localConvId
    }

    /** 该用户可用的服务端智能体（含本人创建的 + 平台公开的） */
    suspend fun listAgents() = api.listAgents()

    /**
     * 新建一个 harness 会话（只建本地壳，服务端会话在首次 prompt 时惰性创建）。
     *
     * 不预建服务端会话的理由：服务端在收到第一条消息前不存在这个会话，
     * 先建会产生一堆空日志文件。所以这里只落本地行，`conv` 名用 uuid。
     */
    suspend fun create(agentId: String, agentName: String): ConvItem {
        val uuid = java.util.UUID.randomUUID().toString()
        val convId = buildConvId(agentId, uuid)
        val now = System.currentTimeMillis()
        local.upsertConversationRow(
            ConvItem(
                id = convId,
                name = agentName.ifBlank { "服务端智能体" },
                type = "private",
                target_id = BOT_PREFIX + agentId,
                lastTime = now,
                updatedAt = now,
            )
        )
        return local.getConversation(convId) ?: ConvItem(
            id = convId, name = agentName, target_id = BOT_PREFIX + agentId,
        )
    }

    /**
     * 新建「远程 harness」会话（别人的服务器，管理端 token）。
     *
     * 会话 id 多一段 serverId：`rem-{serverId}:{agentId}:{uuid}`。
     * 两台服务器上都有 `cs` 这个 agent 时，靠 serverId 才能区分——
     * 否则会话会串到同一份本地缓存里。
     */
    suspend fun createRemote(serverId: String, agentId: String, agentName: String): ConvItem {
        val uuid = java.util.UUID.randomUUID().toString()
        val convId = com.cjhsy.linkzone.core.host.HostPrefixes.REMOTE_CONV +
            "$serverId:$agentId:$uuid"
        val botId = com.cjhsy.linkzone.core.host.HostPrefixes.REMOTE_BOT + "$serverId:$agentId"
        val now = System.currentTimeMillis()
        local.upsertConversationRow(
            ConvItem(
                id = convId,
                name = agentName.ifBlank { "远程智能体" },
                type = "private",
                target_id = botId,
                lastTime = now,
                updatedAt = now,
            )
        )
        return local.getConversation(convId) ?: ConvItem(
            id = convId, name = agentName, target_id = botId,
        )
    }

    /** 打开事件流（from 由调用方给出：0 表示从头回放） */
    fun events(agentId: String, conv: String, from: Long = 0L): Flow<HarnessStreamEvent> =
        stream.stream(agentId, conv, from)

    /**
     * 远程通道的事件流。
     *
     * 会话 id 形如 `rem-{serverId}:{agentId}:{uuid}`，从里面取 serverId 与
     * 真正的服务端 conv 名（uuid 段）。服务端不知道 serverId——那是客户端
     * 用来区分「同名 agent 在哪台机器上」的，不该传给它。
     */
    fun remoteEvents(convId: String, from: Long = 0L): Flow<HarnessStreamEvent> {
        val (server, agentId, serverConv) = splitRemoteConv(convId) ?: run {
            return kotlinx.coroutines.flow.flowOf(
                HarnessStreamEvent.Failed("远程会话 id 格式错误: $convId")
            )
        }
        return remoteClient.events(server, agentId, serverConv, from)
    }

    /** 提交一轮输入 */
    suspend fun prompt(agentId: String, conv: String, text: String, images: List<String>) =
        api.prompt(agentId, conv, com.cjhsy.linkzone.data.remote.HarnessPromptRequest(
            text = text, images = images,
        ))

    /** 远程提交：从 convId 拆出 serverId / agentId / 服务端 conv */
    suspend fun remotePrompt(convId: String, text: String, images: List<String>) {
        val (server, agentId, serverConv) = splitRemoteConv(convId)
            ?: error("远程会话 id 格式错误: $convId")
        remoteClient.prompt(server, agentId, serverConv, text, images)
    }

    suspend fun status(agentId: String, conv: String) = api.status(agentId, conv)

    suspend fun approve(agentId: String, conv: String, approvalId: String, outcome: String, scope: String = "once") =
        api.approve(agentId, conv, approvalId,
            com.cjhsy.linkzone.data.remote.HarnessApprovalRequest(outcome = outcome, scope = scope))

    /** 远程审批回传 */
    suspend fun remoteApprove(convId: String, approvalId: String, outcome: String, scope: String = "once") {
        val (server, agentId, serverConv) = splitRemoteConv(convId)
            ?: error("远程会话 id 格式错误: $convId")
        remoteClient.approve(server, agentId, serverConv, approvalId, outcome, scope)
    }

    /** 拉远程服务器的智能体清单（供选择器展示与命名） */
    suspend fun listRemoteAgents(
        server: com.cjhsy.linkzone.core.host.RemoteServerConfig,
    ): Result<List<com.cjhsy.linkzone.data.remote.HarnessAgent>> = runCatching {
        val token = remoteServers.getToken(server.id) ?: error("未配置该服务器的管理端 Token")
        remoteClient.listAgents(server, token)
    }

    /**
     * 拆远程会话 id → (服务器配置, agentId, 服务端 conv 名)。
     *
     * id 形如 `rem-{serverId}:{agentId}:{uuid}`。serverId 由客户端生成
     * （`srv-xxxxxxxx`，不含 `:`），agentId 的字符集是 `[a-z0-9_.-]`（不含 `:`），
     * 所以前两个 `:` 切分是安全的。
     */
    suspend fun splitRemoteConv(
        convId: String,
    ): Triple<com.cjhsy.linkzone.core.host.RemoteServerConfig, String, String>? {
        val rest = convId.removePrefix(com.cjhsy.linkzone.core.host.HostPrefixes.REMOTE_CONV)
        val i1 = rest.indexOf(':')
        if (i1 <= 0) return null
        val serverId = rest.substring(0, i1)
        val afterServer = rest.substring(i1 + 1)
        val i2 = afterServer.indexOf(':')
        if (i2 <= 0) return null
        val agentId = afterServer.substring(0, i2)
        val serverConv = afterServer.substring(i2 + 1)
        if (serverConv.isEmpty()) return null
        val server = remoteServers.servers.value.firstOrNull { it.id == serverId } ?: return null
        return Triple(server, agentId, serverConv)
    }

    // ---------- 事件 → 消息落库 ----------

    /**
     * 把一条 harness 事件落进本地库。
     *
     * 只处理会出现在聊天界面的两类：
     *   · user/message      → 用户气泡
     *   · assistant/message → AI 气泡（含 usage）
     *
     * 工具调用（tool/call、tool/result）由 [buildStreaming] 在流式期间累积，
     * 最终随 assistant/message 一起落库成 tool 段（折叠卡片）。
     * 审批（approval/asked）走界面即时弹窗，不进历史。
     *
     * 幂等：同 seq 的事件重复到达（SSE 回放 + 实时可能有重叠）时，
     * 用 `seq` 派生的稳定 id 覆盖，不会产生两条。
     */
    suspend fun ingest(
        convId: String,
        agentName: String,
        e: HarnessEvent,
        tools: List<ToolTrace> = emptyList(),
    ) {
        when (e.kind) {
            HarnessEventKind.USER_MESSAGE -> {
                if (e.text.isBlank()) return
                local.insertMessage(
                    com.cjhsy.linkzone.data.model.MessageItem(
                        id = msgId(convId, e.seq),
                        convId = convId,
                        senderId = "me",
                        senderName = "",
                        segments = listOf(com.cjhsy.linkzone.data.model.Segments.text(e.text)),
                        content = e.text,
                        isSelf = true,
                        timestamp = e.time * 1000,
                    )
                )
                local.touch(convId, e.text.take(40), e.time * 1000)
            }

            HarnessEventKind.ASSISTANT_MESSAGE -> {
                if (e.text.isBlank() && tools.isEmpty()) return
                val segs = buildList {
                    if (e.reasoning.isNotBlank()) {
                        add(com.cjhsy.linkzone.data.model.Segments.thinking(e.reasoning))
                    }
                    addAll(tools.toSegments())
                    if (e.text.isNotBlank()) {
                        add(com.cjhsy.linkzone.data.model.Segments.markdown(e.text))
                    }
                }
                local.insertMessage(
                    com.cjhsy.linkzone.data.model.MessageItem(
                        id = msgId(convId, e.seq),
                        convId = convId,
                        senderId = BOT_PREFIX + agentName,
                        senderName = agentName,
                        segments = segs,
                        content = e.text,
                        isSelf = false,
                        timestamp = e.time * 1000,
                    )
                )
                local.touch(convId, e.text.take(40), e.time * 1000)
            }
        }
    }

    /**
     * 构造「流式中」气泡（不落库）。
     *
     * 为什么独立构造而不复用 [ingest]：chunk 的 seq 恒为 0，
     * 用 seq 派生 id 会得到 `$convId-0` 这种固定 id，与最终
     * assistant/message 的 id 不同却会在多个 chunk 间互相覆盖——
     * 那正是我们要的（同一条气泡持续更新），但绝不能被写进 Room，
     * 否则历史里会出现一条「永远半截」的消息。
     *
     * 所以它只进 [ChatUiState.messages]（内存），落库只发生在最终消息。
     */
    fun buildStreaming(
        convId: String,
        agentName: String,
        text: String,
        reasoning: String,
        tools: List<ToolTrace>,
        timestamp: Long,
    ): com.cjhsy.linkzone.data.model.MessageItem {
        val segs = buildList {
            if (reasoning.isNotBlank()) {
                add(com.cjhsy.linkzone.data.model.Segments.thinking(reasoning))
            }
            addAll(tools.toSegments())
            if (text.isNotBlank()) {
                add(com.cjhsy.linkzone.data.model.Segments.markdown(text))
            }
        }
        return com.cjhsy.linkzone.data.model.MessageItem(
            id = streamingId(convId),
            convId = convId,
            senderId = BOT_PREFIX + agentName,
            senderName = agentName,
            segments = segs,
            content = text,
            isSelf = false,
            timestamp = timestamp,
        )
    }

    /** 流式气泡的固定 id（同一会话内唯一，切换后仍在原地更新） */
    fun streamingId(convId: String): String = "$convId-streaming"

    /** 消息 id：seq 在单个会话内单调唯一，因此可作稳定 id */
    private fun msgId(convId: String, seq: Long): String = "$convId-$seq"

    private fun List<ToolTrace>.toSegments(): List<com.cjhsy.linkzone.data.model.MessageSegment> =
        map { t ->
            // 输入/输出截断到与本地生成一致的量级：工具输出可能是几 MB 的
            // 文件内容或 curl 响应，完整存进 Room 会让历史页加载变慢。
            val input = if (t.input.length > ToolTrace.INPUT_MAX) {
                t.input.take(ToolTrace.INPUT_MAX) + "…(已截断)"
            } else t.input
            val output = if (t.output.length > ToolTrace.OUTPUT_MAX) {
                t.output.take(ToolTrace.OUTPUT_MAX) + "\n…(输出过长已截断)"
            } else t.output
            com.cjhsy.linkzone.data.model.Segments.tool(
                callId = t.callId, name = t.name, input = input, output = output, ok = t.ok,
            )
        }
}

/**
 * 流式期间累积的一次工具调用。
 *
 * 生命周期与「一轮」对齐：tool/call 创建，tool/result 补上输出，
 * 最终 assistant/message 到达时随消息一起落库。
 */
data class ToolTrace(
    val callId: String,
    val name: String,
    val input: String = "",
    val output: String = "",
    val ok: Boolean = true,
) {
    companion object {
        /** 单次工具输入保留上限（字符） */
        const val INPUT_MAX = 1000
        /** 单次工具输出保留上限（字符） */
        const val OUTPUT_MAX = 2000
    }
}
