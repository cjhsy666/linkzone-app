package com.cjhsy.linkzone.core.room

import com.cjhsy.linkzone.core.host.HostKind
import com.cjhsy.linkzone.core.host.HostRef
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * [RoomTurnPolicy] 的契约测试。
 *
 * 「谁该说话」是群聊里唯一有产品含义的决策，也是最容易悄悄错的地方
 * ——错了不会崩溃，只会出现「同一个人连说三次」或「没人回答」，
 * 用户只会觉得这个功能很怪。所以这里的用例全部对应真实可感知的行为。
 */
class RoomTurnPolicyTest {

    private val host = HostRef(HostKind.Account, "me")

    private fun room(
        policy: RoomPolicy,
        members: List<String> = listOf("a", "b", "c"),
        maxSpeakers: Int = 0,
    ) = Room(
        id = "room-1",
        name = "测试群",
        host = host,
        members = members,
        policy = policy,
        maxSpeakers = maxSpeakers,
    )

    // ---------- Broadcast：全部回答 ----------

    @Test
    fun `broadcast returns every member in list order`() {
        val got = RoomTurnPolicy.speakersForTurn(room(RoomPolicy.Broadcast))
        assertEquals(listOf("a", "b", "c"), got)
    }

    @Test
    fun `broadcast puts mentioned members first then keeps list order`() {
        // 被 @ 的人先说，其余保持名单顺序（不是把未被 @ 的人排到末尾乱序）
        val got = RoomTurnPolicy.speakersForTurn(
            room(RoomPolicy.Broadcast),
            mentioned = setOf("c"),
        )
        assertEquals(listOf("c", "a", "b"), got)
    }

    @Test
    fun `broadcast respects maxSpeakers`() {
        val got = RoomTurnPolicy.speakersForTurn(
            room(RoomPolicy.Broadcast, maxSpeakers = 2),
        )
        assertEquals(listOf("a", "b"), got)
    }

    @Test
    fun `broadcast cap counts mentioned first`() {
        // 上限为 2 且 @ 了 c：应该是 c + a，而不是 a + b
        val got = RoomTurnPolicy.speakersForTurn(
            room(RoomPolicy.Broadcast, maxSpeakers = 2),
            mentioned = setOf("c"),
        )
        assertEquals(listOf("c", "a"), got)
    }

    // ---------- Order：轮流 ----------

    @Test
    fun `order starts from first member when nobody spoke`() {
        val got = RoomTurnPolicy.speakersForTurn(room(RoomPolicy.Order))
        assertEquals(listOf("a"), got)
    }

    @Test
    fun `order advances past the last speaker`() {
        val got = RoomTurnPolicy.speakersForTurn(
            room(RoomPolicy.Order),
            spokeRecently = listOf("b"),
        )
        assertEquals(listOf("c"), got)
    }

    @Test
    fun `order wraps around to the first member`() {
        val got = RoomTurnPolicy.speakersForTurn(
            room(RoomPolicy.Order),
            spokeRecently = listOf("c"),
        )
        assertEquals(listOf("a"), got)
    }

    @Test
    fun `order restarts when the last speaker left the room`() {
        // 上一个说话的人已退群：从第一个开始，而不是整轮没人回
        val got = RoomTurnPolicy.speakersForTurn(
            room(RoomPolicy.Order),
            spokeRecently = listOf("gone"),
        )
        assertEquals(listOf("a"), got)
    }

    @Test
    fun `order always returns exactly one speaker`() {
        val got = RoomTurnPolicy.speakersForTurn(
            room(RoomPolicy.Order, maxSpeakers = 5),
            spokeRecently = listOf("a"),
        )
        assertEquals(1, got.size)
    }

    // ---------- Random：随机 ----------

    @Test
    fun `random picks from all members when none spoke`() {
        val got = RoomTurnPolicy.speakersForTurn(
            room(RoomPolicy.Random),
            pickIndex = { 0 },
        )
        assertEquals(listOf("a"), got)
    }

    @Test
    fun `random avoids members who already spoke`() {
        // a 和 b 都说过了：池子里只剩 c
        val got = RoomTurnPolicy.speakersForTurn(
            room(RoomPolicy.Random),
            spokeRecently = listOf("a", "b"),
            pickIndex = { 0 },
        )
        assertEquals(listOf("c"), got)
    }

    @Test
    fun `random resets once everyone has spoken`() {
        // 三个人都说过了：池子重置为全员，仍然能选出一个人
        val got = RoomTurnPolicy.speakersForTurn(
            room(RoomPolicy.Random),
            spokeRecently = listOf("a", "b", "c"),
            pickIndex = { 0 },
        )
        assertEquals(listOf("a"), got)
    }

    @Test
    fun `random always returns exactly one speaker`() {
        val got = RoomTurnPolicy.speakersForTurn(
            room(RoomPolicy.Random),
            pickIndex = { 2 },
        )
        assertEquals(1, got.size)
    }

    @Test
    fun `random clamps out-of-range picker`() {
        // 注入的随机源返回越界值也不能崩：群聊不该因为一次 RNG 抖动而整轮失声
        val got = RoomTurnPolicy.speakersForTurn(
            room(RoomPolicy.Random),
            pickIndex = { 99 },
        )
        assertEquals(listOf("c"), got)
    }

    // ---------- Manual：只在被叫到时 ----------

    @Test
    fun `manual stays silent without a mention`() {
        // 关键语义：不 @ 就不回复。这不是缺陷，是手动模式的全部意义。
        val got = RoomTurnPolicy.speakersForTurn(room(RoomPolicy.Manual))
        assertTrue(got.isEmpty())
    }

    @Test
    fun `manual replies only to mentioned members`() {
        val got = RoomTurnPolicy.speakersForTurn(
            room(RoomPolicy.Manual),
            mentioned = setOf("b"),
        )
        assertEquals(listOf("b"), got)
    }

    @Test
    fun `manual keeps list order among multiple mentions`() {
        val got = RoomTurnPolicy.speakersForTurn(
            room(RoomPolicy.Manual),
            mentioned = setOf("c", "a"),
        )
        assertEquals(listOf("a", "c"), got)
    }

    // ---------- 边界：@ 了不在群里的人 ----------

    @Test
    fun `mention of a non-member is ignored`() {
        // 用户 @ 了一个已退群的人：不能让他出现在发言人里，
        // 否则会去调一个不属于本群的智能体
        val got = RoomTurnPolicy.speakersForTurn(
            room(RoomPolicy.Manual),
            mentioned = setOf("stranger"),
        )
        assertTrue(got.isEmpty())
    }

    @Test
    fun `broadcast ignores non-member mention and still returns all members`() {
        val got = RoomTurnPolicy.speakersForTurn(
            room(RoomPolicy.Broadcast),
            mentioned = setOf("stranger"),
        )
        assertEquals(listOf("a", "b", "c"), got)
    }

    // ---------- 顺序稳定性 ----------

    @Test
    fun `speaker order is deterministic for broadcast`() {
        // 同一输入必须给同一顺序：否则连续两次提问，回复的排列会变，
        // 用户会觉得群聊在乱答
        val r = room(RoomPolicy.Broadcast)
        val first = RoomTurnPolicy.speakersForTurn(r)
        val second = RoomTurnPolicy.speakersForTurn(r)
        assertEquals(first, second)
    }

    // ---------- Room 自身的约束 ----------

    @Test(expected = IllegalArgumentException::class)
    fun `room requires at least two members`() {
        Room(
            id = "room-1", name = "x", host = host,
            members = listOf("only-one"), policy = RoomPolicy.Broadcast,
        )
    }

    @Test(expected = IllegalArgumentException::class)
    fun `room rejects duplicate members`() {
        // 重复成员会让 Broadcast 把同一个人调两次，产生两条相同的回复
        Room(
            id = "room-1", name = "x", host = host,
            members = listOf("a", "a"), policy = RoomPolicy.Broadcast,
        )
    }

    @Test(expected = IllegalArgumentException::class)
    fun `room rejects blank id`() {
        Room(
            id = "", name = "x", host = host,
            members = listOf("a", "b"), policy = RoomPolicy.Broadcast,
        )
    }

    @Test
    fun `room falls back to a member-count name`() {
        val r = Room(
            id = "room-1", name = "", host = host,
            members = listOf("a", "b", "c"), policy = RoomPolicy.Broadcast,
        )
        assertEquals("群聊 · 3 人", r.displayName())
    }
}
