package com.cjhsy.linkzone.ui.remote

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.cjhsy.linkzone.core.host.RemoteServerConfig
import com.cjhsy.linkzone.core.host.RemoteServerStore
import com.cjhsy.linkzone.data.remote.HarnessAgent
import com.cjhsy.linkzone.data.remote.RemoteHarnessClient
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

/**
 * 正在编辑的远程服务器草稿。
 *
 * 与 [RemoteServerConfig] 分开而不是直接编辑它：表单里有 `token`（明文，
 * 提交后立刻进 SecretStore）和一个「保持原 token 不变」的状态——这些都不是
 * 配置本身的一部分，混进 data class 会让持久化逻辑变形。
 */
data class RemoteServerDraft(
    /** null = 新建；非空 = 编辑该 id */
    val editingId: String? = null,
    val name: String = "",
    val baseUrl: String = "",
    /** 用户新填的 token；留空表示「不改」（编辑时）或「未填」（新建） */
    val token: String = "",
    /** 新建时必须填 token；编辑时已有 token 则留空即可 */
    val hasExistingToken: Boolean = false,
    val enabled: Boolean = true,
)

data class RemoteServersUiState(
    val servers: List<RemoteServerConfig> = emptyList(),
    val draft: RemoteServerDraft? = null,
    /** 正在探测连通性的服务器 id（null = 没有进行中） */
    val probing: String? = null,
    /** 某台服务器的探测结果：id → 错误信息（null 表示成功或未探测） */
    val probeErrors: Map<String, String?> = emptyMap(),
    /** 每台服务器上可用的智能体数（探测成功后缓存，用于显示「3 个智能体」） */
    val agentCounts: Map<String, Int> = emptyMap(),
    val error: String? = null,
    val message: String? = null,
    val saving: Boolean = false,
) {
    /** 表单是否可提交 */
    val canSave: Boolean get() = draft != null &&
        draft.name.isNotBlank() &&
        draft.baseUrl.isNotBlank() &&
        (draft.hasExistingToken || draft.token.isNotBlank())
}

/**
 * 远程 harness 服务器管理。
 *
 * # 为什么单独一个 ViewModel
 *
 * 它只管「配置」这一件事：增删改、连通性探测。对话相关的逻辑（会话、
 * SSE、审批）全在 [com.cjhsy.linkzone.ui.chat.ChatViewModel] 里，两边
 * 唯一的交集是 [RemoteServerStore] —— 一个 StateFlow。
 *
 * # 探测用 /agents 而不是 /health
 *
 * 见 [RemoteHarnessClient.probe] 的注释：/health 通常不鉴权，
 * 测不出 token 错误，而「地址通了但 token 错了」正是最常见的配置事故。
 */
class RemoteServersViewModel(
    private val store: RemoteServerStore,
    private val client: RemoteHarnessClient,
) : ViewModel() {

    private val _state = MutableStateFlow(RemoteServersUiState())
    val state: StateFlow<RemoteServersUiState> = _state.asStateFlow()

    init {
        viewModelScope.launch {
            store.servers.collect { list ->
                _state.update { it.copy(servers = list) }
            }
        }
    }

    // ---------- 草稿 ----------

    fun startCreate() {
        _state.update {
            it.copy(
                draft = RemoteServerDraft(),
                error = null,
                message = null,
            )
        }
    }

    fun startEdit(config: RemoteServerConfig) {
        _state.update {
            it.copy(
                draft = RemoteServerDraft(
                    editingId = config.id,
                    name = config.name,
                    baseUrl = config.baseUrl,
                    // token 绝不回填到表单：SecretStore 读得出来，但把它显示在
                    // 输入框里等于在屏幕上复述一遍凭证。留空 = 保持不变。
                    token = "",
                    hasExistingToken = store.hasToken(config.id),
                    enabled = config.enabled,
                ),
                error = null,
                message = null,
            )
        }
    }

    fun cancelEdit() = _state.update { it.copy(draft = null, error = null) }

    fun updateDraft(transform: (RemoteServerDraft) -> RemoteServerDraft) {
        _state.update { s -> s.draft?.let { s.copy(draft = transform(it)) } ?: s }
    }

    // ---------- 保存 ----------

    fun save() {
        val s = _state.value
        val d = s.draft ?: return
        if (!s.canSave) return

        val baseUrl = d.baseUrl.trim()
        if (!baseUrl.startsWith("http://") && !baseUrl.startsWith("https://")) {
            _state.update { it.copy(error = "地址需要以 http:// 或 https:// 开头") }
            return
        }

        _state.update { it.copy(saving = true, error = null) }
        val id = d.editingId ?: RemoteServerConfig.newId()
        val existing = s.servers.firstOrNull { it.id == id }
        val config = RemoteServerConfig(
            id = id,
            name = d.name.trim(),
            baseUrl = baseUrl,
            enabled = d.enabled,
            sort = existing?.sort ?: (s.servers.maxOfOrNull { it.sort } ?: 0L) + 10L,
            lastOk = existing?.lastOk,
            lastCheckedAt = existing?.lastCheckedAt ?: 0L,
        )
        store.upsert(config)
        // 只在用户真填了新 token 时覆盖；留空表示「保持原值」
        if (d.token.isNotBlank()) store.putToken(id, d.token.trim())

        _state.update {
            it.copy(
                draft = null,
                saving = false,
                message = if (d.editingId == null) "已添加「${config.name}」" else "已保存",
            )
        }
    }

    fun delete(id: String) {
        val name = _state.value.servers.firstOrNull { it.id == id }?.name.orEmpty()
        store.remove(id)
        _state.update {
            it.copy(
                draft = if (it.draft?.editingId == id) null else it.draft,
                message = "已删除「$name」",
                probeErrors = it.probeErrors - id,
                agentCounts = it.agentCounts - id,
            )
        }
    }

    fun toggleEnabled(config: RemoteServerConfig, enabled: Boolean) {
        store.upsert(config.copy(enabled = enabled))
    }

    // ---------- 连通性 ----------

    /**
     * 探测一台服务器：检查地址、token、返回的智能体数。
     *
     * 结果写回 store（[RemoteServerStore.markChecked]）而不是只留在内存，
     * 这样重启 App 后列表上仍能看到「上次检查：失败」。
     */
    fun probe(config: RemoteServerConfig) {
        val token = store.getToken(config.id)
        if (token.isNullOrBlank()) {
            _state.update {
                it.copy(
                    probeErrors = it.probeErrors + (config.id to "还没有填 admin token"),
                    agentCounts = it.agentCounts - config.id,
                )
            }
            store.markChecked(config.id, false)
            return
        }
        _state.update { it.copy(probing = config.id) }
        viewModelScope.launch {
            val result = runCatching { client.listAgents(config, token) }
            result.fold(
                onSuccess = { agents ->
                    store.markChecked(config.id, true)
                    _state.update {
                        it.copy(
                            probing = null,
                            probeErrors = it.probeErrors + (config.id to null),
                            agentCounts = it.agentCounts + (config.id to agents.size),
                        )
                    }
                },
                onFailure = { e ->
                    store.markChecked(config.id, false)
                    _state.update {
                        it.copy(
                            probing = null,
                            probeErrors = it.probeErrors + (config.id to (e.message ?: "连接失败")),
                            agentCounts = it.agentCounts - config.id,
                        )
                    }
                },
            )
        }
    }

    /** 探测某台服务器上的智能体清单（选择器展开时按需拉取） */
    suspend fun agentsOf(config: RemoteServerConfig): List<HarnessAgent> {
        val token = store.getToken(config.id) ?: return emptyList()
        return runCatching { client.listAgents(config, token) }.getOrDefault(emptyList())
    }

    fun consumeMessage() = _state.update { it.copy(message = null) }
    fun consumeError() = _state.update { it.copy(error = null) }
}
