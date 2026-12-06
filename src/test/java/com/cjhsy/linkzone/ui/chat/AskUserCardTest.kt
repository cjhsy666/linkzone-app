package com.cjhsy.linkzone.ui.chat

import androidx.compose.ui.unit.dp
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 提问卡的纯逻辑：限高公式与答案拼装。
 *
 * # 为什么要测限高
 *
 * 这次要修的 bug 是「键盘弹起后卡片被遮挡」。根因不是 insets 失效
 * ——`.imePadding()` 一直是有效的——而是卡片**没有高度上限**：
 * 多题时总高超过键盘上方的可用空间，`Column` 把溢出部分画到边界外，
 * 也就是键盘后面。
 *
 * [askUserCardMaxHeight] 就是这个上限。它算错有两个方向，都不好：
 *
 *   · 算太大 → 还是溢出，bug 照旧
 *   · 算太小 → 卡片矮得只能看半道题，比遮挡更难过
 *
 * 这两个方向都很难靠肉眼在真机上发现（要造多题场景、要各种屏幕尺寸），
 * 所以钉成断言。
 */
class AskUserCardTest {

    @Test
    fun `没键盘时有充足高度`() {
        // 常规手机 800dp 屏、键盘收起：给卡片的空间应当宽裕，
        // 至少放得下三四道选择题。
        val h = askUserCardMaxHeight(screenHeightDp = 800, imeHeight = 0.dp)
        assertTrue("卡片高度 $h 太矮", h >= 400.dp)
    }

    @Test
    fun `键盘越高卡片越矮`() {
        // 核心不变量：单调递减。键盘吃掉的空间必须从卡片高度里扣，
        // 否则就是这次的 bug —— 卡片高度不变，于是被键盘盖住。
        val noIme = askUserCardMaxHeight(800, 0.dp)
        val small = askUserCardMaxHeight(800, 200.dp)
        val large = askUserCardMaxHeight(800, 400.dp)
        assertTrue("200dp 键盘($small) 应低于无键盘($noIme)", small < noIme)
        assertTrue("400dp 键盘($large) 应低于 200dp($small)", large < small)
    }

    @Test
    fun `键盘占满也不会算出负数`() {
        // 极端情况：横屏 + 大键盘，可用高度可能是负的。
        // 返回负高会让 heightIn 退化成 0，卡片彻底不可见。
        val h = askUserCardMaxHeight(screenHeightDp = 360, imeHeight = 400.dp)
        assertTrue("高度 $h 不能是负数", h > 0.dp)
        assertTrue("高度 $h 太低，卡片会不可用", h >= 140.dp)
    }

    @Test
    fun `小屏手机也留得住卡片`() {
        // 5 寸屏约 640dp。这类设备最容易出问题，单独钉一下。
        val h = askUserCardMaxHeight(640, 260.dp)
        assertTrue("小屏+键盘后只剩 $h", h >= 140.dp)
    }

    // -----------------------------------------------------------------
    // 答案拼装
    // -----------------------------------------------------------------

    @Test
    fun `只选选项时答案就是选项`() {
        assertEquals(
            "性能",
            composeAskAnswer(picked = listOf("性能"), custom = null),
        )
    }

    @Test
    fun `多选按点击顺序拼接`() {
        assertEquals(
            "性能、可读性",
            composeAskAnswer(picked = listOf("性能", "可读性"), custom = ""),
        )
    }

    @Test
    fun `选项与手填都带上`() {
        // 用户先点选项再补充细节，两部分都是有效信息，都要回传给模型。
        assertEquals(
            "性能、最好压到 16ms 以内",
            composeAskAnswer(picked = listOf("性能"), custom = "最好压到 16ms 以内"),
        )
    }

    @Test
    fun `手填前后空白被去掉`() {
        assertEquals(
            "性能、补充",
            composeAskAnswer(picked = listOf("性能"), custom = "  补充  "),
        )
    }

    @Test
    fun `纯手填不带多余分隔符`() {
        // 没有选项时不能出现开头的「、」。
        assertEquals(
            "只要这一项",
            composeAskAnswer(picked = emptyList(), custom = "只要这一项"),
        )
    }

    @Test
    fun `没答的题拼出空串`() {
        // 旧实现会填「（未作答）」再把空答案发给模型，模型于是收到一个
        // 看似有内容的字符串。现在提交按钮会拦住这种情况，但拼装函数
        // 本身也要给出诚实的空值。
        assertEquals("", composeAskAnswer(picked = emptyList(), custom = null))
        assertEquals("", composeAskAnswer(picked = emptyList(), custom = "   "))
    }

    @Test
    fun `有选项算已作答`() {
        assertTrue(hasAskAnswer(listOf("性能"), null))
    }

    @Test
    fun `有手填算已作答`() {
        assertTrue(hasAskAnswer(emptyList(), "补充"))
    }

    @Test
    fun `都没填算未作答`() {
        assertFalse(hasAskAnswer(emptyList(), null))
        assertFalse(hasAskAnswer(emptyList(), ""))
        assertFalse(hasAskAnswer(emptyList(), "   "))
    }
}
