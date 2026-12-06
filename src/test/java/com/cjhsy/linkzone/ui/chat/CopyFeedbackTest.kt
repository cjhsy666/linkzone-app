package com.cjhsy.linkzone.ui.chat

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 复制反馈的两条硬约束。
 *
 * # 为什么值得测
 *
 * dsh-go 把「操作行变 ✓」和「菜单弹提示」分开不是随手选，各有原因。
 * 这些原因写在 Compose 里很难验证（要真机、要等 1.4 秒），
 * 抽成纯逻辑后才能钉住。**常量直接引用生产代码**，不在这里重抄一遍
 * ——否则实现改成 1200ms 而测试还写着 1400，会变成假绿灯。
 */
class CopyFeedbackTest {

    @Test
    fun `对勾停留时长与 dsh-go 一致`() {
        // dsh-go: Future.delayed(Duration(milliseconds: 1400))
        // 1.4 秒：够看一眼确认，又不至于一直挡在那儿。
        assertEquals(1400L, COPY_HOLD_MS)
    }

    @Test
    fun `提示文案是已复制`() {
        assertEquals("已复制", COPY_DONE_LABEL)
    }

    @Test
    fun `操作行有原地反馈时不弹提示`() {
        // 图标已经变了，再弹一条等于同一个动作报告两次；
        // 而且操作行就在指尖，底部提示反而要人抬眼去找。
        assertFalse(shouldShowBriefNotice(showCopyButtonState = true))
    }

    @Test
    fun `菜单没有原地反馈时必须弹提示`() {
        // 长按菜单点完就关闭，界面上不留任何痕迹。
        // 不弹提示的话，用户只能靠「粘贴一下试试」才知道成没成。
        assertTrue(shouldShowBriefNotice(showCopyButtonState = false))
    }

    @Test
    fun `两处反馈恰好互斥`() {
        // 不变量：不可能两边都有、也不可能两边都没有。
        // 将来若新增第三条复制路径，这条会失败，逼人明确它属于哪一类。
        val hasState = shouldShowBriefNotice(showCopyButtonState = true)
        val noState = shouldShowBriefNotice(showCopyButtonState = false)
        assertFalse("两条路径都弹提示 = 双反馈", hasState && noState)
        assertTrue("两条路径都不给反馈", hasState != noState)
    }
}
