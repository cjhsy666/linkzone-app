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
}
