package com.cjhsy.linkzone.ai.exec

import com.cjhsy.linkzone.ai.core.MessageRole
import com.cjhsy.linkzone.ai.core.TokenUsage
import com.cjhsy.linkzone.ai.ui.StreamChunk
import com.cjhsy.linkzone.ai.ui.UIMessage
import com.cjhsy.linkzone.ai.ui.UIMessageAnnotation
import com.cjhsy.linkzone.ai.ui.UIMessagePart
import kotlinx.coroutines.CancellationException

/** 首包前允许的重试次数。只覆盖「一个 token 都没吐出来」的情况。 */
private const val MAX_PRE_TOKEN_RETRIES = 2

/**
 * 本地生成引擎：跑完一整轮「模型 → 工具 → 模型 → …」的循环。
 *
 * # 与 ChatViewModel 的分工
 *
 * | | 引擎 | ViewModel |
 * |---|---|---|
 * | 生成循环 | ✓ | |
 * | 工具循环 | ✓ | |
 * | 用量累计 | ✓ | |
 * | 审批 UI | | ✓（经 [ExecutionHost] 转进来） |
 * | 会话列表 | | ✓ |
 * | 落库 | | ✓（拿 [ExecutionResult]） |
 *
 * # 为什么事件与返回值并存
 *
 * 事件是**过程**（实时渲染，可节流、可丢帧）；
 * [ExecutionResult] 是**结果**（落库，必须完整）。
 * 只用 Flow 的话，调用方拿到最后一条事件时仍不知道完整文本，
 * 得自己再累加一遍——等于把引擎内的聚合复制出去。
 *
 * # 线程
 *
 * 引擎不切线程，由调用方在 IO 上下文执行。
 *
 * # 不做的事
 *
 * - 不判断「是不是当前会话」（由调用方在 sink 里决定要不要渲染）
 * - 不重试已完成部分的生成（只在首包前重试，见 [run] 里的内层循环）
 * - 不保存（返回值交给调用方）
 */
class LocalExecutionEngine {

    /**
     * 执行一次完整生成。
     *
     * 除 [CancellationException] 外不抛异常：
     * 失败会转成 [ExecutionEvent.Failed] 并写进返回值的 notice，
     * 因为调用方必须在 `finally` 里收尾落库，此时已生成的内容不能丢。
     */
    suspend fun run(
        spec: ExecutionSpec,
        host: ExecutionHost,
        sink: EventSink,
    ): ExecutionResult {
        sink(ExecutionEvent.Started(spec.convId, spec.botMessageId))

        var messages = spec.messages
        var latestText = ""
        var latestThinking = ""
        val sourceMap = LinkedHashMap<String, String>()
        val imageUrls = mutableListOf<String>()
        var steps = 0
        var thinkingStartedAt = 0L
        var thinkingEndedAt = 0L
        var notice: String? = null
        var totalUsage = TokenUsage()
        val stepSpans = mutableListOf<StepSpan>()

        // 节流：只在要刷 UI 的那一帧才做全文拼接（O(n)）。
        // 每个 chunk 都拼会让长回复变成 O(n²)，主线程掉帧。
        var lastEmitAt = 0L
        var lastEmittedText = ""
        var lastEmittedThinking = ""
        /**
         * 上一次已上报的「工具参数快照」签名。
         *
         * 参数是逐 token 增长的，每个 chunk 都发事件会让 UI 每帧重建整个气泡。
         * 用长度 + 名字拼成签名，只有实际变化时才发——长参数生成期间大约
         * 每收到一个 token 变一次，正好是用户希望看到「在长」的粒度。
         */
        var lastToolSignature = ""

        try {
            while (true) {
                // 先判后增：steps 的语义是「已经发起的模型调用次数」。
                // 旧写法 `if (++steps > max)` 有两个后果：
                //   1. max = 32 时实际只允许 31 次（多算了 1 次）；
                //   2. 撞上限那一刻 steps 已经是 33，落库脚注写「33 步」，
                //      而提示语写「超过 32」——同一条消息上两个数字自相矛盾。
                if (steps >= spec.maxToolSteps) {
                    // 不含「已中止」：这条会被调用方渲染成「已终止：<reason>」，
                    // 自己再带一个「已中止」会变成「已终止：…，已中止」。
                    notice = "工具调用步数超过 ${spec.maxToolSteps}"
                    break
                }
                steps++
                val stepStartedAt = host.now()
                // 实时轨迹：这一步开始了。
                // 必须在发请求之前 sink —— 面板据此立刻长出「第 N 步·进行中」，
                // 而不是等这一步跑完才出现（生成中面板要能看到前几步各花了多久）。
                sink(ExecutionEvent.StepStarted(step = steps, startedAt = stepStartedAt))
                // 首 token 延迟：本步第一次出现内容（正文或思考）的时刻。
                // 0 = 还没出字。重试不重置——用户等的是第一次，重试是额外成本。
                var firstTokenAt = 0L
                // 新一步的工具签名要与上一步隔离：否则上一步的签名残留会让
                // 本步同名同长度参数的卡片被认为「没变化」而不上报。
                lastToolSignature = ""
                // 生成中插话：用户在本轮运行期间发的新消息，在**这一步**就带上。
                //
                // 放在 steps++ 之后、发起请求之前：语义是「这一轮的下一个 step 生效」，
                // 与 dsh-go 的 next-step inbox 一致。如果放在循环开头之外，
                // 用户在一轮工具执行期间插的话就只能等整轮结束。
                runCatching { spec.steerProvider() }.getOrNull()
                    ?.takeIf { it.isNotEmpty() }
                    ?.let { steer ->
                        messages = messages + steer
                        // 插话可能改变方向：之前累积的正文已经不代表最终答案，
                        // 但**不能清空**——用户已经看到的文字不能凭空中消失。
                        // 只重置「本轮尝试基线」，让重试判定与展示都跟着新上下文走。
                    }
                // 首包前失败重试。
                //
                // 为什么必要：服务端在 prefill 超大上下文时可能先触发上游超时，
                // 此时本轮一个 token 都还没吐出来。上一次的工具结果仍完整躺在
                // messages 里，直接重跑往往就能成功——不重试的话，用户前面跑完的
                // 五个工具调用会被白白丢掉，只能整轮重发（然后再次超时）。
                //
                // 只在「本轮还没有新正文」时重试：一旦已有内容再重跑，会把半截
                // 回答变成两遍，用户看到的是重复文本。
                val textBeforeAttempt = latestText
                val thinkingBeforeAttempt = latestThinking
                var streamAttempt = 0
                while (true) {
                    // 每次尝试都用全新的 handler：它带 part 索引状态，
                    // 复用会把上一条失败流的索引带进新流。
                    val snapshot = messages
                    val handler = com.cjhsy.linkzone.ai.ui.StreamChunkHandler(null)
                    // 先合并连续 delta 再交给 handler：一次 6000 字回复约 1500 个
                    // delta，逐个 handle 就是 1500 次全文复制（O(n²)）。
                    // 合并后同样长度的回复只产生约 `length / 24` 次复制。
                    //
                    // 声明在 try 之外：catch 分支要把缓冲里压着的尾巴吐出来，
                    // 否则断线时最后几十个字会随异常一起消失。
                    val coalescer = StreamChunkCoalescer()
                    // 消费单个「已合并」chunk。抽成带标签的 lambda 而不是继续写在
                    // 回调里，是因为原来用 `return@streamWithIdleTimeout` 提前返回；
                    // 现在多了一层合并，提前返回必须落在这一层——否则一次
                    // 「还没到节流点」会连带丢掉同批后续 chunk。
                    val deliver: suspend (StreamChunk) -> Unit = deliver@{ chunk ->
                        messages = handler.handle(messages, chunk)
                        val now = host.now()

                        val due = chunk is StreamChunk.Finish ||
                            now - lastEmitAt >= streamThrottleMs(latestText.length)
                        if (!due) return@deliver

                        lastEmitAt = now
                        val last = messages.lastOrNull()
                        if (last == null || last.role != MessageRole.ASSISTANT) {
                            return@deliver
                        }

                        val tail = last.toText()
                        latestText = if (spec.continueFromText.isNotEmpty()) {
                            spec.continueFromText + tail
                        } else {
                            tail
                        }
                        latestThinking = last.parts
                            .filterIsInstance<UIMessagePart.Reasoning>()
                            .joinToString("") { it.reasoning }

                        // 联网搜索来源：按 url 去重累积
                        last.annotations
                            .filterIsInstance<UIMessageAnnotation.UrlCitation>()
                            .forEach { c ->
                                if (c.url.isNotBlank()) sourceMap.putIfAbsent(c.url, c.title)
                            }

                        // 工具参数流式可见：模型正在凑参数时就把卡片推出去。
                        //
                        // 位置在节流窗口**内**（上面 `due` 已放行），这正是想要的粒度：
                        // 40ms 一帧足够让参数「长」得连续，又不会每个 token 都重建气泡。
                        // 参数生成期常常长时间没有正文变化，若只在正文变化时上报，
                        // 整段都会是空白 —— 那正是本功能要消除的体验。
                        // 再用 lastToolSignature 去重，重复帧不产生额外重组。
                        val streamingTools = last.getTools().filter { !it.isExecuted }
                        if (streamingTools.isNotEmpty()) {
                            val signature = streamingTools.joinToString("|") {
                                "${it.toolCallId}:${it.toolName}:${it.input.length}"
                            }
                            if (signature != lastToolSignature) {
                                lastToolSignature = signature
                                sink(
                                    ExecutionEvent.ToolsStreaming(
                                        streamingTools.map { t ->
                                            ToolPreview(
                                                callId = t.toolCallId,
                                                name = t.toolName,
                                                input = t.input,
                                                status = "streaming",
                                            )
                                        }
                                    )
                                )
                            }
                        }

                        // 思考计时：首个思考片段开始，正文出现即结束
                        if (latestThinking.isNotBlank() && thinkingStartedAt == 0L) {
                            thinkingStartedAt = now
                        }
                        if (latestText.isNotBlank() && latestThinking.isNotBlank() &&
                            thinkingEndedAt == 0L
                        ) {
                            thinkingEndedAt = now
                        }

                        // 无内容变化（usage / 元数据 / 空 delta）不打扰 UI
                        if (latestText != lastEmittedText) {
                            lastEmittedText = latestText
                            sink(ExecutionEvent.TextUpdate(latestText))
                        }
                        if (latestThinking != lastEmittedThinking) {
                            lastEmittedThinking = latestThinking
                            sink(ExecutionEvent.ThinkingUpdate(latestThinking))
                        }
                    }

                    try {
                        host.streamWithIdleTimeout(snapshot, spec.tools, spec.idleTimeoutMs) { chunk ->
                            // TTFT 在**原始 chunk 到达**时记，而不是等合并后看 handler 内容：
                            // 合并器会把约 24 个字符攒成一次交付，放在后面判断会让
                            // 首字延迟系统性偏大一个合并窗口。思考首字也算首 token。
                            if (firstTokenAt == 0L) {
                                val hasText = when (chunk) {
                                    is StreamChunk.TextDelta -> chunk.text.isNotEmpty()
                                    is StreamChunk.ReasoningDelta -> chunk.text.isNotEmpty()
                                    else -> false
                                }
                                if (hasText) firstTokenAt = host.now()
                            }
                            coalescer.accept(chunk).forEach { deliver(it) }
                        }
                        // 流正常结束：尾巴上不足一窗的文字必须交付，
                        // 否则「最后几个字」会随响应一起消失。
                        coalescer.flush().forEach { deliver(it) }
                        break

                    } catch (e: CancellationException) {
                        throw e
                    } catch (e: Exception) {
                        // 缓冲里可能还压着几十个字没交付（合并窗口未满）。
                        // 不在这里吐出来，它们会随异常一起丢掉——用户看到的是
                        // 「明明已经出字了，断线后那一段却消失了」。
                        runCatching { coalescer.flush().forEach { deliver(it) } }
                        // 先把这一轮已经收到的内容同步出来。
                        // 节流只在 throttleMs 到期那一帧才写 latestText，
                        // 所以「流吐了一半然后连接断」时 latestText 可能还是空——
                        // 用户看到的就是「明明有字，结束时却什么都没留下」。
                        // messages 里是 handler 逐 chunk 合并的权威内容。
                        val lastAssistant = messages.lastOrNull()
                            ?.takeIf { it.role == MessageRole.ASSISTANT }
                        if (lastAssistant != null) {
                            val tail = lastAssistant.toText()
                            val merged = if (spec.continueFromText.isNotEmpty()) {
                                spec.continueFromText + tail
                            } else {
                                tail
                            }
                            if (merged.length >= latestText.length) {
                                latestText = merged
                                latestThinking = lastAssistant.parts
                                    .filterIsInstance<UIMessagePart.Reasoning>()
                                    .joinToString("") { it.reasoning }
                                    .ifBlank { latestThinking }
                            }
                        }
                        // 已产生新正文就放弃重试，交给外层转成 Failed
                        val produced = lastAssistant?.toText().orEmpty()
                        val hasNewContent = produced.isNotBlank() && produced != textBeforeAttempt
                        if (hasNewContent || streamAttempt >= MAX_PRE_TOKEN_RETRIES) throw e
                        streamAttempt++
                        // 线性退避：立刻重连往往撞在同一个上游拥塞上
                        val delayMs = 1_000L * streamAttempt
                        // 让重试可见：否则用户只看到「卡了一下然后突然出字」
                        sink(
                            ExecutionEvent.Retrying(
                                attempt = streamAttempt,
                                maxRetries = MAX_PRE_TOKEN_RETRIES,
                                delayMs = delayMs,
                                reason = e.message ?: e.javaClass.simpleName,
                            )
                        )
                        kotlinx.coroutines.delay(delayMs)
                        messages = snapshot
                        latestText = textBeforeAttempt
                        latestThinking = thinkingBeforeAttempt
                        lastEmittedText = textBeforeAttempt
                        lastEmittedThinking = thinkingBeforeAttempt
                    }
                }

                // 用量：每步记录后清零，避免多步循环重复累计
                val lastMsg = messages.lastOrNull()
                val stepUsage = lastMsg
                    ?.takeIf { it.role == MessageRole.ASSISTANT }
                    ?.usage
                // 清零前捕获，供 StepSpan 使用（下面会把消息上的 usage 清空）
                val spanPrompt = stepUsage?.promptTokens?.toLong() ?: 0L
                val spanCompletion = stepUsage?.completionTokens?.toLong() ?: 0L
                if (stepUsage != null &&
                    (stepUsage.promptTokens > 0 || stepUsage.completionTokens > 0)
                ) {
                    val usage = ExecutionEvent.Usage(
                        modelId = spec.modelId,
                        promptTokens = stepUsage.promptTokens.toLong(),
                        completionTokens = stepUsage.completionTokens.toLong(),
                        durationMs = host.now() - stepStartedAt,
                        // 首字延迟：与 StepSpan.ttftMs 同一口径（step 开始 → 第一个
                        // 带内容的 chunk）。实时轨迹面板靠它显示「首字」那一格。
                        ttftMs = if (firstTokenAt > 0L) firstTokenAt - stepStartedAt else 0L,
                    )
                    runCatching { host.recordUsage(usage) }
                    sink(usage)
                    totalUsage = addUsage(totalUsage, stepUsage)
                    messages = messages.dropLast(1) + lastMsg.copy(usage = TokenUsage())
                }

                // 本轮还有没有未执行的工具调用？没有就结束
                val assistant = messages.lastOrNull()
                    ?.takeIf { it.role == MessageRole.ASSISTANT }
                    ?: break
                val pending = assistant.getTools().filter { !it.isExecuted }
                if (pending.isEmpty() || spec.tools.isEmpty()) {
                    // 纯模型步：没有工具要跑，记完这一步就结束
                    stepSpans += StepSpan(
                        step = steps,
                        durationMs = host.now() - stepStartedAt,
                        promptTokens = spanPrompt,
                        completionTokens = spanCompletion,
                        toolCalls = 0,
                        ttftMs = if (firstTokenAt > 0L) firstTokenAt - stepStartedAt else 0L,
                    )
                    break
                }

                // 派发：先把状态推到「已发出、等结果」。
                // 用户看到卡片从「生成参数中」变成「执行中」，能区分
                // 「模型还在想」和「工具在跑」——两者都可能很慢，但含义完全不同。
                //
                // 先报一次 ToolsStarting：轨迹面板要按真实时间把这一步切成
                // 「模型段（首字 + 解码）」和「工具段」。StepSpan 只记合计，
                // 从这个时刻起才能把工具那一段量出来。
                val toolsStartedAt = host.now()
                sink(ExecutionEvent.ToolsStarting(
                    step = steps,
                    startedAt = toolsStartedAt,
                    toolNames = pending.map { it.toolName },
                ))
                sink(ExecutionEvent.ToolsPending(pending.map { it.toolName }))
                sink(
                    ExecutionEvent.ToolsStreaming(
                        pending.map { t ->
                            ToolPreview(
                                callId = t.toolCallId,
                                name = t.toolName,
                                input = t.input,
                                status = "running",
                            )
                        }
                    )
                )
                val executed = host.executeTools(pending)
                // 工具段耗时：从派发前到全部返回。历史轨迹靠它把「工具」那段
                // 从整步时长里拆出来（实时轨迹用 ToolsStarting 时刻直接量）。
                val toolFinishedAt = host.now()

                // 收集工具产出的图片
                executed.flatMap { it.output }
                    .filterIsInstance<UIMessagePart.Image>()
                    .map { it.url }
                    .filter { it.startsWith("file://") && it !in imageUrls }
                    .forEach { imageUrls += it }

                messages = messages.dropLast(1) + assistant.copy(
                    parts = assistant.parts.map { part ->
                        if (part is UIMessagePart.Tool) {
                            executed.firstOrNull { it.toolCallId == part.toolCallId } ?: part
                        } else {
                            part
                        }
                    }
                )
                // 记在这之后：durationMs 要含工具执行时间（用户关心「这一步一共多久」）
                stepSpans += StepSpan(
                    step = steps,
                    durationMs = toolFinishedAt - stepStartedAt,
                    promptTokens = spanPrompt,
                    completionTokens = spanCompletion,
                    toolCalls = pending.size,
                    // 工具那段：ToolsStarting 时刻（就是上面 sink 前的 host.now()）
                    // 到全部返回。这一段的起点在 ToolsStarting 里已经发过一次，
                    // 这里重新取一次会差几微秒，但落库只要毫秒精度，够用。
                    toolMs = (toolFinishedAt - toolsStartedAt).coerceAtLeast(0L),
                    ttftMs = if (firstTokenAt > 0L) firstTokenAt - stepStartedAt else 0L,
                )
                sink(ExecutionEvent.ToolsExecuted(executed.toList(), imageUrls.toList()))
                // 工具结果已回填，下一轮模型接着写
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            // 不向上抛：调用方要拿到已生成的部分去落库。
            //
            // notice 必须同时设置：它是落库的唯一凭据（调用方把它写成 sys.abort 段）。
            // 旧实现只发 Failed 事件、不设 notice，于是「用户切到别的会话时这一轮失败」
            // 在库里完全没痕迹——切回来只看到半截气泡，不知道发生过什么。
            val msg = e.message ?: e.javaClass.simpleName
            sink(ExecutionEvent.Failed(msg))
            notice = msg
        }

        val sources = sourceMap.map { (url, title) -> ExecutionEvent.SourceRef(url, title) }
        if (sources.isNotEmpty()) sink(ExecutionEvent.Sources(sources))
        // 中断标记只读一次：事件和返回值必须说同一件事。
        // 之前 host.isInterrupted() 恒为 false（调用方没接线），
        // 结果字段与 Finished(interrupted) 都是假话，UI 只能自己再记一份。
        val interrupted = host.isInterrupted()
        sink(ExecutionEvent.Finished(notice = notice, interrupted = interrupted))

        val thinkingMs = if (thinkingStartedAt > 0L) {
            (thinkingEndedAt.takeIf { it > 0L } ?: host.now()) - thinkingStartedAt
        } else {
            0L
        }

        val executedTools = messages.lastOrNull()
            ?.takeIf { it.role == MessageRole.ASSISTANT }
            ?.parts?.filterIsInstance<UIMessagePart.Tool>()
            ?.filter { it.isExecuted }
            .orEmpty()

        return ExecutionResult(
            text = latestText,
            thinking = latestThinking,
            stepSpans = stepSpans.toList(),
            executedTools = executedTools,
            imageUrls = imageUrls.toList(),
            sources = sources,
            thinkingMs = thinkingMs,
            interrupted = interrupted,
            notice = notice,
            steps = steps,
            usage = totalUsage,
            messages = messages,
        )
    }

    /**
     * 累加用量。
     *
     * 不用 [com.cjhsy.linkzone.ai.core.merge]：那个是「新值覆盖旧值」语义
     * （用于单条消息的 usage 合并）。多步工具循环要的是**求和**。
     */
    private fun addUsage(acc: TokenUsage, step: TokenUsage) = TokenUsage(
        promptTokens = acc.promptTokens + step.promptTokens,
        completionTokens = acc.completionTokens + step.completionTokens,
        cachedTokens = acc.cachedTokens + step.cachedTokens,
        totalTokens = acc.totalTokens + step.totalTokens,
    )
}

/**
 * 流式刷新间隔随正文长度自适应（见 [LocalExecutionEngine] 内的调用点）。
 *
 * # 为什么不能固定 40ms
 *
 * 每帧刷新的代价不是「发一个事件」，而是 UI 侧的一整条链路：
 *
 *   1. 重建整个 `messages` 列表（`map { m -> if (m.id == msgId) m.copy(...) else m }`）
 *   2. 下游 `remember(messages)` 失效 → `toMessageNodes()` 对**全部**消息重跑
 *   3. Markdown 每次内容变化都要重新解析 AST（长文解析远超一帧）
 *
 * 这三步都随「文本长度」线性甚至更差地增长。固定 40ms 时，2k 字的回答
 * 每秒要跑 25 次全量解析——解析比刷新还慢，队列持续堆积，
 * 表现就是「文字一顿一顿」和「页面卡顿」。
 *
 * 短回复仍保持 25fps 的顺滑；长回复主动降频，宁可让步进感粗一点，
 * 也不要主线程被解析任务堵死。
 *
 * 抽成顶层 internal 是为了能被单测直接调用：它是一条纯映射，
 * 放在类里既无法单独测试，也会被误认为只是一种内部细节。
 *
 * 注：这个策略曾经只写在 ChatViewModel 里且**从未被调用**，引擎用的是
 * 固定 `throttleMs`。定义存在不等于生效——这正是卡顿持续存在的原因。
 */
internal fun streamThrottleMs(textLength: Int): Long = when {
    textLength > 6000 -> 140L
    textLength > 3000 -> 90L
    textLength > 1200 -> 60L
    else -> 40L
}
