package com.cjhsy.linkzone.ai.ui

import com.cjhsy.linkzone.ai.core.MessageRole
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 流事件合并的纯 JVM 测试。
 *
 * 这里覆盖两个曾经悄悄出错的点：
 *
 *   - `toolName = part.toolName + chunk.toolNameDelta`：OpenAI/Claude/Google
 *     都在 ToolCallStart 给了完整名字，若 provider 后续 delta 又带一次名字
 *     （某些兼容网关会这样），旧写法会拼成 "get_weatherget_weather"，
 *     工具查找失败 → 模型看到「工具不存在」。目前靠上游恰好守约定没炸，
 *     属于「运气型正确」，必须用测试钉死。
 *   - TextDelta 的累积：改成 StringBuilder 后，首个 delta 的初始化路径
 *     （没有 TextStart 的 provider）不能被覆盖掉。
 */
class StreamChunkHandlerTest {

    private fun userMessage() = UIMessage(
        role = MessageRole.USER,
        parts = listOf(UIMessagePart.Text("hi")),
    )

    @Test
    fun `accumulates text across deltas`() {
        val handler = StreamChunkHandler()
        var messages = listOf(userMessage())

        messages = handler.handle(messages, StreamChunk.TextStart("t1"))
        messages = handler.handle(messages, StreamChunk.TextDelta("t1", "你"))
        messages = handler.handle(messages, StreamChunk.TextDelta("t1", "好"))
        messages = handler.handle(messages, StreamChunk.TextDelta("t1", "！"))

        val text = messages.last().parts.filterIsInstance<UIMessagePart.Text>().joinToString("") { it.text }
        assertEquals("你好！", text)
    }

    @Test
    fun `tolerates deltas without a start event`() {
        val handler = StreamChunkHandler()
        var messages = listOf(userMessage())

        messages = handler.handle(messages, StreamChunk.TextDelta("t1", "a"))
        messages = handler.handle(messages, StreamChunk.TextDelta("t1", "b"))
        messages = handler.handle(messages, StreamChunk.TextDelta("t1", "c"))

        val text = messages.last().parts.filterIsInstance<UIMessagePart.Text>().joinToString("") { it.text }
        assertEquals("abc", text)
    }

    @Test
    fun `tool name is not appended twice when delta repeats it`() {
        val handler = StreamChunkHandler()
        var messages = listOf(userMessage())

        messages = handler.handle(messages, StreamChunk.ToolCallStart("c1", "get_weather"))
        // 兼容网关可能把名字再塞进 delta
        messages = handler.handle(
            messages,
            StreamChunk.ToolCallDelta("c1", toolNameDelta = "get_weather", inputDelta = "{}"),
        )

        val tool = messages.last().parts.filterIsInstance<UIMessagePart.Tool>().single()
        assertEquals("get_weather", tool.toolName)
        assertEquals("{}", tool.input)
    }

    @Test
    fun `tool name accepts delta when start carried no name`() {
        val handler = StreamChunkHandler()
        var messages = listOf(userMessage())

        messages = handler.handle(messages, StreamChunk.ToolCallStart("c1", ""))
        messages = handler.handle(
            messages,
            StreamChunk.ToolCallDelta("c1", toolNameDelta = "get_", inputDelta = ""),
        )
        messages = handler.handle(
            messages,
            StreamChunk.ToolCallDelta("c1", toolNameDelta = "weather", inputDelta = "{}"),
        )

        val tool = messages.last().parts.filterIsInstance<UIMessagePart.Tool>().single()
        assertEquals("get_weather", tool.toolName)
    }

    @Test
    fun `parallel tool calls are matched by id not by position`() {
        val handler = StreamChunkHandler()
        var messages = listOf(userMessage())

        messages = handler.handle(messages, StreamChunk.ToolCallStart("a", "tool_a"))
        messages = handler.handle(messages, StreamChunk.ToolCallStart("b", "tool_b"))
        messages = handler.handle(messages, StreamChunk.ToolCallDelta("b", inputDelta = "{\"b\":1}"))
        messages = handler.handle(messages, StreamChunk.ToolCallDelta("a", inputDelta = "{\"a\":1}"))

        val tools = messages.last().parts.filterIsInstance<UIMessagePart.Tool>()
        assertEquals("{\"a\":1}", tools.first { it.toolCallId == "a" }.input)
        assertEquals("{\"b\":1}", tools.first { it.toolCallId == "b" }.input)
        assertTrue(tools.all { it.toolName.isNotBlank() })
    }

    @Test
    fun `finish marks the assistant message as completed`() {
        val handler = StreamChunkHandler()
        var messages = listOf(userMessage())

        messages = handler.handle(messages, StreamChunk.TextStart("t1"))
        messages = handler.handle(messages, StreamChunk.TextDelta("t1", "done"))
        messages = handler.handle(messages, StreamChunk.Finish())

        assertTrue(messages.last().finishedAt != null)
    }

    @Test
    fun `accumulates reasoning across deltas without quadratic copy`() {
        // 推理模型的思考一次上千 delta。旧实现用 `reasoning + chunk.text`
        // 每步复制全文（O(n²)），长思考比正文更伤主线程。改成 StringBuilder
        // 后必须保证：首个 delta 的初始化正确、后续追加不丢字、Finish 时
        // 未显式结束的 reasoning 被收尾。
        val handler = StreamChunkHandler()
        var messages = listOf(userMessage())

        messages = handler.handle(messages, StreamChunk.ReasoningStart("r1"))
        messages = handler.handle(messages, StreamChunk.ReasoningDelta("r1", "先看"))
        messages = handler.handle(messages, StreamChunk.ReasoningDelta("r1", "题意"))
        messages = handler.handle(messages, StreamChunk.ReasoningDelta("r1", "再动手"))

        val reasoning = messages.last().parts
            .filterIsInstance<UIMessagePart.Reasoning>()
            .single { it.reasoning.isNotBlank() }
        assertEquals("先看题意再动手", reasoning.reasoning)

        // Finish 要替未显式结束的 reasoning 收尾，否则 UI 一直显示「思考中」
        val finished = handler.handle(messages, StreamChunk.Finish())
        val partsAfter = finished.last().parts.filterIsInstance<UIMessagePart.Reasoning>()
        assertTrue("Finish 后思考应已收尾", partsAfter.all { it.finishedAt != null })
    }

    @Test
    fun `reasoning without start still accumulates`() {
        // 容忍 Provider 不发送 ReasoningStart：首个 delta 直接建 part。
        // 若这条路径没把 buffer 初始化成首个 delta，后续追加会覆盖掉它。
        val handler = StreamChunkHandler()
        var messages = listOf(userMessage())

        messages = handler.handle(messages, StreamChunk.ReasoningDelta("r2", "第一段"))
        messages = handler.handle(messages, StreamChunk.ReasoningDelta("r2", "第二段"))

        val reasoning = messages.last().parts
            .filterIsInstance<UIMessagePart.Reasoning>()
            .single()
        assertEquals("第一段第二段", reasoning.reasoning)
    }

    @Test
    fun `reused reasoning id starts fresh buffer`() {
        // 同一 id 再次 ReasoningStart：不能把上一段的缓冲拼回来
        val handler = StreamChunkHandler()
        var messages = listOf(userMessage())

        messages = handler.handle(messages, StreamChunk.ReasoningStart("r3"))
        messages = handler.handle(messages, StreamChunk.ReasoningDelta("r3", "旧的"))
        messages = handler.handle(messages, StreamChunk.ReasoningEnd("r3"))
        messages = handler.handle(messages, StreamChunk.ReasoningStart("r3"))

        val count = messages.last().parts.count { it is UIMessagePart.Reasoning }
        assertEquals("同 id 二次 Start 应新起一段", 2, count)
    }
}
