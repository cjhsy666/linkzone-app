package com.cjhsy.linkzone.ui.chat

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 长按菜单的预览文本处理。
 *
 * # 为什么要专门测这个
 *
 * 预览是用户确认「长按的是哪条消息」的唯一线索。它显示的是**处理后的**
 * 文本，处理逻辑有三步（去记号 / 去标题 / 折叠空行），任一步写错都会
 * 让预览变成一片 `**` 或者空字符串——而空预览比没有预览更糟：用户会
 * 以为是加载失败，从而不敢操作。
 *
 * 这几个规则直接对照 dsh-go 的 `menuPreview` 实现。
 */
class MessageMenuPreviewTest {

    @Test
    fun `去掉粗体与行内代码的记号`() {
        // 回复里非常常见。留着记号会让预览前三行被 `**` 占满。
        assertEquals(
            "这是重点，还有 代码",
            menuPreviewText("这是**重点**，还有 `代码`"),
        )
    }

    @Test
    fun `去掉下划线粗体记号`() {
        assertEquals("强调", menuPreviewText("__强调__"))
    }

    @Test
    fun `去掉行首标题记号`() {
        assertEquals(
            "标题\n正文 C# 很好用",
            menuPreviewText("## 标题\n正文 C# 很好用"),
        )
    }

    @Test
    fun `正文中间的井号必须保留`() {
        // 这是最容易写错的一条：如果正则没用 ^，C# / F# 会被吃掉变成 C / F。
        val r = menuPreviewText("我用 C# 和 F# 写代码")
        assertTrue("C# 被吃掉了: $r", r.contains("C#"))
        assertTrue("F# 被吃掉了: $r", r.contains("F#"))
    }

    @Test
    fun `连续空行压成一个换行`() {
        assertEquals(
            "第一段\n第二段",
            menuPreviewText("第一段\n\n\n\n第二段"),
        )
    }

    @Test
    fun `首尾空白被去掉`() {
        assertEquals("内容", menuPreviewText("\n\n  内容  \n\n"))
    }

    @Test
    fun `纯记号文本处理后变成空串`() {
        // 只有 `**` 的消息处理后应为空，UI 会因此跳过预览区，
        // 而不是画一个只有两个星号的框。
        assertEquals("", menuPreviewText("****"))
    }

    @Test
    fun `多行回复保留换行结构`() {
        // 预览最多显示三行，换行必须保留——压成一行会让用户
        // 看不出这是列表还是段落。
        val r = menuPreviewText("## 步骤\n1. 第一步\n2. 第二步")
        assertEquals("步骤\n1. 第一步\n2. 第二步", r)
        assertEquals(3, r.lines().size)
    }

    @Test
    fun `代码围栏的反引号被剥掉但内容保留`() {
        val r = menuPreviewText("```kotlin\nval a = 1\n```")
        assertFalse("围栏记号没去掉: $r", r.contains("```"))
        assertTrue("代码内容丢了: $r", r.contains("val a = 1"))
    }
}
