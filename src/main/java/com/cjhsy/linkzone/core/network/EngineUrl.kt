package com.cjhsy.linkzone.core.network

import java.net.URI
import java.util.Locale

/**
 * 「这个 URL 是不是本机服务端」的判定 —— 携带凭证前必须先过的围栏。
 *
 * 为什么需要这个：消息段里的 url（[com.cjhsy.linkzone.data.model.MessageSegment.mediaUrl]）
 * 来自消息内容，也就是**对端可控**。图片/视频/下载/Coil 都会用它发请求并附带
 * `Authorization: Bearer <access_token>`。如果只比较 `URI.host`，
 * `http://<我们的域名>:9999/x.png` 这种同域名不同端口的地址会拿到 token ——
 * 那可能是完全另一台服务器，等于把登录凭证交给对方。
 *
 * 移植自 dsh-go `DshConnection.ownUri`（packages/dsh_client/lib/src/connection.dart），
 * 判定规则：
 *
 *  1. 带 userInfo（`http://user:pw@host/...`）一律拒绝。Java 的 `getHost()` 会剥掉
 *     这一段，但 `http://real@evil.com/x` 在部分解析器/用户视角下仍会被读成 real。
 *     一律不认，避免歧义。
 *  2. 相对路径（无 scheme 无 authority）→ 只能是本机，但仍要落在挂载点内。
 *  3. 绝对地址 → scheme 必须相同、authority（host:port）必须相同。
 *     http/https 不能互换：8808 上很可能只跑了 http，换 https 是另一个服务。
 *  4. 归一化后路径必须仍在挂载点内（挡 `/public/../other` 与反代子路径越界）。
 *
 * 与 dsh-go 的差异：不再额外要求路径以 `/api/` 开头。同主机同端口就是自己，
 * 令牌发给自己服务器的任意路径不构成泄漏；真正的边界是 authority。这样也避免了
 * 因为后端新增路由前缀而静默丢掉鉴权头。
 *
 * 纯 JVM，无 Android 依赖 —— 可直接进 `src/test` 单测。
 */
object EngineUrl {

    /**
     * 判定 [rawUrl] 是否指向 [baseUrl] 所描述的服务端。
     *
     * @return 归一化后、始终落在 base 主机上的绝对 URL；**不是本机时返回 null**。
     *         调用方必须把 null 当作唯一「不带凭证」的信号（fail-closed）。
     */
    fun own(rawUrl: String, baseUrl: String): String? {
        val base = runCatching { URI(baseUrl) }.getOrNull() ?: return null
        // base 必须是带 host 的绝对 URL，否则无法判定「本机」是谁
        if (base.scheme.isNullOrEmpty()) return null
        if (base.host.isNullOrEmpty()) return null

        val baseAuthority = authorityOf(base) ?: return null
        val mount = (base.rawPath ?: "").trimEnd('/')   // "" 或 "/lz"

        val parsed = runCatching { URI(rawUrl) }.getOrNull() ?: return null

        // ① userInfo 一律拒绝
        if (!parsed.userInfo.isNullOrEmpty()) return null

        val normalized = runCatching { parsed.normalize() }.getOrNull() ?: return null
        val path = normalized.rawPath ?: return null

        val isRelative = normalized.scheme == null && normalized.rawAuthority == null
        if (isRelative) {
            // 相对路径没有 authority 可比，只可能是本机；但必须是绝对路径形式
            if (!path.startsWith("/")) return null
        } else {
            // ③ scheme 必须一致（不做 http↔https 互换）
            if (base.scheme.lowercase(Locale.ROOT) != normalized.scheme?.lowercase(Locale.ROOT)) return null
            val target = authorityOf(normalized) ?: return null
            if (target != baseAuthority) return null
        }

        // ④ 必须落在挂载点内
        if (!withinMount(path, mount)) return null

        // 按字符串拼接，不用七参 URI 构造器：
        // 那个构造器把参数当作**未编码**组件，会把已有的 %2B / %20 再编码一次
        // （sig=x%2By → sig=x%252By），签名 URL 必然失效。
        // path / query 均取自 rawPath / rawQuery，本就是已编码形式，原样拼回去即可。
        return buildString {
            append(base.scheme).append("://").append(baseAuthority)
            append(path)
            normalized.rawQuery?.let { append('?').append(it) }
        }
    }

    /** 便捷判定，语义同 `own(...) != null`。 */
    fun isOwn(rawUrl: String, baseUrl: String): Boolean = own(rawUrl, baseUrl) != null

    /**
     * `host:port`，省略默认端口。
     *
     * 为什么必须归一化默认端口：`URI("http://a.com/x").port` 是 **-1**，
     * 而 `URI("http://a.com:80/x").port` 是 80。不归一化会把同一台机器
     * 判成两个不同的服务端（放行失败 → 媒体 401）。
     * 反之，只比 host 不比 port 就是上面说的泄漏（放行过度）。
     */
    fun authorityOf(uri: URI): String? {
        val host = uri.host?.lowercase(Locale.ROOT)?.takeIf { it.isNotEmpty() } ?: return null
        // IPv6 字面量在 URI 里 host 已含方括号，重建时不要重复包裹
        val shown = if (host.contains(':') && !host.startsWith("[")) "[$host]" else host
        val port = uri.port
        val defaultPort = if (uri.scheme.equals("https", ignoreCase = true)) 443 else 80
        return if (port == -1 || port == defaultPort) shown else "$shown:$port"
    }

    /** 路径是否落在挂载点内。mount 为空表示挂在根。 */
    private fun withinMount(path: String, mount: String): Boolean =
        mount.isEmpty() || path == mount || path.startsWith("$mount/")
}
