package com.cjhsy.linkzone.ai.exec

import com.cjhsy.linkzone.ai.core.Tool
import com.cjhsy.linkzone.ai.ui.StreamChunk
import com.cjhsy.linkzone.ai.ui.UIMessage
import com.cjhsy.linkzone.ai.ui.UIMessagePart
import kotlinx.coroutines.flow.Flow

/**
 * 把 [ExecutionHost] 的四个能力接到具体实现上。
 *
 * # 为什么用接口而不是直接传 lambda 列表
 *
 * 四个回调如果都做成构造参数，调用点会变成一坨嵌套 lambda，
 * 而这个接口在 [com.cjhsy.linkzone.ui.chat.ChatViewModel] 里有稳定的实现，
 * 做成接口能让它被单独测试（传入假实现即可）。
 *
 * # 为什么 stream 用 Flow 而不是 suspend 回调
 *
 * `providerManager.streamText` 本身就返回 Flow，直接透传不需要中转；
 * 而工具执行是一次性的挂起调用，所以用 suspend fun。
 */
class ViewModelExecutionHost(
    private val streamFn: suspend (messages: List<UIMessage>, tools: List<Tool>) -> Flow<StreamChunk>,
    private val executeFn: suspend (calls: List<UIMessagePart.Tool>) -> List<UIMessagePart.Tool>,
    private val usageFn: suspend (ExecutionEvent.Usage) -> Unit = {},
    private val clock: () -> Long = { System.currentTimeMillis() },
    private val interruptedFn: () -> Boolean = { false },
) : ExecutionHost {

    override suspend fun stream(
        messages: List<UIMessage>,
        tools: List<Tool>,
    ): Flow<StreamChunk> = streamFn(messages, tools)

    override suspend fun executeTools(
        calls: List<UIMessagePart.Tool>,
    ): List<UIMessagePart.Tool> = executeFn(calls)

    override suspend fun recordUsage(usage: ExecutionEvent.Usage) = usageFn(usage)

    override fun now(): Long = clock()

    override fun isInterrupted(): Boolean = interruptedFn()
}
