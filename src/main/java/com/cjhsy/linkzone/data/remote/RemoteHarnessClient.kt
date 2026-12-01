package com.cjhsy.linkzone.data.remote

import com.cjhsy.linkzone.ai.util.EventSource
import com.cjhsy.linkzone.ai.util.EventSourceListener
import com.cjhsy.linkzone.ai.util.EventSources
import com.cjhsy.linkzone.core.host.RemoteServerConfig
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.callbackFlow
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import java.io.IOException

/**
 * 远程 harness 客户端：调**别人的**服务器，用**管理端**接口。
 *
 * # 与 [HarnessStreamClient] 的区别
 *
 * | | 我的账号通道 | 远程通道 |
 * |---|---|---|
 * | baseUrl | 编译期常量 BASE_URL | 用户配置，每台不同 |
 * | 路径前缀 | `/api/v1/user/...` | `/api/v1/admin/...` |
 * | 凭证 | 用户 token（TokenHolder） | 该服务器的 admin token |
 * | 会话隔离 | 服务端拼 userID | 客户端带 serverId |
 *
 * 不能复用同一个 Retrofit 实例：baseUrl 与鉴权头都不同，而 Retrofit 的
 * baseUrl 是构造期固定的。所以这里直接用 OkHttp。
 *
 * # 响应形状的差异（实测）
 *
 * ```
 * GET /api/v1/user/agents/harness  → {"data":{"agents":[...]}}
 * GET /api/v1/admin/agents          → {"data":{"items":[...]}}
 * ```
 *
 * 一个是给 APP 的瘦 DTO，一个是管理端的完整配置。这里用 JSON 手工取字段
 * 而不是定义两套 @Serializable：字段名稳定但数量多，且我们只用 4 个。
 *
 * # 为什么 token 不放进 URL
 *
 * 后端 `extractToken` 只对 **WebSocket** 允许 query token（注释写明是
 * access log / Referer 泄漏的顾虑）。这里是普通 SSE，必须走 Authorization 头。
 */
class RemoteHarnessClient(
    private val client: OkHttpClient,
    private val json: Json,
) {
    private val factory = EventSources.createFactory(client)

    /**
     * token 由调用方注入（避免把 SecretStore 依赖带进网络层）。
     *
     * 每次请求都读一次而不是构造时缓存：用户可能在设置页改了 token，
     * 而客户端是单例。
     */
    var tokenProvider: (serverId: String) -> String? = { null }

    private fun url(server: RemoteServerConfig, path: String): String =
        server.normalizedBaseUrl + "api/v1/admin/" + path.trimStart('/')

    // ---------- 查询 ----------

    /**
     * 拉该服务器的可用智能体清单。
     *
     * @throws IOException 网络失败或服务端 code != 0
     */
    suspend fun listAgents(server: RemoteServerConfig, token: String): List<HarnessAgent> {
        val body = get(server, token, "agents")
        val root = json.parseToJsonElement(body).jsonObject
        val code = root["code"]?.jsonPrimitive?.intOrNull ?: return emptyList()
        if (code != 0) {
            throw IOException(root["message"]?.jsonPrimitive?.contentOrNull ?: "code=$code")
        }
        val items = root["data"]?.jsonObject?.get("items")?.jsonArray ?: return emptyList()
        return items.mapNotNull { el ->
            val o = el.jsonObject
            HarnessAgent(
                id = o.str("id"),
                name = o.str("name"),
                persona = o.str("persona"),
                speechStyle = o.str("speech_style"),
                model = o.str("model"),
                level = o["level"]?.jsonPrimitive?.intOrNull ?: 0,
                isPublic = o["is_public"]?.jsonPrimitive?.contentOrNull == "true",
                ownerId = o.str("owner_id"),
            )
        }
    }

    /**
     * 探测连通性。
     *
     * 用 `/agents` 而不是 `/health`：后者通常不需要鉴权，
     * 测不出 token 是否有效——而「能连上但 token 错了」正是最常见的配置错误。
     */
    suspend fun probe(server: RemoteServerConfig, token: String): Result<Unit> =
        runCatching { listAgents(server, token) }.map { }

    // ---------- 会话通道 ----------

    /** 打开该服务器上某个会话的事件流 */
    fun events(
        server: RemoteServerConfig,
        agentId: String,
        conv: String,
        from: Long = 0L,
    ): Flow<HarnessStreamEvent> = callbackFlow {
        val token = tokenProvider(server.id)
        if (token.isNullOrEmpty()) {
            trySend(HarnessStreamEvent.Failed("未配置该服务器的管理端 Token", null))
            close()
            return@callbackFlow
        }
        val path = "agents/${enc(agentId)}/sessions/${enc(conv)}/events?from=$from"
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
                val msg = if (response != null) "HTTP ${response.code}" else (t?.message ?: "连接失败")
                trySend(HarnessStreamEvent.Failed(msg, response?.code))
                close()
            }

            override fun onClosed(eventSource: EventSource) {
                trySend(HarnessStreamEvent.Closed)
                close()
            }
        }
        val req = Request.Builder()
            .url(url(server, path))
            .header("Authorization", "Bearer $token")
            .header("Accept", "text/event-stream")
            .build()
        val source = factory.newEventSource(req, listener)
        awaitClose { runCatching { source.cancel() } }
    }

    /** 提交一轮输入。返回 accepted 回执，正文走 SSE */
    suspend fun prompt(
        server: RemoteServerConfig,
        agentId: String,
        conv: String,
        text: String,
        images: List<String> = emptyList(),
    ) {
        val token = tokenFor(server)
        val payload = json.encodeToString(
            HarnessPromptRequest.serializer(),
            HarnessPromptRequest(text = text, images = images),
        )
        post(
            server, token,
            "agents/${enc(agentId)}/sessions/${enc(conv)}/prompts",
            payload,
        )
    }

    /** 回答一次工具审批 */
    suspend fun approve(
        server: RemoteServerConfig,
        agentId: String,
        conv: String,
        approvalId: String,
        outcome: String,
        scope: String = "once",
    ) {
        val token = tokenFor(server)
        val payload = json.encodeToString(
            HarnessApprovalRequest.serializer(),
            HarnessApprovalRequest(outcome = outcome, scope = scope),
        )
        post(
            server, token,
            "agents/${enc(agentId)}/sessions/${enc(conv)}/approvals/${enc(approvalId)}",
            payload,
        )
    }

    // ---------- HTTP 基元 ----------

    private fun tokenFor(server: RemoteServerConfig): String =
        tokenProvider(server.id)?.takeIf { it.isNotBlank() }
            ?: throw IOException("未配置该服务器的管理端 Token")

    private fun get(server: RemoteServerConfig, token: String, path: String): String {
        val req = Request.Builder()
            .url(url(server, path))
            .header("Authorization", "Bearer $token")
            .get()
            .build()
        client.newCall(req).execute().use { resp ->
            val body = resp.body?.string().orEmpty()
            if (!resp.isSuccessful) {
                // 带上服务端 message：远程配置错误时它是最直接的线索
                val msg = runCatching {
                    json.parseToJsonElement(body).jsonObject["message"]?.jsonPrimitive?.contentOrNull
                }.getOrNull()
                throw IOException("HTTP ${resp.code}${if (msg != null) ": $msg" else ""}")
            }
            return body
        }
    }

    private fun post(server: RemoteServerConfig, token: String, path: String, payload: String) {
        val req = Request.Builder()
            .url(url(server, path))
            .header("Authorization", "Bearer $token")
            .post(payload.toRequestBody("application/json".toMediaType()))
            .build()
        client.newCall(req).execute().use { resp ->
            val body = resp.body?.string().orEmpty()
            if (!resp.isSuccessful) throw IOException("HTTP ${resp.code}")
            val code = runCatching {
                json.parseToJsonElement(body).jsonObject["code"]?.jsonPrimitive?.intOrNull
            }.getOrNull()
            if (code != null && code != 0) {
                val msg = runCatching {
                    json.parseToJsonElement(body).jsonObject["message"]?.jsonPrimitive?.contentOrNull
                }.getOrNull()
                throw IOException(msg ?: "code=$code")
            }
        }
    }

    private fun enc(s: String): String = java.net.URLEncoder.encode(s, "UTF-8")

    /** 从 JSON 对象取字符串字段（缺失/非字符串时返回空串） */
    private fun JsonObject.str(key: String): String =
        this[key]?.let { runCatching { it.jsonPrimitive.contentOrNull }.getOrNull() }.orEmpty()

    private fun parse(type: String?, data: String): HarnessStreamEvent? = runCatching {
        when (type) {
            "session.event" -> HarnessStreamEvent.Event(
                json.decodeFromString(HarnessEvent.serializer(), data)
            )
            "session.ready" -> HarnessStreamEvent.Ready(
                json.parseToJsonElement(data).jsonObject["head"]
                    ?.jsonPrimitive?.contentOrNull?.toLongOrNull() ?: 0L
            )
            "session.status" -> HarnessStreamEvent.Status(data)
            "session.error" -> HarnessStreamEvent.Failed(
                json.parseToJsonElement(data).jsonObject["error"]
                    ?.jsonPrimitive?.contentOrNull ?: data,
                null,
            )
            "approval.request" -> HarnessStreamEvent.ApprovalRaw(data)
            else -> null
        }
    }.getOrNull()
}
