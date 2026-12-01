package com.cjhsy.linkzone.core.host

import com.cjhsy.linkzone.data.model.ConvItem
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 会话活动状态与筛选的契约测试。
 *
 * 这一层最容易出的错不是崩溃，而是「筛选下少了/多了一条」——
 * 用户看不出是 bug，只会觉得列表怪。所以每条断言都对着一种真实情形。
 */
class ConvActivityStateTest {

    private fun conv(id: String, unread: Int = 0) =
        ConvItem(id = id, name = id, unread = unread)

    // ---------- 状态合成 ----------

    @Test
    fun `idle conversation has no activity`() {
        val m = ConvActivityState.of(listOf(conv("a")), emptySet(), emptySet())
        assertTrue(m.isEmpty())
    }

    @Test
    fun `running conversation is marked running`() {
        val m = ConvActivityState.of(listOf(conv("a")), setOf("a"), emptySet())
        assertEquals(setOf(ConvActivity.Running), m["a"])
    }

    @Test
    fun `pending conversation is marked pending`() {
        val m = ConvActivityState.of(listOf(conv("a")), emptySet(), setOf("a"))
        assertEquals(setOf(ConvActivity.Pending), m["a"])
    }

    @Test
    fun `unread conversation is marked unread`() {
        val m = ConvActivityState.of(listOf(conv("a", unread = 2)), emptySet(), emptySet())
        assertEquals(setOf(ConvActivity.Unread), m["a"])
    }

    @Test
    fun `running and pending can coexist`() {
        // 第一轮挂着审批，用户已经发了第二轮
        val m = ConvActivityState.of(listOf(conv("a")), setOf("a"), setOf("a"))
        assertEquals(setOf(ConvActivity.Running, ConvActivity.Pending), m["a"])
    }

    @Test
    fun `running suppresses unread`() {
        // 正在跑的会话不算未读：否则同一条会话既显示转圈又显示未读点
        val m = ConvActivityState.of(listOf(conv("a", unread = 3)), setOf("a"), emptySet())
        assertFalse(ConvActivity.Unread in (m["a"] ?: emptySet()))
        assertEquals(setOf(ConvActivity.Running), m["a"])
    }

    @Test
    fun `pending does not suppress unread`() {
        // 挂审批期间后台又来消息：两个状态都要
        val m = ConvActivityState.of(listOf(conv("a", unread = 1)), emptySet(), setOf("a"))
        assertTrue(ConvActivity.Unread in (m["a"] ?: emptySet()))
        assertTrue(ConvActivity.Pending in (m["a"] ?: emptySet()))
    }

    @Test
    fun `conversations outside the running set are untouched`() {
        val m = ConvActivityState.of(
            listOf(conv("a"), conv("b")), setOf("a"), emptySet()
        )
        assertEquals(setOf(ConvActivity.Running), m["a"])
        assertEquals(null, m["b"])
    }

    @Test
    fun `empty input yields empty map`() {
        assertTrue(ConvActivityState.of(emptyList(), setOf("x"), setOf("y")).isEmpty())
    }

    // ---------- 计数 ----------

    @Test
    fun `counts match each filter`() {
        val convs = listOf(
            conv("run"), conv("pending"), conv("unread", 1), conv("idle")
        )
        val acts = ConvActivityState.of(convs, setOf("run"), setOf("pending"))
        val c = ConvActivityState.counts(convs, acts)
        assertEquals(4, c[ConvFilter.All])
        assertEquals(1, c[ConvFilter.Running])
        assertEquals(1, c[ConvFilter.Pending])
        assertEquals(1, c[ConvFilter.Unread])
    }

    @Test
    fun `counts are zero when nothing is active`() {
        val convs = listOf(conv("a"), conv("b"))
        val c = ConvActivityState.counts(convs, ConvActivityState.of(convs, emptySet(), emptySet()))
        assertEquals(2, c[ConvFilter.All])
        assertEquals(0, c[ConvFilter.Running])
        assertEquals(0, c[ConvFilter.Pending])
        assertEquals(0, c[ConvFilter.Unread])
    }

    // ---------- 筛选 ----------

    @Test
    fun `all filter keeps every conversation`() {
        val convs = listOf(conv("a"), conv("b"))
        val acts = ConvActivityState.of(convs, setOf("a"), emptySet())
        assertEquals(convs, ConvActivityState.filter(convs, acts, ConvFilter.All))
    }

    @Test
    fun `running filter keeps only running conversations`() {
        val convs = listOf(conv("a"), conv("b"))
        val acts = ConvActivityState.of(convs, setOf("a"), emptySet())
        val got = ConvActivityState.filter(convs, acts, ConvFilter.Running)
        assertEquals(listOf("a"), got.map { it.id })
    }

    @Test
    fun `unread filter ignores conversations with unread but currently running`() {
        val convs = listOf(conv("a", 2), conv("b", 1))
        // a 正在跑（unread 被抑制），b 只是未读
        val acts = ConvActivityState.of(convs, setOf("a"), emptySet())
        val got = ConvActivityState.filter(convs, acts, ConvFilter.Unread)
        assertEquals(listOf("b"), got.map { it.id })
    }

    @Test
    fun `pending filter with no matches yields empty list`() {
        val convs = listOf(conv("a"))
        val acts = ConvActivityState.of(convs, emptySet(), emptySet())
        assertTrue(ConvActivityState.filter(convs, acts, ConvFilter.Pending).isEmpty())
    }

    @Test
    fun `filter preserves caller order`() {
        val convs = listOf(conv("b", 1), conv("a", 1))
        val acts = ConvActivityState.of(convs, emptySet(), emptySet())
        assertEquals(
            listOf("b", "a"),
            ConvActivityState.filter(convs, acts, ConvFilter.Unread).map { it.id }
        )
    }
}
