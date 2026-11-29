package com.cjhsy.linkzone.core.time

import org.junit.Assert.assertEquals
import org.junit.Test

/**
 * [toEpochMillis] 的单位归一化测试。
 *
 * 这个函数存在的理由：`ConvItem.lastTime` 同一个字段装着三种单位 ——
 *  - 秒   （旧数据 / 部分第三方源）
 *  - 毫秒 `System.currentTimeMillis()`（`LocalChatStore.createConversation`）
 *  - 微秒 `time.Now().UnixMicro()`（服务端）+ `touch(msg.timestamp)`
 *
 * 不归一化会让新建的本地会话（毫秒 ~1e12）排到服务端历史会话（微秒 ~1e15）之后。
 */
class TimestampsTest {

    /** 2026-11-23T09:30:00Z 的三种表示 */
    private val millis = 1_795_368_600_000L

    @Test
    fun `milliseconds pass through unchanged`() {
        assertEquals(millis, toEpochMillis(millis))
    }

    @Test
    fun `seconds are scaled up`() {
        assertEquals(millis, toEpochMillis(millis / 1_000))
    }

    @Test
    fun `microseconds are scaled down`() {
        assertEquals(millis, toEpochMillis(millis * 1_000))
    }

    @Test
    fun `nanoseconds are scaled down`() {
        assertEquals(millis, toEpochMillis(millis * 1_000_000))
    }

    @Test
    fun `all three units land in the same millisecond`() {
        val s = toEpochMillis(millis / 1_000)
        val ms = toEpochMillis(millis)
        val us = toEpochMillis(millis * 1_000)
        assertEquals(ms, s)
        assertEquals(ms, us)
    }

    @Test
    fun `zero and negative stay zero`() {
        assertEquals(0L, toEpochMillis(0L))
        assertEquals(0L, toEpochMillis(-1L))
    }

    @Test
    fun `freshly created millisecond conversation outranks year-old microsecond one`() {
        // 这正是修复前的 bug：新建本地会话（毫秒）应排在最前
        val newLocalMillis = millis
        val oldServerMicros = (millis - 365L * 86_400_000L) * 1_000
        assertEquals(true, toEpochMillis(newLocalMillis) > toEpochMillis(oldServerMicros))
    }
}
