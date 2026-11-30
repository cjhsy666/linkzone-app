package com.cjhsy.linkzone.core.host

/**
 * 消息在哪里运行 —— 三种宿主。
 *
 * # 为什么需要这个类型
 *
 * 旧的判定方式是字符串前缀：
 *
 * ```
 * convId.startsWith("local-conv-")   // 本地
 * convId.startsWith("harness-")      // 服务端
 * convId == "conv-$myId-linkzone-bot" // 云端
 * ```
 *
 * 这套判断在 5 个文件里写了 42 次，而且**编译器不知道它们互斥**：
 * 新增第四种宿主时不会有任何编译错误，只能靠人记住去改每一处。
 *
 * 更麻烦的是布尔值的歧义：`isLocal = false` 既可能表示「云端」
 * 也可能表示「服务端智能体」，两个完全不同的东西共用一个 false。
 *
 * 参考 dsh-go 的 `HostRef`（`app/lib/state/hosts_state.dart`）：
 * 宿主是一个**值对象**，有 `kind` 和 `id`，可比较、可序列化。
 * 它把「本机」也当作一种 kind 而不是特例，于是
 * `switch (kind)` 能强制穷举。
 *
 * # 与 dsh-go 的差异
 *
 * dsh 的 `local` 只有一个（'local'），因为「本机引擎」是单例。
 * 这里的 [HostKind.Local] 和 [HostKind.Server] 都可能有多个实例
 * （每个智能体一个），所以 [id] 承载 agentId。
 */
enum class HostKind {
    /** LinkZone 云端对话：走 IM 管线，会话固定为单例主会话 */
    Cloud,

    /** 服务端智能体：harness 内核，SSE 直连，每 agent 一个会话空间 */
    Server,

    /** 本地智能体：本机直连 AI 服务商，消息不出设备 */
    Local,
}

/**
 * 一个宿主的标识。
 *
 * [id] 的含义随 [kind] 变化：
 *  - [HostKind.Cloud]  → 固定为 [CLOUD_ID]（云端只有一个主会话）
 *  - [HostKind.Server] → 服务端智能体的 agentId
 *  - [HostKind.Local]  → 本地智能体的 agentId；**从会话 id 无法得知时为 null**
 *
 * 最后一条是数据模型的不对称：本地会话 id 是 `local-conv-{uuid}`，
 * agentId 存在会话的 `target_id`（`bot-local-{agentId}`）里，不在 id 内。
 * 因此 [of] 只能给出 kind，agentId 需要调用方从会话对象补。
 * 用 `null` 而不是空串，就是为了让「未知」与「已知为空」在类型上可分。
 */
data class HostRef(
    val kind: HostKind,
    val id: String? = null,
) {
    val isCloud: Boolean get() = kind == HostKind.Cloud
    val isServer: Boolean get() = kind == HostKind.Server
    val isLocal: Boolean get() = kind == HostKind.Local

    /** 是否需要账号凭证（云端与服务端都要，本机不要） */
    val requiresAccount: Boolean get() = kind != HostKind.Local

    /** 持久化形式。与 dsh-go 一致：`kind:id`，id 为空时省略冒号 */
    fun encode(): String = if (id.isNullOrEmpty()) kind.name else "${kind.name}:$id"

    companion object {
        /** 云端主会话的固定标识 */
        const val CLOUD_ID = "cloud"

        /** LinkZone 云端对话（唯一实例） */
        val Cloud = HostRef(HostKind.Cloud, CLOUD_ID)

        fun server(agentId: String): HostRef = HostRef(HostKind.Server, agentId)

        fun local(agentId: String): HostRef = HostRef(HostKind.Local, agentId)

        /**
         * 从会话 id 推断宿主。无法识别时返回 null（而不是猜一个默认值）。
         *
         * 判定顺序有讲究：`local-conv-` 必须排在 `local-` 之前判，
         * 否则乐观消息前缀 `local-` 会把它吃掉。这里只判 `local-conv-`，
         * 所以没有这个风险，但顺序仍按「最具体优先」排列。
         *
         * 注意：**不做 owner 校验**。云端主会话的完整判定仍需
         * `convId == "conv-$ownerId-$MAIN_BOT_ID"`（见 isMainConvId），
         * 因为「看起来像云端」不等于「是我的云端会话」。
         */
        fun of(convId: String): HostRef? = when {
            convId.isEmpty() -> null
            convId.startsWith(HostPrefixes.LOCAL_CONV) -> HostRef(HostKind.Local, null)
            // 空 agentId（形如 "harness-"）归一化成 null：与 decode 的
            // 「空串即未知」保持一致，否则 encode/decode 往返不等。
            convId.startsWith(HostPrefixes.SERVER_CONV) ->
                HostRef(HostKind.Server, serverAgentIdOf(convId).ifBlank { null })
            convId.startsWith(HostPrefixes.CLOUD_CONV) -> Cloud
            else -> null
        }

        /**
         * 从会话 id + 会话的 target_id 推断宿主（本地会话能拿到 agentId）。
         *
         * [botId] 形如 `bot-local-{agentId}`（本地）或 `bot-harness-{agentId}`（服务端）。
         * 与 [of] 的区别只在本地会话能否补出 agentId。
         */
        fun of(convId: String, botId: String): HostRef? {
            val base = of(convId) ?: return null
            if (base.kind != HostKind.Local || !base.id.isNullOrEmpty()) return base
            val aid = localAgentIdOf(botId)
            return if (aid.isEmpty()) base else base.copy(id = aid)
        }

        /**
         * 服务端会话 id → agentId。
         *
         * # 两种格式
         *
         * 新：`harness-{agentId}:{localConvId}` —— 用 `:` 分隔。
         * 旧：`harness-{agentId}-{localConvId}` —— 用 `-` 分隔。
         *
         * # 为什么必须换分隔符
         *
         * 旧格式按第一个 `-` 切分，而 13 个既有 agent 里有 4 个的 id
         * 本身含 `-`（`linkzone-cs` / `lz-butler` / `plugin-developer` /
         * `smartedu-service`）。于是 `harness-linkzone-cs-<uuid>` 被切成
         * `("linkzone", "cs-<uuid>")` —— agentId 一直是错的。
         *
         * 这个 bug 不会抛异常，只会让会话「打不开」或「打到别的 agent 上」，
         * 所以能长期潜伏。`HostRefTest` 的单测把它抓出来了。
         *
         * `:` 在现有 13 个 agentId 中零冲突，也与 [encode] 的分隔符一致。
         *
         * # 旧格式的兼容
         *
         * 旧会话文件仍然存在，必须能读。这里对不含 `:` 的 id 回退到旧的
         * 首个 `-` 切分——**行为与旧实现完全相同**，不修复历史 id。
         * 修复它需要改写磁盘上的会话文件，那是独立的一次迁移。
         */
        internal fun serverAgentIdOf(convId: String): String {
            val rest = convId.removePrefix(HostPrefixes.SERVER_CONV)
            // 新格式：':' 之后是本地会话 id
            val colon = rest.indexOf(':')
            if (colon > 0) return rest.substring(0, colon)
            // 旧格式：按第一个 '-' 切（保持历史行为，即使 agentId 含 '-' 会被截断）
            val dash = rest.indexOf('-')
            return if (dash <= 0) rest else rest.substring(0, dash)
        }

        /** 本地 bot_id → agentId（`bot-local-{agentId}` 或 `bot-local-{agentId}:{suffix}`） */
        internal fun localAgentIdOf(botId: String): String =
            botId.removePrefix(HostPrefixes.LOCAL_BOT).substringBefore(':')

        /**
         * 反序列化 [encode] 的产物。未知 kind 返回 null 而不是抛异常——
         * 版本回退时旧版本读到新 kind 应当忽略，而不是崩溃。
         */
        fun decode(raw: String?): HostRef? {
            if (raw.isNullOrBlank()) return null
            val i = raw.indexOf(':')
            val kindName = if (i < 0) raw else raw.substring(0, i)
            val kind = HostKind.entries.firstOrNull { it.name == kindName } ?: return null
            val id = if (i < 0) null else raw.substring(i + 1).ifBlank { null }
            if (kind == HostKind.Cloud) return Cloud
            return HostRef(kind, id)
        }
    }
}

/**
 * 会话与 bot 的 id 前缀 —— 全项目唯一来源。
 *
 * 这些字符串原本分散在各个 Store 的 companion 里。集中到这里之后，
 * 「改一个前缀」不需要再 grep 全项目；而 [HostRef.of] 与各 Store 的
 * 常量如果有偏差，会由 HostRefTest 直接抓出来。
 */
object HostPrefixes {
    /** 本地智能体会话：`local-conv-{uuid}` */
    const val LOCAL_CONV = "local-conv-"

    /** 本地智能体 bot：`bot-local-{agentId}` */
    const val LOCAL_BOT = "bot-local-"

    /** 服务端智能体会话：`harness-{agentId}-{uuid}` */
    const val SERVER_CONV = "harness-"

    /** 服务端智能体 bot：`bot-harness-{agentId}` */
    const val SERVER_BOT = "bot-harness-"

    /** 云端会话：`conv-{ownerId}-{botId}` */
    const val CLOUD_CONV = "conv-"
}
