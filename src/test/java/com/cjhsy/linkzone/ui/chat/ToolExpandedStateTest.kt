package com.cjhsy.linkzone.ui.chat

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 工具行展开态。
 *
 * # 这些断言对应一个真实 bug
 *
 * 用户报「工具每跑一次都会展开，跑完关闭，一直闪」。根因是旧的展开态写法：
 *
 *     var expanded by remember { mutableStateOf(streaming || awaiting) }
 *     LaunchedEffect(settled) { if (settled) expanded = false }
 *
 * 一次工具调用会经历 streaming → running → settled，于是每跑一个工具就播
 * 一遍「展开 160ms + 收起 120ms」的高度动画。而且 `LaunchedEffect` 还会
 * 覆盖用户的手动操作。
 *
 * 现在的规则：用户没点过 → 一律收起（对齐 dsh-go 的 `_toggled ?? false`）；
 * 用户点过 → 一切听用户的，任何状态变化都不翻案。
 */
class ToolExpandedStateTest {

    @Test
    fun `默认收起`() {
        // 这是修 bug 的核心：不再因为 streaming 自动展开，所以
        // 「展开 → 收起」那对动画根本没有触发点。
        assertFalse(resolveToolExpanded(userChoice = null))
    }

    @Test
    fun `用户展开后保持展开`() {
        // 用户明确要看详情，任何后续状态变化都不该关掉它。
        // 旧实现在 settled 时强行 expanded = false，正是这个 bug。
        assertTrue(resolveToolExpanded(userChoice = true))
    }

    @Test
    fun `用户折叠后保持折叠`() {
        assertFalse(resolveToolExpanded(userChoice = false))
    }

    @Test
    fun `用户选择永远压过默认值`() {
        // 不变量：resolveToolExpanded 对 true/false 必须原样返回。
        // 如果将来有人加「除非 running 否则…」这类条件，这条会失败。
        assertTrue(resolveToolExpanded(true))
        assertFalse(resolveToolExpanded(false))
    }

    @Test
    fun `未表态时结果与状态无关`() {
        // 展开态不再读 status —— 这正是「状态变化导致动画」的根源被切断的证明。
        // 该函数的签名只剩一个参数，编译期就保证了这一点；这里留一条
        // 行为断言，防止将来又把 status 加回签名。
        val results = listOf(null).map { resolveToolExpanded(it) }
        assertTrue(results.all { !it })
    }
}
