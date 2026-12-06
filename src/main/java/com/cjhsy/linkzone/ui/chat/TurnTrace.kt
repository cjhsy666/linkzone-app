package com.cjhsy.linkzone.ui.chat

/**
 * 一轮里的一段执行（模型请求 / 工具执行 / 等用户）。
 *
 * # 为什么单独造这个类型，而不是直接用 StepSpan
 *
 * [com.cjhsy.linkzone.ai.exec.StepSpan] 是**一步的合计**：模型时间 + 工具时间
 * 压在一个 `durationMs` 里。轨迹面板要按真实时间把两者分开画（「慢在模型
 * 还是慢在工具」是用户最想知道的事），合计数字给不出这个答案。
 *
 * 更要紧的是：`StepSpan` 只在一步**结束时**才攒进列表。生成中的面板要是
 * 只能读它，就永远看不到「当前这一步正在跑、已经跑了 12 秒」。
 *
 * 所以这里记录每一段的**起止时刻**，由引擎的 StepStarted / ToolsStarting /
 * StepSpan 三个来源拼出来。设计对齐 dsh-go 的 `TraceSpan`
 * （参考 run_info.dart：TTFT 从 step 开始到首 token；进行中的工作
 * 不编造结束时间）。
 *
 * # 为什么 endAt == 0 表示「还在跑」
 *
 * 「进行中」和「耗时 0」是两件事，不能都用 0 表示结束——那会让进行中的段
 * 被画成零宽，看起来像没跑。约定 0 = 未结束，UI 用当前时间去补。
 */
data class TraceSeg(
    /** 第几步（从 1 开始，与 StepSpan.step 同口径） */
    val step: Int,
    /** 段类型 */
    val kind: Kind,
    /** 开始时刻（毫秒，引擎时钟） */
    val startAt: Long,
    /** 结束时刻；0 = 仍在进行 */
    val endAt: Long = 0L,
    /** 工具名（kind = TOOL 时有值；并行执行时是第一个） */
    val toolName: String = "",
    /** 同时执行的工具个数（并行时 > 1） */
    val toolCount: Int = 0,
    /** 首 token 延迟（仅 MODEL 段） */
    val ttftMs: Long = 0L,
    /** 这一步的 input token（仅 MODEL 段） */
    val promptTokens: Long = 0L,
    /** 这一步的 output token（仅 MODEL 段） */
    val completionTokens: Long = 0L,
) {
    enum class Kind { MODEL, TOOL }

    /** 这一段持续了多久：未结束时用 [now] 补 */
    fun durationMs(now: Long): Long {
        val end = if (endAt > 0L) endAt else now
        return (end - startAt).coerceAtLeast(0L)
    }

    /** 还在跑吗 */
    val open: Boolean get() = endAt <= 0L
}

/**
 * 一轮的轨迹（生成中实时增长，结束后可回放）。
 *
 * # 数据来源三分而不是一分
 *
 *   · StepStarted   → 开一段 MODEL，起点是引擎的时钟
 *   · ToolsStarting → 把当前 MODEL 段在工具开跑处截断，另开一段 TOOL
 *   · StepSpan      → 这一步跑完，把该步的所有段收尾 + 记 token
 *
 * 三者都在同一个引擎时钟口径下，所以能直接按绝对时刻排时间轴。
 *
 * # 为什么不存进消息段
 *
 * 轨迹只在会话内可见、且随生成实时变化。存库会引入「中途落库的半截轨迹」
 * 问题（生成中被系统杀掉时状态不一致）。历史轮次的轨迹从 `sys.turn` 段的
 * `spans` 重建即可——那份是终态，够用。
 */
data class TurnTrace(
    val segs: List<TraceSeg> = emptyList(),
    /** 本轮开始的引擎时刻；0 = 未知 */
    val startAt: Long = 0L,
    /** 本轮结束时刻；0 = 仍在跑 */
    val endAt: Long = 0L,
) {
    val running: Boolean get() = endAt <= 0L

    /** 模型段合计耗时 */
    fun modelMs(now: Long): Long =
        segs.filter { it.kind == TraceSeg.Kind.MODEL }.sumOf { it.durationMs(now) }

    /** 工具段合计耗时 */
    fun toolMs(now: Long): Long =
        segs.filter { it.kind == TraceSeg.Kind.TOOL }.sumOf { it.durationMs(now) }

    /**
     * 时间轴总长。
     *
     * 用「最早开始 → 最晚结束（或现在）」而不是段相加：段之间有间隙
     * （引擎重试退避等），相加会算漏。时间轴要按真实墙钟铺。
     */
    fun totalMs(now: Long): Long {
        if (startAt <= 0L) return 0L
        val end = if (endAt > 0L) endAt else now
        return (end - startAt).coerceAtLeast(0L)
    }

    /** 步数 */
    val steps: Int get() = segs.maxOfOrNull { it.step } ?: 0

    /** 累计 input token（各 MODEL 段之和） */
    fun promptTokens(): Long = segs.sumOf { it.promptTokens }

    /** 累计 output token */
    fun completionTokens(): Long = segs.sumOf { it.completionTokens }

    /**
     * 首字延迟：**第一步**的 TTFT。
     *
     * 用第一步而不是后面某步：用户感知的「点了发送多久才出字」就是这一段。
     * 后续步骤的首字延迟受工具往返影响，不代表这件事。
     */
    fun firstTokenMs(): Long =
        segs.firstOrNull { it.kind == TraceSeg.Kind.MODEL && it.ttftMs > 0L }?.ttftMs ?: 0L

    companion object {
        /**
         * 从 `sys.turn` 段的 `spans` 重建历史轨迹。
         *
         * 历史数据里没有起止时刻，只有每步的 `ms` / `ttft` / token。
         * 这里按**累计偏移**虚构一条连续时间轴：第 N 步紧接第 N-1 步。
         *
         * 为什么可以这样虚构：历史回放只用来回答「哪一步慢」，绝对时刻
         * 不重要。而当时的真实墙钟没存下来，编不出更真的东西——与其让
         * 面板空着，不如按累计时长排一条能读的时间轴，并在 UI 上说明。
         */
        fun fromSpans(
            spans: List<com.cjhsy.linkzone.ai.exec.StepSpan>,
            totalMs: Long,
        ): TurnTrace {
            if (spans.isEmpty()) return TurnTrace()
            var cursor = 0L
            val segs = mutableListOf<TraceSeg>()
            spans.forEach { s ->
                val start = cursor
                /*
                 * 把一步拆成「模型」+「工具」两段（有工具时）。
                 *
                 * # 为什么不能整步都算 MODEL
                 *
                 * 旧实现把整步标成 MODEL，于是历史回放的面板永远显示
                 * 「模型 100%」。而面板存在的理由恰恰是回答「慢在模型
                 * 还是慢在工具」—— 这个结论被实现本身写死了，等于自证。
                 *
                 * 现在用落库的 `toolMs` 拆：模型段 = 整步 − 工具段。
                 * 模型段在前（先想再说），工具段在后（说完才跑），与实时
                 * 轨迹里 StepStarted → ToolsStarting 的顺序一致。
                 */
                val toolMs = s.toolMs.coerceIn(0L, s.durationMs)
                val modelMs = (s.durationMs - toolMs).coerceAtLeast(0L)
                segs += TraceSeg(
                    step = s.step,
                    kind = TraceSeg.Kind.MODEL,
                    startAt = start,
                    endAt = start + modelMs,
                    ttftMs = s.ttftMs,
                    promptTokens = s.promptTokens,
                    completionTokens = s.completionTokens,
                )
                if (toolMs > 0L) {
                    segs += TraceSeg(
                        step = s.step,
                        kind = TraceSeg.Kind.TOOL,
                        startAt = start + modelMs,
                        endAt = start + s.durationMs,
                        toolCount = s.toolCalls,
                    )
                }
                cursor = start + s.durationMs
            }
            return TurnTrace(
                segs = segs,
                startAt = 0L,
                endAt = if (totalMs > 0L) totalMs else cursor,
            )
        }
    }
}
