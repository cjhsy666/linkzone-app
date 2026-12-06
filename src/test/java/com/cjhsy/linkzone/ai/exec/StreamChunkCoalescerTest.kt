package com.cjhsy.linkzone.ai.exec

import com.cjhsy.linkzone.ai.ui.ReasoningType
import com.cjhsy.linkzone.ai.ui.StreamChunk
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * delta 合并器的语义测试。
 *
 * ## 为什么值得写
 *
 * 合并是「少做几次全文复制」，但它处在**内容正确性**的路径上：一旦顺序弄错、
 * 多吐或少吐一段，用户看到的就是错乱的回答。下面每条都对应一个真实会踩的坑：
 *
 *   - 首字要立即上屏，后续才合并：否则第一句话会憋到凑满一窗才出现；
 *   - 但合并必须真的生效：第一版 flush() 把段身份清空，导致每个 delta 都被
 *     判成「段切换」而立即吐出，合并彻底失效——有测试才能发现；
 *   - 结构性事件（TextEnd / Finish）到达时缓冲必须先吐出，否则文字被吞；
 *   - 慢速流要能靠时间上限放行，但新缓冲的首字不能立刻吐（会被逐字刷屏）；
 *   - id 切换不能把两段拼进同一个 part。
 */
class StreamChunkCoalescerTest {

    private fun text(id: String, s: String) = StreamChunk.TextDelta(id, s)
    private fun reasoning(id: String, s: String) =
        StreamChunk.ReasoningDelta(id, s, reasoningType = ReasoningType.REASONING_TEXT)

    private fun StreamChunkCoalescer.feed(vararg chunks: StreamChunk): MutableList<StreamChunk> {
        val out = mutableListOf<StreamChunk>()
        chunks.forEach { out += accept(it) }
        return out
    }

    private fun StreamChunk.textOf() = (this as StreamChunk.TextDelta).text

    @Test
    fun `首字立即上屏，后续合并`() {
        // 首字必须立刻可见：否则短回复（不足 24 字）会一直空白到流结束
        val c = StreamChunkCoalescer(flushChars = 100)
        val first = c.feed(text("a", "你"))
        assertEquals(1, first.size)
        assertEquals("你", first[0].textOf())

        // 后续 delta 攒着，不满一窗不吐（这正是省掉的拼接次数）
        assertTrue("后续 delta 不该逐字吐出", c.feed(text("a", "好")).isEmpty())

        val rest = c.flush()
        assertEquals(1, rest.size)
        assertEquals("好", rest[0].textOf())
    }

    @Test
    fun `合并确实减少交付次数`() {
        // 回归钉子：第一版 flush() 清空 kind，导致每个 delta 都「段切换」而
        // 立即吐出——功能看起来正常（文字都对），实际一次都没合并。
        val c = StreamChunkCoalescer(flushChars = 24)
        var emitted = 0
        repeat(100) { emitted += c.accept(text("a", "x")).size }
        emitted += c.flush().size
        // 100 字 / 24 ≈ 4~6 次；逐字吐出会是 100 次
        assertTrue("100 个单字 delta 应只交付个位数次，实际 $emitted", emitted <= 6)
    }

    @Test
    fun `满窗立即吐出且不丢字`() {
        val c = StreamChunkCoalescer(flushChars = 10)
        val delta = c.feed(text("a", "1234567890")).single() as StreamChunk.TextDelta
        assertEquals("1234567890", delta.text)
        assertTrue("吐过之后缓冲应清空", c.flush().isEmpty())
    }

    @Test
    fun `文本与思考交替时保持到达顺序`() {
        val c = StreamChunkCoalescer(flushChars = 100)
        // 文本首字落地
        assertEquals("答案是", c.feed(text("t", "答案是")).single().textOf())
        // 切到思考：思考首字也必须立刻落地，不能等正文缓冲
        val out = c.feed(reasoning("r", "先想一下"))
        assertEquals(1, out.size)
        assertTrue(out.single() is StreamChunk.ReasoningDelta)
        assertEquals("先想一下", (out.single() as StreamChunk.ReasoningDelta).text)
    }

    @Test
    fun `结构性事件前必须先吐出缓冲`() {
        val c = StreamChunkCoalescer(flushChars = 100)
        c.feed(text("a", "半句话"))
        c.feed(text("a", "还有"))
        // 此时缓冲里压着「还有」，TextEnd 到达前必须先吐出
        val out = c.feed(StreamChunk.TextEnd("a"))
        assertEquals(2, out.size)
        assertEquals("还有", out[0].textOf())
        assertTrue(out[1] is StreamChunk.TextEnd)
    }

    @Test
    fun `id 变化不把两段拼进同一个 part`() {
        val c = StreamChunkCoalescer(flushChars = 100)
        c.feed(text("a", "第一段"))
        c.feed(text("a", "续"))
        // 换 id：旧缓冲必须先落地，新 id 的首字也立即落地
        val out = c.feed(text("b", "第二段"))
        assertEquals("旧段先落地", 2, out.size)
        assertEquals("a", (out[0] as StreamChunk.TextDelta).id)
        assertEquals("续", out[0].textOf())
        assertEquals("b", (out[1] as StreamChunk.TextDelta).id)
        assertEquals("第二段", out[1].textOf())
    }

    @Test
    fun `慢速流靠时间上限放行`() {
        // 时间上限是「缓冲首字到达后」计时。新缓冲刚建时已过 0ms，不立即吐
        // （否则逐字刷屏）；攒到超过 32ms 才放行。
        var now = 1_000L
        val c = StreamChunkCoalescer(flushChars = 1_000, maxDelayMs = 32L, clock = { now })

        c.accept(text("a", "一"))                       // 段切换 → 立即吐
        now = 1_032L
        assertEquals("新缓冲首字不立刻吐", 0, c.accept(text("a", "二")).size)

        now = 1_072L                                     // 首字已等 40ms
        val out = c.accept(text("a", "三"))
        assertEquals(1, out.size)
        assertEquals("二三", out.single().textOf())
    }

    @Test
    fun `空 delta 原样透传不变语义`() {
        val c = StreamChunkCoalescer(flushChars = 100)
        c.feed(text("a", "有"))
        c.feed(text("a", "内容"))
        // 空 delta：先把缓冲吐出（保持顺序），再原样交给 handler 去去重
        val out = c.feed(text("a", ""))
        assertEquals(2, out.size)
        assertEquals("内容", out[0].textOf())
        assertEquals("", out[1].textOf())
    }

    @Test
    fun `思考类型在吐出时已更新`() {
        // absorb 内部会立即 flush（段切换），reasoningType 必须在那之前设好
        val c = StreamChunkCoalescer(flushChars = 3)
        val out = c.feed(
            StreamChunk.ReasoningDelta("r", "abc", reasoningType = ReasoningType.SUMMARY_TEXT)
        )
        val delta = out.single() as StreamChunk.ReasoningDelta
        assertEquals(ReasoningType.SUMMARY_TEXT, delta.reasoningType)
    }

    @Test
    fun `flush 幂等`() {
        val c = StreamChunkCoalescer(flushChars = 100)
        c.feed(text("a", "x"))
        assertTrue("首字已落地，缓冲为空", c.flush().isEmpty())
        c.feed(text("a", "y"))
        assertEquals(1, c.flush().size)
        assertTrue("重复 flush 不该再吐", c.flush().isEmpty())
    }
}
