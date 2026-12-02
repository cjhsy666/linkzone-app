package com.cjhsy.linkzone.core.host

/**
 * 消息在哪里运行 —— 三种宿主。
 *
 * # 三种，对应三个「东西归谁管」
 *
 * ```
 * Local    本机        智能体配置与你自己的 API Key 都在手机上，消息不出设备
 * Account  我的账号    你的服务器 + 你的用户 token
 *                      ├─ 云端对话（IM 管线，固定单例主会话）
 *                      └─ 服务端智能体（harness，每个 agent 一个会话空间）
 * Remote   远程        别人的服务器 + 管理员 token（管理端 harness）
 * ```
 *
 * # 为什么 Account 要合并「云端」与「服务端智能体」
 *
 * 它们在用户心智里是同一件事：**我的账号、我的服务器、我的 token**。
 * 差别只是「走 IM 管线」还是「直连 harness 内核」，那是实现细节，
 * 不该让用户在两处地方分别登录、分别配置。
 *
 * 这与 dsh-go 的 `HostKind { local, ssh, relay }` 是同一个思路：
 * kind 表达「在谁的机器上跑」，而不是「用哪条协议」。
 *
 * # 与 dsh-go 的差异
 *
 * dsh 的 `local` 只有一个（'local'），因为「本机引擎」是单例。
 * 这里的 [HostKind.Local] 与 [HostKind.Account] 都可能有多个实例
 * （每个智能体一个），所以 [HostRef.id] 承载 agentId。
 *
 * dsh 的 `ssh`/`relay` 各自代表一台机器，会话 id 单独存在服务端。
 * 这里多一个 [serverId]：远程可能不止一台（家里的、公司的），
 * 而 `(Remote, agentId)` 在两台服务器上有同名 agent 时会撞。
 */
enum class HostKind {
    /** 本机智能体：直连 AI 服务商，消息不出设备 */
    Local,

    /** 我的账号：LinkZone 云端对话 + 服务端智能体（user token） */
    Account,

    /** 远程 harness：他人的服务器，管理端 API（admin token） */
    Remote,
}

/**
 * 一个宿主的标识。
 *
 * 三个维度合起来才唯一：
 *  - [kind]     在谁的机器上跑
 *  - [serverId] 哪一台远程服务器（仅 [HostKind.Remote] 使用）
 *  - [id]       哪个智能体；[HostKind.Account] 下另有特殊值 [CLOUD_ID]
 *
 * ## id 的含义随 kind 变化
 *
 * | kind      | id                                    | serverId |
 * |-----------|---------------------------------------|----------|
 * | Local     | 本地 agentId；未知时为 null             | 忽略      |
 * | Account   | `cloud`（云端主会话）或 agentId         | 忽略      |
 * | Remote    | 远程 agentId                           | 必填      |
 *
 * `null` 而不是空串，是为了让「未知」与「已知为空」在类型上可分：
 * 本地会话 id 是 `local-conv-{uuid}`，agentId 在 `target_id` 里而不在 id 内，
 * 所以 [of] 只能给出 kind，agentId 要调用方从会话对象补。
 */
data class HostRef(
    val kind: HostKind,
    val id: String? = null,
    /** 仅 [HostKind.Remote]：哪一台远程服务器。其他 kind 恒为 null */
    val serverId: String? = null,
) {
    val isLocal: Boolean get() = kind == HostKind.Local

    /**
     * 是不是「整条通道」而不是某个智能体。
     *
     * `activeHost` 用这个形式：`Local` / `Account` / `Remote:srv-x`。
     * 具体会话的宿主永远是带 agentId 的完整形态（见 [of]）。
     *
     * # 为什么要有两种粒度
     *
     * 用户心智里只有三个地方（本机 / 我的账号 / 远程），但**会话必须归属到
     * 具体智能体**才能分组。于是：
     *   - 抽屉列表按 [HostKind] + [serverId] 过滤 → 一次看到该通道下所有智能体的会话
     *   - 会话自己仍带着 agentId，用于分组标题
     *
     * 早期版本把两者混成一种（activeHost 也带 agentId），结果是
     * 「切到某个智能体 → 列表只有它 → 按智能体分组恒为 1 组」，
     * 分组功能因此被我误判为「没有信息量」而删掉。
     */
    val isChannel: Boolean
        get() = id == null

    /** 抹掉 agentId，得到该会话所属的通道 */
    fun channel(): HostRef = copy(id = null)

    /**
     * 这条会话是否属于通道 [channel]。
     *
     * 通道的 id 为 null 表示「该通道下全部智能体」；非 null 时退化为精确匹配。
     */
    fun belongsTo(channel: HostRef?): Boolean {
        if (channel == null) return false
        if (kind != channel.kind) return false
        if (serverId != channel.serverId) return false
        return channel.id == null || channel.id == id
    }

    /** 云端主会话（LinkZone 对话，唯一实例） */
    val isCloud: Boolean get() = kind == HostKind.Account && id == CLOUD_ID

    /**
     * 任一 harness 会话（我的服务端智能体 / 远程 harness）。
     *
     * 两者在 UI 上行为一致：走 SSE、不依赖 WS 连接、显示智能体名而非云端标题。
     * 需要区分数据来源时再看 [kind]。
     */
    val isServer: Boolean
        get() = kind == HostKind.Remote || (kind == HostKind.Account && id != CLOUD_ID)

    /**
     * 是否需要**本站账号**凭证。
     *
     * 本机不需要；Account 需要 user token；**Remote 不需要**——它用的是
     * 那台服务器自己的 admin token，与你的 LinkZone 账号无关。
     *
     * 这个区分影响三处：
     *   · 未登录时能否切到该通道（远程可以，账号不行）
     *   · 是否要建 WS 连接（远程走 admin REST/SSE，不碰本站 WS）
     *   · 选择器里未登录时的文案（远程不该显示「登录后可用」）
     */
    val requiresAccount: Boolean get() = kind == HostKind.Account

    /** 是否需要那台服务器的管理端 Token（只有 Remote） */
    val requiresServerToken: Boolean get() = kind == HostKind.Remote

    /**
     * 持久化形式：`Kind:serverId:id`，空段省略。
     *
     * 用 `:` 而不是 JSON：这个值只在本机 SharedPreferences 里读写，
     * 不需要跨语言解析，紧凑格式更好排查（直接 cat 就能看懂）。
     */
    fun encode(): String {
        val parts = listOfNotNull(
            kind.name,
            serverId?.takeIf { it.isNotEmpty() },
            id?.takeIf { it.isNotEmpty() },
        )
        return parts.joinToString(":")
    }

    companion object {
        /** 云端主会话的固定标识 */
        const val CLOUD_ID = "cloud"

        /** LinkZone 云端对话（唯一实例） */
        val Cloud = HostRef(HostKind.Account, CLOUD_ID)

        fun account(agentId: String): HostRef = HostRef(HostKind.Account, agentId)

        fun local(agentId: String): HostRef = HostRef(HostKind.Local, agentId)

        fun remote(serverId: String, agentId: String): HostRef =
            HostRef(HostKind.Remote, agentId, serverId)

        // ---------- 通道形态（activeHost 用） ----------

        /** 本机通道：所有本地智能体 */
        val LocalChannel = HostRef(HostKind.Local)

        /** 我的账号通道：云端对话 + 全部服务端智能体 */
        val AccountChannel = HostRef(HostKind.Account)

        /** 某台远程服务器的通道 */
        fun remoteChannel(serverId: String): HostRef =
            HostRef(HostKind.Remote, null, serverId)

        /**
         * 从会话 id 推断宿主。无法识别时返回 null（而不是猜一个默认值）。
         *
         * 判定顺序按「最具体优先」：`local-conv-` 必须排在 `local-` 之前，
         * 否则乐观消息前缀 `local-` 会把它吃掉。这里只判 `local-conv-`，
         * 所以没有这个风险，但顺序仍显式写清。
         *
         * 注意：**不做 owner 校验**。云端主会话的完整判定仍需
         * `convId == "conv-$ownerId-linkzone-bot"`（见 isMainConvId），
         * 因为「看起来像云端」不等于「是我的云端会话」。
         */
        fun of(convId: String): HostRef? = when {
            convId.isEmpty() -> null
            convId.startsWith(HostPrefixes.LOCAL_CONV) -> HostRef(HostKind.Local, null)
            convId.startsWith(HostPrefixes.REMOTE_CONV) -> remoteOf(convId)
            // 空 agentId（形如 "harness-"）归一化成 null：与 decode 的
            // 「空串即未知」保持一致，否则 encode/decode 往返不等。
            convId.startsWith(HostPrefixes.SERVER_CONV) ->
                HostRef(HostKind.Account, serverAgentIdOf(convId).ifBlank { null })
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
        internal fun serverAgentIdOf(convId: String): String =
            splitServerRest(convId.removePrefix(HostPrefixes.SERVER_CONV)).first

        /**
         * 远程会话 id → (serverId, agentId)。
         *
         * 格式：`rem-{serverId}:{agentId}:{localConvId}`。
         *
         * serverId 排在最前，因为它由 App 生成（`srv-{uuid}` 或用户命名），
         * 不含 `:`；而 agentId 可能含 `-` 但不含 `:`（服务端 agent id 的字符集
         * 从既有数据看只有 `[a-z0-9_.-]`）。所以用 `:` 切三段是安全的。
         *
         * 解析失败返回 null —— 宁可这条会话不显示，也不要把它归到别的宿主下。
         */
        private fun remoteOf(convId: String): HostRef? {
            val rest = convId.removePrefix(HostPrefixes.REMOTE_CONV)
            val first = rest.indexOf(':')
            if (first <= 0) return null
            val serverId = rest.substring(0, first)
            val afterServer = rest.substring(first + 1)
            val second = afterServer.indexOf(':')
            val agentId = if (second < 0) afterServer else afterServer.substring(0, second)
            if (agentId.isEmpty()) return null
            return remote(serverId, agentId)
        }

        /** `{agentId}` 或 `{agentId}:{localConvId}` → (agentId, localConvId) */
        private fun splitServerRest(rest: String): Pair<String, String> {
            val colon = rest.indexOf(':')
            if (colon > 0) return rest.substring(0, colon) to rest.substring(colon + 1)
            // 旧格式：按第一个 '-' 切（保持历史行为，即使 agentId 含 '-' 会被截断）
            val dash = rest.indexOf('-')
            return if (dash <= 0) rest to "" else rest.substring(0, dash) to rest.substring(dash + 1)
        }

        /** 本地 bot_id → agentId（`bot-local-{agentId}` 或 `bot-local-{agentId}:{suffix}`） */
        internal fun localAgentIdOf(botId: String): String =
            botId.removePrefix(HostPrefixes.LOCAL_BOT).substringBefore(':')

        /**
         * 反序列化 [encode] 的产物。未知 kind 返回 null 而不是抛异常——
         * 版本回退时旧版本读到新 kind 应当忽略，而不是崩溃。
         *
         * # 旧版本兼容
         *
         * 重构前存的是三 kind（`Cloud` / `Server` / `Local`）。用户升级后
         * SharedPreferences 里仍是旧值，必须能读出来，否则「上次用的宿主」
         * 会丢失、回落到默认值——表现为「升个版本怎么跳到别处去了」。
         *
         * 映射：
         * ```
         * Cloud:cloud   → Account:cloud
         * Server:xxx    → Account:xxx
         * Local:xxx     → Local:xxx
         * ```
         */
        fun decode(raw: String?): HostRef? {
            if (raw.isNullOrBlank()) return null
            val parts = raw.split(':')
            val kindName = parts[0]
            return when (kindName) {
                // —— 旧 kind 名，升级兼容 ——
                "Cloud" -> Cloud
                "Server" -> HostRef(HostKind.Account, parts.getOrNull(1)?.ifBlank { null })
                "Local" -> HostRef(HostKind.Local, parts.getOrNull(1)?.ifBlank { null })
                // —— 新 kind 名 ——
                HostKind.Local.name -> HostRef(HostKind.Local, parts.getOrNull(1)?.ifBlank { null })
                HostKind.Account.name -> {
                    // 无 id = 通道（activeHost）；有 id 才是具体智能体/云端
                    val raw = parts.getOrNull(1)?.ifBlank { null } ?: return AccountChannel
                    if (raw == CLOUD_ID) Cloud else HostRef(HostKind.Account, raw)
                }
                HostKind.Remote.name -> {
                    val serverId = parts.getOrNull(1)?.ifBlank { null } ?: return null
                    // 无 agentId = 通道
                    val agentId = parts.getOrNull(2)?.ifBlank { null }
                        ?: return remoteChannel(serverId)
                    remote(serverId, agentId)
                }
                else -> null
            }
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

    /** 服务端智能体会话（我的账号）：`harness-{agentId}:{uuid}` */
    const val SERVER_CONV = "harness-"

    /** 服务端智能体 bot：`bot-harness-{agentId}` */
    const val SERVER_BOT = "bot-harness-"

    /** 远程 harness 会话：`rem-{serverId}:{agentId}:{uuid}` */
    const val REMOTE_CONV = "rem-"

    /** 远程 harness bot：`bot-remote-{serverId}:{agentId}` */
    const val REMOTE_BOT = "bot-remote-"

    /** 云端会话：`conv-{ownerId}-{botId}` */
    const val CLOUD_CONV = "conv-"
}
