package com.cjhsy.linkzone.data.model

import org.junit.Assert.assertEquals
import org.junit.Test

/**
 * 消息全序的比较器行为（`MESSAGE_ORDER`）。
 *
 * ## 为什么值得单独写
 *
 * 这个比较器是内存侧排序的**唯一**依据，必须和 SQL 的
 * `ORDER BY timestamp, seq, id` 严格一致。两者不一致会出现
 * 「翻页后消息跳变」——而这类 bug 只在特定毫秒并列时出现，
 * 人工测几乎撞不到。
 *
 * 下面每条都对应一个真实事故路径。
 */
class MessageSeqOrderTest {

    private fun msg(id: String, ts: Long, seq: Long = 0L) =
        MessageItem(id = id, timestamp = ts, seq = seq)

    private fun orderOf(vararg items: MessageItem) =
        items.sortedWith(com.cjhsy.linkzone.ui.chat.MESSAGE_ORDER).map { it.id }

    /**
     * 同毫秒、seq 不同：seq 决定先后，与 id 字典序无关。
     *
     * 这是引入 seq 的根本目的。id 是随机 UUID，用它决序等于随机排列，
     * 用户消息会跑到自己的回答后面。
     */
    @Test
    fun `same millisecond orders by seq not by id`() {
        // id 故意与 seq 反向：z 开头 seq 更小
        val user = msg(id = "zzz-user", ts = 1000, seq = 1)
        val bot = msg(id = "aaa-bot", ts = 1000, seq = 2)
        assertEquals(
            "同毫秒应按 seq 排（提问在前），而不是按 id 字典序",
            listOf("zzz-user", "aaa-bot"),
            orderOf(bot, user),
        )
    }

    /**
     * 时间戳优先于 seq。
     *
     * 版本消息靠 `anchorTs + idx` 聚集在锚点位置，seq 只是同毫秒的
     * tie-breaker。若 seq 抢到主键位置，版本链会被打散。
     */
    @Test
    fun `timestamp outranks seq`() {
        // 后插入（seq 大）但时间更早，应排在前面
        val early = msg(id = "b", ts = 1000, seq = 99)
        val late = msg(id = "a", ts = 2000, seq = 1)
        assertEquals(listOf("b", "a"), orderOf(late, early))
    }

    /**
     * 云端消息 seq 恒为 0：退化为 id 兜底，行为与引入 seq 之前一致。
     *
     * 云端消息没有本地插入序（不是本地生成的），不能因为它 seq=0
     * 就被排到所有本地消息前面。
     */
    @Test
    fun `cloud messages with zero seq fall back to id`() {
        val a = msg(id = "a", ts = 1000, seq = 0)
        val b = msg(id = "b", ts = 1000, seq = 0)
        assertEquals(listOf("a", "b"), orderOf(b, a))
    }

    /**
     * 本地消息（seq > 0）必须排在同毫秒的云端消息（seq = 0）之后。
     *
     * 这不是刻意设计，而是 `compareBy(seq)` 的自然结果，但值得钉住：
     * 它意味着「迁移来的历史（seq>0）」与「云端回填（seq=0）」混排时，
     * 云端那条会被视为更早。若真遇到这种混排，说明数据来源判断错了。
     */
    @Test
    fun `zero seq sorts before positive seq at same timestamp`() {
        val local = msg(id = "local", ts = 1000, seq = 5)
        val cloud = msg(id = "cloud", ts = 1000, seq = 0)
        assertEquals(listOf("cloud", "local"), orderOf(local, cloud))
    }

    /**
     * 完整顺序：多会话混排时仍按 (ts, seq, id) 全序，且结果稳定。
     *
     * 稳定性很重要：`sortedWith` 在同一输入上必须给同一输出，
     * 否则 Compose 每帧重组都可能改变顺序。
     */
    @Test
    fun `full ordering is stable and total`() {
        val items = listOf(
            msg("m3", ts = 1000, seq = 3),
            msg("m1", ts = 1000, seq = 1),
            msg("m2", ts = 1000, seq = 2),
            msg("m0", ts = 900, seq = 9),
        )
        val first = orderOf(*items.toTypedArray())
        val second = orderOf(*items.reversed().toTypedArray())
        assertEquals(listOf("m0", "m1", "m2", "m3"), first)
        assertEquals("打乱输入顺序后结果必须一致", first, second)
    }
}
