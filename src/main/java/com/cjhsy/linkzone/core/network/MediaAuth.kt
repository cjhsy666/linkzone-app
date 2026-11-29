package com.cjhsy.linkzone.core.network

import com.cjhsy.linkzone.di.BASE_URL
import org.koin.core.context.GlobalContext

/**
 * 服务器媒体请求鉴权辅助。
 *
 * 服务端已将 /public/uploads/ 与 /public/chat-media/ 改为登录后可下载（防附件 URL 外泄被匿名拖取），
 * APP 侧所有直连本服务器的媒体加载（图片/视频/音频/文件下载/AI 取图）统一经此处附带 Bearer token；
 * 指向外部站点的 URL 不带 token，避免凭证泄漏给第三方。
 *
 * ## 凭证边界必须是 authority，不能是 host
 *
 * 旧实现只比较 `URI.host`，实测会放行这些地址：
 *
 * ```
 * http://www.linkzone.cc.cd:9999/x.png        ← 同域名不同端口 = 另一台服务器
 * http://www.linkzone.cc.cd/x.png             ← 80 端口，另一台服务器
 * http://user:pw@www.linkzone.cc.cd:8808/x    ← userInfo 注入
 * ```
 *
 * 而消息段里的 url 来自消息内容（对端可控），所以这不是理论风险：
 * 对方发一条带 `![](http://我们的域名:9999/x)` 的消息，就能拿到我们的 token。
 *
 * 现在判定统一走 [EngineUrl]（移植自 dsh-go `DshConnection.ownUri`），
 * 语义是 **fail-closed**：证明不了是自己的，就不带凭证。
 */
object MediaAuth {

    private val baseUrl: String get() = BASE_URL

    /**
     * 当前请求头（空 map = 无需鉴权 / 未登录 / 不是本机）。
     *
     * 调用方不得自行判断「是不是本机」再决定要不要设置头 ——
     * 空 map 是唯一允许不带凭证的信号。
     */
    fun headersFor(url: String): Map<String, String> {
        // 先过围栏：不是本机就直接空 map，连 token 都不读
        EngineUrl.own(url, baseUrl) ?: return emptyMap()
        val token = runCatching { GlobalContext.get().get<TokenHolder>().accessToken }
            .getOrNull()?.takeIf { it.isNotEmpty() } ?: return emptyMap()
        return mapOf("Authorization" to "Bearer $token")
    }

    /**
     * 供外部浏览器/系统组件打开的服务器 URL：以 ?token= 形式附带凭证
     * （外部应用无法设置 Authorization 请求头，服务端 /public 处理器同样接受 query token）。
     *
     * 不是本机时原样返回 —— 这条路径会把 token 写进 URL（会进浏览器历史、分享面板），
     * 所以围栏比 [headersFor] 更重要。
     */
    fun urlWithToken(url: String): String {
        val token = headersFor(url)["Authorization"]?.removePrefix("Bearer ") ?: return url
        val sep = if (url.contains('?')) "&" else "?"
        return url + sep + "token=" + java.net.URLEncoder.encode(token, "UTF-8")
    }
}
