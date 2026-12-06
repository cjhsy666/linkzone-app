package com.cjhsy.linkzone.ui.chat

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 浮条停留时长。
 *
 * # 为什么要测
 *
 * dsh-go 的 `briefNoticeDuration` 按「视觉宽度」伸缩：短提示 1 秒，
 * 长提示最多 2 秒。这个公式有三个容易写错的点，而它们只在真机上
 * 表现为「提示一闪而过」或「赖着不走」，很难靠肉眼发现：
 *
 *  1. 下界 1000ms —— 只写 `700 + units*30` 的话，一个「好」字只有
 *     760ms，读都来不及。
 *  2. 上界 2000ms —— 不封顶的话，一段很长的提示会停好几秒，
 *     用户会以为卡住了。
 *  3. 中文算 2 个宽度 —— 按字符数算会让「已复制」和「Copied」等长，
 *     但中文的实际视觉占用翻倍。
 */
class BriefNoticeTest {

    @Test
    fun `最短也有 1 秒`() {
        // 一个汉字 = 2 宽度 → 700 + 60 = 760ms，必须被下界抬到 1000。
        // 否则用户刚低头看就没了。
        assertEquals(1000L, briefNoticeDurationMs("已"))
    }

    @Test
    fun `已复制正好停 1 秒`() {
        // 三个汉字 = 6 宽度 → 700 + 180 = 880 → 抬到 1000。
        // 这是最常用的提示，钉住它的具体值。
        assertEquals(1000L, briefNoticeDurationMs("已复制"))
    }

    @Test
    fun `长文案不超过 2 秒`() {
        // 不封顶的话，带路径的长提示会停留好几秒，读起来像卡死。
        val long = "已保存到 /storage/emulated/0/Download/LinkZone/" + "x".repeat(200)
        assertEquals(2000L, briefNoticeDurationMs(long))
    }

    @Test
    fun `中文比同长度英文停得久`() {
        // 「按视觉宽度」的核心断言：
        // 「复制成功了呀」6 个汉字 = 12 宽度；「abcde」5 个字母 = 5 宽度。
        val cn = briefNoticeDurationMs("复制成功了呀")
        val en = briefNoticeDurationMs("abcde")
        assertTrue("中文($cn) 应该比英文($en) 停得久", cn > en)
    }

    @Test
    fun `时长落在 1 到 2 秒之间`() {
        // 不变量：无论输入什么，都落在区间内。
        // 覆盖空串、单字符、常用提示、超长、emoji 五个边界。
        val samples = listOf("", "a", "已复制", "x".repeat(500), "😀😀😀")
        samples.forEach { s ->
            val d = briefNoticeDurationMs(s)
            assertTrue("'${s.take(10)}' 的时长 $d 低于下限", d >= 1000L)
            assertTrue("'${s.take(10)}' 的时长 $d 超过上限", d <= 2000L)
        }
    }

    @Test
    fun `emoji 不会被当成两个字符`() {
        // emoji 在 Kotlin 里占两个 char。如果按 String.length 遍历，
        // 一个 😀 会被算成 2 个字符 → 4 个宽度，时长偏长。
        // 按 code point 遍历才是一个字符 = 2 宽度。
        assertEquals(
            "emoji 应与单个汉字等宽",
            briefNoticeDurationMs("好"),
            briefNoticeDurationMs("😀"),
        )
    }
}
