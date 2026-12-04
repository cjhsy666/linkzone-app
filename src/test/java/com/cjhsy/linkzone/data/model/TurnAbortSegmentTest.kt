package com.cjhsy.linkzone.data.model

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 中止原因与执行摘要的段构造测试。
 *
 * ## 为什么值得写
 *
 * 引擎在两种情况下会往 `Finished(notice)` 里塞中止原因（步数超限、生成失败）。
 * 但 ChatViewModel 的 sink 曾经用 `else -> Unit` 把它吞掉、主流程也从不读
 * `result.notice`——于是「跑到一半停下」在界面上没有任何痕迹，
 * 用户只能截图问「为什么停了」。
 *
 * 接上之后，最容易再犯的错是**构造出来的段被 JSON 序列化吃掉**：
 * `Segments.seg()` 会跳过 null / 空串 / **0 值**。
 * 所以这里断言的不是「有没有调用」，而是「序列化后字段还在不在」。
 */
class TurnAbortSegmentTest {

    @Test
    fun `中止原因能序列化出 reason`() {
        val seg = Segments.abort("工具调用步数超过 32")
        assertEquals("sys.abort", seg.type)
        assertEquals("工具调用步数超过 32", seg.get("reason"))
    }

    @Test
    fun `空中止原因不产生字段`() {
        // 空串会被 seg() 跳过，get 返回空——调用方据此判断要不要渲染
        assertTrue("空原因不该带 reason 字段", Segments.abort("").get("reason").isBlank())
    }

    @Test
    fun `步数与耗时能序列化出 steps 和 ms`() {
        val seg = Segments.turnMeta(steps = 7, durationMs = 31_000)
        assertEquals("sys.turn", seg.type)
        assertEquals(7L, seg.getInt("steps"))
        assertEquals(31_000L, seg.getInt("ms"))
    }

    @Test
    fun `零步数被省略，只剩耗时`() {
        // seg() 会跳过 0 值：steps=0 时不写该字段，getInt 回落 0。
        // 渲染侧据此判断「要不要显示 N 步」，所以这里必须是 0 而不是异常。
        val seg = Segments.turnMeta(steps = 0, durationMs = 5_000)
        assertEquals(0L, seg.getInt("steps"))
        assertEquals(5_000L, seg.getInt("ms"))
    }

    @Test
    fun `sys_turn 不参与文本摘要`() {
        // 会话列表、通知、分享卡片都靠 display 取摘要。
        // 如果 sys.turn 漏出「7 步」，会话列表会变成「· 7 步」这种噪音。
        val seg = Segments.turnMeta(steps = 7, durationMs = 1_000)
        assertTrue("摘要里不该出现步数", seg.display.isBlank())
    }
    @Test
    fun `sys_abort 在摘要里显示为已终止`() {
        // 与 sys.turn 相反：中止是用户必须知道的事，摘要里要留痕
        val seg = Segments.abort("工具调用步数超过 32")
        assertEquals("[已终止]", seg.display)
    }
}
