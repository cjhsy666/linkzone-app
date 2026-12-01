package com.cjhsy.linkzone.ui.drawer

import com.cjhsy.linkzone.data.model.ConvItem
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Test

/**
 * 远程会话的分组标题解析。
 *
 * # 为什么需要 serverId 维度
 *
 * 远程智能体的名字必须按 `(serverId, agentId)` 两维查：两台服务器上
 * 各有一个叫 `cs` 的 agent 是很常见的事（都是客服）。只按 agentId 查，
 * 两台服务器的会话会被标成同一个名字。
 *
 * # 三级兜底
 *
 * ```
 * remoteAgentNames["srv-1:cs"]   ← 精确（拉取过该服务器的智能体列表）
 *   ?: serverAgentNames["cs"]    ← 裸 agentId（单服务器场景仍能命中）
 *   ?: "远程智能体"               ← 从没拉过
 * ```
 *
 * 第一级缺失是常态：用户可能没点开过那台服务器，缓存里就没有它的名字。
 * 这时退回第二级比直接显示「远程智能体」更友好——单服务器部署下完全够用。
 */
class RemoteAgentLabelTest {

    private fun remote(serverId: String, agentId: String, uuid: String = "u1") = ConvItem(
        id = "rem-$serverId:$agentId:$uuid",
        name = "远程会话",
        target_id = "bot-remote-$serverId:$agentId",
    )

    /** 只保留一个分组，返回它的标题 */
    private fun labelOf(
        conv: ConvItem,
        remoteAgentNames: Map<String, String> = emptyMap(),
        serverAgentNames: Map<String, String> = emptyMap(),
    ): String = ConversationHostGrouping.group(
        listOf(conv),
        serverAgentNames = serverAgentNames,
        remoteAgentNames = remoteAgentNames,
    ).single().label

    // ---------- key 的构造 ----------

    @Test
    fun `remoteKey joins server and agent with a colon`() {
        assertEquals("srv-1:cs", ConversationHostGrouping.remoteKey("srv-1", "cs"))
    }

    @Test
    fun `remoteKey tolerates nulls`() {
        // 脏数据不该让分组崩溃：两个 null 拼成 ":"，查不到就落兜底
        assertEquals(":", ConversationHostGrouping.remoteKey(null, null))
        assertEquals("srv-1:", ConversationHostGrouping.remoteKey("srv-1", null))
    }

    @Test
    fun `different servers with the same agent get different keys`() {
        assertNotEquals(
            ConversationHostGrouping.remoteKey("srv-1", "cs"),
            ConversationHostGrouping.remoteKey("srv-2", "cs"),
        )
    }

    // ---------- 三级兜底 ----------

    @Test
    fun `exact server and agent key wins`() {
        val label = labelOf(
            remote("srv-1", "cs"),
            remoteAgentNames = mapOf("srv-1:cs" to "家里客服"),
            serverAgentNames = mapOf("cs" to "账号客服"),
        )
        assertEquals("家里客服", label)
    }

    @Test
    fun `falls back to bare agent id when exact key is missing`() {
        // 没点开过这台服务器 → 缓存里没有 srv-1:cs，但单服务器场景下
        // serverAgentNames 里有同名条目，用它比显示通用名更有用
        val label = labelOf(
            remote("srv-1", "cs"),
            remoteAgentNames = emptyMap(),
            serverAgentNames = mapOf("cs" to "账号客服"),
        )
        assertEquals("账号客服", label)
    }

    @Test
    fun `falls back to generic name when nothing is known`() {
        assertEquals("远程智能体", labelOf(remote("srv-1", "cs")))
    }

    // ---------- 关键缺陷防护 ----------

    @Test
    fun `two servers with the same agent id are not merged`() {
        // 两条会话：srv-1 和 srv-2 上各有一个 cs。
        // 分组必须分开（host 含 serverId），标题也各取各的名字。
        val groups = ConversationHostGrouping.group(
            listOf(remote("srv-1", "cs", "a"), remote("srv-2", "cs", "b")),
            remoteAgentNames = mapOf(
                "srv-1:cs" to "家里客服",
                "srv-2:cs" to "公司客服",
            ),
        )
        assertEquals(2, groups.size)
        assertEquals(
            setOf("家里客服", "公司客服"),
            groups.map { it.label }.toSet(),
        )
    }

    @Test
    fun `blank cached name is treated as missing`() {
        // 拉到了空名字（智能体没填 name）时不能显示空标题
        val label = labelOf(
            remote("srv-1", "cs"),
            remoteAgentNames = mapOf("srv-1:cs" to "  "),
        )
        assertEquals("远程智能体", label)
    }
}
