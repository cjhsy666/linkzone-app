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
) {

    companion object {
        /** 会话 id 前缀（判定归属：harness 会话不是本地智能体会话） */
        const val CONV_PREFIX = "harness-"

        /** bot_id 前缀（UI 图标判定用） */
        const val BOT_PREFIX = "bot-harness-"

        fun isHarnessConvId(convId: String): Boolean = convId.startsWith(CONV_PREFIX)

        /** 从会话 id 拆出 (agentId, 服务端 conv 名) */
        fun splitConvId(convId: String): Pair<String, String>? {
            val rest = convId.removePrefix(CONV_PREFIX)
            val i = rest.indexOf('-')
            if (i <= 0 || i == rest.length - 1) return null
            return rest.substring(0, i) to rest.substring(i + 1)
        }

        fun buildConvId(agentId: String, localConvId: String): String =
            CONV_PREFIX + agentId + "-" + localConvId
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

    /** 打开事件流（from 由调用方给出：0 表示从头回放） */
    fun events(agentId: String, conv: String, from: Long = 0L): Flow<HarnessStreamEvent> =
        stream.stream(agentId, conv, from)

    /** 提交一轮输入 */
    suspend fun prompt(agentId: String, conv: String, text: String, images: List<String>) =
        api.prompt(agentId, conv, com.cjhsy.linkzone.data.remote.HarnessPromptRequest(
            text = text, images = images,
        ))

    suspend fun status(agentId: String, conv: String) = api.status(agentId, conv)

    suspend fun approve(agentId: String, conv: String, approvalId: String, outcome: String, scope: String = "once") =
        api.approve(agentId, conv, approvalId,
            com.cjhsy.linkzone.data.remote.HarnessApprovalRequest(outcome = outcome, scope = scope))

    // ---------- 事件 → 消息落库 ----------

    /**
     * 把一条 harness 事件落进本地库。
     *
     * 只处理会出现在聊天界面的两类：
     *   · user/message      → 用户气泡
     *   · assistant/message → AI 气泡（含 usage）
     *
     * 工具调用（tool/call、tool/result）暂不落库——它们属于"推理过程"，
     * 落库会让历史变长且难以压缩。审批（approval/asked）走界面即时弹窗，
     * 不进历史。这些在后续版本再决定是否折叠展示。
     *
     * 幂等：同 seq 的事件重复到达（SSE 回放 + 实时可能有重叠）时，
     * 用 `seq` 派生的稳定 id 覆盖，不会产生两条。
     */
    suspend fun ingest(convId: String, agentName: String, e: HarnessEvent) {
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
                if (e.text.isBlank()) return
                local.insertMessage(
                    com.cjhsy.linkzone.data.model.MessageItem(
                        id = msgId(convId, e.seq),
                        convId = convId,
                        senderId = BOT_PREFIX + agentName,
                        senderName = agentName,
                        segments = buildList {
                            if (e.reasoning.isNotBlank()) {
                                add(com.cjhsy.linkzone.data.model.Segments.thinking(e.reasoning))
                            }
                            add(com.cjhsy.linkzone.data.model.Segments.markdown(e.text))
                        },
                        content = e.text,
                        isSelf = false,
                        timestamp = e.time * 1000,
                    )
                )
                local.touch(convId, e.text.take(40), e.time * 1000)
            }
        }
    }

    /** 消息 id：seq 在单个会话内单调唯一，因此可作稳定 id */
    private fun msgId(convId: String, seq: Long): String = "$convId-$seq"
}
