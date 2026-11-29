package com.cjhsy.linkzone.core.time

/**
 * 时间戳归一化。
 *
 * 这个 App 里同一条时间线上存在三种单位，来自不同生产者：
 *
 *  - 秒   （旧数据 / 部分第三方源）
 *  - 毫秒 `System.currentTimeMillis()`：`LocalChatStore.createConversation`
 *  - 微秒 `time.Now().UnixMicro()`：服务端 `last_time`，以及 `localStore.touch(msg.timestamp)`
 *
 * 因此 `ConvItem.lastTime` / `updatedAt` **同一个字段可能装着不同单位的值**。
 * 直接比较或排序会得到错误结果：微秒值（约 1e15）恒大于毫秒值（约 1e12），
 * 于是「刚建的本地会话」会排在「一年前的服务端会话」之后。
 *
 * 任何跨来源比较时间的地方都必须先经过这里。
 */
fun toEpochMillis(ts: Long): Long = when {
    ts <= 0L -> 0L
    ts < 10_000_000_000L -> ts * 1_000                  // 秒  → 毫秒
    ts < 10_000_000_000_000L -> ts                      // 毫秒
    ts < 10_000_000_000_000_000L -> ts / 1_000          // 微秒 → 毫秒
    else -> ts / 1_000_000                              // 纳秒 → 毫秒
}
