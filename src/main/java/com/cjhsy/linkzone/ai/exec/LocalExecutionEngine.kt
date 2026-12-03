package com.cjhsy.linkzone.ai.exec

import com.cjhsy.linkzone.ai.core.MessageRole
import com.cjhsy.linkzone.ai.core.TokenUsage
import com.cjhsy.linkzone.ai.ui.StreamChunk
import com.cjhsy.linkzone.ai.ui.UIMessage
import com.cjhsy.linkzone.ai.ui.UIMessageAnnotation
import com.cjhsy.linkzone.ai.ui.UIMessagePart
import kotlinx.coroutines.CancellationException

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
 * - 不重试（provider 层自己处理）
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

        val handler = com.cjhsy.linkzone.ai.ui.StreamChunkHandler(null)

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

        // 节流：只在要刷 UI 的那一帧才做全文拼接（O(n)）。
        // 每个 chunk 都拼会让长回复变成 O(n²)，主线程掉帧。
        var lastEmitAt = 0L
        var lastEmittedText = ""
        var lastEmittedThinking = ""

        try {
            while (true) {
                if (++steps > spec.maxToolSteps) {
                    notice = "工具调用步数超过 ${spec.maxToolSteps}，已中止"
                    break
                }
                val stepStartedAt = host.now()

                host.stream(messages, spec.tools).collect { chunk ->
                    messages = handler.handle(messages, chunk)
                    val now = host.now()

                    val due = chunk is StreamChunk.Finish ||
                        now - lastEmitAt >= spec.throttleMs
                    if (!due) return@collect

                    lastEmitAt = now
                    val last = messages.lastOrNull()
                    if (last == null || last.role != MessageRole.ASSISTANT) return@collect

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

                // 用量：每步记录后清零，避免多步循环重复累计
                val lastMsg = messages.lastOrNull()
                val stepUsage = lastMsg
                    ?.takeIf { it.role == MessageRole.ASSISTANT }
                    ?.usage
                if (stepUsage != null &&
                    (stepUsage.promptTokens > 0 || stepUsage.completionTokens > 0)
                ) {
                    val usage = ExecutionEvent.Usage(
                        modelId = spec.modelId,
                        promptTokens = stepUsage.promptTokens.toLong(),
                        completionTokens = stepUsage.completionTokens.toLong(),
                        durationMs = host.now() - stepStartedAt,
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
                if (pending.isEmpty() || spec.tools.isEmpty()) break

                sink(ExecutionEvent.ToolsPending(pending.map { it.toolName }))
                val executed = host.executeTools(pending)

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
                sink(ExecutionEvent.ToolsExecuted(executed.toList(), imageUrls.toList()))
                // 工具结果已回填，下一轮模型接着写
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            // 不向上抛：调用方要拿到已生成的部分去落库
            val msg = e.message ?: e.javaClass.simpleName
            sink(ExecutionEvent.Failed(msg))
            notice = msg
        }

        val sources = sourceMap.map { (url, title) -> ExecutionEvent.SourceRef(url, title) }
        if (sources.isNotEmpty()) sink(ExecutionEvent.Sources(sources))
        sink(ExecutionEvent.Finished(notice = notice))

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
            executedTools = executedTools,
            imageUrls = imageUrls.toList(),
            sources = sources,
            thinkingMs = thinkingMs,
            interrupted = host.isInterrupted(),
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
