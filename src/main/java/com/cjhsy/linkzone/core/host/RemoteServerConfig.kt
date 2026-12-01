package com.cjhsy.linkzone.core.host

import kotlinx.serialization.Serializable

/**
 * 一台远程 harness 服务器的配置。
 *
 * # 对应 dsh-go 的什么
 *
 * dsh-go 的 `SshHostConfig` 是「怎么连上那台机器」（host/port/user/auth +
 * 私钥在 SecretStore）。这里的 [RemoteServerConfig] 是「怎么调它的 API」——
 * 因为 LinkZone 的远程 harness 是 HTTP/SSE，不是 SSH 隧道。
 *
 * 共同点是**同一个划分**：配置进 SharedPreferences，**凭证进 SecretStore**。
 * dsh-go 的注释写得很清楚（`ssh_host_config.dart`）：
 *
 * > The secret itself lives in the [SecretStore] under [SshSecrets] keys,
 * > never in this config.
 *
 * 这里照做：[adminToken] 不在此结构里，而是按 [id] 存进 SecretStore。
 *
 * # 为什么需要多台
 *
 * dsh-go 的 `ssh` 是「用户自己加的机器」，可以有多台。远程 harness 同理：
 * 家里的服务器、公司的、朋友的。而 `(Remote, agentId)` 在两台上都有
 * 同名 agent（比如都叫 `cs`）时会撞，所以 [id] 必须进会话 id。
 */
@Serializable
data class RemoteServerConfig(
    /** 稳定 id（`srv-{uuid}`），同时是 SecretStore 的命名空间 */
    val id: String,
    /** 用户给这台机器起的名字（「家里的服务器」） */
    val name: String,
    /** 基础地址，如 `https://box.example.com:8808/`（结尾斜杠会被归一化） */
    val baseUrl: String,
    /** 是否启用（禁用后不出现在选择器里，但会话与配置保留） */
    val enabled: Boolean = true,
    /** 排序权重（小的在前；用户可拖动调整） */
    val sort: Long = 0L,
    /** 上次连通性检查结果（null = 从未检查） */
    val lastOk: Boolean? = null,
    /** 上次检查时间（毫秒） */
    val lastCheckedAt: Long = 0L,
) {
    /** 归一化后的 baseUrl：去掉尾部斜杠，保证拼接时不会出现 `//` */
    val normalizedBaseUrl: String get() = baseUrl.trim().trimEnd('/') + "/"

    /** SecretStore 中存 admin token 的 key */
    val tokenKey: String get() = "$TOKEN_KEY_PREFIX$id"

    companion object {
        const val TOKEN_KEY_PREFIX = "remote_admin_token_"

        fun newId(): String = "srv-" + java.util.UUID.randomUUID().toString().take(8)
    }
}
