package com.cjhsy.linkzone.ui.chat

/**
 * 斜杠命令的模型与解析。
 *
 * # 为什么要有斜杠命令
 *
 * 有些操作不该让模型「理解意图」再去做 —— 用户说「压缩一下上下文」，
 * 模型可能回一句「好的，我来压缩」然后什么都没做。命令是**确定性触发**：
 * `/compact` 就是压缩，没有歧义，也不消耗 tokens。
 *
 * # 与 dsh-go 的对应
 *
 * dsh-go 的 catalog（`app/lib/state/commands_state.dart`）分三类：
 *   · app：客户端自己的（new / model / export / features）
 *   · host：引擎注册的（compact / permission / plan / goal / feedback）
 *   · skill：会话可用的技能
 *
 * 这里只有前两类 —— LinkZone 的「引擎」是本地智能体，没有 host RPC，
 * 所以 host 命令在本地实现里直接映射到 ViewModel 方法。技能单独成类，
 * 因为它们本来是 `use_skill` 工具的输入，做成命令只是更快的入口。
 */
internal data class SlashCommand(
    /** 不带斜杠的名字（`compact`），用于匹配与执行 */
    val name: String,
    /** 中文短标题（`压缩`），也作为可输入的别名 */
    val label: String,
    val description: String,
    /** 需要用户继续输入时的占位提示；null = 立即执行 */
    val hint: String? = null,
    val kind: Kind = Kind.App,
    /**
     * 执行动作。hint 为 null 时立即调用；否则等用户补完参数再调用。
     *
     * 参数是「斜杠后面除命令名之外的剩余文本」（已 trim）。
     */
    val run: ((arg: String) -> Unit)? = null,
) {
    enum class Kind { App, Skill }

    /** 面板里显示的主标题：有中文用中文，没有就用命令名 */
    val title: String get() = label.ifBlank { name }
}

/**
 * 从输入内容里解析出「正在输入的斜杠命令」。
 *
 * 只在**整段输入以 `/` 开头**时才算 —— 中途出现的斜杠（`a/b` 路径、
 * `http://`）不能触发面板，否则每次打网址都会弹一次。
 *
 * @return null 表示当前不在命令输入状态
 */
internal fun parseSlashInput(text: String): SlashInput? {
    if (!text.startsWith("/")) return null
    // 第一个空格分隔命令名与参数
    val body = text.drop(1)
    val spaceAt = body.indexOfFirst { it.isWhitespace() }
    val token = if (spaceAt < 0) body else body.substring(0, spaceAt)
    val arg = if (spaceAt < 0) "" else body.substring(spaceAt + 1).trim()
    // 命令名里允许中文（`/压缩`），所以只用空白切分，不限制字符集
    return SlashInput(token = token, arg = arg, hasArg = spaceAt >= 0)
}

internal data class SlashInput(
    /** 已输入的命令名前缀（不含斜杠） */
    val token: String,
    /** 空格之后的参数部分 */
    val arg: String,
    /** 是否已经打了空格（用于判断「参数是否开始」） */
    val hasArg: Boolean,
)

/**
 * 按前缀过滤命令：先按 name 匹配，再按 label 匹配。
 *
 * 精确匹配（`/compact` 完整输入）排在最前 —— 用户可能已经打完只等回车。
 */
internal fun filterSlashCommands(
    all: List<SlashCommand>,
    token: String,
): List<SlashCommand> {
    if (token.isEmpty()) return all
    val lower = token.lowercase()
    val exact = all.filter { it.name.equals(token, ignoreCase = true) || it.label == token }
    val prefixed = all.filter { c ->
        c !in exact && (
            c.name.lowercase().startsWith(lower) ||
                c.label.startsWith(token) ||
                c.description.contains(token, ignoreCase = true)
            )
    }
    return exact + prefixed
}

/**
 * 把命令名解析成命令。同时接受 name 与中文 label（`/compact` 与 `/压缩`）。
 */
internal fun resolveSlashCommand(all: List<SlashCommand>, token: String): SlashCommand? =
    all.firstOrNull {
        it.name.equals(token, ignoreCase = true) || (it.label.isNotBlank() && it.label == token)
    }

/**
 * 本地智能体可用的命令表。
 *
 * 取舍原则：**只收「模型自己做不到或做不准」的事**。
 *   · 压缩上下文 / 切换引擎 / 新建会话：纯客户端状态操作，模型无权
 *   · 技能 / 快捷指令：本来是工具，做成命令只是入口
 *
 * 没有 `/model`：换模型要从模型列表里挑，做成命令还得再弹一次选择器，
 * 不如顶栏直接点（现在顶栏已经去掉了模型胶囊，走扩展面板）。
 */
internal fun buildSlashCommands(
    skills: List<com.cjhsy.linkzone.data.model.LlmSkill>,
    onCompact: () -> Unit,
    onNewChat: () -> Unit,
    onOpenExtensions: () -> Unit,
    onOpenAiHub: () -> Unit,
    onUseSkill: (String) -> Unit,
): List<SlashCommand> = buildList {
    add(
        SlashCommand(
            name = "compact",
            label = "压缩",
            description = "把较早的上下文总结成检查点，释放 token",
            run = { onCompact() },
        )
    )
    add(
        SlashCommand(
            name = "new",
            label = "新对话",
            description = "用当前智能体开一条新会话",
            run = { onNewChat() },
        )
    )
    add(
        SlashCommand(
            name = "extensions",
            label = "扩展",
            description = "打开 AI 扩展面板（技能 / MCP / 记忆 / 工作区）",
            run = { onOpenExtensions() },
        )
    )
    add(
        SlashCommand(
            name = "models",
            label = "模型",
            description = "打开 AI 中心管理模型服务",
            run = { onOpenAiHub() },
        )
    )
    // 技能：每个更省事的入口。名字直接就是技能名，与 use_skill 对齐。
    skills.forEach { skill ->
        add(
            SlashCommand(
                name = skill.name,
                label = skill.name,
                description = skill.description.ifBlank { "使用技能 ${skill.name}" },
                kind = SlashCommand.Kind.Skill,
                run = { onUseSkill(skill.name) },
            )
        )
    }
}
