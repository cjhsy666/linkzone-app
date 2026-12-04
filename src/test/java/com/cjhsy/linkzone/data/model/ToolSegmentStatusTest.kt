package com.cjhsy.linkzone.data.model

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 工具段 status 字段的序列化行为。
 *
 * ## 为什么值得写
 *
 * 拒绝/中断这两种「没跑过」的状态要落库，靠的是 `Segments.tool(status=...)`。
 * 而 `Segments.seg()` 有个隐式规则：**空串和 null 都被跳过**。
 * 这带来两个必须钉住的行为：
 *
 *  1. 终态（status = null）落库后**不该有** status 字段。若写成了别的值，
 *     重启后卡片会永久停在「生成参数中」——这是过程态落库的典型事故。
 *  2. 非终态必须真的写进去。`seg()` 跳过空串，如果调用方传了个空串，
 *     状态会静默消失，卡片退回「成功/失败」二选一，用户又看不到「已拒绝」。
 */
class ToolSegmentStatusTest {

    @Test
    fun `terminal tool segment carries no status field`() {
        val seg = Segments.tool(
            callId = "c1", name = "write_file",
            input = """{"path":"a.txt"}""", output = "ok",
            ok = true, status = null,
        )
        assertEquals("", seg.get("status"))
        assertTrue("成功要保留 ok", seg.getBool("ok"))
        assertEquals("tool", seg.type)
    }

    @Test
    fun `denied tool segment keeps status and stays neutral`() {
        // 拒绝路径：ok 传 true（不是失败），status 标 denied
        val seg = Segments.tool(
            callId = "c2", name = "shell",
            input = """{"cmd":"rm -rf /"}""",
            output = """{"error":"用户拒绝了本次工具调用，未执行。"}""",
            ok = true, status = "denied",
        )
        assertEquals("denied", seg.get("status"))
        assertTrue(
            "拒绝不是失败：ok 必须为 true，否则 UI 会渲染成红色「失败」，" +
                "让用户以为工具坏了",
            seg.getBool("ok"),
        )
    }

    @Test
    fun `interrupted tool segment keeps status and is not ok`() {
        val seg = Segments.tool(
            callId = "c3", name = "write_file",
            input = """{"path":"半截""", output = "",
            ok = false, status = "interrupted",
        )
        assertEquals("interrupted", seg.get("status"))
        assertFalse("中断的调用没跑成，ok=false", seg.getBool("ok"))
    }

    /**
     * 空 status 必须被 `seg()` 丢弃，而不是写成 `"status": ""`。
     *
     * 写成空串的后果：读取侧 `get("status")` 返回空、`when` 落到 else 分支，
     * 看起来「没问题」——但库里多了一个字段，且语义上「有 status 字段但为空」
     * 与「没有 status 字段」在排查时无法区分。保持干净。
     */
    @Test
    fun `empty status is dropped like null`() {
        val seg = Segments.tool(
            callId = "c4", name = "x", input = "{}", output = "",
            ok = true, status = "",
        )
        assertFalse(
            "空串 status 不该出现在段里",
            seg.data.containsKey("status"),
        )
    }
}
