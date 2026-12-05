package com.cjhsy.linkzone.ui.settings

import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Api
import androidx.compose.material.icons.filled.BarChart
import androidx.compose.material.icons.filled.Chat
import androidx.compose.material.icons.filled.Dns
import androidx.compose.material.icons.filled.Extension
import androidx.compose.material.icons.filled.Hub
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.Memory
import androidx.compose.material.icons.filled.Notifications
import androidx.compose.material.icons.filled.Palette
import androidx.compose.material.icons.filled.Person
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.SmartToy
import androidx.compose.material.icons.filled.Speed
import androidx.compose.material.icons.filled.Terminal
import androidx.compose.material.icons.filled.VolumeUp
import androidx.compose.ui.graphics.vector.ImageVector

/**
 * 设置的**唯一索引**：每个可搜索的条目在这里登记一次。
 *
 * # 为什么要有这张表
 *
 * 设置项散在 6 个页面文件里（AppSettings / Settings / AiHub / Appearance /
 * LlmLocalTools / 各 Llm* 页）。如果搜索靠「各自维护一份关键词」，
 * 迟早出现「页面里有、但搜不到」或者「搜到了、点进去找不到」。
 *
 * 这里让**页面标题与搜索索引同源**：加设置项时只改这张表，
 * 页面和搜索一起更新。
 *
 * # 与 dsh-go 的对应
 *
 * dsh-go 的 `settings/index/spots.dart` 用同一套 `SettingsSpot`
 * 承担三件事：页面行标题、搜索命中、`dshgo://open/<id>` 深链。
 * 这里先做前两件 —— 深链在我们这还没有使用场景。
 *
 * # 为什么用 enum 而不是 data class 列表
 *
 * 每个条目需要稳定的 [id]（用于去重、日志、将来的深链），
 * enum 的名字天然唯一且编译期检查。
 */
enum class SettingsSpot(
    /** 稳定 id；改名等于破坏兼容，只增不改 */
    val id: String,
    val title: String,
    val subtitle: String,
    val group: SettingsGroupKind,
    val destination: SettingsDestination,
    val icon: ImageVector,
    /** 额外的搜索词：用户可能输入的同义词、缩写、旧名字 */
    val keywords: List<String> = emptyList(),
) {
    // ---------- 本机 ----------
    LOCAL_SETTINGS(
        id = "local_settings",
        title = "本机设置",
        subtitle = "模型服务、本地智能体、工具与历史保留",
        group = SettingsGroupKind.Local,
        destination = SettingsDestination.Route(Targets.SETTINGS),
        icon = Icons.Filled.SmartToy,
        keywords = listOf("智能体", "agent", "历史"),
    ),
    AI_HUB(
        id = "ai_hub",
        title = "AI 中心",
        subtitle = "技能、MCP 服务器、联网搜索、长期记忆、代码工作区",
        group = SettingsGroupKind.Local,
        destination = SettingsDestination.Route(Targets.LLM_HUB),
        icon = Icons.Filled.Hub,
        keywords = listOf("ai", "hub", "中心"),
    ),

    // ---------- AI 能力 ----------
    MODEL_PROVIDERS(
        id = "model_providers",
        title = "模型服务",
        subtitle = "接入 OpenAI / Google / Claude 等服务商",
        group = SettingsGroupKind.Ai,
        destination = SettingsDestination.Route(Targets.LLM_PROVIDERS),
        icon = Icons.Filled.Api,
        keywords = listOf("api", "key", "provider", "服务商", "openai", "claude", "gemini"),
    ),
    LOCAL_AGENTS(
        id = "local_agents",
        title = "本地智能体",
        subtitle = "创建并管理你的 AI 智能体",
        group = SettingsGroupKind.Ai,
        destination = SettingsDestination.Route(Targets.LLM_AGENTS),
        icon = Icons.Filled.SmartToy,
        keywords = listOf("agent", "角色", "人格", "提示词"),
    ),
    AI_EXTENSIONS(
        id = "ai_extensions",
        title = "AI 扩展",
        subtitle = "技能 / 提示词 / 快捷指令 / 云端指令",
        group = SettingsGroupKind.Ai,
        destination = SettingsDestination.Route(Targets.LLM_EXTENSIONS),
        icon = Icons.Filled.Extension,
        keywords = listOf("skill", "技能", "lorebook", "世界书", "快捷"),
    ),
    MCP_SERVERS(
        id = "mcp_servers",
        title = "MCP 服务器",
        subtitle = "配置外部工具与数据源",
        group = SettingsGroupKind.Ai,
        destination = SettingsDestination.Route(Targets.LLM_MCP),
        icon = Icons.Filled.Hub,
        keywords = listOf("mcp", "工具", "tool"),
    ),
    WEB_SEARCH(
        id = "web_search",
        title = "联网搜索",
        subtitle = "让智能体能检索实时网络信息",
        group = SettingsGroupKind.Ai,
        destination = SettingsDestination.Route(Targets.LLM_SEARCH),
        icon = Icons.Filled.Search,
        keywords = listOf("search", "搜索", "tavily", "exa", "bing"),
    ),
    LONG_TERM_MEMORY(
        id = "long_term_memory",
        title = "长期记忆",
        subtitle = "跨会话持久化的记忆与知识",
        group = SettingsGroupKind.Ai,
        destination = SettingsDestination.Route(Targets.LLM_MEMORY),
        icon = Icons.Filled.Memory,
        keywords = listOf("memory", "记忆", "memories"),
    ),
    LOCAL_TOOLS(
        id = "local_tools",
        title = "本地工具",
        subtitle = "剪贴板/日历/闹钟/HTTP 请求等",
        group = SettingsGroupKind.Ai,
        destination = SettingsDestination.Route(Targets.LLM_LOCAL_TOOLS),
        icon = Icons.Filled.Notifications,
        keywords = listOf("tool", "工具", "剪贴板", "日历", "闹钟", "定位", "通讯录", "短信"),
    ),
    WORKSPACE(
        id = "workspace",
        title = "代码工作区",
        subtitle = "本机或 SSH 远端：文件浏览与命令台",
        group = SettingsGroupKind.Ai,
        destination = SettingsDestination.Route(Targets.LLM_WORKSPACE),
        icon = Icons.Filled.Terminal,
        keywords = listOf("workspace", "工作区", "文件", "shell", "终端", "ssh"),
    ),

    // ---------- 外观 ----------
    APPEARANCE(
        id = "appearance",
        title = "外观",
        subtitle = "深色模式、动态取色",
        group = SettingsGroupKind.Appearance,
        destination = SettingsDestination.Route(Targets.APPEARANCE),
        icon = Icons.Filled.Palette,
        keywords = listOf("theme", "主题", "深色", "浅色", "暗色", "夜间", "取色"),
    ),
    VOICE_SETTINGS(
        id = "voice_settings",
        title = "朗读",
        subtitle = "语速、音高与试听",
        group = SettingsGroupKind.Appearance,
        destination = SettingsDestination.Route(Targets.VOICE),
        icon = Icons.Filled.VolumeUp,
        keywords = listOf("tts", "语音", "朗读", "语速", "音高", "播报", "声音"),
    ),
    NOTIFICATION_SETTINGS(
        id = "notification_settings",
        title = "通知",
        subtitle = "回复完成时提醒",
        group = SettingsGroupKind.Appearance,
        destination = SettingsDestination.Route(Targets.NOTIFICATION_PREFS),
        icon = Icons.Filled.Notifications,
        keywords = listOf("notification", "提醒", "通知", "完成", "声音"),
    ),
    PERFORMANCE(
        id = "performance",
        title = "性能",
        subtitle = "动画与渲染节流，低端机更流畅",
        group = SettingsGroupKind.Appearance,
        destination = SettingsDestination.Route(Targets.PERFORMANCE),
        icon = Icons.Filled.Speed,
        keywords = listOf("performance", "性能", "动画", "流畅", "卡顿", "节流"),
    ),
    REPLY_PREFERENCES(
        id = "reply_preferences",
        title = "回复偏好",
        subtitle = "思考过程展示与回复语言",
        group = SettingsGroupKind.Appearance,
        destination = SettingsDestination.Route(Targets.REPLY_PREFS),
        icon = Icons.Filled.Chat,
        keywords = listOf("reply", "回复", "思考", "thinking", "语言", "偏好"),
    ),

    // ---------- 连接 ----------
    ACCOUNT(
        id = "account",
        title = "我的账号",
        subtitle = "个人资料、钱包、签到",
        group = SettingsGroupKind.Connection,
        destination = SettingsDestination.Route(Targets.PROFILE),
        icon = Icons.Filled.Person,
        keywords = listOf("profile", "账号", "资料", "钱包", "签到"),
    ),
    REMOTE_SERVERS(
        id = "remote_servers",
        title = "远程服务器",
        subtitle = "用别人的 LinkZone 服务器上的智能体",
        group = SettingsGroupKind.Connection,
        destination = SettingsDestination.Route(Targets.REMOTE_SERVERS),
        icon = Icons.Filled.Dns,
        keywords = listOf("remote", "远程", "token", "服务器"),
    ),

    // ---------- 数据 ----------
    USAGE_STATS(
        id = "usage_stats",
        title = "用量统计",
        subtitle = "Token 用量、请求数与每日趋势",
        group = SettingsGroupKind.Data,
        destination = SettingsDestination.Route(Targets.STATS),
        icon = Icons.Filled.BarChart,
        keywords = listOf("usage", "token", "用量", "统计", "花费"),
    ),
    PRIVACY(
        id = "privacy",
        title = "隐私",
        subtitle = "本地数据导出与清除",
        group = SettingsGroupKind.Data,
        destination = SettingsDestination.Route(Targets.PRIVACY),
        icon = Icons.Filled.Lock,
        keywords = listOf("privacy", "隐私", "数据", "导出", "清除", "删除"),
    ),

    // ---------- 关于 ----------
    ABOUT(
        id = "about",
        title = "关于",
        subtitle = "LinkZone · 本地优先的 AI 助手",
        group = SettingsGroupKind.About,
        // 还没有独立页面：留在这里是为了让它在搜索里可见，
        // 且页面标题与索引同源（以后加页面时只改 destination）
        destination = SettingsDestination.None,
        icon = Icons.Filled.Info,
    ),
    ;

    /** 全部搜索词（标题 + 副标题 + 别名 + id），小写化后用于匹配 */
    val haystack: String =
        (listOf(id, title, subtitle) + keywords).joinToString(" ").lowercase()
}

/** 分组：只影响搜索结果的分节，不影响页面顺序 */
enum class SettingsGroupKind(val label: String) {
    Local("本机"),
    Ai("AI 能力"),
    Appearance("外观"),
    Connection("连接"),
    Data("数据"),
    About("关于"),
}

/**
 * 目标页面。用字符串而不是直接引用 `Routes`：
 * ui.settings 包不该依赖 ui.navigation（那会把导航栈带进一个纯展示模块）。
 */
sealed interface SettingsDestination {
    data class Route(val route: String) : SettingsDestination

    /** 有这一项但还没有可跳转的页面（例如「关于」） */
    data object None : SettingsDestination
}

/** 路由常量的复本 —— 与 `Routes` 里的值必须一致 */
object Targets {
    const val SETTINGS = "settings"
    const val LLM_HUB = "llm_hub"
    const val LLM_PROVIDERS = "llm_providers"
    const val LLM_AGENTS = "llm_agents"
    const val LLM_EXTENSIONS = "llm_extensions"
    const val LLM_MCP = "llm_mcp"
    const val LLM_SEARCH = "llm_search"
    const val LLM_MEMORY = "llm_memory"
    const val LLM_LOCAL_TOOLS = "llm_local_tools"
    const val LLM_WORKSPACE = "llm_workspace"
    const val STATS = "stats"
    const val PROFILE = "profile"
    const val REMOTE_SERVERS = "remote_servers"
    const val APPEARANCE = "appearance"
    const val VOICE = "voice"
    const val NOTIFICATION_PREFS = "notification_prefs"
    /** 性能：动画与渲染节流 */
    const val PERFORMANCE = "performance"
    /** 回复偏好：思考展示与回复语言 */
    const val REPLY_PREFS = "reply_prefs"
    /** 隐私：数据导出与清除 */
    const val PRIVACY = "privacy"
}

/**
 * 按查询词过滤。
 *
 * # 匹配规则
 *
 * 每个空格分隔的词都必须命中（AND）——「记忆 删除」能缩小到记忆页，
 * 而不是把两个词的结果都列出来。
 *
 * # 排序
 *
 * 先按分组归并，组内再按匹配度排。
 *
 * 之前是全局按匹配度排 —— 同一个分组会被拆散（「模型服务」和「长期记忆」
 * 都属 AI，中间夹着别的组）。两个后果：
 *   1. 列表里出现多个同名分组标头
 *   2. 界面上按分组切段时，标头的 key 会重复 → LazyColumn 直接抛
 *      「Key "hdr_Ai" was already used」崩溃
 *
 * 归并后组内仍保留匹配度顺序，「长期记忆」在 AI 组里依旧排在
 * 副标题碰巧含「记忆」的条目前面。
 */
fun searchSettings(query: String): List<SettingsSpot> {
    val terms = query.trim().lowercase().split(Regex("\\s+")).filter { it.isNotEmpty() }
    if (terms.isEmpty()) return SettingsSpot.entries.toList()

    val byRelevance = compareByDescending<SettingsSpot> { spot ->
        // 标题以查询词开头 > 标题包含 > 其他
        val q = terms.joinToString(" ")
        when {
            spot.title.lowercase().startsWith(q) -> 2
            spot.title.lowercase().contains(terms.first()) -> 1
            else -> 0
        }
    }.thenBy { it.title }

    return SettingsSpot.entries
        .filter { spot -> terms.all { spot.haystack.contains(it) } }
        // 分组顺序用枚举声明顺序（本机 → AI → 外观 → 连接 → 数据 → 关于），
        // 与设置页的分组排列一致；组内再按匹配度。
        .sortedWith(
            compareBy<SettingsSpot> { it.group.ordinal }
                .then(byRelevance)
        )
}
