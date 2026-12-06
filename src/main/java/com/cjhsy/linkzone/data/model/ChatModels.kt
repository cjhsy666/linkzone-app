package com.cjhsy.linkzone.data.model

import androidx.compose.runtime.Immutable
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put

/**
 * 会话 / 消息数据模型 —— 客户端与 **LinkZone 适配器（框架）** 交互所用。
 *
 * 与智能体无关：消息经适配器进入框架，框架内部可能由智能体或插件响应，也可能不响应。
 * 会话由 bot_id 区分（conv-{ownerId}-{botId}），智能体页面配置见 [AgentModels]。
 */

// ========== 会话 GET/POST /api/v1/linkzone/chat/convs ==========
// 后端 GET /convs 的 data 直接返回会话数组（非分页对象）

@Serializable
data class ConvItem(
    val id: String = "",
    val name: String = "",
    val type: String = "",
    val unread: Int = 0,
    val pinned: Boolean = false,
    val target_id: String = "",
    val last_msg: String = "",
    @SerialName("last_time") val lastTime: Long = 0L,
    @SerialName("last_msg_id") val lastMsgId: String = "",
    @SerialName("updated_at") val updatedAt: Long = 0L
)

@Serializable
data class CreateConvRequest(
    /** 客户端生成，规则 conv-{ownerId}-{targetId}（与服务端自动建会话一致，保证幂等） */
    val id: String,
    @SerialName("target_id") val targetId: String,
    val name: String? = null,
    val type: String = "private"
)

@Serializable
data class UpdateConvRequest(
    val name: String? = null,
    val pinned: Boolean? = null
)

// ========== 消息 GET /api/v1/linkzone/chat/msgs/:convId ==========
@Serializable
data class MessagesResponse(
    val items: List<MessageItem> = emptyList(),
    @SerialName("has_more") val hasMore: Boolean = false
)

/** 消息段（框架 pkg/message 标准结构）。@Immutable：段创建后不再原地修改，供 Compose 跳过未变气泡重组 */
@Immutable
@Serializable
data class MessageSegment(
    val type: String = "",
    val data: Map<String, JsonElement> = emptyMap()
) {
    /** 按优先级取首个非空字符串字段 */
    fun get(vararg keys: String): String {
        for (k in keys) {
            val v = data[k]?.jsonPrimitive?.contentOrNull?.trim()
            if (!v.isNullOrBlank()) return v
        }
        return ""
    }

    /** 读取整型字段 */
    fun getInt(vararg keys: String): Long {
        for (k in keys) {
            val v = data[k]?.jsonPrimitive?.contentOrNull
            v?.toLongOrNull()?.let { return it }
        }
        return 0L
    }

    /** 读取浮点字段（location 经纬度等） */
    fun getFloat(vararg keys: String): Double {
        for (k in keys) {
            val v = runCatching { data[k]?.jsonPrimitive?.contentOrNull }.getOrNull()
            v?.toDoubleOrNull()?.let { return it }
        }
        return 0.0
    }

    /** 读取布尔字段（poll multi/anonymous） */
    fun getBool(vararg keys: String): Boolean {
        for (k in keys) {
            val v = runCatching { data[k]?.jsonPrimitive?.booleanOrNull }.getOrNull()
            if (v != null) return v
        }
        return false
    }

    /** 读取字符串数组（poll options） */
    fun getStringList(key: String): List<String> =
        runCatching {
            data[key]?.jsonArray?.mapNotNull { it.jsonPrimitive.contentOrNull }
        }.getOrNull() ?: emptyList()

    /** 读取嵌套消息段数组（node/forward 的 nodes） */
    fun getSubSegments(key: String = "segments"): List<MessageSegment> {
        val arr = runCatching { data[key]?.jsonArray }.getOrNull() ?: return emptyList()
        return arr.mapNotNull { item ->
            runCatching {
                val o = item.jsonObject
                val t = o["type"]?.jsonPrimitive?.contentOrNull ?: return@runCatching null
                val d = (o["data"] as? JsonObject)?.toMap() ?: emptyMap()
                MessageSegment(type = t, data = d)
            }.getOrNull()
        }
    }

    /** 读取 keyboard 按钮行 */
    fun getButtonRows(): List<List<KeyboardButtonData>> {
        val arr = data["buttons"] as? JsonArray ?: return emptyList()
        return arr.mapNotNull { rowEl ->
            runCatching {
                rowEl.jsonArray.map { bEl ->
                    val b = bEl.jsonObject
                    KeyboardButtonData(
                        label = b["label"]?.jsonPrimitive?.contentOrNull ?: "",
                        data = b["data"]?.jsonPrimitive?.contentOrNull ?: "",
                        url = b["url"]?.jsonPrimitive?.contentOrNull ?: ""
                    )
                }
            }.getOrNull()
        }.filter { it.isNotEmpty() }
    }

    /** 是否有可用的 URL（兼容 url / file 字段） */
    val mediaUrl: String get() = get("url", "file")

    /** 是否为媒体类段（图片/视频/语音/文件等） */
    val isMedia: Boolean get() = type in setOf(
        "image", "flash", "video", "animation", "voice", "audio", "file"
    )

    /** 展示文本（对齐后端 pkg/message 的 Display/ToText 语义） */
    val display: String
        get() = when (type) {
            "text" -> get("text")
            "markdown" -> get("content").ifBlank { "[Markdown]" }
            "mention" -> {
                val name = get("name")
                val id = get("user_id")
                val lzid = get("linkzone_id")
                val platform = get("platform")
                when {
                    name.isNotBlank() && platform.isNotBlank() -> "@$name($platform)"
                    name.isNotBlank() -> "@$name"
                    id.isNotBlank() -> "@($id)"
                    lzid.isNotBlank() -> "@($lzid)"
                    else -> "@"
                }
            }
            "mention_all" -> "@全体成员"
            "face" -> {
                val name = get("name")
                val id = get("id")
                if (name.isNotBlank()) "[$name]" else if (id.isNotBlank()) "[表情:$id]" else "[表情]"
            }
            "image" -> "[图片]"
            "flash" -> "[闪照]"
            /*
             * 交付文件：摘要里显示第一个文件名。
             *
             * 不写 "[文件]" 是因为对话列表的摘要就是用户找会话的线索——
             * "report.md 等 3 个"比 "[文件]" 有用得多。
             */
            "present" -> run {
                val n = runCatching { data["files"]?.jsonArray?.size }.getOrNull() ?: 0
                val first = runCatching {
                    data["files"]?.jsonArray?.firstOrNull()
                        ?.jsonObject?.get("path")?.jsonPrimitive?.contentOrNull
                        ?.substringAfterLast('/')
                }.getOrNull()
                when {
                    first.isNullOrBlank() -> "[文件]"
                    n > 1 -> "[$first 等 $n 个]"
                    else -> "[$first]"
                }
            }
            "voice" -> "[语音]"
            "audio" -> {
                val title = get("title")
                if (title.isNotBlank()) "[音频:$title]" else "[音频]"
            }
            "video", "animation" -> {
                val dur = getInt("duration")
                if (dur > 0) "[视频:${dur}秒]" else "[视频]"
            }
            "file" -> {
                val name = get("name", "title")
                if (name.isNotBlank()) "[文件:$name]" else "[文件]"
            }
            "reply" -> {
                val sender = get("sender_name", "nickname", "displayname")
                val content = get("text", "content").ifBlank { "..." }.let {
                    if (it.length > 50) it.take(50) + "..." else it
                }
                if (sender.isNotBlank()) "[回复 $sender: $content]" else "[回复: $content]"
            }
            "link" -> {
                val title = get("title")
                val url = get("url")
                when {
                    title.isNotBlank() && url.isNotBlank() -> "$title $url"
                    title.isNotBlank() -> title
                    url.isNotBlank() -> url
                    else -> "[链接]"
                }
            }
            "location" -> {
                val title = get("title").ifBlank { "位置" }
                val addr = get("address")
                if (addr.isNotBlank()) "[$title:$addr]" else "[$title]"
            }
            "contact" -> {
                val name = get("name")
                val uid = get("user_id")
                when {
                    name.isNotBlank() -> "[推荐联系人:$name]"
                    uid.isNotBlank() -> "[推荐联系人:$uid]"
                    else -> "[推荐联系人]"
                }
            }
            "keyboard" -> "[按钮]"
            "forward" -> {
                val id = get("id")
                if (id.isNotBlank()) "[合并转发:$id]" else "[合并转发]"
            }
            "node" -> "[聊天记录]"
            "music" -> {
                val title = get("title")
                val artist = get("artist")
                when {
                    title.isNotBlank() && artist.isNotBlank() -> "[音乐:$title - $artist]"
                    title.isNotBlank() -> "[音乐:$title]"
                    else -> "[音乐]"
                }
            }
            "card" -> "[卡片消息]"
            "rich" -> "[富文本]"
            "sticker" -> {
                val summary = get("summary", "name")
                if (summary.isNotBlank()) "[表情:$summary]" else "[商城表情]"
            }
            "poke" -> "[戳一戳]"
            "dice" -> get("emoji").ifBlank { "[掷骰子]" }
            "rps" -> get("emoji").ifBlank { "[猜拳]" }
            "poll" -> {
                val title = get("title")
                if (title.isNotBlank()) "[投票:$title]" else "[投票]"
            }
            // 思考过程段：仅本地智能体消息内嵌展示，不参与展示文本摘要
            "thinking" -> ""
            // 工具调用段：会话列表等纯文本场景只留一行摘要
            "tool" -> {
                val name = get("name")
                if (name.isNotBlank()) "[工具:$name]" else "[工具调用]"
            }
            // 版本链元数据段（sys.ver）与分支约束段（sys.br）：不参与展示文本摘要
            "sys.ver" -> ""
            "sys.br" -> ""
            // 用户中断生成标记：仅驱动「继续生成」按钮，不参与展示文本摘要
            "sys.stop" -> ""
            "sys.abort" -> "[已终止]"
            // 执行摘要（步数/用时）：由气泡操作行渲染，不进文本摘要
            "sys.turn" -> ""
            "sys.listen_stop" -> "[已停止]"
            "sys.emotion" -> {
                val emoji = get("emoji")
                if (emoji.isNotBlank()) emoji else "[情绪]"
            }
            else -> {
                // 兜底：按优先级取第一个非空字段，否则显示类型占位
                listOf("text", "content", "title", "description", "summary", "name", "label", "url")
                    .firstNotNullOfOrNull { k -> get(k).takeIf { it.isNotBlank() } }
                    ?: "[$type]"
            }
        }
}

/** 消息段列表转纯文本（用于会话列表 last_msg、通知等纯文本场景） */
fun List<MessageSegment>?.displayText(): String {
    if (this == null) return ""
    return joinToString("") { it.display }
}

@Immutable
@Serializable
data class MessageItem(
    val id: String = "",
    @SerialName("conv_id") val convId: String = "",
    @SerialName("sender_id") val senderId: String = "",
    @SerialName("sender_name") val senderName: String = "",
    val segments: List<MessageSegment>? = null,
    val content: String = "",
    @SerialName("is_self") val isSelf: Boolean = false,
    val recalled: Boolean = false,
    val timestamp: Long = 0L,
    /**
     * 会话内插入序（仅本地会话有值；云端消息恒为 0）。
     *
     * 排序仍以 [timestamp] 为主（版本消息按锚点时间聚集），seq 只做同毫秒
     * 消息的 tie-breaker——见 [com.cjhsy.linkzone.data.db.LocalMessageEntity.seq]。
     */
    val seq: Long = 0L,
    /** 媒体正在后台上传（本地临时 URL 展示中），UI 显示上传遮罩 */
    val uploading: Boolean = false,
    /** 媒体上传/发送失败，UI 显示失败标记，可删除后重发 */
    val uploadFailed: Boolean = false
) {
    /** 展示文本：优先 segments 提取，回退 content */
    val displayText: String get() = segments.displayText().ifBlank { content }

    /** 是否有富媒体/结构化内容（需要专用渲染而非纯文本气泡） */
    val hasRichContent: Boolean
        get() = segments?.any {
            it.type !in setOf(
                "text", "markdown", "mention", "mention_all", "reply",
                "sys.abort", "sys.listen_stop", "thinking",
                // 内部标记与提示段：不是「富内容」，不该触发气泡包裹
                "sys.pending", "sys.compact", "sys.turn", "sys.stop",
            )
        } == true
}

// ========== 上传响应 ==========
@Serializable
data class UploadResponse(
    val url: String = "",
    val name: String = "",
    val size: Long = 0L,
    @SerialName("seg_type") val segType: String = ""
)

// ========== keyboard 按钮 ==========
@Serializable
data class KeyboardButtonData(
    val label: String = "",
    val data: String = "",
    val url: String = ""
)

/** 联网搜索来源（模型返回的 url_citation 注解，落库为 sources 段） */
@Immutable
@Serializable
data class ChatSource(
    val title: String = "",
    val url: String = ""
)

/** 读取 sources 段中的来源列表（非 sources 段返回空） */
fun MessageSegment.sourceItems(): List<ChatSource> {
    if (type != "sources") return emptyList()
    return runCatching {
        data["items"]?.jsonArray?.mapNotNull { el ->
            val obj = el.jsonObject
            val url = obj["url"]?.jsonPrimitive?.contentOrNull ?: return@mapNotNull null
            ChatSource(
                title = obj["title"]?.jsonPrimitive?.contentOrNull.orEmpty(),
                url = url
            )
        }
    }.getOrNull().orEmpty()
}

/**
 * 消息段构造工厂 —— 与后端 pkg/message 构造器一一对应（字段名/语义一致）。
 * 供发送面板构造用户消息使用。
 */
object Segments {

    fun text(value: String): MessageSegment = seg("text", "text" to value)

    fun markdown(content: String): MessageSegment = seg("markdown", "content" to content)

    /**
     * 思考过程段（仅本地智能体会话持久化，云端协议不产生该类型）。
     * @param durationMs 思考耗时（毫秒），0 表示未记录，UI 回退为「思考过程」
     */
    fun thinking(content: String, durationMs: Long = 0L): MessageSegment =
        seg("thinking", "text" to content, "ms" to durationMs)

    /** 联网搜索来源段：AI 回复下方的来源摘要，点击展开来源列表 */
    fun sources(items: List<ChatSource>): MessageSegment {
        val arr = JsonArray(
            items.filter { it.url.isNotBlank() }.map { src ->
                buildJsonObject {
                    if (src.title.isNotBlank()) put("title", JsonPrimitive(src.title))
                    put("url", JsonPrimitive(src.url))
                }
            }
        )
        return seg("sources", "items" to arr)
    }

    /**
     * 工具调用段（仅本地智能体会话持久化）：记录一次已执行的工具调用。
     * ok=false 时字段被 seg() 省略（读取侧 getBool 默认 false，语义一致）。
     *
     * @param status 流式期间的状态（`streaming` / `running`）；已落库的终态为 null。
     *   只在生成中的临时气泡里带，收尾落库时不写——终态用 [ok] 表达就够了，
     *   多存一个字段会让「成功但 status 残留 running」这类不一致有机会发生。
     */
    fun tool(
        callId: String,
        name: String,
        input: String,
        output: String,
        ok: Boolean = true,
        status: String? = null,
        /**
         * 该工具执行耗时（毫秒）；0 = 未记录（云端会话 / 旧数据 / 没跑过）。
         *
         * # 为什么给工具记耗时
         *
         * 轨迹面板按真实时间铺时间轴：模型段和工具段各占多久，一眼能看出
         * 「这次慢在模型还是慢在工具」。没有这个数字，工具段只能画成零宽，
         * 整条时间轴全被模型占着 —— 那正是旧会话详情页看不出的结论。
         *
         * 只对**真正执行过**的调用有意义：被拒绝/被中断的没跑过，写 0
         * 而不是猜一个数。（seg() 对 0L 会省略该字段。）
         */
        durationMs: Long = 0L,
    ) = seg(
        "tool",
        "call_id" to callId,
        "name" to name,
        "input" to input,
        "output" to output,
        "ok" to ok,
        "status" to status,
        "ms" to durationMs,
    )

    /**
     * 本轮执行摘要（仅本地智能体会话持久化）：步数与用时。
     *
     * 为什么值得单独存一段：dsh-go 在每轮结束都显示「用时 · 步数」。
     * 我们之前完全没有——用户看到的只是「突然停了」，要判断这一轮
     * 是正常答完还是撞了步数上限，只能去翻服务端日志数 [route] 行。
     *
     * @param steps 工具循环轮次（模型调用次数）
     * @param durationMs 本轮总耗时（毫秒）
     * @param spans 逐步明细；空则不写。depth 展开后可看到每一步各花了多久
     */
    fun turnMeta(
        steps: Int,
        durationMs: Long,
        spans: List<com.cjhsy.linkzone.ai.exec.StepSpan> = emptyList(),
    ): MessageSegment {
        val map = linkedMapOf<String, JsonElement>()
        if (steps != 0) map["steps"] = JsonPrimitive(steps)
        if (durationMs != 0L) map["ms"] = JsonPrimitive(durationMs)
        if (spans.isNotEmpty()) {
            map["spans"] = JsonArray(
                spans.map { s ->
                    buildJsonObject {
                        put("step", JsonPrimitive(s.step))
                        put("ms", JsonPrimitive(s.durationMs))
                        if (s.promptTokens != 0L) put("pt", JsonPrimitive(s.promptTokens))
                        if (s.completionTokens != 0L) put("ct", JsonPrimitive(s.completionTokens))
                        if (s.toolCalls != 0) put("tools", JsonPrimitive(s.toolCalls))
                        // 工具段耗时：历史轨迹靠它把「工具」从整步里拆出来
                        if (s.toolMs != 0L) put("toolms", JsonPrimitive(s.toolMs))
                        if (s.ttftMs != 0L) put("ttft", JsonPrimitive(s.ttftMs))
                    }
                }
            )
        }
        return MessageSegment("sys.turn", map)
    }

    /**
     * 上下文压缩提示段：渲染为「已压缩 N 条早期消息」。
     *
     * 之前压缩是完全静默的：用户只会在「AI 忘了前面说的事」时才发现，
     * 而那时已经是结果，不是原因。这一段让「压缩发生过、压了多少、
     * 摘要是什么」都能在气泡上看到。
     *
     * @param count 被折叠进摘要的消息条数
     * @param summary 摘要正文（可展开）；空表示降级为纯截断
     */
    fun compact(count: Int, summary: String = ""): MessageSegment =
        seg("sys.compact", "count" to count, "summary" to summary)

    /**
     * 中止原因段：渲染为「已终止：<reason>」。
     *
     * 与 [turnMeta] 分工：turnMeta 记录「跑了多久几步」（每轮都有），
     * 这个只在**非正常结束**时出现（步数超限等）。
     * 两者语义不同，不能合并——否则正常答完的消息也会挂一个「已终止」。
     */
    fun abort(reason: String) = seg("sys.abort", "reason" to reason)

    /**
     * 交付文件段（`present` 工具的产物）：在回答下方渲染成可点击的文件卡。
     *
     * # 为什么单独成段而不是复用 image/link
     *
     * 它表达的是「这是我给你的东西」，和「一张图」「一个链接」都不同：
     *
     *   · 不过滤：会一直留在回答里，不像工具行那样收进折叠区
     *   · 可点：点了要在工作区里打开那个文件
     *   · 带说明：每个文件可以有一句话解释它是什么
     *
     * # 为什么从工具段派生而不是让工具自己产出段
     *
     * 工具只能返回 [UIMessagePart]，没法直接造消息段。而 present 的
     * 入参本身就是文件清单，收尾时从工具段的 input 解析出来即可——
     * 不需要额外的传输通道，历史消息重放时也能重建。
     *
     * @param files 路径 → 说明（说明可空）
     */
    fun present(files: List<Pair<String, String>>): MessageSegment? {
        if (files.isEmpty()) return null
        return seg(
            "present",
            "files" to kotlinx.serialization.json.JsonArray(
                files.map { (path, note) ->
                    kotlinx.serialization.json.buildJsonObject {
                        put("path", kotlinx.serialization.json.JsonPrimitive(path))
                        if (note.isNotBlank()) {
                            put("description", kotlinx.serialization.json.JsonPrimitive(note))
                        }
                    }
                }
            ),
        )
    }

    /**
     * 「正在生成」标记段：只存在于占位气泡落库的那一版。
     *
     * # 为什么要在库里留痕
     *
     * 生成过程中没有任何持久状态，进程被杀后「这轮没跑完」这件事彻底消失，
     * 用户下次打开只看到自己的提问、没有回答，也没有任何解释。
     *
     * 占位气泡一落库就打上这个段；正常收尾时最终内容覆盖它。
     * 若进程死在生成中，这一行会留在库里，由
     * [com.cjhsy.linkzone.data.repository.LocalChatStore.settleStalePending]
     * 在下次启动时改写成「已中断」。
     */
    fun pending() = MessageSegment("sys.pending")

    fun mention(userId: String, name: String = "", platform: String = ""): MessageSegment =
        seg("mention", "user_id" to userId, "name" to name, "platform" to platform)
    fun mentionByLinkzoneId(linkzoneId: String, name: String = ""): MessageSegment =
        seg("mention", "linkzone_id" to linkzoneId, "name" to name)

    fun mentionAll(): MessageSegment = MessageSegment("mention_all")

    fun face(id: String, name: String = ""): MessageSegment =
        seg("face", "id" to id, "name" to name)

    fun image(url: String, name: String = "", width: Int = 0, height: Int = 0, size: Long = 0L) =
        seg("image", "url" to url, "name" to name, "width" to width, "height" to height, "size" to size)

    fun flash(url: String, name: String = "", width: Int = 0, height: Int = 0) =
        seg("flash", "url" to url, "name" to name, "width" to width, "height" to height)

    fun voice(url: String, duration: Long = 0L) =
        seg("voice", "url" to url, "duration" to duration)

    fun audio(url: String, title: String = "", artist: String = "", duration: Long = 0L) =
        seg("audio", "url" to url, "title" to title, "artist" to artist, "duration" to duration)

    fun video(url: String, duration: Long = 0L, cover: String = "", width: Int = 0, height: Int = 0) =
        seg("video", "url" to url, "duration" to duration, "cover" to cover, "width" to width, "height" to height)

    fun animation(url: String, duration: Long = 0L, width: Int = 0, height: Int = 0) =
        seg("animation", "url" to url, "duration" to duration, "width" to width, "height" to height)

    fun file(url: String, name: String, size: Long = 0L, localPath: String = "") =
        seg("file", "url" to url, "name" to name, "size" to size, "local_path" to localPath)

    fun reply(messageId: String, senderId: String = "", senderName: String = "", preview: String = "") =
        seg("reply", "message_id" to messageId, "user_id" to senderId,
            "sender_name" to senderName, "text" to preview)

    fun link(url: String, title: String = "", description: String = "", cover: String = "") =
        seg("link", "url" to url, "title" to title, "description" to description, "cover" to cover)

    fun location(lat: Double, lon: Double, title: String = "", address: String = "") =
        seg("location", "latitude" to lat, "longitude" to lon, "title" to title, "address" to address)

    fun contact(userId: String, name: String = "") =
        seg("contact", "user_id" to userId, "name" to name)

    fun music(type: String, jumpUrl: String, audioUrl: String,
              title: String = "", artist: String = "", description: String = "", cover: String = "") =
        seg("music", "type" to type, "url" to jumpUrl, "audio" to audioUrl,
            "title" to title, "artist" to artist, "description" to description, "cover" to cover)

    fun sticker(id: String, summary: String = "", packageId: String = "") =
        seg("sticker", "id" to id, "summary" to summary, "package_id" to packageId)

    fun poke(): MessageSegment = MessageSegment("poke")

    fun dice(emoji: String = "", value: Int = 0) =
        seg("dice", "emoji" to emoji, "value" to value)

    fun rps(emoji: String = "", value: Int = 0) =
        seg("rps", "emoji" to emoji, "value" to value)

    fun poll(title: String, options: List<String>, multi: Boolean = false,
             anonymous: Boolean = false, expiry: Int = 0) =
        seg("poll", "title" to title, "options" to JsonArray(options.map { JsonPrimitive(it) }),
            "multi" to multi, "anonymous" to anonymous, "expiry" to expiry)

    fun forwardById(id: String) = seg("forward", "id" to id)

    fun forwardNodes(nodes: List<MessageSegment>): MessageSegment =
        seg("forward", "segments" to JsonArray(nodes.map { it.toJson() }))

    fun node(userId: String, content: List<MessageSegment>, name: String = ""): MessageSegment =
        seg("node", "user_id" to userId, "name" to name,
            "segments" to JsonArray(content.map { it.toJson() }))

    private fun MessageSegment.toJson(): JsonObject = buildJsonObject {
        put("type", type)
        put("data", JsonObject(data))
    }

    /** 通用构造：跳过 null/空串/0 值/false（对齐后端 Meta 只写非零字段的习惯） */
    private fun seg(type: String, vararg pairs: Pair<String, Any?>): MessageSegment {
        val map = LinkedHashMap<String, JsonElement>()
        pairs.forEach { (k, v) ->
            when (v) {
                null -> Unit
                is String -> if (v.isNotEmpty()) map[k] = JsonPrimitive(v)
                is Int -> if (v != 0) map[k] = JsonPrimitive(v)
                is Long -> if (v != 0L) map[k] = JsonPrimitive(v)
                is Double -> if (v != 0.0) map[k] = JsonPrimitive(v)
                is Boolean -> if (v) map[k] = JsonPrimitive(true)
                is JsonElement -> map[k] = v
                else -> map[k] = JsonPrimitive(v.toString())
            }
        }
        return MessageSegment(type, map)
    }
}
