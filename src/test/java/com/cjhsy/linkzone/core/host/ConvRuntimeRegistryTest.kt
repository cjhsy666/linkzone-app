package com.cjhsy.linkzone.core.host

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 运行态注册表的契约测试。
 *
 * 这一层最容易出的错不是崩溃，而是「抽屉里该亮的状态没亮 / 不该灭的灭了」。
 * 每条断言对应一个真实事故场景。
 */
class ConvRuntimeRegistryTest {

    private val LOCAL = "local"
    private val BG = "harness-bg"
    private val FG = "harness-fg"

    @Test
    fun `single holder marks running`() {
        val r = ConvRuntimeRegistry()
        r.markRunning("a", LOCAL, true)
        assertTrue("a" in r.runningIds.value)
    }

    @Test
    fun `release last holder clears running`() {
        val r = ConvRuntimeRegistry()
        r.markRunning("a", LOCAL, true)
        r.markRunning("a", LOCAL, false)
        assertFalse("a" in r.runningIds.value)
    }

    /**
     * 核心回归：两个来源同时持有同一会话，一方释放不能让会话变空闲。
     *
     * 真实场景：本机生成还在跑，同时有条 harness 后台流挂着该会话；
     * 后台流结束时旧实现会写 `- convId`，抽屉「运行中」整个消失。
     */
    @Test
    fun `releasing one source keeps running while another holds`() {
        val r = ConvRuntimeRegistry()
        r.markRunning("a", LOCAL, true)
        r.markRunning("a", BG, true)

        r.markRunning("a", BG, false)

        assertTrue("后台流释放后仍有本机在跑", "a" in r.runningIds.value)
        assertEquals(setOf(LOCAL), r.holdersOf("a"))
    }

    /**
     * `releaseSource` 只能清自己的来源。
     *
     * 对应 stopBackgroundStreams：切宿主时把 harness 的标记全清掉，
     * 但本机生成必须保留（它还活着）。
     */
    @Test
    fun `releaseSource only clears its own holders`() {
        val r = ConvRuntimeRegistry()
        r.markRunning("a", LOCAL, true)
        r.markRunning("a", BG, true)
        r.markRunning("b", BG, true)

        r.releaseSource(BG)

        assertTrue("本机持有的 a 仍在运行", "a" in r.runningIds.value)
        assertFalse("b 只有后台流，应释放", "b" in r.runningIds.value)
    }

    @Test
    fun `releaseSource clears pending of same source`() {
        val r = ConvRuntimeRegistry()
        r.markPending("a", "harness", true)
        r.markRunning("a", LOCAL, true)

        r.releaseSource("harness")

        assertFalse("a" in r.pendingIds.value)
        assertTrue("本机运行态不受影响", "a" in r.runningIds.value)
    }

    /** 幂等：重复 acquire / release 不应破坏状态（异常路径会重复调用） */
    @Test
    fun `repeated acquire and release are idempotent`() {
        val r = ConvRuntimeRegistry()
        r.markRunning("a", LOCAL, true)
        r.markRunning("a", LOCAL, true)
        assertEquals(1, r.holdersOf("a").size)

        r.markRunning("a", LOCAL, false)
        r.markRunning("a", LOCAL, false)
        assertFalse("a" in r.runningIds.value)
    }

    /** 删除会话要能一次清干净，不论有几个来源 */
    @Test
    fun `releaseConv clears every holder`() {
        val r = ConvRuntimeRegistry()
        r.markRunning("a", LOCAL, true)
        r.markRunning("a", FG, true)
        r.markPending("a", "local-ask", true)

        r.releaseConv("a")

        assertFalse("a" in r.runningIds.value)
        assertFalse("a" in r.pendingIds.value)
        assertTrue(r.holdersOf("a").isEmpty())
    }

    /** 运行中与待确认可以并存（一轮在跑，同时挂着上一轮的审批） */
    @Test
    fun `running and pending coexist`() {
        val r = ConvRuntimeRegistry()
        r.markRunning("a", LOCAL, true)
        r.markPending("a", "local-ask", true)

        assertTrue("a" in r.runningIds.value)
        assertTrue("a" in r.pendingIds.value)
    }

    /** 空 id 不应污染集合（防止脏数据让 UI 出现幽灵状态） */
    @Test
    fun `blank convId is ignored`() {
        val r = ConvRuntimeRegistry()
        r.markRunning("", LOCAL, true)
        r.markPending("  ", LOCAL, true)
        assertTrue(r.runningIds.value.isEmpty())
        assertTrue(r.pendingIds.value.isEmpty())
    }
}
