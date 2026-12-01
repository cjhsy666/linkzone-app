package com.cjhsy.linkzone.ui.drawer

import com.cjhsy.linkzone.core.host.HostKind
import com.cjhsy.linkzone.core.host.HostRef
import com.cjhsy.linkzone.data.model.ConvItem

/**
 * 抽屉会话列表的宿主分区。
 *
 * # 为什么要有这一层
 *
 * 之前的抽屉是一个平铺列表：云端主会话单独用一张固定卡（`LinkZoneMainCard`）置顶，
 * 下面「本地智能体」区只显示 `local-conv-` 前缀的会话。服务端智能体会话
 * （`harness-`）与它们共用同一张表，却两头都不属于——建完就消失。
 *
 * dsh-go 的做法是「会话属于某个 host，切 host 整个列表换掉」。这里取它的
 * 核心（会话必须归到确定的一个宿主下）但不做「切 host 换列表」——
 * 因为三引擎共存是这款 App 的特性，用户需要在一次浏览里看到全部会话。
 *
 * 所以：**分区展示 + 分区内保持原有置顶/时间排序**。
 *
 * # 排序
 *
 * 分区顺序固定为 云端 → 服务端 → 本地（按「数据离用户多远」排）。
 * 空分区不返回，避免抽屉里出现空标题。
 */
object ConversationHostGrouping {

    /** 一个宿主的会话分区。 */
    data class Group(
        val host: HostRef,
        /** 分区标题（云端固定 / 其余用智能体名） */
        val label: String,
        val conversations: List<ConvItem>,
    )

    /**
     * 把会话按宿主分组。
     *
     * @param conversations 全部会话（来自 `ChatViewModel.allConversations`）
     * @param serverAgentNames `agentId → 显示名`，服务端智能体用
     * @param localAgentNames  `agentId → 显示名`，本地智能体用
     *
     * 认不出宿主的会话（脏数据 / 未来新增前缀）不丢弃，归到本地分区并
     * 用 [fallbackLabel] 作标题——静默丢会话比标题不准更糟。
     */
    fun group(
        conversations: List<ConvItem>,
        serverAgentNames: Map<String, String> = emptyMap(),
        localAgentNames: Map<String, String> = emptyMap(),
        fallbackLabel: String = "其他会话",
        /** 远程智能体名：key 用 [remoteKey]（`serverId:agentId`） */
        remoteAgentNames: Map<String, String> = emptyMap(),
    ): List<Group> {
        if (conversations.isEmpty()) return emptyList()

        // 先按 HostRef 归集（它已实现 equals，同 agent 不会因 id 补全差异被拆开）
        val buckets = LinkedHashMap<HostRef, MutableList<ConvItem>>()
        for (conv in conversations) {
            val host = hostOf(conv)
            buckets.getOrPut(host) { mutableListOf() }.add(conv)
        }

        return buckets
            .map { (host, convs) ->
                Group(
                    host = host,
                    label = labelOf(host, serverAgentNames, localAgentNames, fallbackLabel, remoteAgentNames),
                    // 分区内保持「置顶优先 + 最近优先」，与全局排序一致
                    conversations = convs.sortedWith(
                        compareByDescending<ConvItem> { it.pinned }.thenByDescending { it.lastTime }
                    ),
                )
            }
            .sortedWith(
                // 云端 → 服务端 → 本地；同 kind 内按首个会话的最近时间倒序
                compareBy<Group> { kindOrder(it.host.kind) }
                    .thenByDescending { it.conversations.firstOrNull()?.lastTime ?: 0L }
            )
    }

    /**
     * 会话 → 宿主。
     *
     * 必须同时用 `id` 和 `target_id`：本地会话的 `local-conv-{uuid}` 不含
     * agentId，要靠 `target_id`（`bot-local-{agentId}`）补。
     */
    fun hostOf(conv: ConvItem): HostRef =
        HostRef.of(conv.id, conv.target_id)
            // 认不出来时归本地：宁可归错也不丢会话
            ?: HostRef(HostKind.Local, null)

    private fun labelOf(
        host: HostRef,
        serverAgentNames: Map<String, String>,
        localAgentNames: Map<String, String>,
        fallbackLabel: String,
        remoteAgentNames: Map<String, String> = emptyMap(),
    ): String = when {
        // 云端是 Account 下的特例子集，必须先判，否则会被当成普通智能体
        host.isCloud -> "LinkZone 云端"
        host.kind == HostKind.Account ->
            serverAgentNames[host.id]?.ifBlank { null } ?: "服务端智能体"
        host.kind == HostKind.Remote ->
            // 远程的 key 必须带 serverId：两台服务器上都有个叫 cs 的 agent 很常见
            remoteAgentNames[remoteKey(host.serverId, host.id)]?.ifBlank { null }
                ?: serverAgentNames[host.id]?.ifBlank { null }
                ?: "远程智能体"
        else -> localAgentNames[host.id]?.ifBlank { null } ?: fallbackLabel
    }

    /**
     * 远程智能体名字映射的 key：`serverId:agentId`。
     *
     * 不能用裸 agentId：家里和公司的服务器上各有一个 `cs` 时，
     * 后写入的会覆盖前一个，分组标题就张冠李戴了。
     */
    fun remoteKey(serverId: String?, agentId: String?): String =
        "${serverId.orEmpty()}:${agentId.orEmpty()}"

    private fun kindOrder(kind: HostKind): Int = when (kind) {
        HostKind.Account -> 0
        HostKind.Remote -> 1
        HostKind.Local -> 2
    }
}
