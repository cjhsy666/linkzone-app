package com.cjhsy.linkzone.core.room

/**
 * 一条用户消息该由谁回 —— 纯函数，不碰网络、不碰 UI。
 *
 * # 为什么单独抽出来
 *
 * 「谁先说话」是群聊里唯一有真正产品含义的决策，也是唯一能被完整测试的
 * 部分。把它留在 ViewModel 里会和「发请求 / 收 SSE / 落库」缠在一起，
 * 于是每加一种策略都要重新理解半屏的流式代码。
 *
 * 这里只做一件事：给定**成员名单 + 策略 + 上下文**，返回**这一轮按顺序
 * 该发言的人**。调用方拿这个列表依次发请求即可。
 *
 * # 与随机性
 *
 * [RoomPolicy.Random] 需要随机，但测试不能随机。所以随机源通过
 * [pickIndex] 注入——生产用默认实现，测试传固定序列。
 */
object RoomTurnPolicy {

    /**
     * 算出这一轮该谁说话。
     *
     * @param room 群配置（成员顺序、策略、人数上限）
     * @param mentioned 用户本轮 @ 的成员（不在成员表里的会被忽略）
     * @param spokeRecently 最近若干轮的发言人，**新→旧**。
     *   [RoomPolicy.Order] 用它找轮转位置；[RoomPolicy.Random] 用它避免
     *   短期内重复。为空表示这是一轮全新的对话。
     * @param pickIndex 随机取模函数，参数是上界。仅 [RoomPolicy.Random] 用。
     * @return 按发言顺序排列的成员 id；空列表表示本轮没人回复。
     */
    fun speakersForTurn(
        room: Room,
        mentioned: Set<String> = emptySet(),
        spokeRecently: List<String> = emptyList(),
        pickIndex: (Int) -> Int = { kotlin.random.Random.nextInt(it) },
    ): List<String> {
        val members = room.members
        if (members.isEmpty()) return emptyList()

        // 只保留真实成员；用户 @ 了一个不在群里的人不该被当成发言人
        val validMentions = members.filter { it in mentioned }
        val cap = if (room.maxSpeakers > 0) room.maxSpeakers else Int.MAX_VALUE

        return when (room.policy) {
            // 广播：被 @ 的先说，其余按名单跟上。
            // 这是唯一会返回多个人的策略（除非 maxSpeakers 限成 1）。
            RoomPolicy.Broadcast -> {
                val ordered = validMentions + members.filterNot { it in mentioned }
                ordered.take(cap)
            }

            // 顺序：从「上次说话的人」的下一位开始，避免每次都从第一个人起。
            RoomPolicy.Order -> {
                val next = nextAfterLast(members, spokeRecently.firstOrNull())
                listOfNotNull(next).take(1)
            }

            // 随机：优先挑最近没说过的人；全都说过了就重置。
            RoomPolicy.Random -> {
                val fresh = members.filterNot { it in spokeRecently }
                val pool = if (fresh.isEmpty()) members else fresh
                listOf(pool[pickIndex(pool.size).coerceIn(0, pool.size - 1)])
            }

            // 手动：只回被 @ 的。没有 @ → 不回复，这正是它的语义。
            RoomPolicy.Manual -> validMentions.take(cap)
        }
    }

    /**
     * 名单里 [last] 的下一位；[last] 为空或不在名单里时从第一个开始。
     *
     * 这个「从上次的下一位继续」的规则让 [RoomPolicy.Order] 在连续提问时
     * 不会总是同一个人回答——dsh 的 `listOrder` 每轮都从名单头开始，
     * 因为它的「一轮」是一次多人接话；我们的「一轮」是一条消息一次发言，
     * 所以必须跨消息记位置。
     */
    private fun nextAfterLast(members: List<String>, last: String?): String? {
        if (members.isEmpty()) return null
        val idx = if (last == null) -1 else members.indexOf(last)
        // 上一个发言人已退群：重新从第一个开始，而不是整轮不回复
        return members[(idx + 1) % members.size]
    }
}
