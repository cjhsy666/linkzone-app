package com.cjhsy.linkzone.ui.chat

import com.cjhsy.linkzone.ai.exec.streamThrottleMs
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 流式刷新间隔的自适应策略。
 *
 * ## 为什么值得写
 *
 * 这个函数曾经**存在但从未被调用**：ChatViewModel 里有一份定义，
 * 注释还写着「长回复降低刷新频率，避免主线程掉帧」，看起来很完整。
 * 而引擎实际用的是固定 `throttleMs = 40L`，所有长度都用同一个间隔。
 *
 * 于是长回答（2k 字以上）每秒触发 25 次「重建列表 + 重算节点 + 全量
 * Markdown 解析」，主线程被解析任务堵死，表现就是生成的文字一顿一顿、
 * 整个页面卡。
 *
 * 单测只能钉住这个映射本身。真正会重犯的错误是「定义了但没接上」——
 * 那需要在阅读代码时核对调用点，测试无能为力。所以这里额外断言
 * 函数是单调不减的：任何一档变小都意味着「越长的文本刷得越勤」，
 * 那是方向性错误。
 */
class StreamThrottleTest {

    @Test
    fun `短回答保持 25fps`() {
        assertEquals(
            "1200 字以内应维持 40ms（25fps），短回答的顺滑观感不该为了长回答让步",
            40L, streamThrottleMs(0),
        )
        assertEquals(40L, streamThrottleMs(1200))
    }

    @Test
    fun `间隔随长度分档递增`() {
        assertEquals("1200~3000", 60L, streamThrottleMs(1201))
        assertEquals(60L, streamThrottleMs(3000))
        assertEquals("3000~6000", 90L, streamThrottleMs(3001))
        assertEquals(90L, streamThrottleMs(6000))
        assertEquals("6000 以上", 140L, streamThrottleMs(6001))
        assertEquals(140L, streamThrottleMs(100_000))
    }

    @Test
    fun `间隔对长度单调不减`() {
        var prev = 0L
        var prevLen = -1
        // 覆盖全部档位边界及中间值
        for (len in listOf(0, 100, 1200, 1201, 3000, 3001, 6000, 6001, 20_000)) {
            val interval = streamThrottleMs(len)
            assertTrue(
                "长度 $prevLen -> $len 时间隔从 ${prev}ms 变到 ${interval}ms，" +
                    "不该变小（否则长文本反而刷得更勤）",
                interval >= prev,
            )
            prev = interval
            prevLen = len
        }
    }

    @Test
    fun `负长度不崩溃`() {
        // 防御性：调用点传的是 String.length，理论上不会为负，
        // 但这个函数是 pure mapping，不该对输入敏感。
        assertEquals(40L, streamThrottleMs(-1))
    }
}
