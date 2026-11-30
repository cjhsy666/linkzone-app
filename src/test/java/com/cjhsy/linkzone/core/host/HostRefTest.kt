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
    fun `recognises server conversation and extracts agent id`() {
        val h = HostRef.of("harness-linkzone-cs:9d8e7f6a")
        assertEquals(HostKind.Server, h?.kind)
        assertEquals("linkzone-cs", h?.id)
    }

    @Test
    fun `recognises cloud conversation`() {
        val h = HostRef.of("conv-8265870934-linkzone-bot")
        assertEquals(HostKind.Cloud, h?.kind)
        assertEquals(HostRef.CLOUD_ID, h?.id)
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
        assertEquals(
            HostKind.Local,
            HostRef.of(HostPrefixes.LOCAL_CONV + "x")?.kind
        )
        assertEquals(
            HostKind.Server,
            HostRef.of(HostPrefixes.SERVER_CONV + "a-b")?.kind
        )
        assertEquals(
            HostKind.Cloud,
            HostRef.of(HostPrefixes.CLOUD_CONV + "1-bot")?.kind
        )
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
        val h = HostRef.of("harness-cs-abc", "bot-harness-ignored")
        assertEquals("cs", h?.id)
    }

    @Test
    fun `missing bot id leaves local agent id null`() {
        val h = HostRef.of("local-conv-abc", "")
        assertEquals(HostKind.Local, h?.kind)
        assertNull(h?.id)
    }

    // ---------- 序列化往返 ----------

    @Test
    fun `encode decode roundtrip`() {
        val cases = listOf(
            HostRef.Cloud,
            HostRef.server("linkzone-cs"),
            HostRef.local("agent-1"),
            HostRef(HostKind.Local, null),   // 未知 agentId
        )
        for (c in cases) {
            assertEquals(c, HostRef.decode(c.encode()))
        }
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
        // Cloud 是单例，id 恒为 CLOUD_ID
        assertEquals(HostRef.Cloud, HostRef.decode("Cloud:whatever"))
        assertEquals(HostRef.Cloud, HostRef.decode("Cloud"))
    }

    // ---------- 语义谓词 ----------

    @Test
    fun `requires account only for cloud and server`() {
        assertTrue(HostRef.Cloud.requiresAccount)
        assertTrue(HostRef.server("a").requiresAccount)
        assertFalse(HostRef.local("a").requiresAccount)
    }

    @Test
    fun `kind predicates are mutually exclusive`() {
        for (h in listOf(HostRef.Cloud, HostRef.server("a"), HostRef.local("a"))) {
            val hits = listOf(h.isCloud, h.isServer, h.isLocal).count { it }
            assertEquals("恰好一个谓词为真: $h", 1, hits)
        }
    }

    // ---------- 值语义 ----------

    @Test
    fun `equality is by kind and id`() {
        assertEquals(HostRef.server("a"), HostRef.server("a"))
        assertEquals(HostRef.local("a"), HostRef.local("a"))
        // 同 id 不同 kind 不相等 —— 这正是旧布尔模型做不到的区分
        assertTrue(HostRef.server("a") != HostRef.local("a"))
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
    fun `recognises server conversation with hyphenated agent id`() {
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
            "conv-1-bot", "conv-", "conv",
            "", "x", "bot-local-a",
        )
        for (s in samples) {
            val legacyLocal = s.startsWith("local-conv-")
            val newLocal = HostRef.of(s)?.isLocal == true
            assertEquals("local 判定分叉: '$s'", legacyLocal, newLocal)

            val legacyServer = s.startsWith("harness-")
            val newServer = HostRef.of(s)?.isServer == true
            assertEquals("server 判定分叉: '$s'", legacyServer, newServer)
        }
    }
}
