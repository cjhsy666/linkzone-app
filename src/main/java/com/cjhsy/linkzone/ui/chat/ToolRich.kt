package com.cjhsy.linkzone.ui.chat

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive

/**
 * 工具详情的结构化渲染：把「原始 JSON / 裸文本」解析成可着色的行。
 *
 * # 为什么要这一层
 *
 * 工具的输出形式并不统一（都是 `UIMessagePart.Text` 的字符串）：
 *
 * | 工具 | output 实际内容 |
 * |---|---|
 * | workspace_read_file | **裸文本**（就是文件内容） |
 * | workspace_shell | `{"exit_code":0,"stdout":"...","stderr":"..."}` |
 * | workspace_edit_file | `{"success":true,"path":"...","replacements":1}` |
 * | workspace_write_file | `{"success":true,"path":"...","size_bytes":123}` |
 * | workspace_grep | `{"count":3,"hits":[{"path":"...","line":12,"text":"..."}]}` |
 * | workspace_glob | `{"count":3,"truncated":false,"files":["a.kt",...]}` |
 *
 * 旧实现一律当纯文本铺出来，于是 shell 的 `\n` 以转义形式显示、
 * 用户得读 JSON 才知道命令成没成。这里按工具解析成结构，UI 只需渲染。
 *
 * 这一层**没有 Compose 依赖**，可以被单测直接覆盖——着色逻辑最容易出错，
 * 而它的错误在界面上往往只是「颜色不对」，很难发现。
 */

// ============================================================================
// diff
// ============================================================================

internal enum class DiffKind { Hunk, Add, Del, Context, Meta }

internal data class DiffLine(val kind: DiffKind, val text: String)

/**
 * 行级 diff。
 *
 * 用标准 LCS：`dp[i][j]` = a[..i] 与 b[..j] 的最长公共子序列长度，从后往前填表，
 * 再正向回溯产出编辑序列。行数乘积过大时退化为「整段删 + 整段加」——那不是
 * 最优 diff，但能保证不卡（400×400 的表是 16 万次比较，再多会明显拖慢）。
 *
 * 与 dsh-go 的 `computeLineDiff` 同一算法与同一上限：行为对齐，便于两边对照。
 */
internal fun computeLineDiff(oldText: String, newText: String): List<DiffLine> {
    val a = if (oldText.isEmpty()) emptyList() else oldText.split('\n')
    val b = if (newText.isEmpty()) emptyList() else newText.split('\n')
    if (a.isEmpty() && b.isEmpty()) return emptyList()

    if (a.size.toLong() * b.size.toLong() > 400L * 400L) {
        return buildList {
            a.forEach { add(DiffLine(DiffKind.Del, "-$it")) }
            b.forEach { add(DiffLine(DiffKind.Add, "+$it")) }
        }
    }

    val n = a.size
    val m = b.size
    // dp 用扁平数组：两万个单元格以上的二维 List 会在 Android 上产生大量小对象
    val dp = IntArray((n + 1) * (m + 1))
    fun at(i: Int, j: Int) = i * (m + 1) + j
    for (i in n - 1 downTo 0) {
        for (j in m - 1 downTo 0) {
            dp[at(i, j)] = if (a[i] == b[j]) dp[at(i + 1, j + 1)] + 1
            else maxOf(dp[at(i + 1, j)], dp[at(i, j + 1)])
        }
    }

    val out = ArrayList<DiffLine>(n + m)
    var i = 0
    var j = 0
    while (i < n && j < m) {
        when {
            a[i] == b[j] -> {
                out.add(DiffLine(DiffKind.Context, " ${a[i]}"))
                i++; j++
            }
            // 平局时优先删除：先看到「旧的样子被拿掉」，再看到「新的补上」，
            // 比反过来更符合「我改了什么」的阅读顺序。
            dp[at(i + 1, j)] >= dp[at(i, j + 1)] -> {
                out.add(DiffLine(DiffKind.Del, "-${a[i]}")); i++
            }
            else -> {
                out.add(DiffLine(DiffKind.Add, "+${b[j]}")); j++
            }
        }
    }
    while (i < n) { out.add(DiffLine(DiffKind.Del, "-${a[i]}")); i++ }
    while (j < m) { out.add(DiffLine(DiffKind.Add, "+${b[j]}")); j++ }
    return out
}

/** 增删行数，用于行尾的 `+18 −4`。 */
internal fun diffStats(lines: List<DiffLine>): Pair<Int, Int> {
    var add = 0
    var del = 0
    lines.forEach {
        when (it.kind) {
            DiffKind.Add -> add++
            DiffKind.Del -> del++
            else -> Unit
        }
    }
    return add to del
}

/**
 * 压掉相距很远的未改动行。
 *
 * 改一个函数的中段时，上下文可能有几百行，全部展开会把 diff 埋掉。
 * 保留改动点前后各 [context] 行，中间折成一行 `@@ 省略 N 行 @@`。
 */
internal fun collapseDiffContext(lines: List<DiffLine>, context: Int = 3): List<DiffLine> {
    if (lines.size <= context * 2 + 8) return lines
    val keep = BooleanArray(lines.size)
    lines.forEachIndexed { idx, line ->
        if (line.kind == DiffKind.Add || line.kind == DiffKind.Del) {
            for (k in (idx - context).coerceAtLeast(0)..(idx + context).coerceAtMost(lines.lastIndex)) {
                keep[k] = true
            }
        }
    }
    val out = ArrayList<DiffLine>(lines.size)
    var skipped = 0
    lines.forEachIndexed { idx, line ->
        if (keep[idx]) {
            if (skipped > 0) {
                out.add(DiffLine(DiffKind.Hunk, "@@ 省略 $skipped 行 @@"))
                skipped = 0
            }
            out.add(line)
        } else {
            skipped++
        }
    }
    if (skipped > 0) out.add(DiffLine(DiffKind.Hunk, "@@ 省略 $skipped 行 @@"))
    return out
}

/**
 * edit 工具的改动视图：`old_text` 被 `new_text` 替换。
 *
 * 注意这**不是**整文件 diff：工具参数只带了被替换的那一段，拿不到文件其余
 * 内容。因此 `old_text` 之外的上下文一律不显示，标题也写「本次替换」而不是
 * 「文件改动」——说成后者会让人以为整个文件只动了这些行。
 */
internal fun editToolDiff(args: JsonObject?): List<DiffLine>? {
    val obj = args ?: return null
    val oldText = obj["old_text"]?.jsonPrimitive?.contentOrNull.orEmpty()
    val newText = obj["new_text"]?.jsonPrimitive?.contentOrNull.orEmpty()
    if (oldText.isEmpty() && newText.isEmpty()) return null
    return collapseDiffContext(computeLineDiff(oldText, newText))
}

// ============================================================================
// ANSI SGR
// ============================================================================

internal data class AnsiSpan(val text: String, val color: Int?)

/**
 * 解析 ANSI SGR 转义序列。
 *
 * 只处理**颜色**（30-37 / 90-97 / 38;5;n / 38;2;r;g;b），其余序列（光标移动、
 * 清屏、超链接）一律丢弃——工具输出是静态文本，光标控制没有意义，留着只会
 * 在界面上表现为乱码。
 *
 * 为什么值得做：`ls --color`、`git status`、`pytest`、`cargo` 默认都带颜色。
 * 不透传的话，用户看到的是一堆 `\e[32m` 前缀，既难看又占宽。
 *
 * 返回按顺序排列的 span 列表，`color` 为 null 表示用默认前景色。
 */
internal fun parseAnsi(text: String): List<AnsiSpan> {
    if (!text.contains('\u001b')) return listOf(AnsiSpan(text, null))
    val out = ArrayList<AnsiSpan>()
    val buf = StringBuilder()
    var current: Int? = null
    var i = 0
    fun flush() {
        if (buf.isNotEmpty()) {
            out.add(AnsiSpan(buf.toString(), current))
            buf.setLength(0)
        }
    }
    while (i < text.length) {
        val c = text[i]
        if (c != '\u001b' || i + 1 >= text.length || text[i + 1] != '[') {
            buf.append(c); i++; continue
        }
        // 找终止字节：SGR 是 'm'，其他以 0x40..0x7E 的字母结束
        var j = i + 2
        while (j < text.length && text[j] !in '@'..'~') j++
        if (j >= text.length) {
            // 序列没写完（流式输出被切断时会这样）：原样留下，
            // 宁可显示成乱码也不能把用户的内容悄悄吞掉
            buf.append(text, i, text.length)
            break
        }
        val params = text.substring(i + 2, j)
        val finalByte = text[j]
        if (finalByte == 'm' && params.isNotEmpty()) {
            val codes = params.split(';').mapNotNull { it.toIntOrNull() }
            // 空参数 "m" 等价于 0（复位），这里上面已排除，故一定至少一个数字
            var k = 0
            while (k < codes.size) {
                when (val code = codes[k]) {
                    0 -> { flush(); current = null }
                    in 30..37 -> { flush(); current = BASIC_ANSI[code - 30] }
                    90 -> { flush(); current = 0x808080 }
                    in 91..97 -> { flush(); current = BRIGHT_ANSI[code - 91] }
                    39 -> { flush(); current = null }
                    // 38;5;n（256 色）/ 38;2;r;g;b（真彩）
                    38 -> {
                        if (k + 1 < codes.size && codes[k + 1] == 5 && k + 2 < codes.size) {
                            flush(); current = ansi256(codes[k + 2]); k += 2
                        } else if (k + 1 < codes.size && codes[k + 1] == 2 && k + 4 < codes.size) {
                            flush()
                            current = (codes[k + 2] shl 16) or (codes[k + 3] shl 8) or codes[k + 4]
                            k += 4
                        }
                    }
                    // 其余（粗体、下划线、背景色）不改变前景，忽略
                    else -> Unit
                }
                k++
            }
        }
        i = j + 1
    }
    flush()
    return if (out.isEmpty()) listOf(AnsiSpan(text, null)) else out
}

/** 标准 8 色（与终端默认调色板一致，偏暗，保证白底黑底都看得清） */
private val BASIC_ANSI = intArrayOf(
    0x000000, 0xCC0000, 0x4E9A06, 0xC4A000, 0x3465A4, 0x75507B, 0x06989A, 0xD3D7CF,
)

/** 亮色 8 色 */
private val BRIGHT_ANSI = intArrayOf(
    0x555753, 0xEF2929, 0x8AE234, 0xFCE94F, 0x729FCF, 0xAD7FA8, 0x34E2E2, 0xEEEEEC,
)

/** xterm-256 → RGB */
private fun ansi256(n: Int): Int {
    if (n < 0) return 0
    if (n < 16) return (if (n < 8) BASIC_ANSI[n] else BRIGHT_ANSI[n - 8])
    if (n < 232) {
        // 6×6×6 色立方：每维取值 0,95,135,175,215,255
        val idx = n - 16
        val steps = intArrayOf(0, 95, 135, 175, 215, 255)
        val r = steps[idx / 36]
        val g = steps[(idx / 6) % 6]
        val b = steps[idx % 6]
        return (r shl 16) or (g shl 8) or b
    }
    // 灰阶：232..255 → 8..238，步长 10
    val v = 8 + (n - 232) * 10
    return (v shl 16) or (v shl 8) or v
}

// ============================================================================
// 工具输出结构
// ============================================================================

/** shell 的结构化输出。 */
internal data class ShellResult(
    val exitCode: Int?,
    val timedOut: Boolean,
    val stdout: String,
    val stderr: String,
) {
    val ok: Boolean get() = !timedOut && (exitCode == null || exitCode == 0)
}

/**
 * 解析 shell 的 JSON 输出。
 *
 * 解析失败时把整段当 stdout——老版本/未来版本可能直接返回裸文本，
 * 那时至少要能看，而不是显示「格式错误」。
 */
internal fun parseShellOutput(raw: String): ShellResult {
    val obj = runCatching { Json.parseToJsonElement(raw).jsonObject }.getOrNull()
        ?: return ShellResult(null, false, raw, "")
    return ShellResult(
        exitCode = obj["exit_code"]?.jsonPrimitive?.intOrNull,
        timedOut = obj["timed_out"]?.jsonPrimitive?.contentOrNull == "true",
        stdout = obj["stdout"]?.jsonPrimitive?.contentOrNull.orEmpty(),
        stderr = obj["stderr"]?.jsonPrimitive?.contentOrNull.orEmpty(),
    )
}

/** 一份搜索结果 */
internal data class GrepHit(val path: String, val line: Int, val text: String)

internal fun parseGrepOutput(raw: String): List<GrepHit> {
    val obj = runCatching { Json.parseToJsonElement(raw).jsonObject }.getOrNull() ?: return emptyList()
    // 字段名是 `matches`（见 WorkspaceSearchTools 的 payload）——写成 hits 会
    // 永远返回空列表且不报错，UI 上只表现为「搜索没结果」。
    val hits = obj["matches"] as? JsonArray ?: return emptyList()
    return hits.mapNotNull { el ->
        val o = runCatching { el.jsonObject }.getOrNull() ?: return@mapNotNull null
        GrepHit(
            path = o["path"]?.jsonPrimitive?.contentOrNull.orEmpty(),
            line = o["line"]?.jsonPrimitive?.intOrNull ?: 0,
            text = o["text"]?.jsonPrimitive?.contentOrNull.orEmpty(),
        )
    }
}

internal fun parseGlobOutput(raw: String): List<String> {
    val obj = runCatching { Json.parseToJsonElement(raw).jsonObject }.getOrNull() ?: return emptyList()
    val files = obj["files"] as? JsonArray ?: return emptyList()
    return files.mapNotNull { (it as? JsonPrimitive)?.contentOrNull }
}

/**
 * 把 `read_file` 的截断标记剥掉。
 *
 * 工具在自己的输出前面塞了一行
 * `[TRUNCATED: showing lines 101-200 of 500 (12KB) — call again with offset=201 ...]`。
 * 这行是**给模型看的**（它据此决定要不要继续读），对用户是噪音——
 * 尤其当它出现在「行号 + 代码」的结构化视图里，会被当成代码第 1 行。
 * 但这种信息又不该完全丢掉，所以单独抽出来，UI 侧当提示显示。
 */
internal data class ReadResult(val text: String, val note: String?)

internal fun parseReadOutput(raw: String): ReadResult {
    val nl = raw.indexOf('\n')
    val first = if (nl >= 0) raw.substring(0, nl) else raw
    return if (first.startsWith("[TRUNCATED:")) {
        // 去掉方括号与内部换行
        val note = first.removePrefix("[TRUNCATED:").removeSuffix("]").trim()
        ReadResult(if (nl >= 0) raw.substring(nl + 1) else "", note)
    } else {
        ReadResult(raw, null)
    }
}

/** 代码预览：`write_file` 写入的内容，或 `read_file` 读到的内容。 */

/**
 * 按文件路径猜语言，用于语法高亮。
 *
 * 只覆盖常见后缀：高亮库对未知语言会退化为纯文本，不会报错，
 * 所以这里宁缺毋滥——猜错（例如把 `.md` 当代码）比不高亮更难看。
 */
internal fun languageForPath(path: String?): String? {
    val ext = path?.substringAfterLast('.', "")?.lowercase()?.trim() ?: return null
    return when (ext) {
        "kt", "kts" -> "kotlin"
        "java" -> "java"
        "py" -> "python"
        "js", "mjs", "cjs" -> "javascript"
        "ts", "tsx" -> "typescript"
        "go" -> "go"
        "rs" -> "rust"
        "c", "h" -> "c"
        "cpp", "cc", "hpp" -> "cpp"
        "cs" -> "csharp"
        "sh", "bash", "zsh" -> "bash"
        "json" -> "json"
        "xml" -> "xml"
        "yaml", "yml" -> "yaml"
        "sql" -> "sql"
        "html", "htm" -> "html"
        "css", "scss" -> "css"
        "md", "markdown" -> "markdown"
        "php" -> "php"
        "rb" -> "ruby"
        "swift" -> "swift"
        "dart" -> "dart"
        "lua" -> "lua"
        "toml", "ini", "conf" -> null
        else -> null
    }
}
