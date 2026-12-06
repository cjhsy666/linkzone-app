package com.cjhsy.linkzone.ui.chat

import com.cjhsy.linkzone.data.model.MessageSegment
import com.cjhsy.linkzone.data.model.Segments
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 回答段装配顺序。
 *
 * # 为什么这值得钉
 *
 * 这次要修的是「一调用工具就卡、内容乱跳」。根因有两层：
 *
 *   1. 工具卡排在正文**之前** —— 参数生成期几十帧更新都在顶部撑高，
 *      用户看到「内容在跳」，末尾正文反而被推到看不见的地方
 *   2. 流式与收尾各写一遍顺序 —— 谁哪天只改了一处，生成结束那一刻
 *      整条消息重排，滚动位置跟着跳
 *
 * [assembleAnswerSegments] 就是第 2 点的答案：顺序只在这里定义一次。
 * 这些断言守住它。
 */
class AnswerSegmentsTest {

    private fun types(segs: List<MessageSegment>) = segs.map { it.type }

    @Test
    fun `正文在工具卡之前`() {
        // 核心规则。反了就是原来的 bug：工具卡长在顶部撑高。
        val segs = assembleAnswerSegments(
            bodySeg = Segments.markdown("答案"),
            toolSegs = listOf(Segments.tool("c1", "read", "{}", "ok")),
        )
        assertEquals(listOf("markdown", "tool"), types(segs))
    }

    @Test
    fun `思考在最前，工具在正文字后`() {
        val segs = assembleAnswerSegments(
            thinkingSeg = Segments.thinking("想一下"),
            bodySeg = Segments.markdown("答案"),
            toolSegs = listOf(
                Segments.tool("c1", "read", "{}", "ok"),
                Segments.tool("c2", "write", "{}", "ok"),
            ),
        )
        assertEquals(listOf("thinking", "markdown", "tool", "tool"), types(segs))
    }

    @Test
    fun `多张工具卡保持执行顺序`() {
        val segs = assembleAnswerSegments(
            bodySeg = Segments.markdown("答案"),
            toolSegs = listOf(
                Segments.tool("c1", "first", "{}", "ok"),
                Segments.tool("c2", "second", "{}", "ok"),
                Segments.tool("c3", "third", "{}", "ok"),
            ),
        )
        assertEquals(
            listOf("first", "second", "third"),
            segs.filter { it.type == "tool" }.map { it.get("name") },
        )
    }

    @Test
    fun `元数据段排在最前`() {
        // sys.ver / sys.br 是渲染层过滤掉的元数据，位置不影响视觉，
        // 但流式刷新要能保住它们，所以必须在最前面且不被丢掉。
        val meta = listOf(MessageSegment(VERSION_SEG, mapOf()), MessageSegment(BRANCH_SEG, mapOf()))
        val segs = assembleAnswerSegments(
            metaSegs = meta,
            bodySeg = Segments.markdown("答案"),
            toolSegs = listOf(Segments.tool("c1", "read", "{}", "ok")),
        )
        assertEquals(listOf(VERSION_SEG, BRANCH_SEG, "markdown", "tool"), types(segs))
    }

    @Test
    fun `尾部脚注在最后`() {
        val segs = assembleAnswerSegments(
            bodySeg = Segments.markdown("答案"),
            toolSegs = listOf(Segments.tool("c1", "read", "{}", "ok")),
            trailing = listOf(Segments.turnMeta(steps = 2, durationMs = 1500)),
        )
        assertEquals(listOf("markdown", "tool", "sys.turn"), types(segs))
    }

    @Test
    fun `空内容不产生空段`() {
        // 没有正文时不能塞一个空 markdown 段：渲染层会给它留一块空白，
        // 界面上表现为「消息开头莫名其妙空一格」。
        val segs = assembleAnswerSegments(
            thinkingSeg = null,
            bodySeg = null,
            toolSegs = listOf(Segments.tool("c1", "read", "{}", "ok")),
        )
        assertEquals(listOf("tool"), types(segs))
    }

    @Test
    fun `只有正文时就是一段正文`() {
        val segs = assembleAnswerSegments(bodySeg = Segments.markdown("答案"))
        assertEquals(listOf("markdown"), types(segs))
    }

    @Test
    fun `thinking 的耗时字段不被丢掉`() {
        // 收尾路径传的是带 ms 的 thinking 段。如果这层重组用文本重建段，
        // 耗时就丢了，折叠面板会退化成「思考过程」而不显示「已思考 3 秒」。
        val segs = assembleAnswerSegments(
            thinkingSeg = Segments.thinking("想", durationMs = 3200L),
            bodySeg = Segments.markdown("答案"),
        )
        assertEquals(3200L, segs.first().data["ms"]?.toString()?.toLongOrNull())
    }

    @Test
    fun `流式与收尾产出一致的类型序列`() {
        // 模拟两条路径：流式（buildStreamingSegments 的参数组合）与收尾
        // （finalize 的参数组合）都收敛到同一个函数。这里直接验证
        // 「相同内容输入 → 相同类型序列」，即不会再重排。
        val tools = listOf(Segments.tool("c1", "read", "{}", "ok"))

        val streaming = assembleAnswerSegments(
            metaSegs = emptyList(),
            thinkingSeg = Segments.thinking("想"),
            bodySeg = Segments.markdown("答案"),
            toolSegs = tools,
            trailing = emptyList(),
        )
        val finalized = assembleAnswerSegments(
            metaSegs = emptyList(),
            thinkingSeg = Segments.thinking("想", durationMs = 1200L),
            bodySeg = Segments.markdown("答案"),
            toolSegs = tools,
            trailing = emptyList(),
        )
        assertEquals(types(streaming), types(finalized))
    }

    @Test
    fun `工具卡永远不会出现在正文之前`() {
        // 反向断言：把各种组合都跑一遍，任何情况下工具段下标都必须
        // 大于正文下标。这是本次修复最核心的不变量。
        val combos = listOf(
            Triple(true, true, true),
            Triple(false, true, true),
            Triple(true, false, true),
            Triple(false, false, true),
            Triple(true, true, false),
        )
        combos.forEach { (hasThinking, hasBody, hasTools) ->
            val segs = assembleAnswerSegments(
                thinkingSeg = if (hasThinking) Segments.thinking("想") else null,
                bodySeg = if (hasBody) Segments.markdown("答案") else null,
                toolSegs = if (hasTools) listOf(Segments.tool("c1", "read", "{}", "ok")) else emptyList(),
            )
            val bodyIdx = segs.indexOfFirst { it.type == "markdown" }
            val toolIdx = segs.indexOfFirst { it.type == "tool" }
            if (bodyIdx >= 0 && toolIdx >= 0) {
                assertTrue(
                    "组合 thinking=$hasThinking body=$hasBody tools=$hasTools：" +
                        "工具卡($toolIdx) 不应在正文($bodyIdx) 之前",
                    toolIdx > bodyIdx,
                )
            }
        }
    }
}
