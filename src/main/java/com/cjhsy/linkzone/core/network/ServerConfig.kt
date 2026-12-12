package com.cjhsy.linkzone.core.network

import android.content.Context
import android.content.SharedPreferences

/**
 * 服务端地址配置。
 *
 * # 为什么不能是 const val
 *
 * 原先 `BASE_URL` 是编译期常量（`http://www.linkzone.cc.cd:8808/`）。
 * 多租户形态下那是对的：只有一台服务器，改地址就是发版。
 *
 * 单机形态下一台机器一个地址 —— 用户的树莓派、家里的 NAS、笔记本，
 * 地址各不相同，且**必须由用户自己填**。编译期常量意味着每个用户
 * 都得自己编译一个 APK。
 *
 * 因此地址改为运行时可配：默认值仍是原来那个（现有用户零感知），
 * 单机用户在设置里填自己的地址即可。
 *
 * # 为什么用 SharedPreferences 而不是 Room / DataStore
 *
 * 它是**启动路径上必须同步可读**的配置：Koin 构造 Retrofit 时就要，
 * 那时协程还没跑起来。DataStore 是异步的，在这里会逼出一堆
 * runBlocking 或「先给个假地址再重配」。SharedPreferences 的
 * 首次读取是一次小文件 mmap，代价可接受，且语义正好是「同步读一个
 * 极小的键值」。
 *
 * # 为什么不放进 SecureStore
 *
 * 服务端地址不是密钥，加密它没有意义（它本来就会出现在每个请求的
 * URL 里）。SecureStore 打开要解密整个文件，放在启动路径上只会更慢。
 */
object ServerConfig {

    private const val PREFS = "server_config"
    private const val KEY_BASE_URL = "base_url"

    /**
     * 出厂默认地址。
     *
     * 保持与原 `BASE_URL` 常量逐字相同：升级到这版 APP 的多租户用户
     * 不需要做任何事，行为与之前完全一致。
     */
    const val DEFAULT_BASE_URL = "http://www.linkzone.cc.cd:8808/"

    @Volatile
    private var cached: String? = null

    private var prefs: SharedPreferences? = null

    /** 在 Application.onCreate 里调一次（Koin 启动前）。 */
    fun init(context: Context) {
        prefs = context.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        cached = null
    }

    /**
     * 当前生效的服务端地址，**结尾一定带 /**。
     *
     * Retrofit 要求 baseUrl 以 / 结尾，否则 `toString()` 会悄悄丢掉
     * 最后一段路径。历史上这个坑踩过一次（请求打到 `/api/v1api/v1/...`），
     * 所以归一化放在这里统一做，不指望每个调用点自己 trimEnd。
     */
    val baseUrl: String
        get() = cached ?: normalize(
            prefs?.getString(KEY_BASE_URL, null) ?: DEFAULT_BASE_URL
        ).also { cached = it }

    /** 用户是否自定义过地址（UI 据此显示「已修改」）。 */
    fun isCustomized(): Boolean =
        normalizedUserInput(prefs?.getString(KEY_BASE_URL, null)) != null

    /**
     * 保存用户填的地址。
     *
     * @return 归一化后的地址；输入非法时返回 null 且**不写入**。
     *         不写入是刻意的：宁可保留旧地址，也不要让一个打错的地址
     *         生效导致 APP 从此连不上（用户还得能找回设置页）。
     */
    fun setBaseUrl(raw: String): String? {
        val cleaned = normalizedUserInput(raw) ?: return null
        prefs?.edit()?.putString(KEY_BASE_URL, cleaned)?.apply()
        cached = null
        return normalize(cleaned)
    }

    /** 恢复出厂地址。 */
    fun reset() {
        prefs?.edit()?.remove(KEY_BASE_URL)?.apply()
        cached = null
    }

    /**
     * 校验并归一化用户输入。
     *
     * 只接受 http/https 且带 host 的绝对地址。拒绝相对路径与其它 scheme：
     * 一个非 http 的 baseUrl 会让 Retrofit 在构造时报错（崩在启动路径），
     * 而地址来自用户输入，不能假定它对。
     */
    private fun normalizedUserInput(raw: String?): String? {
        val v = raw?.trim().orEmpty()
        if (v.isEmpty()) return null
        if (!v.startsWith("http://") && !v.startsWith("https://")) return null
        // 必须有 host：`http://` 与 `http:///x` 都能过前缀判断。
        val host = v.removePrefix("http://").removePrefix("https://").substringBefore('/')
        if (host.isEmpty()) return null
        return v
    }

    private fun normalize(v: String): String =
        if (v.endsWith("/")) v else "$v/"
}
