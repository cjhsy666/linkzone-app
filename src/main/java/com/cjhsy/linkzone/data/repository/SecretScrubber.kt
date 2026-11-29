package com.cjhsy.linkzone.data.repository

import com.cjhsy.linkzone.ai.provider.ProviderSetting
import com.cjhsy.linkzone.data.search.SearchServiceOptions

/**
 * 把敏感字段从配置对象里剥离 / 回填的纯函数集合。
 *
 * ## 为什么单独一个对象
 *
 * 剥离与回填必须**成对且对称**：漏一个字段就是明文落库，多一个字段就是
 * 读出来变成空 key（表现为「模型报 401，但界面上 key 显示已配置」）。
 * 把两者放在同一个文件里，新增 provider 类型时不容易只改一半。
 *
 * ## 为什么不用 @Transient
 *
 * `ProviderSetting` 是 sealed 多态类，`apiKey` 是**业务字段**（UI 要显示、
 * 编辑、测试连接），不是缓存。标记 @Transient 会让序列化直接丢掉它——
 * 那样内存里也没有了。这里做的是「持久化边界上的搬运」：
 *
 * ```
 *   UI/网络层  ── 完整对象（含密钥）──▶  SecretScrubber.scrub()
 *                                              │
 *                                              ▼
 *                                        Room 存无密钥 JSON
 *                                              │
 *   UI/网络层  ◀── 完整对象（含密钥）──  SecretScrubber.restore()
 * ```
 *
 * 纯 JVM 实现（无 Android API），可直接进 `src/test` 单测。
 */
object SecretScrubber {

    /** 从 LLM provider 配置里取出（apiKey, privateKey） */
    fun secretsOf(setting: ProviderSetting): Pair<String, String> = when (setting) {
        is ProviderSetting.OpenAI -> setting.apiKey to ""
        is ProviderSetting.Google -> setting.apiKey to setting.privateKey
        is ProviderSetting.Claude -> setting.apiKey to ""
    }

    /** 清空敏感字段，得到可以安全落库的副本 */
    fun scrub(setting: ProviderSetting): ProviderSetting = when (setting) {
        is ProviderSetting.OpenAI -> setting.copy(apiKey = "")
        is ProviderSetting.Google -> setting.copy(apiKey = "", privateKey = "")
        is ProviderSetting.Claude -> setting.copy(apiKey = "")
    }

    /** 回填敏感字段。参数来自 [SecretStore]，缺省传空串。 */
    fun restore(setting: ProviderSetting, apiKey: String, privateKey: String): ProviderSetting = when (setting) {
        is ProviderSetting.OpenAI -> setting.copy(apiKey = apiKey)
        is ProviderSetting.Google -> setting.copy(apiKey = apiKey, privateKey = privateKey)
        is ProviderSetting.Claude -> setting.copy(apiKey = apiKey)
    }

    /** 从搜索服务配置里取出（apiKey, password）。SearXNG 用后者。 */
    fun secretsOf(options: SearchServiceOptions): Pair<String, String> = when (options) {
        is SearchServiceOptions.TavilyOptions -> options.apiKey to ""
        is SearchServiceOptions.ExaOptions -> options.apiKey to ""
        is SearchServiceOptions.BraveOptions -> options.apiKey to ""
        is SearchServiceOptions.SearXNGOptions -> "" to options.password
    }

    /** 清空敏感字段，得到可以安全落库的副本 */
    fun scrub(options: SearchServiceOptions): SearchServiceOptions = when (options) {
        is SearchServiceOptions.TavilyOptions -> options.copy(apiKey = "")
        is SearchServiceOptions.ExaOptions -> options.copy(apiKey = "")
        is SearchServiceOptions.BraveOptions -> options.copy(apiKey = "")
        is SearchServiceOptions.SearXNGOptions -> options.copy(password = "")
    }

    /** 回填敏感字段 */
    fun restore(options: SearchServiceOptions, apiKey: String, password: String): SearchServiceOptions =
        when (options) {
            is SearchServiceOptions.TavilyOptions -> options.copy(apiKey = apiKey)
            is SearchServiceOptions.ExaOptions -> options.copy(apiKey = apiKey)
            is SearchServiceOptions.BraveOptions -> options.copy(apiKey = apiKey)
            is SearchServiceOptions.SearXNGOptions -> options.copy(password = password)
        }
}
