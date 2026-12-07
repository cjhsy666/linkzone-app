package com.cjhsy.linkzone.ui.chat

import com.cjhsy.linkzone.data.model.MessageSegment
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive

/**
 * 工具的视觉类别。决定图标与配色，也决定摘要里怎么归类。
 *
 * 与 dsh-go 的 `ToolTone` 一一对应：那套色板按「用户在做什么」分色
 * （跑命令 / 改文件 / 读文件 / 搜索 / 联网 / 委派 / 规划），不是按工具
 * 归属分色。同一个 MCP 服务器下的十个工具全涂一个颜色，等于没有分类。
 */
internal enum class ToolTone {
    Terminal,
    Read,
    Edit,
    Search,
    Web,
    Agent,
    Plan,
    Media,
    Neutral,
}

/**
 * 一次工具调用的展示视图。
 *
 * # 为什么需要映射层
 *
 * 旧实现直接把 `toolName` 原样显示成卡片标题：
 *
 * ```
 * ▣ workspace_read_file
 * ▣ workspace_shell
 * ▣ todo_write
 * ```
 *
 * 三个问题：
 *
 *  1. **动词缺失**。「workspace_shell」没告诉用户它要**跑什么**；而行尾
 *     的「执行中」又没告诉用户**在做什么**。dsh-go 的行是
 *     「运行 · flutter test test/auth」——动词 + 参数摘要，一眼就懂。
 *  2. **下划线分词不符合中文阅读**。`workspace_read_file` 是机器标识符，
 *     不是用户语言。
 *  3. **参数全文倾倒**。旧实现展开后把 `input` 整段 JSON 贴出来，
 *     `workspace_write_file` 写 5KB 文件就把卡片撑到几屏高。
 *
 * # 摘要怎么取
 *
 * 按工具名取最有信息量的那个参数：跑命令取 command，读写文件取 path，
 * 搜索取 pattern，联网取 url/query。这些都学自 dsh-go 的 `ToolView._summary`，
 * 但参数名换成了 LinkZone 自己的（`path` 而非 `file_path`）。
 *
 * 取不到时**不编造**：返回空串，UI 只显示动词。宁可少显示，也不要显示
 * `{"command":"..."}` 这种半截 JSON。
 */
internal class ToolPresentation(
    val name: String,
    /** 原始参数 JSON（流式中可能不完整） */
    private val rawInput: String,
) {
    val tone: ToolTone = toneOf(name)

    /** 中文动词。 */
    val verb: String = verbOf(name)

    /** 摘要是否适合等宽字体（命令、路径、模式）。 */
    val summaryIsCode: Boolean = name in CODE_SUMMARY_TOOLS

    /**
     * 解析后的参数；JSON 不完整（流式中）时为 null。
     *
     * 与 dsh-go 同一优化：参数流每来一个 delta 就变，`{"command":"cd /us`
     * 这种半截串解析必然抛异常。用「结尾是不是 `}`」做廉价前置判断，
     * 省掉每个 delta 一次异常构造（异常很贵）。
     */
    val args: JsonObject? by lazy {
        val trimmed = rawInput.trim()
        if (!trimmed.endsWith("}")) return@lazy null
        runCatching { kotlinx.serialization.json.Json.parseToJsonElement(trimmed).jsonObject }
            .getOrNull()
    }

    /**
     * 一行摘要（不含动词）。
     *
     * 参数还没流完时退化为「从半截 JSON 里抠字符串」——这样「正在生成参数」
     * 那一段也能看到路径慢慢长出来，而不是一片空白。
     */
    val summary: String by lazy { buildSummary() }

    /** 展开区的参数文本：能解析就缩进美化，不能解析就原样。 */
    val prettyInput: String by lazy {
        val obj = args ?: return@lazy rawInput
        runCatching {
            val json = kotlinx.serialization.json.Json { prettyPrint = true }
            json.encodeToString(JsonObject.serializer(), obj)
        }.getOrDefault(rawInput)
    }

    /** 行尾与详情共用同一份 diff，避免展开时重复计算。 */
    val diff: List<DiffLine>? by lazy {
        if (name == "workspace_edit_file") editToolDiff(args) else null
    }
    val diffCounts: Pair<Int, Int>? by lazy { diff?.let(::diffStats) }

    private fun buildSummary(): String {
        fun arg(vararg keys: String): String? {
            val obj = args
            if (obj != null) {
                for (k in keys) {
                    val v = obj[k]?.jsonPrimitiveOrNull?.contentOrNull
                    if (!v.isNullOrBlank()) return v
                }
                return null
            }
            // 参数还在流：从半截 JSON 里抠。只抠这几个键。
            for (k in keys) {
                extractString(rawInput, k)?.let { if (it.isNotBlank()) return it }
            }
            return null
        }

        val oneLine = { s: String -> s.trim().replace(Regex("\\s+"), " ") }

        val primary = (when (name) {
            // 跑命令：命令本身就是最有信息量的摘要
            "workspace_shell" -> arg("command") ?: arg("description")

            // 文件类：路径。worker 显示相对路径更短，但这里没有工作区前缀可剥，
            // 原样显示——宁可长一点，也不要显示错。
            "workspace_read_file", "workspace_write_file", "workspace_edit_file" ->
                arg("path")

            // 搜索类
            "workspace_grep" -> {
                val pattern = arg("pattern")
                val where = arg("path")
                when {
                    pattern == null -> null
                    where.isNullOrBlank() -> pattern
                    else -> "$pattern · $where"
                }
            }
            "workspace_glob" -> arg("pattern")

            // 联网
            "search_web" -> arg("query") ?: arg("q")
            "scrape_web", "web_fetch" -> arg("url")?.replaceFirst(Regex("^https?://"), "")
            "http_request" -> arg("url")?.replaceFirst(Regex("^https?://"), "")

            // 规划
            "todo_write" -> {
                val todos = args?.get("todos")
                val n = runCatching { todos?.jsonArray?.size }.getOrNull()
                if (n != null) "$n 项" else null
            }

            /*
             * 目标三件套：摘要给「目标文本」。
             *
             * 这三行会和待办行一起出现在工具列表里。如果只显示
             * 「设定目标」不带内容，用户要点开才知道目标是什么——
             * 而目标恰恰是最该一眼看到的东西。
             */
            "create_goal", "update_goal" -> arg("text")
            "get_goal" -> null

            // 交付文件：显示文件数 + 第一个文件名
            "present" -> {
                val files = args?.get("files")
                val n = runCatching { files?.jsonArray?.size }.getOrNull()
                val first = runCatching {
                    files?.jsonArray?.firstOrNull()
                        ?.jsonObject?.get("path")?.jsonPrimitiveOrNull?.contentOrNull
                }.getOrNull()
                when {
                    n == null -> null
                    first.isNullOrBlank() -> "$n 个文件"
                    n > 1 -> "$first 等 $n 个"
                    else -> first
                }
            }

            // 读图：路径
            "workspace_read_image" -> arg("path")

            // 工作目录：路径，没传就是「读取当前」
            "working_directory" -> arg("path") ?: "当前目录"

            // 提问 / 通知
            "notify_user" -> arg("title")

            // 提问
            "ask_user", "ask_user_for_photo" -> {
                val first = runCatching {
                    args?.get("questions")?.jsonArray?.firstOrNull()
                        ?.jsonObject?.get("question")?.jsonPrimitiveOrNull?.contentOrNull
                }.getOrNull()
                first
            }

            // 委派
            "subagent" -> arg("description") ?: arg("prompt")

            // 技能
            "use_skill", "create_skill", "update_skill" -> arg("name")

            // 无障碍操作
            "screen" -> null
            "tap" -> arg("id")?.let { "元素 $it" }
            "type" -> arg("text")
            "scroll" -> arg("direction")
            "key" -> arg("key")
            "tap_xy" -> arg("x")?.let { x -> arg("y")?.let { y -> "($x, $y)" } }

            // 交还用户 / 本机命令
            "handoff" -> arg("reason")
            "android_shell" -> arg("command")

            // 后台任务
            "job_output", "job_kill", "job_list" -> arg("job_id") ?: arg("id")

            // 记忆
            "memory_tool" -> arg("content") ?: arg("description")

            // 设备类：这些工具的参数通常没有单一"主轴"，用 description 兜底
            else -> null
        })?.let(oneLine)?.take(120)

        return primary ?: fallbackSummary().orEmpty()
    }

    /**
     * 未知工具的兜底：按「最可能是主轴」的参数顺序挨个试。
     *
     * 顺序学自 dsh-go：command → path → pattern → query → url →
     * description → prompt → name。MCP 工具的参数名五花八门，但十个里有
     * 八个的主轴就是其中之一。
     */
    private fun fallbackSummary(): String? {
        val obj = args ?: return null
        for (key in FALLBACK_KEYS) {
            val v = obj[key]?.jsonPrimitiveOrNull?.contentOrNull
            if (!v.isNullOrBlank()) return v.trim().replace(Regex("\\s+"), " ").take(120)
        }
        // 最后退回第一个非空字符串值
        for ((_, value) in obj) {
            val v = (value as? JsonPrimitive)?.contentOrNull
            if (!v.isNullOrBlank()) return v.trim().replace(Regex("\\s+"), " ").take(120)
        }
        return null
    }

    companion object {
        private val CODE_SUMMARY_TOOLS = setOf(
            "workspace_shell", "android_shell", "workspace_read_file", "workspace_write_file",
            "workspace_edit_file", "workspace_grep", "workspace_glob",
            // 路径类同样用等宽：一眼能看出层级和扩展名
            "workspace_read_image", "present", "working_directory",
            "job_output", "job_kill", "job_list",
        )

        private val FALLBACK_KEYS = listOf(
            "command", "path", "pattern", "query", "url", "description", "prompt", "name",
        )

        /**
         * 工具名 → 视觉类别。
         *
         * 刻意按**语义**归类而不是按前缀：`workspace_read_file` 和
         * `photo_query` 都归到 Read（都是"从某处取东西来看"），
         * `workspace_shell` 和 `job_output` 都归 Terminal（都是命令的产物）。
         */
        fun toneOf(name: String): ToolTone = when (name) {
            "workspace_shell", "job_output", "job_list", "job_kill" -> ToolTone.Terminal
            "android_shell" -> ToolTone.Terminal
            "workspace_read_file", "workspace_glob", "workspace_read_image" -> ToolTone.Read
            "workspace_write_file", "workspace_edit_file" -> ToolTone.Edit
            // 交付文件归到 Read：它是「把已有的东西给你看」，不是产出
            "present" -> ToolTone.Read
            "working_directory" -> ToolTone.Read
            "workspace_grep" -> ToolTone.Search
            "search_web", "scrape_web", "web_fetch", "http_request" -> ToolTone.Web
            "subagent" -> ToolTone.Agent
            "todo_write", "ask_user", "ask_user_for_photo",
            "create_goal", "get_goal", "update_goal" -> ToolTone.Plan
            "image_generate" -> ToolTone.Media
            "screen", "scroll" -> ToolTone.Read
            "type" -> ToolTone.Edit
            "tap", "tap_xy", "key" -> ToolTone.Neutral
            "use_skill", "create_skill", "update_skill" -> ToolTone.Plan
            else -> when {
                // MCP 工具形如 mcp__server__tool
                name.startsWith("mcp__") -> ToolTone.Neutral
                else -> ToolTone.Neutral
            }
        }

        /**
         * 工具名 → 中文动词。
         *
         * 动词是**用户视角**的动作，不是工具的实现："编辑文件"而不是
         * "replace_text"，"运行"而不是 "exec"。
         */
        fun verbOf(name: String): String = when (name) {
            "workspace_shell" -> "运行"
            "android_shell" -> "运行命令"
            "workspace_read_file" -> "读取"
            "workspace_write_file" -> "写入"
            "workspace_edit_file" -> "编辑"
            "workspace_grep" -> "搜索"
            "workspace_glob" -> "查找文件"
            "search_web" -> "联网搜索"
            "scrape_web" -> "抓取网页"
            "web_fetch" -> "抓取网页"
            "http_request" -> "请求接口"
            "todo_write" -> "更新待办"
            "create_goal" -> "设定目标"
            "get_goal" -> "查看目标"
            "update_goal" -> "更新目标"
            "present" -> "交付文件"
            "workspace_read_image" -> "查看图片"
            "working_directory" -> "工作目录"
            "ask_user" -> "询问"
            "handoff" -> "交还操作"
            "ask_user_for_photo" -> "请求照片"
            "subagent" -> "委派子任务"
            "use_skill" -> "调用技能"
            "create_skill", "update_skill" -> "编写技能"
            "job_output" -> "查看任务输出"
            "job_list" -> "列出任务"
            "job_kill" -> "结束任务"
            "image_generate" -> "生成图片"
            "memory_tool" -> "记忆"
            "get_time_info" -> "读取时间"
            "device_info" -> "读取设备信息"
            "phone_control" -> "操作手机"
            "get_location" -> "定位"
            "contacts_query" -> "查询联系人"
            "sms_query" -> "查询短信"
            "call_log_query" -> "查询通话记录"
            "calendar_query" -> "查询日程"
            "calendar_create" -> "创建日程"
            "calendar_delete" -> "删除日程"
            "alarm_create" -> "创建闹钟"
            "alarm_show" -> "查看闹钟"
            "timer_create" -> "创建计时器"
            "clipboard_tool" -> "剪贴板"
            "notify_user" -> "发送通知"
            "conversation_search" -> "搜索会话"
            "recent_chats" -> "读取最近会话"
            "photo_query" -> "查询照片"
            "usage_stats" -> "用量统计"
            "eval_javascript" -> "执行脚本"
            "screen" -> "读取屏幕"
            "tap" -> "点击"
            "type" -> "输入文字"
            "scroll" -> "滚动"
            "key" -> "系统按键"
            "tap_xy" -> "坐标手势"
            else -> when {
                // MCP 工具：取最后一段做动词名，比整串 mcp__github__search 好读
                name.startsWith("mcp__") -> name.substringAfterLast("__").ifBlank { name }
                else -> if (name.isBlank()) "工具调用" else name
            }
        }

        /**
         * 从**不完整的** JSON 里抠出某个键的字符串值。
         *
         * 只用于「参数生成中」这一小段时间，因此可以接受粗糙：
         * 正则匹配 `"key":"..."`，遇到未转义引号就当作值结束。
         * 完整的 JSON 走正规解析，不会用到这里。
         */
        private fun extractString(raw: String, key: String): String? {
            val re = Regex("\"${Regex.escape(key)}\"\\s*:\\s*\"((?:[^\"\\\\]|\\\\.)*)")
            val m = re.find(raw) ?: return null
            return unescapeJson(m.groupValues[1])
        }

        private fun unescapeJson(s: String): String = s.replace(
            Regex("\\\\(u[0-9a-fA-F]{4}|.)")
        ) { m ->
            val e = m.groupValues[1]
            when {
                e == "n" -> "\n"
                e == "t" -> "\t"
                e == "r" -> ""
                e.startsWith("u") && e.length == 5 ->
                    runCatching { String(Character.toChars(e.substring(1).toInt(16))) }.getOrDefault("")
                else -> e
            }
        }
    }
}

/** 安全的 jsonPrimitive：值不是基本类型时返回 null，不抛。 */
private val JsonElement.jsonPrimitiveOrNull
    get() = runCatching { this.jsonPrimitive }.getOrNull()

/** 从 tool 段构造展示视图。 */
internal fun MessageSegment.toolPresentation(): ToolPresentation =
    ToolPresentation(name = get("name"), rawInput = get("input"))

/** 工具调用是否处于"未结束"状态（参数生成中 / 执行中 / 等确认）。 */
internal fun MessageSegment.toolIsActive(): Boolean =
    get("status") in setOf("streaming", "running", "awaiting")

