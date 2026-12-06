package com.cjhsy.linkzone.data.ai

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.add
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.encodeToJsonElement
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put
import com.cjhsy.linkzone.ai.core.InputSchema
import com.cjhsy.linkzone.ai.core.Tool
import com.cjhsy.linkzone.ai.ui.UIMessagePart
import com.cjhsy.linkzone.data.model.AssistantMemory

/**
 * memory_tool —— 移植自 RikkaHub MemoryTools。
 *
 * 模型经 create/edit/delete 维护长期记忆；已有记忆在生成前由
 * [buildMemoryPrompt] 注入系统提示。
 *
 * # 为什么还带一个 `list`
 *
 * 描述里原本写着「if you cannot identify it, search the memories first」，
 * 但枚举里只有 create/edit/delete —— 模型被指去用一个不存在的动作，
 * 偶尔会真的调 `action=search` 然后拿到错误。
 *
 * 加 `list` 而不是加 `search`：记忆本来就全量注入了系统提示，模型手上
 * 已有全部 id 和内容，需要的是「重新确认一遍」而不是「检索」。而且一旦
 * 记忆超出了注入预算（见 [buildMemoryPrompt]），`list` 还能列出被裁掉
 * 的那部分，语义正好。
 */
fun buildMemoryTools(
    json: Json,
    onCreation: suspend (String) -> AssistantMemory,
    onUpdate: suspend (Int, String) -> AssistantMemory,
    onDelete: suspend (Int) -> Unit,
    /** 列出全部记忆（id 升序）。为 null 时不提供 list 动作。 */
    onList: (suspend () -> List<AssistantMemory>)? = null,
): List<Tool> = listOf(
    Tool(
        name = "memory_tool",
        description = """
            Store long-term information that should persist across conversations.
            `action` selects the operation:
            - create: add a new memory, needs `content`
            - edit:   rewrite an existing memory, needs `id` + `content`
            - delete: remove an existing memory, needs `id`${if (onList != null) """
            - list:   return every memory with its id and content; no other fields needed""" else ""}

            The <memories> block in the system prompt already lists the stored memories with
            their ids; use `id` values that were actually given there or by a previous
            create/edit result. Never invent an id, and never delete or edit a record
            you have not seen — if it is not in the list, call `action=list` before guessing.

            Prefer editing an existing record over creating a near-duplicate.
            Do not store sensitive attributes (ethnicity, religion, sexual orientation,
            political views, sex life, criminal records).
            Do not quote memory content back to the user unless they ask for it.
    """.trimIndent().replace("\n", " "),
        parameters = {
            InputSchema.Obj(
                properties = buildJsonObject {
                    put("action", buildJsonObject {
                        put("type", "string")
                        put(
                            "enum",
                            buildJsonArray {
                                add("create")
                                add("edit")
                                add("delete")
                                if (onList != null) add("list")
                            }
                        )
                        put(
                            "description",
                            if (onList != null) "Operation to perform: create, edit, delete, or list"
                            else "Operation to perform: create, edit, or delete"
                        )
                    })
                    put("id", buildJsonObject {
                        put("type", "integer")
                        put("description", "The id of the memory record (required for edit/delete)")
                    })
                    put("content", buildJsonObject {
                        put("type", "string")
                        put("description", "The content of the memory record (required for create/edit)")
                    })
                },
                required = listOf("action")
            )
        },
        execute = {
            val params = it.jsonObject
            val action = params["action"]?.jsonPrimitive?.contentOrNull ?: error("action is required")
            val payload = when (action) {
                "create" -> {
                    val content = params["content"]?.jsonPrimitive?.contentOrNull ?: error("content is required")
                    json.encodeToJsonElement(AssistantMemory.serializer(), onCreation(content))
                }

                "edit" -> {
                    val id = params["id"]?.jsonPrimitive?.intOrNull ?: error("id is required")
                    val content = params["content"]?.jsonPrimitive?.contentOrNull ?: error("content is required")
                    json.encodeToJsonElement(AssistantMemory.serializer(), onUpdate(id, content))
                }

                "delete" -> {
                    val id = params["id"]?.jsonPrimitive?.intOrNull ?: error("id is required")
                    onDelete(id)
                    buildJsonObject {
                        put("success", true)
                        put("id", id)
                    }
                }

                "list" -> {
                    val all = onList?.invoke()
                        ?: error("action 'list' is not available")
                    buildJsonObject {
                        put("count", all.size)
                        put("memories", buildJsonArray {
                            all.forEach { memory ->
                                add(buildJsonObject {
                                    put("id", memory.id)
                                    put("content", memory.content)
                                })
                            }
                        })
                    }
                }

                else -> {
                    val allowed = buildList {
                        add("create"); add("edit"); add("delete")
                        if (onList != null) add("list")
                    }
                    error("unknown action: $action, must be one of [${allowed.joinToString(", ")}]")
                }
            }
            listOf(UIMessagePart.Text(payload.toString()))
        }
    )
)

/**
 * 记忆注入提示块（RikkaHub buildMemoryPrompt 对齐）：以 JSON 数组形式
 * 列出 id 与 content，追加进系统提示。
 *
 * # 为什么需要预算
 *
 * 原实现无条件全量拼接。记忆是一轮一轮攒起来的，没有上限时它会单调
 * 增长，直到某天把上下文预算吃掉一大块 —— 而用户看到的只是「AI 变笨了」
 * 或者「请求超长报错」，完全联想不到是记忆导致的。
 *
 * # 裁剪策略：先砍内容，不砍条目
 *
 * 这里绝不直接丢记忆。id 一旦从提示里消失，模型就再也改不动删不掉它
 * —— 那条记忆会永久占位却谁也不知道。所以：
 *
 *   1. 先按「每条最多 [MAX_CONTENT_CHARS] 字」截断长内容
 *   2. 仍超预算时，从**最新**往回收条目（旧的先降级），但保留
 *      被降级的条目为 `{"id": N, "content": "(omitted)"}` 的空壳
 *   3. 空壳也放不下时，才在末尾说明还有多少条没列出
 *
 * 这样任何情况下模型都知道「存在哪些 id」，需要全文时可以用
 * `memory_tool action=list` 取回 —— 那一次调用的成本由模型自己决定。
 *
 * @param budgetChars 字符预算（约等于 token 数 × 3，中文偏低）
 */
fun buildMemoryPrompt(
    memories: List<AssistantMemory>,
    budgetChars: Int = MEMORY_PROMPT_BUDGET_CHARS,
): String {
    if (memories.isEmpty()) return ""
    // 输入按 id 升序（DAO 是 ORDER BY id ASC），保留顺序再做裁剪
    val capped = memories.map { m ->
        m.id to if (m.content.length <= MAX_CONTENT_CHARS) {
            m.content
        } else {
            m.content.take(MAX_CONTENT_CHARS) + "…"
        }
    }

    // 从新到旧挑能放下的，放不下的降级成空壳
    val keep = BooleanArray(capped.size)
    val shell = BooleanArray(capped.size)
    var used = 0
    for (i in capped.indices.reversed()) {
        val (id, text) = capped[i]
        // 估算这条在 JSON 里的开销：{"id":N,"content":"..."},
        val cost = text.length + id.toString().length + 24
        when {
            used + cost <= budgetChars -> { keep[i] = true; used += cost }
            used + 24 <= budgetChars -> { shell[i] = true; used += 24 }
            else -> Unit
        }
    }
    val omittedCount = capped.indices.count { !keep[it] && !shell[it] }

    return buildString {
        appendLine()
        append("**Memories**")
        appendLine()
        append("These are memories stored via the memory_tool that you can reference in future conversations.")
        if (omittedCount > 0 || shell.any { it }) {
            append(" Long entries are shortened to fit the prompt; call memory_tool with ")
            append("action=list only if you need a full entry before editing it.")
        }
        appendLine()
        val json = buildJsonArray {
            capped.forEachIndexed { i, entry ->
                val id = entry.first
                val text = entry.second
                when {
                    keep[i] -> add(buildJsonObject {
                        put("id", id)
                        put("content", text)
                    })
                    shell[i] -> add(buildJsonObject {
                        put("id", id)
                        put("content", "(omitted to save context; use action=list to read it)")
                    })
                    else -> Unit
                }
            }
        }
        append(json.toString())
        if (omittedCount > 0) {
            appendLine()
            append("($omittedCount older ${if (omittedCount == 1) "memory is" else "memories are"} ")
            append("not listed here; call memory_tool action=list to see them.)")
        }
        appendLine()
    }
}

/** 一句记忆最多注入多少字；超出的部分用 … 折叠 */
private const val MAX_CONTENT_CHARS = 500

/**
 * 整个记忆块的字符预算。
 *
 * 8000 字符 ≈ 2~3k token。占一个 128k 上下文模型的 2% 左右，
 * 对一个「背景信息」区块来说是合理上限。
 */
private const val MEMORY_PROMPT_BUDGET_CHARS = 8_000
