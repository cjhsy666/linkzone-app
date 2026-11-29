package com.cjhsy.linkzone.core.network

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * [EngineUrl] 的凭证围栏测试。
 *
 * 这些用例全部移植自 dsh-go `packages/dsh_client/test/engine_url_test.dart`，
 * 那是这个设计的上游参考实现。每条 `refuses` 用例对应一个真实的泄漏路径：
 * 名单之外的地址一旦被判为「自己」，Bearer token 就会发给第三方。
 */
class EngineUrlTest {

    private val base = "http://www.linkzone.cc.cd:8808/"

    // ---------- 放行：确实是自己 ----------

    @Test
    fun `accepts own address with path and query`() {
        assertEquals(
            "http://www.linkzone.cc.cd:8808/public/a.png?v=2",
            EngineUrl.own("http://www.linkzone.cc.cd:8808/public/a.png?v=2", base)
        )
    }

    @Test
    fun `accepts any path on own authority`() {
        // 与 dsh-go 的差异：不要求 /api/ 前缀。同主机同端口就是自己，
        // 这样后端新增路由前缀时不会静默丢掉鉴权头。
        assertEquals(
            "http://www.linkzone.cc.cd:8808/api/v1/x",
            EngineUrl.own("http://www.linkzone.cc.cd:8808/api/v1/x", base)
        )
        assertTrue(EngineUrl.isOwn("/anything/at/all", base))
    }

    @Test
    fun `normalizes host case`() {
        assertEquals(
            "http://www.linkzone.cc.cd:8808/public/a.png",
            EngineUrl.own("http://WWW.LINKZONE.CC.CD:8808/public/a.png", base)
        )
    }

    @Test
    fun `resolves relative paths against base`() {
        assertEquals(
            "http://www.linkzone.cc.cd:8808/public/uploads/a.png",
            EngineUrl.own("/public/uploads/a.png", base)
        )
    }

    @Test
    fun `keeps query as written including repeated keys and escapes`() {
        val q = "part=a&part=b&sig=x%2By"
        assertEquals(
            "http://www.linkzone.cc.cd:8808/a.png?$q",
            EngineUrl.own("http://www.linkzone.cc.cd:8808/a.png?$q", base)
        )
    }

    @Test
    fun `never double-encodes escapes in path or query`() {
        // 回归：七参 URI 构造器把参数当未编码组件，会把 %2B 编成 %252B，
        // 签名 URL 必然失效。实现改为字符串拼接后必须逐字保持。
        assertEquals(
            "http://www.linkzone.cc.cd:8808/public/a%20b.png",
            EngineUrl.own("http://www.linkzone.cc.cd:8808/public/a%20b.png", base)
        )
        assertEquals(
            "http://www.linkzone.cc.cd:8808/a.png?t=%2F%3D%2B",
            EngineUrl.own("http://www.linkzone.cc.cd:8808/a.png?t=%2F%3D%2B", base)
        )
    }

    // ---------- 拦截：旧实现会泄漏的地址 ----------

    @Test
    fun `refuses other ports on the same host`() {
        // 旧实现只比 host → 这几个都会带上 token
        assertNull(EngineUrl.own("http://www.linkzone.cc.cd:9999/steal.png", base))
        assertNull(EngineUrl.own("http://www.linkzone.cc.cd/public/a.png", base)) // 80
    }

    @Test
    fun `refuses scheme swap`() {
        assertNull(EngineUrl.own("https://www.linkzone.cc.cd:8808/public/a.png", base))
    }

    @Test
    fun `refuses userInfo injection`() {
        // Java 的 getHost() 能剥掉 userInfo，但不该依赖解析器行为一致
        assertNull(EngineUrl.own("http://user:pw@www.linkzone.cc.cd:8808/x.png", base))
        assertNull(EngineUrl.own("http://www.linkzone.cc.cd:8808@evil.com/x.png", base))
    }

    @Test
    fun `refuses every other address`() {
        listOf(
            "http://evil.com/public/a.png",
            "http://www.linkzone.cc.cd./public/a.png",   // 尾点等价 DNS
            "//evil.com/public/a.png",
            "file:///sdcard/a.png",
            "data:image/png;base64,AAA",
            "not a url",
            "",
        ).forEach { assertNull("should refuse: $it", EngineUrl.own(it, base)) }
    }

    // ---------- 边界 ----------

    @Test
    fun `default port is the same server`() {
        // URI("http://h/x").port == -1，而 "http://h:80/x".port == 80
        // 不归一化会把同一台机器判成两台（放行失败 → 媒体 401）
        assertEquals(
            EngineUrl.authorityOf(java.net.URI("http://h.com/x")),
            EngineUrl.authorityOf(java.net.URI("http://h.com:80/x"))
        )
        assertTrue(EngineUrl.isOwn("http://h.com:80/public/a.png", "http://h.com/"))
        assertFalse(EngineUrl.isOwn("http://h.com:8080/public/a.png", "http://h.com/"))
    }

    @Test
    fun `handles ipv6 literals`() {
        assertTrue(EngineUrl.isOwn("http://[::1]:8808/public/a.png", "http://[::1]:8808/"))
        assertFalse(EngineUrl.isOwn("http://[::1]:9999/public/a.png", "http://[::1]:8808/"))
    }

    @Test
    fun `respects a reverse proxy mount path`() {
        val mount = "http://h.com/lz/"
        assertTrue(EngineUrl.isOwn("/lz/public/a.png", mount))
        assertTrue(EngineUrl.isOwn("http://h.com/lz/public/a.png", mount))
        // 越出挂载点
        assertNull(EngineUrl.own("/public/a.png", mount))
        assertNull(EngineUrl.own("http://h.com/other/a.png", mount))
        assertNull(EngineUrl.own("/lz/../public/a.png", mount))
    }
}
