package com.cjhsy.linkzone.core.host

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * [HostRef] 的契约测试。
 *
 * 这个类型存在的唯一理由是「让编译器知道你只有三种宿主」，
 * 所以测试的重点不是功能覆盖，而是**边界**：
 * 哪些 id 该被认成哪个宿主，以及认不出时**不猜**。
 *
 * 三宿主模型：
 * ```
 * Local    本机        agentId
 * Account  我的账号    cloud | agentId
 * Remote   远程        (serverId, agentId)
 * ```
 */
class HostRefTest {

    // ---------- 识别：三种宿主各自的 id 形态 ----------

    @Test
    fun `recognises local conversation`() {
        val h = HostRef.of("local-conv-3f2a-11ee-b9d1")
        assertEquals(HostKind.Local, h?.kind)
        // 本地会话 id 不含 agentId，必须为 null 而不是空串
        assertNull(h?.id)
    }

    @Test
    fun `recognises account conversation and extracts agent id`() {
        val h = HostRef.of("harness-linkzone-cs:9d8e7f6a")
        assertEquals(HostKind.Account, h?.kind)
        assertEquals("linkzone-cs", h?.id)
    }

    @Test
    fun `recognises cloud conversation as account host`() {
        val h = HostRef.of("conv-8265870934-linkzone-bot")
        // 云端不是独立 kind，而是 Account 下 id=cloud 的特例
        assertEquals(HostKind.Account, h?.kind)
        assertEquals(HostRef.CLOUD_ID, h?.id)
        assertTrue(h?.isCloud == true)
        assertFalse(h?.isServer == true)
    }

    @Test
    fun `recognises remote conversation with server id`() {
        val h = HostRef.of("rem-srv-abc:linkzone-cs:uuid-1")
        assertEquals(HostKind.Remote, h?.kind)
        assertEquals("srv-abc", h?.serverId)
        assertEquals("linkzone-cs", h?.id)
    }

    @Test
    fun `remote conversation without agent id is not guessed`() {
        // 缺段就返回 null —— 宁可这条会话不显示，也不要归到别的宿主下
        assertNull(HostRef.of("rem-srv-abc"))
        assertNull(HostRef.of("rem-srv-abc:"))
        assertNull(HostRef.of("rem-:agent"))
        assertNull(HostRef.of("rem-"))
    }

    @Test
    fun `unknown id is not guessed`() {
        // 关键：认不出就是 null，绝不 fallback 成某个宿主。
        // 猜错的代价是消息发到别的地方。
        assertNull(HostRef.of(""))
        assertNull(HostRef.of("some-random-id"))
        assertNull(HostRef.of("local-message-1"))   // 乐观消息前缀，不是会话
        assertNull(HostRef.of("bot-local-x"))       // 是 bot id，不是会话 id
    }

    // ---------- 与前缀常量的对应关系 ----------

    @Test
    fun `prefix constants drive recognition`() {
        assertEquals(HostKind.Local, HostRef.of(HostPrefixes.LOCAL_CONV + "x")?.kind)
        assertEquals(HostKind.Account, HostRef.of(HostPrefixes.SERVER_CONV + "a-b")?.kind)
        assertEquals(HostKind.Account, HostRef.of(HostPrefixes.CLOUD_CONV + "1-bot")?.kind)
        assertEquals(HostKind.Remote, HostRef.of(HostPrefixes.REMOTE_CONV + "s:a:u")?.kind)
    }

    // ---------- 从 botId 补齐 agentId ----------

    @Test
    fun `local host gets agent id from bot id`() {
        val h = HostRef.of("local-conv-abc", "bot-local-agent-42")
        assertEquals(HostKind.Local, h?.kind)
        assertEquals("agent-42", h?.id)
    }

    @Test
    fun `local bot id with suffix is split at colon`() {
        // 旧格式 bot-local-{agentId}:{suffix}，agentId 取冒号前
        val h = HostRef.of("local-conv-abc", "bot-local-agent-42:v2")
        assertEquals("agent-42", h?.id)
    }

    @Test
    fun `server host does not need bot id`() {
        val h = HostRef.of("harness-cs:abc", "bot-harness-ignored")
        assertEquals("cs", h?.id)
    }

    @Test
    fun `remote host does not need bot id`() {
        val h = HostRef.of("rem-srv1:cs:abc", "ignored")
        assertEquals(HostKind.Remote, h?.kind)
        assertEquals("cs", h?.id)
        assertEquals("srv1", h?.serverId)
    }

    @Test
    fun `missing bot id leaves local agent id null`() {
        val h = HostRef.of("local-conv-abc", "")
        assertEquals(HostKind.Local, h?.kind)
        assertNull(h?.id)
    }

    // ---------- 序列化往返 ----------

    @Test
    fun `encode decode roundtrip for all kinds`() {
        val cases = listOf(
            HostRef.Cloud,
            HostRef.account("linkzone-cs"),
            HostRef.local("agent-1"),
            HostRef(HostKind.Local, null),        // 未知 agentId
            HostRef.remote("srv-abc", "cs"),
            HostRef.remote("srv-abc", "linkzone-cs"),
        )
        for (c in cases) {
            assertEquals("往返失败: $c → ${c.encode()}", c, HostRef.decode(c.encode()))
        }
    }

    @Test
    fun `encode omits empty segments`() {
        assertEquals("Cloud 的编码不应含多余冒号", "Account:cloud", HostRef.Cloud.encode())
        assertEquals("Account:cs", HostRef.account("cs").encode())
        assertEquals("Local", HostRef(HostKind.Local, null).encode())
        assertEquals("Local:a", HostRef.local("a").encode())
        assertEquals("Remote:srv1:cs", HostRef.remote("srv1", "cs").encode())
    }

    @Test
    fun `decode of unknown kind returns null instead of throwing`() {
        // 旧版本读到新版本写入的 kind 时应当忽略，而不是崩溃
        assertNull(HostRef.decode("future-kind:abc"))
        assertNull(HostRef.decode(null))
        assertNull(HostRef.decode(""))
    }

    @Test
    fun `decode cloud ignores id`() {
        // Cloud 是单例，id 恒为 CLOUD_ID。
        // 注意 `Account`（无 id）现在是**通道**，不是 Cloud——见 HostChannelTest
        assertEquals(HostRef.Cloud, HostRef.decode("Account:cloud"))
        assertEquals(HostRef.Cloud, HostRef.decode("Cloud"))
    }

    @Test
    fun `remote decode requires server and distinguishes channel from agent`() {
        // 有 serverId 无 agentId = 通道（该服务器下全部智能体）
        assertEquals(HostRef.remoteChannel("srv1"), HostRef.decode("Remote:srv1"))
        // 连 serverId 都没有 = 无法定位，返回 null（不猜）
        assertNull(HostRef.decode("Remote"))
        // 两者都有 = 具体智能体
        assertEquals(HostRef.remote("srv1", "cs"), HostRef.decode("Remote:srv1:cs"))
    }

    // ---------- 升级兼容：旧版本写入的三 kind ----------

    @Test
    fun `legacy Cloud decodes to Account cloud`() {
        assertEquals(HostRef.Cloud, HostRef.decode("Cloud:cloud"))
        assertEquals(HostRef.Cloud, HostRef.decode("Cloud:whatever"))
        assertEquals(HostRef.Cloud, HostRef.decode("Cloud"))
    }

    @Test
    fun `legacy Server decodes to Account agent`() {
        assertEquals(HostRef.account("linkzone-cs"), HostRef.decode("Server:linkzone-cs"))
        assertEquals(HostRef(HostKind.Account, null), HostRef.decode("Server"))
    }

    @Test
    fun `legacy Local decodes to Local`() {
        assertEquals(HostRef.local("a"), HostRef.decode("Local:a"))
        assertEquals(HostRef(HostKind.Local, null), HostRef.decode("Local"))
    }

    /**
     * 升级场景的整体验证：旧版本存的所有可能值都必须能读出来。
     *
     * 读不出来的后果是「升个版本，上次用的宿主丢了」，用户会发现自己
     * 莫名跳回本地。这条测试锁住这个行为。
     */
    @Test
    fun `every legacy persisted value decodes to something`() {
        val legacy = listOf(
            "Cloud", "Cloud:cloud",
            "Server", "Server:cs", "Server:linkzone-cs",
            "Local", "Local:a",
        )
        for (raw in legacy) {
            val h = HostRef.decode(raw)
            assertTrue("旧值无法解码: '$raw'", h != null)
        }
    }

    // ---------- 语义谓词 ----------

    @Test
    fun `requires account only for account channel`() {
        assertTrue(HostRef.Cloud.requiresAccount)
        assertTrue(HostRef.account("a").requiresAccount)
        // 远程用那台服务器自己的 admin token，与本站账号无关
        assertFalse(HostRef.remote("s", "a").requiresAccount)
        assertFalse(HostRef.local("a").requiresAccount)
    }

    @Test
    fun `only remote requires server token`() {
        assertTrue(HostRef.remote("s", "a").requiresServerToken)
        assertFalse(HostRef.Cloud.requiresServerToken)
        assertFalse(HostRef.account("a").requiresServerToken)
        assertFalse(HostRef.local("a").requiresServerToken)
    }

    @Test
    fun `isServer covers account agents and remote`() {
        // 两者 UI 行为一致（SSE、不依赖 WS），所以共用一个谓词
        assertTrue(HostRef.account("cs").isServer)
        assertTrue(HostRef.remote("s", "cs").isServer)
        // 云端不是 server（它走 IM 管线）
        assertFalse(HostRef.Cloud.isServer)
        assertFalse(HostRef.local("a").isServer)
    }

    @Test
    fun `kind predicates are mutually exclusive`() {
        for (h in listOf(
            HostRef.Cloud, HostRef.account("a"), HostRef.local("a"), HostRef.remote("s", "a")
        )) {
            val hits = listOf(h.isCloud, h.isServer, h.isLocal).count { it }
            assertEquals("恰好一个谓词为真: $h", 1, hits)
        }
    }

    // ---------- 值语义 ----------

    @Test
    fun `equality is by kind id and server`() {
        assertEquals(HostRef.account("a"), HostRef.account("a"))
        assertEquals(HostRef.local("a"), HostRef.local("a"))
        assertEquals(HostRef.remote("s", "a"), HostRef.remote("s", "a"))

        // 同 id 不同 kind 不相等 —— 这正是旧布尔模型做不到的区分
        assertTrue(HostRef.account("a") != HostRef.local("a"))

        // 同 agentId 不同服务器不相等 —— 两台服务器上都有 "cs" 时必须区分
        assertTrue(HostRef.remote("s1", "cs") != HostRef.remote("s2", "cs"))

        // 未知 agentId 的两个本地宿主相等
        assertEquals(HostRef(HostKind.Local, null), HostRef(HostKind.Local, null))
    }

    // ---------- 服务端会话切分 ----------

    @Test
    fun `new format splits on colon and keeps hyphens in agent id`() {
        // 新格式：':' 分隔，agentId 含 '-' 也能正确切出
        assertEquals("linkzone-cs", HostRef.serverAgentIdOf("harness-linkzone-cs:abc-123"))
        assertEquals("plugin-developer", HostRef.serverAgentIdOf("harness-plugin-developer:uuid"))
        assertEquals("my-agent", HostRef.serverAgentIdOf("harness-my-agent:x-y"))
    }

    @Test
    fun `legacy format still splits on first dash`() {
        // 旧会话文件的兼容路径：行为与旧实现完全一致（含 '-' 的 agentId 会被截断）
        assertEquals("cs", HostRef.serverAgentIdOf("harness-cs-abc-def"))
        assertEquals("linkzone", HostRef.serverAgentIdOf("harness-linkzone-cs-abc"))
        assertEquals("only", HostRef.serverAgentIdOf("harness-only"))
    }

    @Test
    fun `recognises account conversation with hyphenated agent id`() {
        // 真实的坑：linkzone-cs 的 agentId 含 '-'。
        // 旧格式下只能截出 "linkzone"，新格式下必须完整。
        val legacy = HostRef.of("harness-linkzone-cs-9d8e7f6a")
        assertEquals("linkzone", legacy?.id)   // 旧行为，保持兼容

        val fixed = HostRef.of("harness-linkzone-cs:9d8e7f6a")
        assertEquals("linkzone-cs", fixed?.id) // 新格式，正确
    }

    @Test
    fun `server conversation without separator still yields id`() {
        assertEquals("only", HostRef.serverAgentIdOf("harness-only"))
    }

    // ---------- 回归：旧判定必须与新判定一致 ----------

    /**
     * 旧的 `convId.startsWith("local-conv-")` 与新的 `HostRef.of(x)?.isLocal`
     * 必须逐例一致。这条测试是重构期的护栏：一旦两者分叉，
     * 说明有人改了 HostPrefixes 却没同步 Store 里的常量。
     */
    @Test
    fun `legacy prefix check agrees with host ref`() {
        val samples = listOf(
            "local-conv-abc", "local-conv-", "local-conv",
            "local-msg-1", "local-", "local",
            "harness-a-b", "harness-", "harness",
            "rem-s:a:u", "rem-", "rem",
            "conv-1-bot", "conv-", "conv",
            "", "x", "bot-local-a",
        )
        for (s in samples) {
            val legacyLocal = s.startsWith("local-conv-")
            val newLocal = HostRef.of(s)?.isLocal == true
            assertEquals("local 判定分叉: '$s'", legacyLocal, newLocal)

            // 旧 server 判定只看 harness-；新的 isServer 还包含 rem-
            val legacyServer = s.startsWith("harness-")
            val newServer = HostRef.of(s)?.let { it.kind == HostKind.Account && it.isServer } == true
            assertEquals("server 判定分叉: '$s'", legacyServer, newServer)
        }
    }
}
