package com.cjhsy.linkzone.core.host

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 通道（channel）粒度的契约测试。
 *
 * # 这一层为什么存在
 *
 * `activeHost` 曾经是「某个智能体」（`Local:writer`），于是抽屉列表过滤后
 * 只剩一个智能体的会话，「按智能体分组」恒为一组——分组因此被误判为
 * 没有信息量而删掉。用户随后问「为什么没有智能体排序了」。
 *
 * 根因是**粒度错了**，不是分组没用。现在拆成两层：
 *   · 通道 `Local` / `Account` / `Remote:srv-x`  → activeHost 的形态
 *   · 会话 `Local:writer` / `Account:cs`         → 分组的依据
 *
 * 这些用例锁住「两层不要再次混在一起」。
 */
class HostChannelTest {

    // ---------- 通道形态：id 为 null ----------

    @Test
    fun `channel factories carry no agent id`() {
        assertNull(HostRef.LocalChannel.id)
        assertNull(HostRef.AccountChannel.id)
        assertNull(HostRef.remoteChannel("srv-1").id)

        assertEquals("srv-1", HostRef.remoteChannel("srv-1").serverId)
    }

    @Test
    fun `channel is recognisable`() {
        assertTrue(HostRef.LocalChannel.isChannel)
        assertTrue(HostRef.AccountChannel.isChannel)
        assertTrue(HostRef.remoteChannel("srv-1").isChannel)

        // 具体智能体不是通道
        assertFalse(HostRef.local("writer").isChannel)
        assertFalse(HostRef.account("cs").isChannel)
        assertFalse(HostRef.remote("srv-1", "cs").isChannel)
        // 云端是具体会话（绑在 cloud 这个 id 上），不是通道
        assertFalse(HostRef.Cloud.isChannel)
    }

    @Test
    fun `channel of any host drops the agent id but keeps server`() {
        assertEquals(HostRef.LocalChannel, HostRef.local("writer").channel())
        assertEquals(HostRef.AccountChannel, HostRef.account("cs").channel())
        assertEquals(HostRef.AccountChannel, HostRef.Cloud.channel())
        assertEquals(
            HostRef.remoteChannel("srv-1"),
            HostRef.remote("srv-1", "cs").channel(),
        )
        // 两台不同服务器的同名 agent 通道不同
        assertEquals(
            HostRef.remoteChannel("srv-2"),
            HostRef.remote("srv-2", "cs").channel(),
        )
    }

    // ---------- belongsTo：通道收全部，具体只收自己 ----------

    @Test
    fun `channel owns every agent of its kind`() {
        val local = HostRef.LocalChannel
        assertTrue(HostRef.local("writer").belongsTo(local))
        assertTrue(HostRef.local("coder").belongsTo(local))
        // 别的 kind 不算
        assertFalse(HostRef.account("cs").belongsTo(local))
        assertFalse(HostRef.Cloud.belongsTo(local))
    }

    @Test
    fun `account channel owns both cloud and server agents`() {
        val channel = HostRef.AccountChannel
        // 这是「我的账号」的核心承诺：一个登录入口，云端 + 服务端智能体都在这
        assertTrue(HostRef.Cloud.belongsTo(channel))
        assertTrue(HostRef.account("cs").belongsTo(channel))
        assertTrue(HostRef.account("butler").belongsTo(channel))
        assertFalse(HostRef.local("writer").belongsTo(channel))
    }

    @Test
    fun `remote channel is scoped to one server`() {
        val srv1 = HostRef.remoteChannel("srv-1")
        assertTrue(HostRef.remote("srv-1", "cs").belongsTo(srv1))
        // 同名 agent 在另一台服务器上不属于这里
        assertFalse(HostRef.remote("srv-2", "cs").belongsTo(srv1))
        // 本地/账号也不算
        assertFalse(HostRef.local("cs").belongsTo(srv1))
    }

    @Test
    fun `concrete host only owns itself`() {
        val writer = HostRef.local("writer")
        assertTrue(writer.belongsTo(writer))
        assertFalse(HostRef.local("coder").belongsTo(writer))
    }

    @Test
    fun `null channel owns nothing`() {
        assertFalse(HostRef.local("writer").belongsTo(null))
        assertFalse(HostRef.Cloud.belongsTo(null))
    }

    // ---------- 持久化往返 ----------

    @Test
    fun `channel roundtrips through encode decode`() {
        assertEquals(HostRef.LocalChannel, HostRef.decode(HostRef.LocalChannel.encode()))
        assertEquals(HostRef.AccountChannel, HostRef.decode(HostRef.AccountChannel.encode()))
        val remote = HostRef.remoteChannel("srv-9")
        assertEquals(remote, HostRef.decode(remote.encode()))
    }

    @Test
    fun `legacy per-agent value is upgraded to its channel on restore`() {
        // 旧版本存的是 Local:writer。恢复时一律 channel() 一次，
        // 否则升级后列表只剩那一个智能体的会话。
        val legacy = HostRef.decode("Local:writer")
        assertEquals("writer", legacy?.id)
        assertEquals(HostRef.LocalChannel, legacy?.channel())

        val legacyServer = HostRef.decode("Server:linkzone-cs")
        assertEquals(HostRef.AccountChannel, legacyServer?.channel())
    }

    @Test
    fun `cloud id still distinguishes concrete cloud from account channel`() {
        // Account 与 Cloud 在 encoded 上不同：一个是 "Account"，一个是 "Account:cloud"
        assertTrue(HostRef.Cloud.isCloud)
        assertFalse(HostRef.AccountChannel.isCloud)
        assertEquals(HostRef.Cloud, HostRef.decode("Account:cloud"))
        assertEquals(HostRef.AccountChannel, HostRef.decode("Account"))
    }
}
