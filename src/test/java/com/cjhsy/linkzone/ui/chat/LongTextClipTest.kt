package com.cjhsy.linkzone.ui.chat

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * [clipLongText] 与 [AnsiCarry] 的边界测试。
 *
 * 这些用例对应 dsh-go 里踩过的坑，每一条都是「看着对、跑起来悄悄错」的类型：
 * 颜色丢一小段、emoji 变成方块、只留开头导致报错被切掉。
 */
class LongTextClipTest {

    // ---------- 不裁剪 ----------

    @Test
    fun `短文本原样返回`() {
        val t = "hello\nworld"
        val r = clipLongText(t)
        assertEquals(t, r.head)
        assertNull(r.tail)
        assertFalse(r.clipped)
    }

    @Test
    fun `恰好等于预算时不裁剪`() {
        val t = "x".repeat(CLIP_MAX_CHARS)
        val r = clipLongText(t)
        assertEquals(t, r.head)
        assertFalse(r.clipped)
    }

    // ---------- 头尾比例 ----------

    @Test
    fun `超长文本保留头部与尾部`() {
        // 每个做一行，共 500 行；头 60 / 尾 140 → 中间 300 行被省略
        val lines = (1..500).map { "line $it" }
        val t = lines.joinToString("\n")
        val r = clipLongText(t)

        assertTrue(r.clipped)
        assertEquals(500, r.totalLines)
        assertEquals(300, r.hiddenLines)
        // 头尾必须能对应上真实内容
        assertTrue(r.head.startsWith("line 1"))
        assertNotNull(r.tail)
        assertTrue(r.tail!!.endsWith("line 500"))
        // 头部不该包含被省略区间的行
        assertFalse(r.head.contains("line 100\n"))
        // 尾部不该包含头部已有的行
        assertFalse(r.tail!!.contains("line 1\n"))
    }

    @Test
    fun `尾部比头部留得多`() {
        // 这是最重要的规则：报错和结论在最后。
        val lines = (1..500).map { "l$it" }
        val r = clipLongText(lines.joinToString("\n"))
        val headLines = r.head.count { it == '\n' } + 1
        val tailLines = r.tail!!.count { it == '\n' } + 1
        assertTrue("尾部($tailLines)应多于头部($headLines)", tailLines > headLines)
        assertEquals(CLIP_HEAD_LINES, headLines)
        assertEquals(CLIP_TAIL_LINES, tailLines)
    }

    @Test
    fun `hiddenChars 与头尾接缝对得上`() {
        val t = (1..800).joinToString("\n") { "row $it" }
        val r = clipLongText(t)
        assertEquals(t.length - r.head.length - r.tail!!.length, r.hiddenChars)
    }

    @Test
    fun `头加省略加尾恒等于原文长度`() {
        // 不变量：head.length + hiddenChars + tail.length == text.length。
        //
        // 这条曾经差 1（剥掉头部末尾换行后没把它计入 hiddenChars），
        // 界面上表现为「省略 4761 字」实际省了 4762 字。单看某一个
        // 输入很难发现，所以这里覆盖多种形态一起断言。
        val cases = listOf(
            (1..800).joinToString("\n") { "row $it" },      // 短行多行
            "x".repeat(40_000),                              // 单行超长
            "a\n".repeat(20_000),                            // 纯换行
            "把".repeat(30_000),                             // 多字节
            "a\n" + "b".repeat(20_000) + "\n" + "c\n".repeat(500), // 混合
        )
        cases.forEach { t ->
            val r = clipLongText(t)
            assertTrue("用例应被裁剪", r.clipped)
            assertEquals(
                "head+hidden+tail 应等于原文长度",
                t.length,
                r.head.length + r.hiddenChars + r.tail!!.length,
            )
        }
    }

    // ---------- 代理对 ----------

    @Test
    fun `不会把 emoji 劈成两半`() {
        // 构造一个不带换行的长串，让切点必然落在字符中间
        val pad = "a".repeat(1000)
        val t = pad + "\uD83D\uDE00".repeat(20_000)
        val r = clipLongText(t)
        assertTrue(r.clipped)
        // 头部最后一个字符不能是高代理（0xD800-0xDBFF）
        val last = r.head.last()
        assertFalse("头部末尾是孤立高代理", last in '\uD800'..'\uDBFF')
        // 尾部第一个字符不能是低代理（0xDC00-0xDFFF）
        val first = r.tail!!.first()
        assertFalse("尾部开头是孤立低代理", first in '\uDC00'..'\uDFFF')
    }

    // ---------- ANSI ----------

    private fun red(s: String) = "\u001b[31m$s\u001b[0m"

    @Test
    fun `裁剪时不会留下半截转义序列`() {
        val pad = "b".repeat(2000)
        val t = pad + red("x") + "\n" + "c".repeat(20_000)
        val r = clipLongText(t, ansi = true)
        // 头部与尾部各自不应出现「孤立的 ESC 但序列不完整」
        listOf(r.head, r.tail!!).forEach { part ->
            var i = part.indexOf('\u001b')
            while (i >= 0) {
                val seq = escapeAround(part, i + 1)
                assertNotNull("存在残缺转义序列 @$i", seq)
                assertTrue("序列起点不对", seq!!.first <= i)
                i = part.indexOf('\u001b', seq.second)
            }
        }
    }

    @Test
    fun `尾部续接上被切开的颜色`() {
        // 一大段红字被切开，尾部开头仍然应该被染色。
        val head = "g".repeat(3000) + "\n"
        val redBlock = "R".repeat(40_000)
        val t = head + "\u001b[31m" + redBlock + "\u001b[0m"
        val r = clipLongText(t, ansi = true)

        assertTrue(r.clipped)
        assertTrue("底部在红字区间内，应续接红色", r.tail!!.startsWith("R"))
        // 31 → 0xCC0000 → 真彩形式
        assertEquals("\u001b[38;2;204;0;0m", r.tailSgr)
    }

    @Test
    fun `续接出的颜色与头部解析结果完全一致`() {
        // 这是最容易漂移的地方：一边把 90-97 解成 RGB，另一边续接时用编号。
        // 只要两边不一致，就会出现「头部亮红、尾部暗红」这种看不出原因的现象。
        val t = "a".repeat(2000) + "\u001b[91m" + "x".repeat(40_000)
        val r = clipLongText(t, ansi = true)

        val headSgr = AnsiCarry(t).let { it.advanceTo(t.indexOf("\u001b[91m") + 5); it.prefix() }
        val expectedRgb = BRIGHT_ANSI[91 - 90]
        assertEquals(
            "\u001b[38;2;${expectedRgb shr 16 and 0xFF};${expectedRgb shr 8 and 0xFF};${expectedRgb and 0xFF}m",
            r.tailSgr,
        )
        assertEquals(headSgr, r.tailSgr)
    }

    @Test
    fun `尾部已复位时不续接颜色`() {
        val head = "g".repeat(3000) + "\n"
        val body = red("small") + "\n" + "n".repeat(40_000)
        val r = clipLongText(head + body, ansi = true)
        assertTrue(r.clipped)
        assertEquals("", r.tailSgr)
    }

    @Test
    fun `组合样式按 SGR 顺序拼接`() {
        val t = "a".repeat(2000) + "\u001b[1;31;42m" + "x".repeat(40_000)
        val r = clipLongText(t, ansi = true)
        // 粗体 + 红字 + 绿底，一律真彩
        assertEquals(
            "\u001b[1;38;2;204;0;0;48;2;78;154;6m",
            r.tailSgr,
        )
    }

    @Test
    fun `复位后样式全部清空`() {
        val t = "a".repeat(2000) + "\u001b[1;31m" + "b".repeat(500) +
            "\u001b[0m" + "c".repeat(40_000)
        val r = clipLongText(t, ansi = true)
        assertEquals("", r.tailSgr)
    }

    // ---------- stripAnsi ----------

    @Test
    fun `stripAnsi 去掉颜色只留文字`() {
        assertEquals("abcde", AnsiCarry.stripAnsi(red("abc") + "de"))
    }

    @Test
    fun `stripAnsi 对无转义文本是恒等`() {
        val t = "plain text\n第二行"
        assertEquals(t, AnsiCarry.stripAnsi(t))
    }

    @Test
    fun `stripAnsi 去掉 OSC 超链接`() {
        val t = "\u001b]8;;https://x.yz\u0007link\u001b]8;;\u0007!"
        assertEquals("link!", AnsiCarry.stripAnsi(t))
    }

    // ---------- escapeAround ----------

    @Test
    fun `escapeAround 命中 CSI 序列内部`() {
        val t = "ab\u001b[31mcd"
        // '3' 和 '1' 都在序列内，应返回同一对边界
        val a = escapeAround(t, 3)  // '3'
        val b = escapeAround(t, 4)  // '1'
        assertNotNull(a)
        assertEquals(2, a!!.first)
        assertEquals(7, a.second)
        assertEquals(a, b)
    }

    @Test
    fun `escapeAround 对普通字符返回 null`() {
        assertNull(escapeAround("abcdef", 3))
    }
}
