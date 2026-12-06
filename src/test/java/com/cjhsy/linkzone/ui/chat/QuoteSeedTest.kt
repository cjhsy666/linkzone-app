package com.cjhsy.linkzone.ui.chat

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 「选择文字」→「引用选中」的文本拼接规则。
 *
 * # 为什么这需要测
 *
 * 这两条规则错了**也能跑**，只是结果是错的，而且在真机上很难一眼看出来：
 *
 *   1. 漏给多行片段中的某一行加 `>`，渲染出来一半像引用、一半像用户
 *      自己说的话 —— 模型也会照着这个错误的角色分工去理解
 *   2. 拼接时覆盖而不是追加，会把用户已写的字吞掉；面板一关就看不出来，
 *      原话已经找不回来
 *
 * 都属于「静默出错」，所以钉成断言。
 */
class QuoteSeedTest {

    @Test
    fun `单行片段变成一个引用行`() {
        assertEquals("> 这一段", quoteBlock("这一段"))
    }

    @Test
    fun `多行片段每行都加引用标记`() {
        // 只处理首行是最常见的写法错误。
        assertEquals(
            "> 第一行\n> 第二行\n> 第三行",
            quoteBlock("第一行\n第二行\n第三行"),
        )
    }

    @Test
    fun `首尾空白被去掉`() {
        assertEquals("> 内容", quoteBlock("  内容  \n"))
    }

    @Test
    fun `空片段不产生引用块`() {
        // 全是空白时若仍生成 `> `，输入框里会多出两行空引用。
        assertEquals("", quoteBlock("   "))
        assertEquals("", quoteBlock(""))
    }

    @Test
    fun `已有内容时追加在后面`() {
        // 用户先写「这是什么意思？」，再回去选一段引用。
        assertEquals(
            "这是什么意思？\n\n> 被引用的原话\n\n",
            appendQuote(current = "这是什么意思？", quote = "被引用的原话"),
        )
    }

    @Test
    fun `输入框为空时只放引用块`() {
        assertEquals("> 原话\n\n", appendQuote(current = "", quote = "原话"))
    }

    @Test
    fun `已有内容的尾部空白不会堆出多行空行`() {
        // 用户可能在输入框里敲过空格/回车。不 trimEnd 就会变成
        // 「内容\n\n\n\n> 引用」，视觉上多一大段空白。
        assertEquals(
            "内容\n\n> 引用\n\n",
            appendQuote(current = "内容\n\n  ", quote = "引用"),
        )
    }

    @Test
    fun `引用之后留空行，用户接着写是新一段`() {
        // 结果以两个换行结尾：直接接着写不会紧贴引用的最后一行
        // （那会被读成引用的续行）。
        val result = appendQuote(current = "", quote = "原话")
        assertTrue(
            "应以空行结尾，实际：${result.replace("\n", "\\n")}",
            result.endsWith("\n\n"),
        )
    }

    @Test
    fun `空引用不改变现有内容`() {
        // 兜底：面板理论上不会用空选中触发，但这条规则自己也要安全。
        assertEquals("已写的内容", appendQuote(current = "已写的内容", quote = "  "))
    }
}
