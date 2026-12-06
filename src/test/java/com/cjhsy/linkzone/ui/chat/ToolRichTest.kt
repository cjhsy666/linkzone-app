package com.cjhsy.linkzone.ui.chat

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ToolRichTest {

    // ========================================================================
    // 行级 diff
    // ========================================================================

    @Test
    fun `完全相同的文本不产生增删行`() {
        val d = computeLineDiff("a\nb", "a\nb")
        assertEquals(0, d.count { it.kind == DiffKind.Add })
        assertEquals(0, d.count { it.kind == DiffKind.Del })
        assertEquals(2, d.count { it.kind == DiffKind.Context })
    }

    @Test
    fun `单行替换是一删一加`() {
        val d = computeLineDiff("a\nb\nc", "a\nB\nc")
        assertEquals(listOf("-b"), d.filter { it.kind == DiffKind.Del }.map { it.text })
        assertEquals(listOf("+B"), d.filter { it.kind == DiffKind.Add }.map { it.text })
        // 上下文行带前导空格：与 unified diff 一致，便于和工具输出对齐
        assertEquals(listOf(" a", " c"), d.filter { it.kind == DiffKind.Context }.map { it.text })
    }

    @Test
    fun `纯追加不产生删除行`() {
        val d = computeLineDiff("a", "a\nb")
        assertEquals(0, d.count { it.kind == DiffKind.Del })
        assertEquals(1, d.count { it.kind == DiffKind.Add })
    }

    @Test
    fun `空文本到有内容`() {
        assertEquals(0, computeLineDiff("", "").size)
        val d = computeLineDiff("", "x")
        assertEquals(listOf(DiffKind.Add), d.map { it.kind })
    }

    @Test
    fun `增删计数用于行尾摘要`() {
        val d = computeLineDiff("a\nb\nc", "a\nB\nC")
        val (add, del) = diffStats(d)
        assertEquals(2, add)
        assertEquals(2, del)
    }

    @Test
    fun `超大文本退化为整段替换而不卡住`() {
        // 500x500 超过 400x400 上限：走退化分支，不建表
        val old = (1..500).joinToString("\n") { "line$it" }
        val new = (1..500).joinToString("\n") { "other$it" }
        val d = computeLineDiff(old, new)
        assertEquals(500, d.count { it.kind == DiffKind.Del })
        assertEquals(500, d.count { it.kind == DiffKind.Add })
    }

    @Test
    fun `上下文折叠保留改动点附近的行`() {
        val lines = buildList {
            repeat(30) { add(DiffLine(DiffKind.Context, " ctx$it")) }
            add(DiffLine(DiffKind.Add, "+new"))
            repeat(30) { add(DiffLine(DiffKind.Context, " tail$it")) }
        }
        val out = collapseDiffContext(lines, context = 3)
        assertEquals(1, out.count { it.kind == DiffKind.Add })
        // 改动点前后各 3 行上下文 + 2 个省略标记
        assertEquals(6, out.count { it.kind == DiffKind.Context })
        assertEquals(2, out.count { it.kind == DiffKind.Hunk })
        assertTrue(out.any { it.text.contains("省略 27 行") })
    }

    @Test
    fun `短 diff 不做折叠`() {
        val lines = listOf(
            DiffLine(DiffKind.Context, " a"),
            DiffLine(DiffKind.Del, "-b"),
            DiffLine(DiffKind.Add, "+B"),
        )
        assertEquals(lines, collapseDiffContext(lines))
    }

    @Test
    fun `edit 工具从参数里取出 old 与 new 做 diff`() {
        val args = Json.parseToJsonElement(
            """{"path":"a.kt","old_text":"fun a()\nfun b()","new_text":"fun a()\nfun B()"}"""
        ).jsonObject
        val d = editToolDiff(args)!!
        assertEquals(listOf("-fun b()"), d.filter { it.kind == DiffKind.Del }.map { it.text })
        assertEquals(listOf("+fun B()"), d.filter { it.kind == DiffKind.Add }.map { it.text })
    }

    @Test
    fun `edit 参数缺失时返回 null 而不是空 diff`() {
        assertNull(editToolDiff(null))
        assertNull(editToolDiff(Json.parseToJsonElement("""{"path":"a.kt"}""").jsonObject))
        // 两个都为空 = 没有替换内容，也算没有 diff
        assertNull(
            editToolDiff(
                Json.parseToJsonElement("""{"old_text":"","new_text":""}""").jsonObject
            )
        )
    }

    // ========================================================================
    // ANSI
    // ========================================================================

    @Test
    fun `无转义序列时原样返回一段`() {
        val spans = parseAnsi("plain text")
        assertEquals(1, spans.size)
        assertEquals("plain text", spans[0].text)
        assertNull(spans[0].color)
    }

    @Test
    fun `基本前景色被识别`() {
        val spans = parseAnsi("\u001b[31mred\u001b[0m")
        assertEquals(1, spans.size)
        assertEquals("red", spans[0].text)
        assertEquals(0xCC0000, spans[0].color)
    }

    @Test
    fun `复位后回到默认色`() {
        val spans = parseAnsi("\u001b[32mgreen\u001b[0m normal")
        assertEquals(2, spans.size)
        assertEquals("green", spans[0].text)
        assertEquals(0x4E9A06, spans[0].color)
        assertEquals(" normal", spans[1].text)
        assertNull(spans[1].color)
    }

    @Test
    fun `亮色与真彩都能解析`() {
        // 逐个钉住 90-97：这段曾经用 code-91 做索引，导致 90 落到亮红、
        // 91 落到灰色（整体偏移一位）。只测一个值很容易碰巧通过。
        val bright = listOf(
            0x555753, 0xEF2929, 0x8AE234, 0xFCE94F,
            0x729FCF, 0xAD7FA8, 0x34E2E2, 0xEEEEEC,
        )
        bright.forEachIndexed { idx, expected ->
            val code = 90 + idx
            assertEquals("code $code", expected, parseAnsi("\u001b[${code}mx")[0].color)
        }
        // 真彩 38;2;r;g;b
        assertEquals(0x112233, parseAnsi("\u001b[38;2;17;34;51mx")[0].color)
    }

    @Test
    fun `256 色解析成正确的 RGB`() {
        // 232..255 是灰阶：8 + (n-232)*10 → 232 是 (8,8,8)
        assertEquals(0x080808, parseAnsi("\u001b[38;5;232mx")[0].color)
        assertEquals(0xEEEEEE, parseAnsi("\u001b[38;5;255mx")[0].color)
        // 196 是色立方第一层红（6x6x6 的 255,0,0）
        assertEquals(0xFF0000, parseAnsi("\u001b[38;5;196mx")[0].color)
    }

    @Test
    fun `非颜色序列被丢弃而不是显示成乱码`() {
        // \e[2K 清行、\e[1A 上移一行：静态文本里没有意义，应完全消失
        val spans = parseAnsi("\u001b[2Kbefore\u001b[1Aafter")
        val all = spans.joinToString("") { it.text }
        assertEquals("beforeafter", all)
        assertTrue(all.none { it == '\u001b' })
    }

    @Test
    fun `未闭合的转义序列不会吞掉后面的文本`() {
        // 末尾只剩 \e[ ：无法解析，原样保留（宁可显示成乱码也不能丢内容）
        val spans = parseAnsi("abc\u001b[")
        assertEquals("abc\u001b[", spans.joinToString("") { it.text })
    }

    @Test
    fun `重复设置同一颜色会切成两段但不丢内容`() {
        // 每遇到一个 SGR 就 flush：分段数不是重点，内容完整才是
        val spans = parseAnsi("\u001b[31ma\u001b[31mb\u001b[0m")
        assertEquals("ab", spans.joinToString("") { it.text })
        assertTrue(spans.all { it.color == 0xCC0000 })
    }

    // ========================================================================
    // shell 输出
    // ========================================================================

    @Test
    fun `shell 成功输出解析出退出码与 stdout`() {
        val r = parseShellOutput("""{"exit_code":0,"timed_out":false,"stdout":"hello\n","stderr":""}""")
        assertEquals(0, r.exitCode)
        assertTrue(r.ok)
        assertEquals("hello\n", r.stdout)
        assertEquals("", r.stderr)
    }

    @Test
    fun `shell 失败输出带非零退出码`() {
        val r = parseShellOutput("""{"exit_code":2,"timed_out":false,"stderr":"boom"}""")
        assertEquals(2, r.exitCode)
        assertEquals(false, r.ok)
        assertEquals("boom", r.stderr)
    }

    @Test
    fun `shell 超时标记`() {
        val r = parseShellOutput("""{"exit_code":124,"timed_out":true}""")
        assertTrue(r.timedOut)
        assertEquals(false, r.ok)
    }

    @Test
    fun `shell 输出不是 JSON 时整段当 stdout`() {
        val r = parseShellOutput("raw text output")
        assertNull(r.exitCode)
        assertEquals("raw text output", r.stdout)
        assertTrue(r.ok)
    }

    // ========================================================================
    // read
    // ========================================================================

    @Test
    fun `read 剥掉截断标记并单独保留提示`() {
        val raw = "[TRUNCATED: showing lines 1-100 of 500 (12KB) — call again with offset=101]\nline1\nline2"
        val r = parseReadOutput(raw)
        assertEquals("line1\nline2", r.text)
        assertTrue(r.note!!.contains("offset=101"))
    }

    @Test
    fun `read 未截断时 note 为空`() {
        val r = parseReadOutput("a\nb")
        assertEquals("a\nb", r.text)
        assertNull(r.note)
    }

    // ========================================================================
    // grep / glob
    // ========================================================================

    @Test
    fun `grep 输出解析成命中列表`() {
        // 字段名是 matches，不是 hits —— 这里钉住真实契约
        val raw = """{"matches":[{"path":"a.kt","line":12,"text":"foo()"},{"path":"b.kt","line":3,"text":"bar()"}],"truncated":false}"""
        val hits = parseGrepOutput(raw)
        assertEquals(2, hits.size)
        assertEquals(GrepHit("a.kt", 12, "foo()"), hits[0])
    }

    @Test
    fun `grep 输出格式异常时返回空而不是抛异常`() {
        assertTrue(parseGrepOutput("not json").isEmpty())
        assertTrue(parseGrepOutput("""{"truncated":false}""").isEmpty())
    }

    @Test
    fun `glob 输出解析出文件列表`() {
        val files = parseGlobOutput("""{"count":2,"truncated":false,"files":["a.kt","b.kt"]}""")
        assertEquals(listOf("a.kt", "b.kt"), files)
    }

    // ========================================================================
    // 语言推断
    // ========================================================================

    @Test
    fun `按后缀推断高亮语言`() {
        assertEquals("kotlin", languageForPath("src/Foo.kt"))
        assertEquals("python", languageForPath("a/b.py"))
        assertEquals("bash", languageForPath("run.sh"))
        // 大写后缀也要认得（文件系统不区分，用户手写的路径可能带大写）
        assertEquals("kotlin", languageForPath("Foo.KT"))
    }

    @Test
    fun `未知后缀返回 null 而不是猜`() {
        assertNull(languageForPath("a.bin"))
        assertNull(languageForPath(null))
        assertNull(languageForPath("noext"))
        // toml 等高亮库支持不好的格式宁可不猜
        assertNull(languageForPath("a.toml"))
    }
}
