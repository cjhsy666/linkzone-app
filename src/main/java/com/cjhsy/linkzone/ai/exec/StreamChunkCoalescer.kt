package com.cjhsy.linkzone.ai.exec

import com.cjhsy.linkzone.ai.ui.ReasoningType
import com.cjhsy.linkzone.ai.ui.StreamChunk
import kotlinx.serialization.json.JsonObject

/**
 * 把连续的同类 delta 合并成一个 chunk，再交给 [com.cjhsy.linkzone.ai.ui.StreamChunkHandler]。
 *
 * # 为什么需要它
 *
 * 合并器本身不能省掉「文本拼接」——handler 最终还是要拿到一段完整字符串。
 * 它能省掉的是**拼接的次数**：一次 6000 字的回复约 1500 个 delta，逐个交给
 * handler 意味着 1500 次 `StringBuilder.toString()`，也就是 1500 次全文复制，
 * 累计约 450 万字符，全部发生在生成协程里（长文本时它跑在主线程上）。
 *
 * 合并后同样长度的回复只产生约 `6000 / flushChars` 次复制，量级下降两个数量级。
 *
 * # 语义约束
 *
 * - **首字立即吐出**：每个新段的第一个 delta 立刻交付。否则短回复（不足一窗）
 *   会一直空白到流结束，观感上就是「卡住不出字」。
 * - **顺序不能变**：文本与思考交替到达时，先到的先 flush。parts 的顺序决定
 *   渲染顺序，合并时若把后到的思考插到先到的正文前面，正文会跑到思考上面去。
 * - **结构性事件必须先清空缓冲**：`TextEnd` / `ToolCallStart` / `Finish` 等
 *   到达时，前面累积的文字必须先作为 delta 发出去，否则 handler 会先关掉
 *   part、后收到内容，那段文字就丢了。
 * - **空 delta 原样透传**：Provider 偶尔发空 delta（如 usage 帧），旧行为是
 *   交给 handler 去重；这里保持透传，避免改变既有去重语义。
 * - **[flush] 只清缓冲、不清段身份**：把 `kind`/`id` 清成 NONE 会让同 id 的
 *   下一个 delta 被判成「段切换」而立即吐出，合并彻底失效（第一版就栽在这）。
 *
 * 该类不是线程安全的：它只在一个响应流的消费协程内使用，与 handler 同生命周期。
 */
internal class StreamChunkCoalescer(
    /** 累积到这么多字符就主动吐出，控制单次刷新能看到的新增文字量。 */
    private val flushChars: Int = 24,
    /**
     * 最多攒这么久就必须吐出（在下一次 [accept] 时判定）。
     *
     * 只按字符数 flush 是错的：模型每秒只吐 10 字时，24 字要等 2.4 秒才上屏，
     * 比不合并还卡。加上时间上限后，慢速流的下一次 chunk（约 100ms 后到达）
     * 就会把缓冲放出来，实际延迟不超过一个 chunk 间隔。
     *
     * 注意它**不是定时器**：如果完全没有新 chunk，缓冲会一直等到 [flush]
     * （流结束 / 异常 / 结构性事件）——那种情况下模型本来也没在产字，
     * 界面上没有「本该出现却迟迟不出现」的新内容，不需要额外唤醒。
     */
    private val maxDelayMs: Long = 32L,
    private val clock: () -> Long = { System.currentTimeMillis() },
) {
    /** 当前缓冲里第一个字符到达的时刻；空缓冲时为 0。 */
    private var firstAt = 0L
    private enum class Kind { NONE, TEXT, REASONING }

    private var kind = Kind.NONE
    private var id = ""
    private val buffer = StringBuilder()
    private var metadata: JsonObject? = null
    private var reasoningType = ReasoningType.REASONING_TEXT

    /**
     * 吸收一个 chunk，返回**本次应当**交给 handler 的 chunk 序列。
     *
     * 返回空表示这次没有任何东西需要处理——这正是省掉的成本。
     */
    fun accept(chunk: StreamChunk): List<StreamChunk> = when (chunk) {
        is StreamChunk.TextDelta -> {
            // 空 delta 透传：保持 handler 既有的去重语义不变
            if (chunk.text.isEmpty()) flush() + chunk
            else absorb(Kind.TEXT, chunk.id, chunk.text, chunk.metadata)
        }

        is StreamChunk.ReasoningDelta -> {
            if (chunk.text.isEmpty()) flush() + chunk
            else {
                // 先更新类型再 absorb：absorb 内部可能因满窗立即 flush，
                // 放在后面会让这一段用上一段的 reasoningType 上报。
                reasoningType = chunk.reasoningType
                absorb(Kind.REASONING, chunk.id, chunk.text, chunk.metadata)
            }
        }

        // 结构性事件：先把缓冲吐干净，顺序才不会错
        else -> flush() + chunk
    }

    /** 把缓冲里的内容变成一个 delta 吐出；没有缓冲时返回空。 */
    fun flush(): List<StreamChunk> {
        if (kind == Kind.NONE || buffer.isEmpty()) {
            buffer.setLength(0)
            metadata = null
            firstAt = 0L
            return emptyList()
        }
        val emitted = when (kind) {
            Kind.TEXT -> StreamChunk.TextDelta(id, buffer.toString(), metadata)
            Kind.REASONING -> StreamChunk.ReasoningDelta(id, buffer.toString(), metadata, reasoningType)
            Kind.NONE -> return emptyList()
        }
        // 只清缓冲，**保留** kind/id：它们表示「当前段是谁」。清成 NONE 会让
        // 同 id 的下一个 delta 被判成切换，于是每个 delta 都立即吐出，
        // 合并完全失效（第一版的 bug）。
        buffer.setLength(0)
        metadata = null
        firstAt = 0L
        return listOf(emitted)
    }

    private fun absorb(k: Kind, deltaId: String, text: String, meta: JsonObject?): List<StreamChunk> {
        val out = ArrayList<StreamChunk>(2)
        // id 或种类变化：上一段必须先落地，否则会被拼进新的 part。
        //
        // switched 必须在 flush() 之前算好：flush() 保留段身份，但一旦改为
        // 清空写法，这里就成了顺序敏感的定时炸弹。
        val switched = kind != k || id != deltaId
        if (switched) out += flush()
        val now = clock()
        if (buffer.isEmpty()) firstAt = now
        kind = k
        id = deltaId
        buffer.append(text)
        if (meta != null) metadata = meta
        // 只在新一段的首个 delta 上立刻吐出：让「思考 → 正文」的切换即时可见。
        // 后续 delta 仍按满窗/时间上限合并，否则合并失去意义。
        if (switched || buffer.length >= flushChars || now - firstAt >= maxDelayMs) out += flush()
        return out
    }
}
