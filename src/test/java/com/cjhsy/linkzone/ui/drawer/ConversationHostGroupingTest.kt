package com.cjhsy.linkzone.ui.drawer

import com.cjhsy.linkzone.core.host.HostKind
import com.cjhsy.linkzone.core.host.HostRef
import com.cjhsy.linkzone.data.model.ConvItem
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 抽屉宿主分区的契约测试。
 *
 * 每条用例对应一个真实出现过的缺陷，不是为覆盖率而写。
 */
class ConversationHostGroupingTest {

    private fun cloud(id: String, time: Long = 0) = ConvItem(
        id = "conv-admin-linkzone-bot", name = "LinkZone 对话",
        target_id = "linkzone-bot", lastTime = time,
    )

    private fun server(agentId: String, uuid: String, time: Long = 0) = ConvItem(
        id = "harness-$agentId:$uuid", name = "服务端会话",
        target_id = "bot-harness-$agentId", lastTime = time,
    )

    private fun local(agentId: String, uuid: String, time: Long = 0) = ConvItem(
        id = "local-conv-$uuid", name = "本地会话",
        target_id = "bot-local-$agentId", lastTime = time,
    )

    // ---------- 核心缺陷防护：服务端会话必须出现在分区里 ----------

    @Test
    fun `server conversations are not dropped`() {
        val groups = ConversationHostGrouping.group(
            conversations = listOf(server("linkzone-cs", "a"), server("lz-butler", "b")),
        )
        val ids = groups.flatMap { it.conversations }.map { it.id }
        assertEquals(2, ids.size)
        assertTrue(ids.all { it.startsWith("harness-") })
    }

    @Test
    fun `all three kinds survive together`() {
        val groups = ConversationHostGrouping.group(
            listOf(cloud("x"), server("a", "1"), local("b", "2")),
        )
        assertEquals(3, groups.size)
        assertEquals(
            listOf(HostKind.Account, HostKind.Account, HostKind.Local),
            groups.map { it.host.kind },
        )
    }

    // ---------- 分区顺序 ----------

    @Test
    fun `order is cloud then server then local regardless of input`() {
        val groups = ConversationHostGrouping.group(
            listOf(local("b", "1", time = 9_000), cloud("x", time = 1_000), server("a", "2", time = 5_000)),
        )
        assertEquals(
            listOf(HostKind.Account, HostKind.Account, HostKind.Local),
            groups.map { it.host.kind },
        )
    }

    // ---------- 按 agentId 拆分（不是按 kind 合并）----------

    @Test
    fun `different server agents form separate groups`() {
        val groups = ConversationHostGrouping.group(
            listOf(server("linkzone-cs", "1"), server("lz-butler", "2")),
        )
        assertEquals(2, groups.size)
        assertTrue(groups.all { it.host.kind == HostKind.Account })
        // agentId 必须完整，含 '-' 的也不能被截断
        assertEquals(
            setOf("linkzone-cs", "lz-butler"),
            groups.mapNotNull { it.host.id }.toSet(),
        )
    }

    @Test
    fun `different local agents form separate groups`() {
        val groups = ConversationHostGrouping.group(
            listOf(local("agent-a", "1"), local("agent-b", "2")),
        )
        assertEquals(2, groups.size)
        assertEquals(setOf("agent-a", "agent-b"), groups.mapNotNull { it.host.id }.toSet())
    }

    // ---------- 分区内排序 ----------

    @Test
    fun `pinned comes before recent inside a group`() {
        val pinnedOld = local("a", "old").copy(pinned = true, lastTime = 1_000)
        val plainNew = local("a", "new").copy(lastTime = 9_000)
        val groups = ConversationHostGrouping.group(listOf(plainNew, pinnedOld))
        assertEquals(listOf("local-conv-old", "local-conv-new"), groups.single().conversations.map { it.id })
    }

    @Test
    fun `same kind groups are ordered by most recent conversation`() {
        val older = server("a", "1", time = 1_000)
        val newer = server("b", "2", time = 9_000)
        val groups = ConversationHostGrouping.group(listOf(older, newer))
        assertEquals(listOf("b", "a"), groups.mapNotNull { it.host.id })
    }

    // ---------- 标题 ----------

    @Test
    fun `labels fall back when agent name is unknown`() {
        val groups = ConversationHostGrouping.group(
            listOf(cloud("x"), server("unknown-agent", "1"), local("gone", "2")),
        )
        val labels = groups.associate { it.host to it.label }
        assertEquals("LinkZone 云端", labels[HostRef.Cloud])
        // 未知服务端 agent → 通用名，不是空串
        assertEquals("服务端智能体", labels[HostRef.account("unknown-agent")])
    }

    @Test
    fun `known names are used as labels`() {
        val groups = ConversationHostGrouping.group(
            conversations = listOf(server("linkzone-cs", "1"), local("my-agent", "2")),
            serverAgentNames = mapOf("linkzone-cs" to "LinkZone 客服"),
            localAgentNames = mapOf("my-agent" to "写作助手"),
        )
        val labels = groups.map { it.label }
        assertTrue(labels.contains("LinkZone 客服"))
        assertTrue(labels.contains("写作助手"))
    }

    @Test
    fun `blank name is treated as missing`() {
        val groups = ConversationHostGrouping.group(
            conversations = listOf(server("a", "1")),
            serverAgentNames = mapOf("a" to "   "),
        )
        assertEquals("服务端智能体", groups.single().label)
    }

    // ---------- 边界 ----------

    @Test
    fun `empty input yields no groups`() {
        assertTrue(ConversationHostGrouping.group(emptyList()).isEmpty())
    }

    @Test
    fun `unknown conversation id is kept not dropped`() {
        val weird = ConvItem(id = "something-new-123", target_id = "")
        val groups = ConversationHostGrouping.group(listOf(weird))
        assertEquals(1, groups.single().conversations.size)
        assertEquals("something-new-123", groups.single().conversations.single().id)
    }

    @Test
    fun `local conversation gets agent id from target id`() {
        val conv = local("my-agent", "uuid")
        val host = ConversationHostGrouping.hostOf(conv)
        assertEquals(HostKind.Local, host.kind)
        assertEquals("my-agent", host.id)
    }

    @Test
    fun `every input conversation appears exactly once`() {
        val input = listOf(
            cloud("x"), server("a", "1"), server("b", "2"), local("c", "3"), local("d", "4"),
        )
        val output = ConversationHostGrouping.group(input).flatMap { it.conversations }
        assertEquals(input.size, output.size)
        assertEquals(input.map { it.id }.toSet(), output.map { it.id }.toSet())
    }
}
