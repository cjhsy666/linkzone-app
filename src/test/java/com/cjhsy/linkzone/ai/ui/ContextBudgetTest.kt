package com.cjhsy.linkzone.ai.ui

import com.cjhsy.linkzone.ai.core.MessageRole
import com.cjhsy.linkzone.ai.provider.Model
import com.cjhsy.linkzone.ai.provider.resolveContextWindow
import com.cjhsy.linkzone.ai.provider.resolveInputTokenBudget
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 上下文截断的纯 JVM 测试。
 *
 * ## 为什么值得写
 *
 * 这一层是「流式一直超时」的止血带：服务端日志里单轮 prompt 已经涨到
 * 47 万 tokens，上游 prefill 一分钟以上，任何超时都先于第一个 token 触发。
 * 但截断一旦写错，代价比不截断更大：
 *
 *   - 丢掉第一条 system → 智能体人格与工具索引全丢，答非所问
 *   - 把检查点拼两遍 → prompt 里出现两段摘要，模型开始自我矛盾
 *   - 截断后一条业务消息都不剩 → 模型无从下手
 *
 * 各自一条用例。另外两条覆盖工具输出压缩（保留头尾 + 保留图片 part）。
 */
class ContextBudgetTest {

    private fun text(n: Int, ch: Char = 'a') = UIMessage(
        role = MessageRole.USER,
        parts = listOf(UIMessagePart.Text(ch.toString().repeat(n)))
    )

    private fun tool(callId: String, outLen: Int, executed: Boolean = true) = UIMessage(
        role = MessageRole.ASSISTANT,
        parts = listOf(
            UIMessagePart.Tool(
                toolCallId = callId,
                toolName = "workspace_shell",
                input = "{}",
                output = if (executed) listOf(UIMessagePart.Text("o".repeat(outLen))) else emptyList(),
            )
        )
    )

    @Test
    fun `未超预算时原样返回，system 不会重复`() {
        val msgs = listOf(UIMessage.system("sys"), text(10), text(10))
        val out = msgs.limitByBudget(maxChars = 1_000)
        assertEquals(3, out.size)
        assertEquals(1, out.count { it.role == MessageRole.SYSTEM })
    }

    @Test
    fun `超预算时 system 只出现一次`() {
        val msgs = listOf(
            UIMessage.system("S".repeat(50)),
            text(400, 'x'),
            text(400, 'y'),
            text(400, 'z'),
        )
        val out = msgs.limitByBudget(maxChars = 500)
        assertEquals(MessageRole.SYSTEM, out.first().role)
        assertEquals("system 不能被拼两遍", 1L, out.count { it.role == MessageRole.SYSTEM }.toLong())
        assertTrue("应保留最后一条", out.last().parts
            .filterIsInstance<UIMessagePart.Text>()
            .any { it.text.startsWith("z") })
        assertTrue(out.size < msgs.size)
    }

    @Test
    fun `超预算时的窗口能装下就好，且不短于一条`() {
        val msgs = listOf(
            UIMessage.system("sys"),
            text(4_000, 'a'), text(4_000, 'b'), text(4_000, 'c'),
        )
        val out = msgs.limitByBudget(maxChars = 500)
        assertTrue("必须真的截断", out.size < msgs.size)
        assertTrue("至少保留一条业务消息", out.count { it.role != MessageRole.SYSTEM } >= 1)
        assertEquals(MessageRole.SYSTEM, out.first().role)
    }

    @Test
    fun `检查点只出现一次`() {
        val checkpoint = UIMessage.system("<context_summary>old</context_summary>")
            .copy(isContextCheckpoint = true)
        val msgs = listOf(
            UIMessage.system("S".repeat(50)),
            checkpoint,
            text(400, 'a'), text(400, 'b'), text(400, 'c'),
        )
        val out = msgs.limitByBudget(maxChars = 300)
        assertEquals("检查点不能重复", 1L, out.count { it.isContextCheckpoint }.toLong())
    }

    @Test
    fun `工具输出超长时保留头尾并标注省略量`() {
        val big = tool("c", outLen = 20_000)
        val out = listOf(big).clampToolOutputs(maxCharsPerTool = 1_000).single()
        val tool = out.parts.single() as UIMessagePart.Tool
        // 必须取 .text：Text 是 data class，直接 joinToString 会拿到
        // 「Text(text=…, metadata=null)」的 toString()，长度断言会全错。
        val text = tool.output.filterIsInstance<UIMessagePart.Text>().joinToString("") { it.text }
        val dbg = "len=${text.length} parts=${tool.output.size} head=「${text.take(16)}」tail=「${text.takeLast(16)}」"
        assertTrue("应被截断：$dbg", text.length < 20_000)
        assertTrue("应标注省略：$dbg", text.contains("chars omitted"))
        assertTrue("应保留头部：$dbg", text.startsWith("o"))
        assertTrue("应保留尾部：$dbg", text.endsWith("o"))
        // 总量应落在 maxCharsPerTool + 标记文本 的量级内，而不是把 20KB 原样带过去
        assertTrue("压缩后不应超过预算太多：$dbg", text.length <= 1_200)
    }

    @Test
    fun `最后一条用户消息即使超预算也会保留`() {
        // dshgo 的 latestUser 规则：最后一条 user 是本次请求要回答的东西。
        // 丢掉它模型就会答非所问——这比预算超一点严重得多。
        val msgs = listOf(
            UIMessage.system("sys"),
            text(2_000, 'a'),
            text(2_000, 'b'),
            text(2_000, 'c'),   // 最后一条 user，单个就远超预算
        )
        val out = msgs.limitByBudget(maxChars = 500)
        assertTrue(
            "最后一条用户消息不能被裁掉：size=${out.size} roles=${out.map { it.role }}",
            out.any { it.role == MessageRole.USER },
        )
        // 必须保留的是**最后那条**（c），不是任意一条 user
        assertTrue(
            "保留的应是最后一条 user",
            out.last().parts.filterIsInstance<UIMessagePart.Text>().any { it.text.startsWith("c") },
        )
    }

    @Test
    fun `预算换算按保守系数折算且不低于下限`() {
        // 折算系数：2.5 字符/token（不是英文惯用的 4，否则预算虚高近一倍）
        assertEquals("10000 token → 25000 字符", 25_000, charBudgetFor(10_000))
        assertEquals("20000 token → 50000 字符", 50_000, charBudgetFor(20_000))
        // 下限：函数里有 coerceAtLeast(4000)，所以 1000 token 的 2500 会被抬到 4000。
        // 这条断言同时也是「改下限」的哨兵——下限变了这里会失败。
        assertEquals("小预算抬到 4000 下限", 4_000, charBudgetFor(1_000))
        assertTrue("极小预算要有下限", charBudgetFor(0) >= 4_000)
        assertTrue("负数预算要有下限", charBudgetFor(-100) >= 4_000)
    }

    @Test
    fun `大窗口模型不会把预算放到受延迟限制之上`() {
        // 1M 窗口若用满会是 85 万 token → prefill 50 秒级 → 重新撞上游超时。
        // 所以必须有延迟上限，哪怕模型能吃下。
        val big = Model(modelId = "deepseek-v4.1-flash", contextTokens = 999_999)
        val budget = big.resolveInputTokenBudget()
        assertTrue("1M 模型预算不能超上限：实际 $budget", budget <= 200_000)
        assertTrue("但也要足够用", budget >= 100_000)
    }

    @Test
    fun `小窗口模型按真实窗口收紧`() {
        val small = Model(modelId = "some-32k-model", contextTokens = 32_000)
        val budget = small.resolveInputTokenBudget()
        assertTrue("32k 模型预算应远小于 128k 默认：实际 $budget", budget < 100_000)
        assertTrue("但仍要给足输出预留：实际 $budget", budget in 1_000..30_000)
    }

    @Test
    fun `未填窗口时回落到默认值`() {
        val unknown = Model(modelId = "totally-unknown-model-xyz", contextTokens = 0)
        assertEquals("未知模型用 128k 兜底", 128_000, unknown.resolveContextWindow())
        // 显式填写优先于注册表
        val explicit = Model(modelId = "deepseek-v4.1-flash", contextTokens = 64_000)
        assertEquals("用户填写优先", 64_000, explicit.resolveContextWindow())
    }

    @Test
    fun `短工具输出保持不变`() {
        val small = tool("c", outLen = 100)
        val out = listOf(small).clampToolOutputs(maxCharsPerTool = 1_000).single()
        val tool = out.parts.single() as UIMessagePart.Tool
        val text = tool.output.filterIsInstance<UIMessagePart.Text>().joinToString("") { it.text }
        assertEquals(
            "短输出必须原样保留：parts=${tool.output.size} len=${text.length} text=「${text.take(40)}」",
            "o".repeat(100),
            text,
        )
    }
}
