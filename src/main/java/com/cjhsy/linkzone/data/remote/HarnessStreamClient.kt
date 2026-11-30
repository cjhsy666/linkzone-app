package com.cjhsy.linkzone.data.remote

import com.cjhsy.linkzone.ai.util.EventSource
import com.cjhsy.linkzone.ai.util.EventSourceListener
import com.cjhsy.linkzone.ai.util.EventSources
import com.cjhsy.linkzone.core.network.TokenHolder
import com.cjhsy.linkzone.di.BASE_URL
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.callbackFlow
import kotlinx.serialization.json.Json
import okhttp3.OkHttpClient
import okhttp3.Request

/**
 * harness SSE 流客户端。
 *
 * # 为什么用 SSE 而不是 WebSocket
 *
 * 服务端这条通道（`/user/agents/:id/sessions/:conv/events`）就是 SSE：
 * 它是单向的（命令走 POST），天然支持断线重连（`?from=<lastSeq>` 补历史）。
 * 用 WebSocket 反而要自己造重连 + 游标。
 *
 * # 复用 [EventSources]
 *
 * 项目里已有一份零依赖的 SSE 实现（`ai/util/Sse.kt`，API 与 okhttp-sse 对齐），
 * 本地模型的流式解析也用它。这里直接复用，不引入新依赖、也不重复实现分帧。
 *
 * # 事件类型
 *
 * 服务端推 4 种 `event:`：
 *   - `session.event`   一条会话事件（正文/工具/审批），data 是 [HarnessEvent]
 *   - `session.ready`   回放结束标记，data 是 `{"head":N}`（本次订阅的起点 seq）
 *   - `session.status`  状态变化（running/idle）
 *   - `session.error`   本轮失败
 *   - `approval.request` 审批请求（`Sink.Request` 路径，与 approval/asked 事件并存）
 *
 * 心跳是 SSE 注释行（`: keepalive`），由解析层丢弃，不会到这里。
 */
class HarnessStreamClient(
    client: OkHttpClient,
    private val tokenHolder: TokenHolder,
    private val json: Json,
) {

    private val factory = EventSources.createFactory(client)

    /**
     * 打开一个会话的事件流。
     *
     * 返回的 Flow 在 cancel 时关闭连接；上游断流（网络错误/服务端关闭）时
     * 发出 [HarnessStreamEvent.Closed] 并结束，重连策略交给调用方——
     * 因为「重连时 from 用什么」取决于调用方已收到哪些事件。
     */
    fun stream(agentId: String, conv: String, from: Long = 0L): Flow<HarnessStreamEvent> =
        callbackFlow {
            val token = tokenHolder.accessToken
            if (token.isNullOrEmpty()) {
                // 无凭证直接失败，而不是发一个必然 401 的请求
                trySend(HarnessStreamEvent.Failed("未登录，无法连接服务端智能体", null))
                close()
                return@callbackFlow
            }

            val url = buildUrl(agentId, conv, from)
            val request = Request.Builder()
                .url(url)
                .header("Authorization", "Bearer $token")
                .header("Accept", "text/event-stream")
                .build()

            val listener = object : EventSourceListener() {
                override fun onOpen(eventSource: EventSource, response: okhttp3.Response) = Unit

                override fun onEvent(
                    eventSource: EventSource,
                    id: String?,
                    type: String?,
                    data: String,
                ) {
                    parse(type, data)?.let { trySend(it) }
                }

                override fun onFailure(
                    eventSource: EventSource,
                    t: Throwable?,
                    response: okhttp3.Response?,
                ) {
                    // 401 单独标出来：调用方要据此触发刷新而不是无限重连
                    val code = response?.code
                    trySend(
                        HarnessStreamEvent.Failed(
                            message = t?.message
                                ?: response?.let { "HTTP ${it.code}" }
                                ?: "连接中断",
                            httpCode = code,
                        )
                    )
                    close()
                }

                override fun onClosed(eventSource: EventSource) {
                    trySend(HarnessStreamEvent.Closed)
                    close()
                }
            }

            val source = factory.newEventSource(request, listener)
            awaitClose { runCatching { source.cancel() } }
        }

    private fun buildUrl(agentId: String, conv: String, from: Long): String {
        val base = BASE_URL.trimEnd('/')
        // agentId / conv 由调用方保证是安全字符（本地生成的 uuid 或服务端 id），
        // 但仍然编码一次：避免未来有人把用户输入直接塞进来造成路径注入。
        val a = java.net.URLEncoder.encode(agentId, "UTF-8")
        val c = java.net.URLEncoder.encode(conv, "UTF-8")
        return "$base/api/v1/user/agents/$a/sessions/$c/events?from=$from"
    }

    private fun parse(type: String?, data: String): HarnessStreamEvent? = runCatching {
        when (type) {
            "session.event" -> {
                val e = json.decodeFromString(HarnessEvent.serializer(), data)
                HarnessStreamEvent.Event(e)
            }
            "session.ready" -> {
                val head = json.parseToJsonElement(data)
                    .let { it as? kotlinx.serialization.json.JsonObject }
                    ?.get("head")
                    ?.let { (it as? kotlinx.serialization.json.JsonPrimitive)?.content?.toLongOrNull() }
                    ?: 0L
                HarnessStreamEvent.Ready(head)
            }
            "session.status" -> HarnessStreamEvent.Status(data)
            "session.error" -> {
                val msg = json.parseToJsonElement(data)
                    .let { it as? kotlinx.serialization.json.JsonObject }
                    ?.get("error")
                    ?.let { (it as? kotlinx.serialization.json.JsonPrimitive)?.content }
                    ?: data
                HarnessStreamEvent.Failed(msg, null)
            }
            "approval.request" -> HarnessStreamEvent.ApprovalRaw(data)
            // 心跳/未知事件：丢弃。服务端加新事件类型时旧 APP 不应崩。
            else -> null
        }
    }.getOrNull()
}

/** SSE 流上的一帧 */
sealed interface HarnessStreamEvent {
    /** 一条会话事件（正文/工具/审批） */
    data class Event(val event: HarnessEvent) : HarnessStreamEvent

    /**
     * 历史回放结束，head 是当前最大 seq。
     *
     * 渲染策略：收到它之前的事件是历史（可直接展示全部），
     * 之后的是实时流（chunk 要按 seq 去重）。
     */
    data class Ready(val head: Long) : HarnessStreamEvent

    /** 状态变化（原始 JSON，含 state 字段） */
    data class Status(val raw: String) : HarnessStreamEvent

    /** 审批请求（原始 JSON） */
    data class ApprovalRaw(val raw: String) : HarnessStreamEvent

    /** 流正常结束（服务端主动关闭） */
    data object Closed : HarnessStreamEvent

    /** 连接失败或流中断。httpCode=401 时调用方应先刷新 token 再重连。 */
    data class Failed(val message: String?, val httpCode: Int?) : HarnessStreamEvent
}
