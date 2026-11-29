package com.cjhsy.linkzone.ui.drawer

import com.cjhsy.linkzone.core.time.toEpochMillis
import com.cjhsy.linkzone.data.model.ConvItem
import java.time.Instant
import java.time.LocalDate
import java.time.YearMonth
import java.time.ZoneId

/**
 * 会话列表的时间轴分组。
 *
 * 移植自 DeepSeek 官方 chat-demo `services/chat/sessionGroups.ts`（MIT）：
 * 今天 / 昨天 / 7 天内 / 30 天内 / 按月。
 *
 * 与原实现的差异（必要，不是随意改动）：
 *
 *  1. **先归一化时间戳**。原实现的 `updatedAt` 只有一种单位（浏览器 `Date.now()` 毫秒）；
 *     这里的 `ConvItem.lastTime` 混着毫秒与微秒（见 [toEpochMillis]），不归一化会把
 *     本地会话全部算成 1970 年。
 *  2. **不依赖输入已排序**。原实现在一次线性扫描里靠「与上一组同 key 就合并」来分组，
 *     隐含要求输入按时间倒序；这里改为先按归一化时间倒序排序，再分组，
 *     分组结果不依赖调用方传入顺序。
 *  3. **时区取设备本地时区**。「今天」是用户认知的今天，不是 UTC 的今天。
 *     原实现用浏览器本地时区，语义一致。
 */
object ConversationTimeline {

    /** 分组粒度 */
    enum class Bucket { TODAY, YESTERDAY, LAST_7_DAYS, LAST_30_DAYS, MONTH }

    data class Group(
        /** 稳定 key：固定档位用枚举名，按月用 `2026-11` 形式 */
        val key: String,
        val label: String,
        val convs: List<ConvItem>,
    )

    /**
     * @param nowMillis 当前时间（毫秒）。显式传入而非内部取 `System.currentTimeMillis()`，
     *                  便于单测固定时间。
     */
    fun group(
        convs: List<ConvItem>,
        nowMillis: Long = System.currentTimeMillis(),
        zone: ZoneId = ZoneId.systemDefault(),
    ): List<Group> {
        if (convs.isEmpty()) return emptyList()

        val today = Instant.ofEpochMilli(nowMillis).atZone(zone).toLocalDate()

        // 归一化时间一次，排序与分档共用，避免重复换算
        val sorted = convs
            .map { it to toEpochMillis(it.lastTime) }
            .sortedWith(
                compareByDescending<Pair<ConvItem, Long>> { it.first.pinned }
                    .thenByDescending { it.second }
            )

        val out = mutableListOf<Group>()
        for ((conv, millis) in sorted) {
            val date = if (millis <= 0L) null else Instant.ofEpochMilli(millis).atZone(zone).toLocalDate()
            val key = bucketKey(date, today)
            val label = bucketLabel(key)

            val last = out.lastOrNull()
            if (last != null && last.key == key) {
                // 同组：就地追加（Group 是 data class，用 copy 保持不可变语义）
                out[out.lastIndex] = last.copy(convs = last.convs + conv)
            } else {
                out += Group(key = key, label = label, convs = listOf(conv))
            }
        }
        return out
    }

    /** 档位判定。`date == null`（时间戳缺失/异常）归入最早档，不丢会话。 */
    private fun bucketKey(date: LocalDate?, today: LocalDate): String {
        if (date == null) return "older"
        val days = java.time.temporal.ChronoUnit.DAYS.between(date, today)
        return when {
            days <= 0 -> Bucket.TODAY.name           // 含未来时间（时钟偏差）
            days == 1L -> Bucket.YESTERDAY.name
            days < 7L -> Bucket.LAST_7_DAYS.name
            days < 30L -> Bucket.LAST_30_DAYS.name
            else -> YearMonth.from(date).toString()  // "2026-11"
        }
    }

    private fun bucketLabel(key: String): String = when (key) {
        Bucket.TODAY.name -> "今天"
        Bucket.YESTERDAY.name -> "昨天"
        Bucket.LAST_7_DAYS.name -> "7 天内"
        Bucket.LAST_30_DAYS.name -> "30 天内"
        "older" -> "更早"
        else -> key                                   // 已是 "2026-11"
    }
}
