package com.cjhsy.linkzone.ai.exec

import com.cjhsy.linkzone.ai.core.InputSchema
import com.cjhsy.linkzone.ai.core.MessageRole
import com.cjhsy.linkzone.ai.core.Tool
import com.cjhsy.linkzone.ai.ui.StreamChunk
import com.cjhsy.linkzone.ai.ui.UIMessage
import com.cjhsy.linkzone.ai.ui.UIMessagePart
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 本地执行引擎的纯 JVM 测试（不需要 Android 设备）。
 *
 * ## 为什么值得写
 *
 * 引擎是整个本机能力的核心循环，但此前零覆盖。下面每条用例都对应一个
 * **真实发生过的 bug**，而不是为了凑覆盖率的形状：
 *
 *   - 步数 off-by-one：`if (++steps > max)` 让 32 实际上只允许 31 次，
 *     且撞上限时脚注显示 33 —— 同一条消息里两个数字互相矛盾。
 *   - 首包前重试：服务端 prefill 超时时，已跑完的工具结果不能白丢；
 *     但一旦已经吐过正文，再重跑会让回答变成两遍。
 *   - 中断标记：`isInterrupted()` 恒 false 时，`ExecutionResult.interrupted`
 *     和 `Finished(interrupted)` 都是假话。
 *   - 续写：`continueFromText` 必须拼在外层结果里，否则点「继续生成」
 *     后 UI 只剩新增的那半截。
 */
class LocalExecutionEngineTest {

    // ---------- 假 Host ----------

    /**
     * 按脚本依次返回若干段流。每段流要么正常吐文本，要么抛异常。
     *
     * @param scripts 每项是 (是否抛异常, 文本, 是否请求工具)
     */
    private class ScriptedHost(
        private val scripts: List<Script>,
        private val interrupted: Boolean = false,
        private val execOutput: String = "{\"ok\":true}",
        /**
         * 可控时钟（毫秒步进）。null = 用真实时间。
         *
         * 需要它是因为 TTFT 断言不能依赖真实时钟：测试里 emit 是瞬间完成的，
         * 真实时钟下 ttft 恒为 0，无法区分「记录了」和「没记录」。
         */
        private val clock: (() -> Long)? = null,
    ) : ExecutionHost {

        /** 每次调用 now() 前进 [clockStepMs]，模拟时间流逝 */
        private var fakeNow = 0L
        private val clockStepMs = 10L

        override fun now(): Long =
            clock?.let { fakeNow += clockStepMs; fakeNow } ?: System.currentTimeMillis()
        var streamCalls = 0
            private set
        var executedBatches = 0
            private set

        data class Script(
            val text: String = "",
            val throwsBeforeAnyToken: Boolean = false,
            val callTool: Boolean = false,
            val throwsAfterText: Boolean = false,
        )

        override suspend fun stream(
            messages: List<UIMessage>,
            tools: List<Tool>,
        ): Flow<StreamChunk> {
            val script = scripts[minOf(streamCalls, scripts.lastIndex)]
            streamCalls++
            return flow {
                if (script.throwsBeforeAnyToken) {
                    throw java.io.IOException("upstream prefill timeout")
                }
                if (script.text.isNotEmpty()) {
                    emit(StreamChunk.TextStart("t1"))
                    emit(StreamChunk.TextDelta("t1", script.text))
                    emit(StreamChunk.TextEnd("t1"))
                }
                if (script.callTool) {
                    // 每轮必须用不同的 toolCallId：真实 provider 不会重复，
                    // 复用同一个 id 会被 StreamChunkHandler 当成「已存在」而跳过，
                    // 引擎就看不到待执行工具、直接正常结束（测试会误判成上限没生效）。
                    val callId = "call-$streamCalls"
                    emit(StreamChunk.ToolCallStart(callId, "demo_tool"))
                    emit(StreamChunk.ToolCallDelta(callId, inputDelta = "{}"))
                }
                if (script.throwsAfterText) {
                    throw java.io.IOException("connection reset")
                }
                emit(StreamChunk.Finish(finishReason = "stop"))
            }
        }

        override suspend fun executeTools(
            calls: List<UIMessagePart.Tool>,
        ): List<UIMessagePart.Tool> {
            executedBatches++
            return calls.map { it.copy(output = listOf(UIMessagePart.Text(execOutput))) }
        }

        override fun isInterrupted(): Boolean = interrupted
    }

    private fun demoTool() = Tool(
        name = "demo_tool",
        description = "demo",
        parameters = { InputSchema.Obj(properties = kotlinx.serialization.json.JsonObject(emptyMap())) },
        execute = { listOf(UIMessagePart.Text("{\"ok\":true}")) },
    )

    private fun spec(
        messages: List<UIMessage> = listOf(
            UIMessage.system("you are a test"),
            UIMessage.user("hi"),
        ),
        tools: List<Tool> = emptyList(),
        maxToolSteps: Int = 8,
        continueFromText: String = "",
    ) = ExecutionSpec(
        convId = "conv",
        botMessageId = "bot",
        modelId = "test-model",
        messages = messages,
        tools = tools,
        maxToolSteps = maxToolSteps,
        continueFromText = continueFromText,
    )

    // ---------- 用例 ----------

    /**
     * 一轮无工具的回答：steps 必须等于真实的模型调用次数（1），
     * 旧实现里会多算成 2。
     */
    @Test
    fun `single text round reports exactly one step`() = runBlocking {
        val host = ScriptedHost(listOf(ScriptedHost.Script(text = "hello")))
        val result = LocalExecutionEngine().run(spec(), host) {}

        assertEquals(1, result.steps)
        assertEquals("hello", result.text)
        assertNull(result.notice)
        assertEquals(1, host.streamCalls)
    }

    /**
     * 撞到工具步数上限：steps 必须正好等于上限，notice 里的数字也必须一致。
     *
     * 旧实现 `if (++steps > max)` 会跑成 steps = max + 1，
     * 于是气泡脚注写「33 步」而提示语写「超过 32」。
     */
    @Test
    fun `step limit is exact and notice matches the limit`() = runBlocking {
        val host = ScriptedHost(
            listOf(ScriptedHost.Script(text = "x", callTool = true)),
        )
        val result = LocalExecutionEngine().run(
            spec(tools = listOf(demoTool()), maxToolSteps = 2),
            host,
        ) {}

        assertEquals(2, result.steps)
        assertNotNull(result.notice)
        assertTrue(
            "notice 应带上真正生效的上限，实际=${result.notice}",
            result.notice!!.contains("2"),
        )
        // 上限 2 = 最多两轮模型调用 + 两批工具执行
        assertEquals(2, host.streamCalls)
        assertEquals(2, host.executedBatches)
    }

    /**
     * 首包前失败应当重试，且重试成功后不应留下任何「失败」痕迹。
     */
    @Test
    fun `retries when stream fails before producing any token`() = runBlocking {
        val host = ScriptedHost(
            listOf(
                ScriptedHost.Script(throwsBeforeAnyToken = true),
                ScriptedHost.Script(text = "recovered"),
            ),
        )
        val result = LocalExecutionEngine().run(spec(), host) {}

        assertEquals("recovered", result.text)
        assertNull(result.notice)
        assertEquals(2, host.streamCalls)
    }

    /**
     * 已经吐过正文后再失败：禁止重试（否则回答会出现两遍），
     * 但已生成的内容必须完整保留并转成 notice。
     */
    @Test
    fun `does not retry after content was produced and keeps the partial text`() = runBlocking {
        val host = ScriptedHost(
            listOf(
                ScriptedHost.Script(text = "partial", throwsAfterText = true),
            ),
        )
        val result = LocalExecutionEngine().run(spec(), host) {}

        assertEquals("partial", result.text)
        assertNotNull("失败必须上报为 notice，否则用户只看到「突然停了」", result.notice)
        assertEquals("内容已产出后不能再重跑", 1, host.streamCalls)
    }

    /**
     * 中断标记必须一路传到返回值与 Finished 事件。
     */
    @Test
    fun `interrupted flag reaches result and finished event`() = runBlocking {
        val host = ScriptedHost(listOf(ScriptedHost.Script(text = "hi")), interrupted = true)
        var finished: ExecutionEvent.Finished? = null
        val result = LocalExecutionEngine().run(spec(), host) { event ->
            if (event is ExecutionEvent.Finished) finished = event
        }

        assertTrue(result.interrupted)
        assertTrue("Finished 与 result 必须说同一件事", finished!!.interrupted)
    }

    /**
     * 续写：结果正文 = 已有正文 + 新增量，且返回值要带上原来那段。
     */
    @Test
    fun `continue mode prefixes the existing text`() = runBlocking {
        val host = ScriptedHost(listOf(ScriptedHost.Script(text = "tail")))
        val result = LocalExecutionEngine().run(
            spec(continueFromText = "head-"),
            host,
        ) {}

        assertEquals("head-tail", result.text)
    }

    /**
     * 工具输出为空时，引擎不能把它当成「未执行」再跑一遍。
     *
     * 这条防的是 `isExecuted = output.isNotEmpty()` 的语义陷阱：
     * 调用方负责补占位，引擎只验证「有输出就不再 pending」。
     */
    @Test
    fun `executed tools are not re-run in the next round`() = runBlocking {
        // 第一轮请求工具，第二轮直接给结论
        val host = ScriptedHost(
            listOf(
                ScriptedHost.Script(text = "let me check", callTool = true),
                ScriptedHost.Script(text = "done"),
            ),
        )
        val result = LocalExecutionEngine().run(
            spec(tools = listOf(demoTool()), maxToolSteps = 8),
            host,
        ) {}

        assertEquals("工具只应执行一批", 1, host.executedBatches)
        // 多步循环里文本累积在同一条助手消息上，result.text 是两轮正文的拼接
        assertTrue("第二轮结论必须出现，实际=${result.text}", result.text.contains("done"))
        assertEquals(2, result.steps)
    }

    /**
     * 引擎不能抛异常给调用方：失败必须转成 Failed 事件 + notice，
     * 因为调用方要在 finally 里落库已生成内容。
     */
    @Test
    fun `never throws except cancellation`() = runBlocking {
        val host = ScriptedHost(
            listOf(ScriptedHost.Script(throwsBeforeAnyToken = true)),
        )
        var failed: ExecutionEvent.Failed? = null
        // 重试次数耗尽后仍失败
        val result = LocalExecutionEngine().run(spec(), host) { event ->
            if (event is ExecutionEvent.Failed) failed = event
        }

        assertNotNull(failed)
        assertNotNull(result.notice)
        assertFalse(result.interrupted)
    }

    // ---------- steering / 重试可见 / 逐步计时 ----------

    /**
     * 插话必须进入**正在跑的这一轮**的上下文，而不是等下一轮。
     *
     * 断言点放在「工具执行之后那次 stream 调用看到的 messages」上：
     * 只有真的把插话追加进了 messages，第二轮模型才看得到。
     */
    @Test
    fun `steer text reaches the next step within the same turn`() = runBlocking {
        var seenInSecondStep: List<String> = emptyList()
        val scripts = listOf(
            ScriptedHost.Script(text = "step1", callTool = true),
            ScriptedHost.Script(text = "step2 done"),
        )
        var calls = 0
        val host = object : ExecutionHost {
            override suspend fun stream(
                messages: List<UIMessage>,
                tools: List<Tool>,
            ): Flow<StreamChunk> {
                val idx = calls++
                if (idx == 1) {
                    // 第二轮（工具跑完之后）应当能看到插话
                    seenInSecondStep = messages.map { it.toText() }
                }
                val script = scripts[minOf(idx, scripts.lastIndex)]
                return flow {
                    if (script.text.isNotEmpty()) {
                        emit(StreamChunk.TextStart("t"))
                        emit(StreamChunk.TextDelta("t", script.text))
                        emit(StreamChunk.TextEnd("t"))
                    }
                    if (script.callTool) {
                        emit(StreamChunk.ToolCallStart("c$idx", "demo_tool"))
                        emit(StreamChunk.ToolCallDelta("c$idx", inputDelta = "{}"))
                    }
                    emit(StreamChunk.Finish(finishReason = "stop"))
                }
            }

            override suspend fun executeTools(
                calls: List<UIMessagePart.Tool>,
            ): List<UIMessagePart.Tool> =
                calls.map { it.copy(output = listOf(UIMessagePart.Text("ok"))) }
        }

        var taken = false
        val result = LocalExecutionEngine().run(
            spec(tools = listOf(demoTool())).copy(
                // 第 1 步取走插话 → 第 2 步的上下文里应能见到它
                steerProvider = {
                    if (taken) emptyList() else {
                        taken = true
                        listOf(UIMessage.user("改用 Go 写"))
                    }
                },
            ),
            host,
        ) {}

        assertTrue(
            "插话必须出现在第 2 步的上下文里，实际上下文=${seenInSecondStep}",
            seenInSecondStep.any { it.contains("改用 Go 写") },
        )
        assertEquals(2, result.steps)
    }

    /**
     * 重试必须发出一条 Retrying 事件：否则用户只看到「卡了一下然后突然出字」。
     */
    @Test
    fun `retry emits a visible event with attempt counters`() = runBlocking {
        val host = ScriptedHost(
            listOf(
                ScriptedHost.Script(throwsBeforeAnyToken = true),
                ScriptedHost.Script(text = "ok"),
            ),
        )
        val retries = mutableListOf<ExecutionEvent.Retrying>()
        LocalExecutionEngine().run(spec(), host) { event ->
            if (event is ExecutionEvent.Retrying) retries += event
        }

        assertEquals(1, retries.size)
        assertEquals(1, retries[0].attempt)
        assertEquals(2, retries[0].maxRetries)
        assertTrue("退避时长必须为正，否则会立刻撞同一个拥塞", retries[0].delayMs > 0)
        assertTrue("失败原因要带上，UI 侧才能翻译成用户能读的话", retries[0].reason.isNotBlank())
    }

    /**
     * 逐步明细：一步纯文本 + 一步带工具，必须各记一条，且步号连续。
     */
    @Test
    fun `step spans record each step with tool counts`() = runBlocking {
        val host = ScriptedHost(
            listOf(
                ScriptedHost.Script(text = "a", callTool = true),
                ScriptedHost.Script(text = "b"),
            ),
        )
        val result = LocalExecutionEngine().run(
            spec(tools = listOf(demoTool())),
            host,
        ) {}

        assertEquals(2, result.stepSpans.size)
        assertEquals(listOf(1, 2), result.stepSpans.map { it.step })
        assertEquals("第 1 步调了一次工具", 1, result.stepSpans[0].toolCalls)
        assertEquals("第 2 步是纯模型步", 0, result.stepSpans[1].toolCalls)
        assertTrue("耗时必须 >= 0", result.stepSpans.all { it.durationMs >= 0 })
    }

    /**
     * 首字延迟必须落在本步内，且工具步小于总时长。
     *
     * 这条防的是「ttft 记成总时长」这类退化：把 stepStartedAt 到结束的差值
     * 误当成 ttft，界面上会显示「第 1 步 3 秒 · 首字 3 秒」——首字延迟
     * 和总耗时永远相等，这个数字就完全失去了意义。
     */
    @Test
    fun `step spans carry ttft within the step`() = runBlocking {
        val host = ScriptedHost(
            listOf(ScriptedHost.Script(text = "hello")),
            clock = { 0L },
        )
        val result = LocalExecutionEngine().run(spec(), host) {}

        val span = result.stepSpans.single()
        assertTrue("TTFT 必须 > 0（可控时钟下应有值）", span.ttftMs > 0)
        assertTrue(
            "TTFT 不能超过该步总耗时（否则是口径写错了）",
            span.ttftMs <= span.durationMs,
        )
    }

    /**
     * seq 是插入序：同一毫秒的两条消息，seq 决定先后。
     *
     * 这条防的是「用 id（UUID）决序」——UUID 字典序随机，
     * 用户消息可能排到自己的回答后面。
     */
    @Test
    fun `message order breaks ties by seq not by id`() {
        fun msg(id: String, ts: Long, seq: Long) =
            com.cjhsy.linkzone.data.model.MessageItem(
                id = id, timestamp = ts, seq = seq,
            )
        // id 故意反向：z 开头的 seq 更小
        val user = msg(id = "zzz", ts = 1000, seq = 1)
        val bot = msg(id = "aaa", ts = 1000, seq = 2)
        val sorted = listOf(bot, user).sortedWith(
            com.cjhsy.linkzone.ui.chat.MESSAGE_ORDER
        )
        assertEquals(
            "同毫秒时按 seq 排（用户消息在前），而不是按 id 字典序",
            listOf("zzz", "aaa"), sorted.map { it.id },
        )
    }

    /**
     * 工具参数流式可见：模型逐块吐参数时，卡片必须跟着长。
     *
     * # 这条防的是什么
     *
     * 之前参数只在工具执行完后才变成 tool 段——用户在模型凑 2KB 参数的
     * 那十几秒里什么都看不到。dsh-go 有 `ToolStatus.streaming` 专门表达它。
     *
     * 断言三件事：
     *  1. 至少上报过一次 `streaming` 状态的卡片
     *  2. 参数是**增量**的（后一次比前一次长），而不是只在最后给一次全文
     *  3. 派发后状态变为 `running`（用户能区分「模型在想」和「工具在跑」）
     */
    @Test
    fun `tool arguments stream into visible cards while generating`() = runBlocking {
        val deltas = listOf("{\"path\":", "\"a.txt\",", "\"content\":\"hi\"}")
        val host = ToolStreamingHost(deltas)

        val streamingInputs = mutableListOf<String>()
        val statuses = mutableSetOf<String>()
        LocalExecutionEngine().run(spec(tools = listOf(demoTool())), host) { event ->
            if (event is ExecutionEvent.ToolsStreaming) {
                event.calls.forEach {
                    statuses += it.status
                    if (it.status == "streaming") streamingInputs += it.input
                }
            }
        }

        assertTrue("必须出现 streaming 状态的卡片", "streaming" in statuses)
        assertTrue(
            "参数生成期必须至少有 2 次增量上报（否则等于没有流式），实际=$streamingInputs",
            streamingInputs.size >= 2,
        )
        val lengths = streamingInputs.map { it.length }
        assertTrue(
            "参数长度必须单调递增，实际=$lengths",
            lengths.zipWithNext().all { (a, b) -> b > a },
        )
        assertTrue("最终参数必须包含全部片段", streamingInputs.last().contains("hi"))
        assertTrue(
            "工具派发后必须出现 running 状态，否则用户分不清「模型在想」和「工具在跑」",
            "running" in statuses,
        )
    }

    /**
     * 空 delta 不能产生额外上报。
     *
     * # 为什么期望是 2 而不是 1
     *
     * 真实序列是：`ToolCallStart`（参数为空）→ `"{}"`（长度 0→2）。
     * 这是**两次真实变化**，都该上报。随后 5 个空 delta 一次都不该上报——
     * 如果没去重，总数会变成 7，界面上就是参数「卡住却每 40ms 抖一下」。
     *
     * 这条防的正是「把空 delta 当成变化」：参数生成后期常有一大段
     * 空的 `ToolCallDelta`（provider 在做别的收尾），不去重会让气泡空转。
     */
    @Test
    fun `empty tool deltas do not cause extra emissions`() = runBlocking {
        // 首块有效，随后 5 个空 delta（参数不再变化）
        val host = ToolStreamingHost(listOf("{}", "", "", "", "", ""))

        var streamingEvents = 0
        LocalExecutionEngine().run(spec(tools = listOf(demoTool())), host) { event ->
            if (event is ExecutionEvent.ToolsStreaming &&
                event.calls.any { it.status == "streaming" }
            ) streamingEvents++
        }
        // 2 次真实变化（空 → "{}"）；若有 7 次，说明空 delta 被当真了
        assertEquals(
            "空 delta 不应产生额外上报（期望 2 次真实变化，实际 $streamingEvents 次）",
            2, streamingEvents,
        )
    }

    /**
     * 假 host：第一轮逐块吐工具参数，第二轮吐纯文本收尾。
     *
     * 用 `streamCalls` 而不是看消息内容来区分轮次——后者依赖
     * 「助手消息已存在」这种间接信号，参数一多就容易写错。
     */
    private class ToolStreamingHost(private val deltas: List<String>) : ExecutionHost {
        private var streamCalls = 0

        override suspend fun stream(
            messages: List<UIMessage>,
            tools: List<Tool>,
        ): Flow<StreamChunk> {
            val round = streamCalls++
            return flow {
                if (round == 0) {
                    emit(StreamChunk.ToolCallStart("c1", "demo_tool"))
                    deltas.forEach { d -> emit(StreamChunk.ToolCallDelta("c1", inputDelta = d)) }
                    emit(StreamChunk.Finish(finishReason = "tool_calls"))
                } else {
                    emit(StreamChunk.TextStart("t"))
                    emit(StreamChunk.TextDelta("t", "done"))
                }
            }
        }

        override suspend fun executeTools(
            calls: List<UIMessagePart.Tool>,
        ): List<UIMessagePart.Tool> =
            calls.map { it.copy(output = listOf(UIMessagePart.Text("ok"))) }
    }
}
