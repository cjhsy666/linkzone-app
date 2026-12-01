package com.cjhsy.linkzone.core.host

/**
 * 一个会话当前的「活动状态」。
 *
 * 设计参考 dsh-go 的抽屉状态筛选（全部 / 运行中 / 待确认 / 未读），
 * 但做了两处适配：
 *
 *  1. dsh 的会话状态由服务端 `SessionStatusEvent` 推送，只有一个 `running` 布尔。
 *     本 App 有三种引擎，本地生成的轮次状态只在客户端内存里，所以状态必须
 *     由客户端自己合成（见 [ConvActivityState]）。
 *
 *  2. dsh 的「未读」只统计 Bot 会话；这里三种会话都可能有未读，用同一个
 *     `unread` 计数表达。
 *
 * 多个状态可以并存：一个会话正在跑第二轮的同时，界面上还挂着第一轮的
 * 待确认审批。因此用 `Set` 而不是单个枚举值。
 */
enum class ConvActivity {
    /** 正在生成（本地流式 / 服务端 SSE 未收 turn/end） */
    Running,

    /** 有等待用户决策的工具审批 */
    Pending,

    /** 后台产生了新消息，用户还没打开看 */
    Unread,
}

/**
 * 筛选条件（对应 dsh-go 的 `DrawerFilter`）。
 *
 * 顺序即 UI 顺序：全部 → 运行中 → 待确认 → 未读。
 * 与 dsh 一致，切换宿主时重置为 [All]（由调用方负责，这里只做判定）。
 */
enum class ConvFilter(val label: String) {
    All("全部"),
    Running("运行中"),
    Pending("待确认"),
    Unread("未读");

    /** 该会话是否应出现在此筛选下。 */
    fun matches(activity: Set<ConvActivity>): Boolean = when (this) {
        All -> true
        Running -> ConvActivity.Running in activity
        Pending -> ConvActivity.Pending in activity
        Unread -> ConvActivity.Unread in activity
    }
}

/**
 * 把「运行/待确认/未读」三个来源合成每个会话的活动集合。
 *
 * 全是纯数据入参，不碰 Android / Room / 协程，便于单测——
 * 这类「哪个筛选下该显示哪条」的判定最容易写错，且错了不影响编译。
 */
object ConvActivityState {

    /**
     * @param conversations 当前宿主的全部会话
     * @param runningConvIds 正在生成的会话（本地与 harness 合并）
     * @param pendingConvIds 有待确认审批的会话
     */
    fun of(
        conversations: List<com.cjhsy.linkzone.data.model.ConvItem>,
        runningConvIds: Set<String>,
        pendingConvIds: Set<String>,
    ): Map<String, Set<ConvActivity>> {
        if (conversations.isEmpty()) return emptyMap()
        val out = LinkedHashMap<String, Set<ConvActivity>>(conversations.size)
        for (c in conversations) {
            val set = buildSet {
                if (c.id in runningConvIds) add(ConvActivity.Running)
                if (c.id in pendingConvIds) add(ConvActivity.Pending)
                // 未读与运行中互斥：正在跑的会话一定在屏幕上（或用户刚离开），
                // 其 unread 计数在本轮结束前不清零会显示成「既有新消息又在跑」。
                if (c.unread > 0 && c.id !in runningConvIds) add(ConvActivity.Unread)
            }
            if (set.isNotEmpty()) out[c.id] = set
        }
        return out
    }

    /** 各筛选下的条数（用于 chips 上的角标，对应 dsh 的「待确认 3」）。 */
    fun counts(
        conversations: List<com.cjhsy.linkzone.data.model.ConvItem>,
        activities: Map<String, Set<ConvActivity>>,
    ): Map<ConvFilter, Int> {
        val running = activities.count { ConvActivity.Running in it.value }
        val pending = activities.count { ConvActivity.Pending in it.value }
        val unread = conversations.count { c ->
            ConvActivity.Unread in (activities[c.id] ?: emptySet())
        }
        return mapOf(
            ConvFilter.All to conversations.size,
            ConvFilter.Running to running,
            ConvFilter.Pending to pending,
            ConvFilter.Unread to unread,
        )
    }

    /**
     * 按筛选条件过滤。
     *
     * 搜索词与状态筛选是「与」关系：先按名字过滤，再按状态过滤。
     * 筛选为 [ConvFilter.All] 时原样返回（保持调用方的排序）。
     */
    fun filter(
        conversations: List<com.cjhsy.linkzone.data.model.ConvItem>,
        activities: Map<String, Set<ConvActivity>>,
        filter: ConvFilter,
    ): List<com.cjhsy.linkzone.data.model.ConvItem> {
        if (filter == ConvFilter.All) return conversations
        return conversations.filter { filter.matches(activities[it.id] ?: emptySet()) }
    }
}
