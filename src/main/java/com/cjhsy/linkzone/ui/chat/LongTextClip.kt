package com.cjhsy.linkzone.ui.chat

/**
 * 长文本的行内裁剪：只留头尾，中间折成「省略 N 行」，其余进详情页。
 *
 * # 从 dsh-go 移植（`app/lib/ui/chat/render/long_text.dart`）
 *
 * 目的不是省内存，而是**避免把上兆字节的文本塞进一个 Text 里排版**——
 * 那才是列表掉帧的根因。
 *
 * 三条与直觉相反、但都是踩过坑的规则：
 *
 *  1. **尾部比头部留得多**（头 30% / 尾 70%）。命令的报错和结论几乎总在
 *     **最后**：`npm install` 的成功/失败、`pytest` 的 failed 摘要、堆栈的
 *     最内层。按 50/50 甚至「只留开头」切，恰好切掉用户唯一想看的那几行。
 *
 *  2. **按行切，不是按字符切**。按字符切会把一行代码劈成两半，视觉上
 *     像是多了半行乱码；而且行号 gutter（read 工具）会错位。
 *
 *  3. **绝不劈开代理对，也绝不劈开 ANSI 转义序列**。
 *     - 代理对：emoji 被 `take(n)` 劈开会变成 `�`。
 *     - ANSI：`\e[31` 被劈开就成了字面上的 `[31`，既难看又会让后面
 *       整段着色错乱。
 *
 * 单行超长（例如压成一行的 JSON）没有换行可切，此时退化为按字裁——
 * 但仍走 [cutBefore] / [cutAfter] 保证不在代理对和转义序列中间下刀。
 */
internal data class ClippedText(
    /** 头部原文。没裁剪时就是全文。 */
    val head: String,
    val totalLines: Int,
    /** 尾部原文；null 表示没裁剪。 */
    val tail: String? = null,
    /** 中间没显示的**整行**数；长行被拦腰截断时可能是 0，此时看 [hiddenChars]。 */
    val hiddenLines: Int = 0,
    val hiddenChars: Int = 0,
    /**
     * 尾部开头处仍然生效的 SGR 序列。
     *
     * 例：中间从一段红字里切开，尾部那几个字本来还是红的。渲染尾部时把它
     * 补在前面，颜色才不会丢；不加这段就会「颜色莫名消失」或「整段变红」。
     */
    val tailSgr: String = "",
) {
    val clipped: Boolean get() = tail != null
}

/** 行内最多排版这么多字符；超过就只留头尾。 */
internal const val CLIP_MAX_CHARS = 16_000

/** 行内保留的头部行数。 */
internal const val CLIP_HEAD_LINES = 60

/** 行内保留的尾部行数（比头部多：结论通常在末尾）。 */
internal const val CLIP_TAIL_LINES = 140

/**
 * 只留 [text] 的头尾。按行取整；单行就超出预算的（压成一行的 JSON）按字截。
 *
 * @param ansi 是否为 ANSI 着色文本。为 true 时会额外计算 [ClippedText.tailSgr]，
 *             并在切点处避开转义序列。
 */
internal fun clipLongText(
    text: String,
    maxChars: Int = CLIP_MAX_CHARS,
    headLines: Int = CLIP_HEAD_LINES,
    tailLines: Int = CLIP_TAIL_LINES,
    ansi: Boolean = false,
): ClippedText {
    val totalLines = countNewlines(text, 0, text.length) + 1
    if (text.length <= maxChars && totalLines <= headLines + tailLines) {
        return ClippedText(head = text, totalLines = totalLines)
    }
    val headBudget = maxChars * 3 / 10
    val tailBudget = maxChars - headBudget

    // 头部：累积到 headLines 行「或」超过字预算为止，两者先到先停。
    // 只按行数切不安全——10 行里有一行 50KB 的 JSON 就爆了；
    // 只按字数切又会把第 61 行劈成两半。
    var headEnd = 0
    for (lines in 0 until headLines) {
        val nl = text.indexOf('\n', headEnd)
        if (nl < 0 || nl >= headBudget) break
        headEnd = nl + 1
    }
    if (headEnd == 0) headEnd = cutBefore(text, headBudget.coerceIn(0, text.length), ansi)

    // 尾部：从末尾往前数 tailLines 行，同样受字预算约束。
    var tailStart = text.length
    var lines = 0
    while (lines < tailLines && tailStart > 0) {
        val start = if (tailStart < 2) 0 else text.lastIndexOf('\n', tailStart - 2) + 1
        if (text.length - start > tailBudget) break
        tailStart = start
        lines++
    }
    if (tailStart == text.length) {
        tailStart = cutAfter(text, (text.length - tailBudget).coerceIn(0, text.length), ansi)
    }

    // 头尾已经接上（甚至重叠）：文本虽然长但没有可省的中段，原样返回。
    if (headEnd >= tailStart) return ClippedText(head = text, totalLines = totalLines)

    val head = text.substring(0, headEnd)
    // 头部末尾那个换行属于「裁掉」的边界，留着会让中间多一个空行
    val trimmedHead = if (head.endsWith("\n")) head.substring(0, head.length - 1) else head
    val tail = text.substring(tailStart)
    return ClippedText(
        head = trimmedHead,
        tail = tail,
        totalLines = totalLines,
        hiddenLines = countNewlines(text, headEnd, tailStart),
        // 用 tailStart - trimmedHead.length 而不是 tailStart - headEnd：
        // 上面剥掉了头部那个换行，它同样没有显示出来，必须计入「省略」。
        // 这样保证 trimmedHead.length + hiddenChars + tail.length == text.length
        // 恒成立——否则界面上说「省略 N 字」，实际少算了 1 个字。
        hiddenChars = tailStart - trimmedHead.length,
        tailSgr = if (ansi && AnsiCarry.hasAnsi(text)) {
            AnsiCarry(text).let { it.advanceTo(tailStart); it.prefix() }
        } else "",
    )
}

/** [start, end) 之间的换行数。 */
private fun countNewlines(text: String, start: Int, end: Int): Int {
    var count = 0
    var i = text.indexOf('\n', start)
    while (i >= 0 && i < end) {
        count++
        i = text.indexOf('\n', i + 1)
    }
    return count
}

/**
 * 切点是否落在代理对（emoji）的第二半上。
 *
 * 不能用 Dart 的 `codeUnitAt`（那是 UTF-16 码元）。Kotlin 的 `String` 下标
 * 是按 UTF-16 码元索引的，`text[i].code` 拿到的就是单个码元，等价。
 */
private fun splitsSurrogate(text: String, index: Int): Boolean =
    index > 0 && index < text.length &&
        (text[index - 1].code and 0xFC00) == 0xD800

/**
 * 头部切点往前收：不拆代理对、不拆转义序列。
 *
 * 转义序列整个留下或整个不要——只留半截时 `\e[31` 会变成字面上的 `[31`。
 */
internal fun cutBefore(text: String, index: Int, ansi: Boolean): Int {
    var i = index
    if (ansi) {
        val esc = escapeAround(text, i)
        if (esc != null) i = esc.first
    }
    return if (splitsSurrogate(text, i)) i - 1 else i
}

/** 尾部切点往后放：同上。 */
internal fun cutAfter(text: String, index: Int, ansi: Boolean): Int {
    var i = index
    if (ansi) {
        val esc = escapeAround(text, i)
        if (esc != null) i = esc.second
    }
    return if (splitsSurrogate(text, i)) i + 1 else i
}

/** 往回找转义起点的上限：一个 OSC 序列（超链接地址）不会比这更长。 */
private const val ESCAPE_LOOK_BACK = 4096

/**
 * [index] **严格落在**某个转义序列内部时返回它的 (起点, 终点后一位)，否则 null。
 *
 * 「严格落在内部」是必要的，不是保守：如果只要求「往回能找到 ESC」，
 * 那么在一个距离很远的、早已结束的序列之后下刀，也会被判定为「在序列里」，
 * 于是切点被拽回几千字符之前——头部会莫名变短一大截，而且完全没有报错。
 *
 * 覆盖两类序列：
 *  - CSI：`ESC [ 参数 终结字节`
 *  - OSC：`ESC ] … BEL` 或 `ESC ] … ESC \`
 */
internal fun escapeAround(text: String, index: Int): Pair<Int, Int>? {
    if (index <= 0 || index >= text.length) return null
    var esc = -1
    val floor = if (index > ESCAPE_LOOK_BACK) index - ESCAPE_LOOK_BACK else 0
    var i = index - 1
    while (i >= floor) {
        if (text[i] == '\u001b') {
            esc = i
            break
        }
        i--
    }
    if (esc < 0 || esc + 1 >= text.length) return null
    val kind = text[esc + 1]
    // OSC：找 BEL 或 ST（ESC \）
    val end = if (kind == ']') {
        var j = esc + 2
        var stop = text.length
        while (j < text.length) {
            if (text[j] == '\u0007') { stop = j + 1; break }
            if (text[j] == '\u001b' && j + 1 < text.length && text[j + 1] == '\\') {
                stop = j + 2
                break
            }
            j++
        }
        stop
    } else if (kind == '[') {
        // CSI：参数 0x20-0x3F，中间字节 0x20-0x2F，终结字节 0x40-0x7E
        var j = esc + 2
        var stop = text.length
        while (j < text.length) {
            val c = text[j]
            if (c in '@'..'~') { stop = j + 1; break }
            // 遇到换行说明这不是一个完整的序列（半截转义），不要吞掉后面的内容
            if (c == '\n') { stop = j; break }
            j++
        }
        stop
    } else {
        return null
    }
    // 只有 index 真的在序列内部才算「落在序列里」
    return if (esc < index && index < end) esc to end else null
}

/**
 * 跟踪一段文本走到某个位置时「仍然生效」的 SGR 状态，并把它重新拼成一条
 * 前缀序列。
 *
 * 这是 [ClippedText.tailSgr] 的实现。移植自 dsh-go 的 `SgrCarry`。
 *
 * 只记颜色/粗体/斜体/下划线，不记光标与超链接——那些对静态文本没有意义。
 * 与 [parseAnsi] 对同一串参数的理解必须**完全一致**，否则「头部显示红色、
 * 尾部续接成别的颜色」这种问题会非常难查。两边共用 [ansi256]。
 */
internal class AnsiCarry(private val source: String) {
    private var fg: Int? = null
    private var bg: Int? = null
    private var bold = false
    private var italic = false
    private var underline = false
    private var cached: String? = null
    private var pos = 0

    /** 走到 [end]（不含）。[end] 只能往后递增。 */
    fun advanceTo(end: Int) {
        while (true) {
            if (pos >= end) return
            val esc = source.indexOf('\u001b', pos)
            if (esc < 0 || esc >= end) {
                pos = end
                return
            }
            // 注意：这里必须传 esc+1（序列内部的位置），而不是 esc。
            // 传 esc 会得到 null（起点必须严格小于 index），于是每遇到一个
            // ESC 就只前进一格，在一段长文本里退化成 O(n²)。
            val seq = escapeAround(source, esc + 1)
            if (seq == null) {
                pos = esc + 1
                continue
            }
            if (seq.second > end) {
                // 序列跨过了切点：它属于下一段，本段状态不该包含它。
                // 必须把 pos 推到序列末尾，否则下一次调用会再次命中同一个 ESC。
                pos = seq.second
                return
            }
            if (source[esc + 1] == '[' && seq.second - 1 > esc + 1 &&
                source[seq.second - 1] == 'm'
            ) {
                apply(source.substring(esc + 2, seq.second - 1))
            }
            pos = seq.second
        }
    }

    /** 把参数应用到状态上。参数语义与 [parseAnsi] 保持一致。 */
    private fun apply(raw: String) {
        val params = raw.split(';').map { it.toIntOrNull() ?: 0 }
        var k = 0
        while (k < params.size) {
            val code = params[k]
            when {
                code == 0 -> { fg = null; bg = null; bold = false; italic = false; underline = false }
                code == 1 -> bold = true
                code == 3 -> italic = true
                code == 4 -> underline = true
                code == 22 -> bold = false
                code == 23 -> italic = false
                code == 24 -> underline = false
                code == 39 -> fg = null
                code == 49 -> bg = null
                code in 30..37 -> fg = BASIC_ANSI[code - 30]
                code in 90..97 -> fg = BRIGHT_ANSI[code - 90]
                code in 40..47 -> bg = BASIC_ANSI[code - 40]
                code in 100..107 -> bg = BRIGHT_ANSI[code - 100]
                code == 38 || code == 48 -> {
                    // 扩展色：38/48;5;n（256 色）或 38/48;2;r;g;b（真彩）。
                    // 注意这里不能用 `break`——在 when 里的 break 会跳出外层
                    // while，后面的参数就全部被静默丢弃了。
                    val mode = params.getOrNull(k + 1)
                    var colour: Int? = null
                    if (mode == 5 && k + 2 < params.size) {
                        colour = ansi256(params[k + 2].coerceIn(0, 255))
                        k += 2
                    } else if (mode == 2 && k + 4 < params.size) {
                        val r = params[k + 2].coerceIn(0, 255)
                        val g = params[k + 3].coerceIn(0, 255)
                        val b = params[k + 4].coerceIn(0, 255)
                        colour = (r shl 16) or (g shl 8) or b
                        k += 4
                    } else if (mode == 5) {
                        k += 1
                    } else if (mode == 2) {
                        k = params.size // 真彩参数不全，到此为止
                    }
                    if (colour != null) {
                        if (code == 38) fg = colour else bg = colour
                    }
                }
            }
            k++
        }
        cached = null
    }

    /**
     * 补在下一段文本前的序列；没有任何生效样式时是空串。
     *
     * 颜色一律用**真彩**（`38;2;r;g;b`）重新生成，而不是还原成 `31` 这种
     * 简单编号。理由：状态里存的是解析后的 RGB（256 色、真彩都归一成了
     * RGB），反推回编号不可能保证一致；而真彩在任何终端语义下都精确等于
     * 那个 RGB，续接出来的颜色与头部必然一致。
     */
    fun prefix(): String {
        cached?.let { return it }
        val parts = buildList {
            if (bold) add("1")
            if (italic) add("3")
            if (underline) add("4")
            fg?.let { add("38;2;${it shr 16 and 0xFF};${it shr 8 and 0xFF};${it and 0xFF}") }
            bg?.let { add("48;2;${it shr 16 and 0xFF};${it shr 8 and 0xFF};${it and 0xFF}") }
        }
        return if (parts.isEmpty()) "" else "\u001b[${parts.joinToString(";")}m".also { cached = it }
    }

    companion object {
        /** 文本里有没有 ANSI 转义（没有就走纯文本快路径）。 */
        fun hasAnsi(text: String): Boolean = text.indexOf('\u001b') >= 0

        /** 去掉所有 ANSI 转义，得到「用户真正看到的文字」。用于统计字数与复制。 */
        fun stripAnsi(text: String): String {
            if (!hasAnsi(text)) return text
            val sb = StringBuilder(text.length)
            var i = 0
            while (i < text.length) {
                if (text[i] == '\u001b') {
                    val seq = escapeAround(text, i + 1)
                    if (seq != null && seq.first == i) {
                        i = seq.second
                        continue
                    }
                }
                sb.append(text[i])
                i++
            }
            return sb.toString()
        }
    }
}
