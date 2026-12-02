package com.cjhsy.linkzone.ui.chat

import com.cjhsy.linkzone.core.host.HostKind
import com.cjhsy.linkzone.core.host.HostRef
import com.cjhsy.linkzone.data.model.ConvItem
import com.cjhsy.linkzone.ui.drawer.ConversationHostGrouping
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 「当前宿主决定会话列表」的契约测试（dsh-go activeHost 模型）。
 *
 * 这些用例守的是**切换语义**，不是实现细节：
 * 每一条都对应一个「用户能感觉到」的行为，比如「切到本地后还能看见云端的会话」。
 *
 * 纯函数，不碰 Android / Room / 网络。
 */
class ActiveHostSelectionTest {

    private fun cloud(id: String = "conv-1234-linkzone-bot") =
        ConvItem(id = id, name = "LinkZone 对话", type = "private", target_id = "linkzone-bot")

    private fun server(agentId: String, uuid: String = "u1") =
        ConvItem(
            id = "harness-$agentId:$uuid",
            name = "服务端会话",
            type = "private",
            target_id = "bot-harness-$agentId",
        )

    private fun local(agentId: String, uuid: String = "u1") =
        ConvItem(
            id = "local-conv-$uuid",
            name = "本地会话",
            type = "private",
            target_id = "bot-local-$agentId",
        )

    /** 与 ChatViewModel.activeConversations 相同的过滤规则 */
    private fun listFor(host: HostRef?, all: List<ConvItem>): List<ConvItem> =
        if (host == null) emptyList()
        else all.filter { ConversationHostGrouping.hostOf(it) == host }

    // ---------- 核心：列表只显示当前宿主 ----------

    @Test
    fun `cloud host shows only the cloud conversation`() {
        val all = listOf(
            cloud(),
            server("linkzone-cs"),
            local("writer"),
        )
        val shown = listFor(HostRef.Cloud, all)
        assertEquals(1, shown.size)
        assertEquals("conv-1234-linkzone-bot", shown.single().id)
    }

    @Test
    fun `server host shows only that agent's conversations`() {
        val all = listOf(
            cloud(),
            server("linkzone-cs", "a"),
            server("linkzone-cs", "b"),
            server("lz-butler", "c"),
            local("writer"),
        )
        val shown = listFor(HostRef(HostKind.Account, "linkzone-cs"), all)
        assertEquals(2, shown.size)
        assertTrue(shown.all { it.id.contains("linkzone-cs") })
    }

    @Test
    fun `local host groups by agent id not by prefix alone`() {
        val all = listOf(
            local("writer", "a"),
            local("coder", "b"),
        )
        // 本地会话的 id 都不含 agentId，只能靠 target_id 区分——
        // 若只用前缀判定，这两条会被归成同一个宿主。
        val writer = listFor(HostRef(HostKind.Local, "writer"), all)
        val coder = listFor(HostRef(HostKind.Local, "coder"), all)
        assertEquals(1, writer.size)
        assertEquals(1, coder.size)
        assertNotEquals(writer.single().id, coder.single().id)
    }

    // ---------- 切换语义 ----------

    @Test
    fun `switching host drops every conversation of the previous host`() {
        val all = listOf(cloud(), server("linkzone-cs"), local("writer"))
        val fromCloud = listFor(HostRef.Cloud, all)
        val toLocal = listFor(HostRef(HostKind.Local, "writer"), all)
        // 两个列表交集必须为空：切宿主是「换掉整张表」，不是追加
        val overlap = fromCloud.map { it.id }.intersect(toLocal.map { it.id }.toSet())
        assertTrue("切换宿主后不应残留旧宿主的会话", overlap.isEmpty())
    }

    @Test
    fun `no active host yields empty list rather than everything`() {
        // 启动早期 activeHost 为 null：此时必须给空列表。
        // 若给全部会话，界面会先闪一下混合列表再收敛，且用户能在切换完成前误点。
        val all = listOf(cloud(), server("x"), local("y"))
        assertTrue(listFor(null, all).isEmpty())
    }

    // ---------- 会话归属的稳定性 ----------

    @Test
    fun `conversation host is stable across repeated calls`() {
        val conv = server("linkzone-cs")
        val first = ConversationHostGrouping.hostOf(conv)
        val second = ConversationHostGrouping.hostOf(conv)
        assertEquals(first, second)
    }

    @Test
    fun `host with same kind and id compares equal`() {
        // selectHost 里用 `==` 判「是否已是当前宿主」，
        // 值相等而非引用相等是这套逻辑成立的前提。
        assertEquals(HostRef(HostKind.Account, "a"), HostRef(HostKind.Account, "a"))
        assertNotEquals(HostRef(HostKind.Account, "a"), HostRef(HostKind.Local, "a"))
        assertNotEquals(HostRef(HostKind.Account, "a"), HostRef(HostKind.Account, "b"))
    }

    @Test
    fun `cloud is account host with reserved id`() {
        // 三宿主模型下云端不是独立 kind，而是 Account 下的保留 id。
        // 这条锁定「它是同一个对象」——避免有人新增 Account 智能体时
        // 用 "cloud" 当 id，与主会话撞车。
        assertEquals(HostRef.Cloud, HostRef(HostKind.Account, HostRef.CLOUD_ID))
        assertTrue(HostRef.Cloud.isCloud)
        assertFalse(HostRef(HostKind.Account, "cloud2").isCloud)
    }

    // ---------- 游客约束 ----------

    @Test
    fun `guest may only stay on local host`() {
        // 游客切到云端会被服务端 401，且会污染全局 sessionExpired。
        // 远程不算：它用那台服务器自己的 admin token，未登录也该能用。
        assertFalse(HostRef(HostKind.Local, "writer").requiresAccount)
        assertTrue(HostRef.Cloud.requiresAccount)
        assertTrue(HostRef(HostKind.Account, "linkzone-cs").requiresAccount)
        assertFalse(HostRef.remote("srv-1", "cs").requiresAccount)
    }

    // ---------- 新建会话的宿主 ----------

    @Test
    fun `new conversation lands on the host it was created under`() {
        val conv = server("linkzone-cs", "new")
        val host = ConversationHostGrouping.hostOf(conv)
        assertEquals(HostKind.Account, host.kind)
        assertEquals("linkzone-cs", host.id)
        // 且它必须属于该宿主的列表——否则「新建后看不见」的 bug 会复现
        assertTrue(listFor(HostRef(HostKind.Account, "linkzone-cs"), listOf(conv)).isNotEmpty())
    }
}
