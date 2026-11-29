package com.cjhsy.linkzone.data.repository

import com.cjhsy.linkzone.ai.provider.BalanceOption
import com.cjhsy.linkzone.ai.provider.ProviderSetting
import com.cjhsy.linkzone.data.search.SearchServiceOptions
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * [SecretScrubber] 的对称性测试。
 *
 * ## 为什么这组断言值得写
 *
 * scrub / restore 必须**成对对称**，任何不对称都是静默故障：
 *
 *   - scrub 漏字段 → **密钥明文落进 SQLite**（安全事故，无报错）
 *   - restore 漏字段 → 密钥读成空串 → 模型返回 401，而界面显示「已配置」
 *
 * 两者都不会崩、不会抛异常，只有在真机上用真 key 请求时才会暴露。
 * 这组测试把「每个 provider 类型的每个敏感字段都被处理」钉死，
 * 新增 provider 时如果只改一半，这里会红。
 */
class SecretScrubberTest {

    private fun openAI(key: String = "sk-openai-secret") = ProviderSetting.OpenAI(
        name = "OpenAI",
        apiKey = key,
        baseUrl = "https://api.openai.com/v1",
    )

    private fun google(key: String = "AIza-google-secret", privateKey: String = "-----BEGIN PRIVATE KEY-----") =
        ProviderSetting.Google(
            name = "Google",
            apiKey = key,
            privateKey = privateKey,
            serviceAccountEmail = "svc@project.iam.gserviceaccount.com",
            projectId = "proj",
        )

    private fun claude(key: String = "sk-ant-secret") = ProviderSetting.Claude(
        name = "Claude",
        apiKey = key,
        baseUrl = "https://api.anthropic.com/v1",
    )

    // ---------- scrub：敏感字段必须清空 ----------

    @Test
    fun `scrub clears openai apiKey`() {
        val scrubbed = SecretScrubber.scrub(openAI()) as ProviderSetting.OpenAI
        assertEquals("", scrubbed.apiKey)
    }

    @Test
    fun `scrub clears google apiKey and privateKey`() {
        val scrubbed = SecretScrubber.scrub(google()) as ProviderSetting.Google
        assertEquals("", scrubbed.apiKey)
        assertEquals("", scrubbed.privateKey)
    }

    @Test
    fun `scrub clears claude apiKey`() {
        val scrubbed = SecretScrubber.scrub(claude()) as ProviderSetting.Claude
        assertEquals("", scrubbed.apiKey)
    }

    /** scrub 不得破坏非敏感字段——否则用户会丢配置 */
    @Test
    fun `scrub preserves non-secret fields`() {
        val original = google()
        val scrubbed = SecretScrubber.scrub(original) as ProviderSetting.Google
        assertEquals(original.id, scrubbed.id)
        assertEquals(original.name, scrubbed.name)
        assertEquals(original.baseUrl, scrubbed.baseUrl)
        assertEquals(original.projectId, scrubbed.projectId)
        assertEquals(original.serviceAccountEmail, scrubbed.serviceAccountEmail)
        assertEquals(original.models, scrubbed.models)
        assertEquals(original.balanceOption, scrubbed.balanceOption)
    }

    // ---------- 往返：scrub → restore 必须还原 ----------

    @Test
    fun `roundtrip restores openai apiKey`() {
        val original = openAI()
        val (apiKey, privateKey) = SecretScrubber.secretsOf(original)
        val restored = SecretScrubber.restore(SecretScrubber.scrub(original), apiKey, privateKey)

        assertEquals(original.apiKey, (restored as ProviderSetting.OpenAI).apiKey)
        assertEquals(original, restored)
    }

    @Test
    fun `roundtrip restores google apiKey and privateKey`() {
        val original = google()
        val (apiKey, privateKey) = SecretScrubber.secretsOf(original)
        val restored = SecretScrubber.restore(SecretScrubber.scrub(original), apiKey, privateKey)

        assertEquals(original, restored)
    }

    @Test
    fun `roundtrip restores claude apiKey`() {
        val original = claude()
        val (apiKey, privateKey) = SecretScrubber.secretsOf(original)
        val restored = SecretScrubber.restore(SecretScrubber.scrub(original), apiKey, privateKey)

        assertEquals(original, restored)
    }

    /** 缺省值（存储里没有）时，回填结果等价于 scrubbed → 空 key，而不是抛异常 */
    @Test
    fun `restore with empty secrets yields empty key`() {
        val scrubbed = SecretScrubber.scrub(openAI())
        val restored = SecretScrubber.restore(scrubbed, "", "") as ProviderSetting.OpenAI
        assertEquals("", restored.apiKey)
    }

    // ---------- 类型边界：不能把 A 的 key 填给 B ----------

    @Test
    fun `secretsOf is type-specific`() {
        // OpenAI / Claude 没有 privateKey，第二项必须恒为空
        assertEquals("", SecretScrubber.secretsOf(openAI()).second)
        assertEquals("", SecretScrubber.secretsOf(claude()).second)
        // Google 两项都有
        val (k, pk) = SecretScrubber.secretsOf(google())
        assertTrue(k.isNotEmpty())
        assertTrue(pk.isNotEmpty())
    }

    // ---------- 搜索服务 ----------

    @Test
    fun `scrub clears tavily exa brave keys`() {
        val tavily = SearchServiceOptions.TavilyOptions(apiKey = "tvly-xxx")
        val exa = SearchServiceOptions.ExaOptions(apiKey = "exa-xxx")
        val brave = SearchServiceOptions.BraveOptions(apiKey = "bsa-xxx")

        assertEquals("", (SecretScrubber.scrub(tavily) as SearchServiceOptions.TavilyOptions).apiKey)
        assertEquals("", (SecretScrubber.scrub(exa) as SearchServiceOptions.ExaOptions).apiKey)
        assertEquals("", (SecretScrubber.scrub(brave) as SearchServiceOptions.BraveOptions).apiKey)
    }

    /** SearXNG 的敏感字段是 password，不是 apiKey —— 这是最容易漏的一个 */
    @Test
    fun `scrub clears searxng password but keeps username`() {
        val searx = SearchServiceOptions.SearXNGOptions(
            url = "https://searx.example.com",
            username = "alice",
            password = "s3cret",
        )
        val scrubbed = SecretScrubber.scrub(searx) as SearchServiceOptions.SearXNGOptions

        assertEquals("", scrubbed.password)
        assertEquals("alice", scrubbed.username)  // 用户名不敏感，保留在 JSON
        assertEquals("https://searx.example.com", scrubbed.url)
    }

    @Test
    fun `roundtrip restores searxng password`() {
        val original = SearchServiceOptions.SearXNGOptions(
            url = "https://searx.example.com",
            username = "alice",
            password = "s3cret",
        )
        val (apiKey, password) = SecretScrubber.secretsOf(original)
        assertTrue(apiKey.isEmpty())     // SearXNG 不用 apiKey
        assertEquals("s3cret", password)

        val restored = SecretScrubber.restore(SecretScrubber.scrub(original), apiKey, password)
        assertEquals(original, restored)
    }

    /** 搜索服务的 scrub 不得把 SearXNG 的 url / username 也清掉 */
    @Test
    fun `searxng scrub preserves connection fields`() {
        val original = SearchServiceOptions.SearXNGOptions(
            url = "https://searx.example.com",
            engines = "google,bing",
            language = "zh-CN",
            username = "alice",
            password = "s3cret",
        )
        val scrubbed = SecretScrubber.scrub(original) as SearchServiceOptions.SearXNGOptions

        assertEquals(original.url, scrubbed.url)
        assertEquals(original.engines, scrubbed.engines)
        assertEquals(original.language, scrubbed.language)
        assertEquals(original.username, scrubbed.username)
    }

    /** 逐条验证「凡是含有密钥的类型，scrub 后都不含原文」——防新增类型时漏改 */
    @Test
    fun `no secret survives scrub across all types`() {
        val providerSecrets = listOf(
            SecretScrubber.secretsOf(openAI("SECRET-A")).first,
            SecretScrubber.secretsOf(google("SECRET-B", "SECRET-C")).first,
            SecretScrubber.secretsOf(google("SECRET-B", "SECRET-C")).second,
            SecretScrubber.secretsOf(claude("SECRET-D")).first,
        ).filter { it.isNotEmpty() }
        assertEquals(4, providerSecrets.size)

        val scrubbedProviders = listOf(
            openAI("SECRET-A"), google("SECRET-B", "SECRET-C"), claude("SECRET-D"),
        ).map { SecretScrubber.scrub(it) }

        scrubbedProviders.forEach { p ->
            val flat = p.toString()
            providerSecrets.forEach { secret ->
                assertFalse("scrub 后仍含密钥 $secret：$flat", flat.contains(secret))
            }
        }
    }
}

/**
 * 回填优先级：**存储优先，存储为空时回退到 JSON 明文**。
 *
 * 这条逻辑服务的是「迁移前写下的旧记录」——它们 JSON 里自带 apiKey，
 * 而加密存储里还没有。如果只看存储，用户在迁移跑完前打开设置页会看到
 * 「未配置」，以为配置丢了。
 *
 * 反过来如果只看 JSON，迁移完成后 key 就永远读不出来了。
 * 所以必须是「存储 → JSON」的 fallback，两者都不能少。
 */
class SecretRestorePrecedenceTest {

    /** 模拟 toSetting() 的回填决策 */
    private fun restore(
        storedKey: String,
        storedPrivateKey: String,
        jsonApiKey: String,
        jsonPrivateKey: String,
    ): ProviderSetting {
        val parsed = ProviderSetting.Google(apiKey = jsonApiKey, privateKey = jsonPrivateKey)
        return SecretScrubber.restore(
            parsed,
            apiKey = storedKey.ifEmpty { jsonApiKey },
            privateKey = storedPrivateKey.ifEmpty { jsonPrivateKey },
        )
    }

    @Test
    fun `storage wins when both present`() {
        val got = restore(
            storedKey = "from-store",
            storedPrivateKey = "pk-from-store",
            jsonApiKey = "from-json",
            jsonPrivateKey = "pk-from-json",
        ) as ProviderSetting.Google
        assertEquals("from-store", got.apiKey)
        assertEquals("pk-from-store", got.privateKey)
    }

    @Test
    fun `legacy json wins when storage empty`() {
        // 迁移前：存储还没写入，JSON 里是明文
        val got = restore(
            storedKey = "",
            storedPrivateKey = "",
            jsonApiKey = "legacy-key",
            jsonPrivateKey = "legacy-pk",
        ) as ProviderSetting.Google
        assertEquals("legacy-key", got.apiKey)
        assertEquals("legacy-pk", got.privateKey)
    }

    @Test
    fun `partial storage falls back per field`() {
        // 只有 apiKey 迁了、privateKey 还没迁（迁移中途崩溃）
        val got = restore(
            storedKey = "from-store",
            storedPrivateKey = "",
            jsonApiKey = "from-json",
            jsonPrivateKey = "pk-from-json",
        ) as ProviderSetting.Google
        assertEquals("from-store", got.apiKey)
        assertEquals("pk-from-json", got.privateKey)
    }
}
