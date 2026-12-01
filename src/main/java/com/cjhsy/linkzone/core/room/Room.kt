package com.cjhsy.linkzone.core.room

import com.cjhsy.linkzone.core.host.HostRef

/**
 * 群聊的一条消息该由谁回 —— 四种策略。
 *
 * # 参考
 *
 * dsh-go 里群聊有两套模型（`docs/dshgo`）：
 *
 *   · DS Bot 房间（`ui/bots/room_chat_page.dart`）：`mode = admin | everyone`
 *   · Tavern 群聊（`ui/tavern/tavern_group_new_page.dart`）：
 *     `activation = natural | listOrder | randomPool | manual | director`
 *
 * 这里取对本产品有用的四种，去掉两种：
 *
 *   · **natural**（按话多话少概率）—— 需要模型参与决策，且结果不可预测，
 *     对「问一个问题、几个专家各答一遍」这种主场景没有价值。
 *   · **director**（由另一个 agent 点名下一位）—— 需要一层额外的编排，
 *     而且要让导演 agent 读完整段对话，成本和延迟都不小。
 *
 * 剩下四种各自解决一个真实场景：
 *
 *   多专家会诊  → [Broadcast]
 *   群聊依次发言 → [Order]
 *   随机一个人说 → [Random]
 *   只在被叫到时 → [Manual]
 */
enum class RoomPolicy {
    /**
     * 全部回答：所有成员各答一次。
     *
     * 这是本产品最实用的策略——用户问一个问题，几个专长不同的智能体
     * 分别给出各自的答案。与 dsh 的 `mode = everyone` 一致。
     *
     * 顺序：被 @ 的成员先说，其余按名单顺序跟上。
     */
    Broadcast,

    /**
     * 轮流：按名单轮转，每次一人。
     *
     * 与 dsh 的 `listOrder` 有细微差别：dsh 是「每轮按名单从头轮一遍」，
     * 这里是「每次一人、轮转指针前进」——因为本产品的群聊是
     * 「一条消息对应一次发言」的节奏，不是角色扮演那种一轮里多人接话。
     */
    Order,

    /**
     * 随机：每次挑一个本轮还没说过话的成员。
     *
     * 与 dsh 的 `randomPool` 一致。所有人都说过一轮后才重置。
     */
    Random,

    /**
     * 手动：只有被 @ 的成员回答。
     *
     * 没有 @ 任何人时不回复——这正是它的语义（用户明确指定了要谁）。
     * 与 dsh 的 `manual` 一致：「谁也不自己开口；点输入框上面的名字，
     * 让谁说谁说」。
     */
    Manual,
}

/**
 * 一个群聊。
 *
 * 群聊不是「一份共享对话历史」，而是**同一个 [id]（会话命名空间）下，
 * 每个成员各有一份独立会话**。
 *
 * 这个设计直接来自 dsh-go 的 `DsBotRoom.parts`：
 *
 * > The members' hidden Sessions in this group (and their earlier parts).
 *
 * 而我们的内核天然支持：`SessionKey = (agentID, convID)`，
 * 同一 convID 配不同 agentID 就是同一房间里的多份会话。
 * 所以编排完全可以放在客户端——服务端只是个「按 (agent, conv) 办事」的执行器。
 *
 * # 为什么群必须绑定一个宿主
 *
 * [host] 决定成员智能体从哪来、消息走哪条通道。跨宿主的群（成员一半在
 * 本机、一半在远程）需要把消息序列化到不同进程再合并，语义和延迟都难以
 * 向用户解释，所以不支持。
 */
data class Room(
    /** 会话命名空间 id（服务端 / 本地都按它隔离） */
    val id: String,
    val name: String,
    /** 群属于哪个宿主（本机 / 我的账号 / 某台远程） */
    val host: HostRef,
    /**
     * 成员 agentId 列表。**顺序即发言顺序**（[RoomPolicy.Order] 用它轮转，
     * [RoomPolicy.Broadcast] 用它排先后）。
     */
    val members: List<String>,
    val policy: RoomPolicy,
    /**
     * 单次最多几人发言。0 或负数表示不限（[RoomPolicy.Broadcast] 常用）。
     *
     * 上限存在的理由：一个 12 人的群用 Broadcast 会产生 12 次模型调用，
     * 费用和等待时间都不是用户预期的。
     */
    val maxSpeakers: Int = 0,
    val createdAt: Long = 0L,
) {
    init {
        require(id.isNotBlank()) { "room id 不能为空" }
        require(members.size >= 2) { "群聊至少需要 2 个成员，实际 ${members.size}" }
        require(members.distinct().size == members.size) { "成员不能重复" }
    }

    /** 展示名：没起名就用成员人数兜底 */
    fun displayName(): String =
        name.ifBlank { "群聊 · ${members.size} 人" }
}
