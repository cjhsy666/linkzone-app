package com.cjhsy.linkzone.core.host

import com.cjhsy.linkzone.core.storage.SecretStore
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.serialization.json.Json

/**
 * 远程 harness 服务器的配置存储。
 *
 * # 职责划分
 *
 * - **配置**（名称/地址/排序）→ SharedPreferences（[prefs]）
 * - **凭证**（admin token）→ [SecretStore]（加密，降级时退回普通 prefs）
 *
 * 与 dsh-go 的 `HostsController` 完全一致：它把 `SshHostConfig` 序列化成
 * JSON 存 SharedPreferences，私钥单独进 SecretStore。
 *
 * # 为什么不用 Room
 *
 * 配置文件通常只有 0-5 条，读写频率极低（用户改一次就存一次）。
 * Room 要新增表 + 迁移，收益不抵成本。
 */
class RemoteServerStore(
    private val prefs: PrefsLike,
    private val secretStore: SecretStore,
    private val json: Json,
) {

    /** 最小化的偏好存储接口：便于单测注入内存实现，不必启动 Android */
    interface PrefsLike {
        fun getString(key: String): String?
        fun putString(key: String, value: String?)
    }

    private val _servers = MutableStateFlow<List<RemoteServerConfig>>(emptyList())

    /** 全部远程服务器（含禁用项），按 [RemoteServerConfig.sort] 升序 */
    val servers: StateFlow<List<RemoteServerConfig>> = _servers.asStateFlow()

    init {
        _servers.value = load()
    }

    private fun load(): List<RemoteServerConfig> = runCatching {
        val raw = prefs.getString(KEY_SERVERS) ?: return emptyList()
        json.decodeFromString(
            kotlinx.serialization.builtins.ListSerializer(RemoteServerConfig.serializer()),
            raw,
        )
    }.getOrDefault(emptyList())

    private fun persist(list: List<RemoteServerConfig>) {
        _servers.value = list.sortedBy { it.sort }
        runCatching {
            prefs.putString(
                KEY_SERVERS,
                json.encodeToString(
                    kotlinx.serialization.builtins.ListSerializer(RemoteServerConfig.serializer()),
                    _servers.value,
                ),
            )
        }
    }

    /** 新增或更新（按 id 匹配）；返回最终保存的配置 */
    fun upsert(config: RemoteServerConfig): RemoteServerConfig {
        val normalized = config.copy(baseUrl = config.baseUrl.trim().trimEnd('/'))
        val list = _servers.value.toMutableList()
        val i = list.indexOfFirst { it.id == normalized.id }
        if (i >= 0) list[i] = normalized else list.add(normalized)
        persist(list)
        return normalized
    }

    fun remove(id: String) {
        persist(_servers.value.filterNot { it.id == id })
        // 连带清理 token：留着会让「已删除的服务器」在 SecretStore 里留下孤儿
        secretStore.remove(RemoteServerConfig.TOKEN_KEY_PREFIX + id)
    }

    /** 记录一次连通性检查结果（不影响 token） */
    fun markChecked(id: String, ok: Boolean, at: Long = System.currentTimeMillis()) {
        val list = _servers.value.map {
            if (it.id == id) it.copy(lastOk = ok, lastCheckedAt = at) else it
        }
        persist(list)
    }

    // ---------- 凭证 ----------

    fun putToken(id: String, token: String) {
        secretStore.put(RemoteServerConfig.TOKEN_KEY_PREFIX + id, token)
    }

    fun getToken(id: String): String? =
        secretStore.get(RemoteServerConfig.TOKEN_KEY_PREFIX + id)?.takeIf { it.isNotBlank() }

    fun hasToken(id: String): Boolean = getToken(id) != null

    companion object {
        private const val KEY_SERVERS = "remote_servers_v1"
    }
}
