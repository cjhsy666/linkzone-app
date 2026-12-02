package com.cjhsy.linkzone.data.ai

import com.cjhsy.linkzone.ai.core.InputSchema
import com.cjhsy.linkzone.ai.core.Tool
import com.cjhsy.linkzone.ai.ui.UIMessagePart
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.add
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put

/**
 * 一条待办。
 *
 * 对齐 dsh-go 的 `todo_write`（`tool_glyph.dart` 把它的 tone 归为 plan）：
 * 模型用它维护「这一轮要做哪几件事」，UI 在旁边显示进度。
 *
 * 三种状态而不是布尔：`pending` / `in_progress` / `completed`。
 * 只区分「做了/没做」的话，模型无法表达「正在做第 3 项」，
 * 用户也就看不出当前卡在哪一步。
 */
data class TodoItem(
    val content: String = "",
    val status: String = STATUS_PENDING,
) {
    val isDone: Boolean get() = status == STATUS_COMPLETED
    val isActive: Boolean get() = status == STATUS_IN_PROGRESS

    companion object {
        const val STATUS_PENDING = "pending"
        const val STATUS_IN_PROGRESS = "in_progress"
        const val STATUS_COMPLETED = "completed"

        val STATUSES = listOf(STATUS_PENDING, STATUS_IN_PROGRESS, STATUS_COMPLETED)
    }
}

/**
 * 待办清单的持久化。
 *
 * # 为什么按会话 id 存
 *
 * 清单是「这一轮任务」的状态，不是全局配置。A 会话的清单出现在 B 会话里
 * 会让用户完全看不懂——他会以为那是当前对话的计划。
 *
 * # 为什么不用 Room
 *
 * 清单的写入频率 = 模型每次调用 todo_write（一轮可能 5-10 次），
 * 但只保留最新一份、没有任何查询需求。为此新增表 + 迁移不值得。
 * SharedPreferences 存 JSON 字符串足够，且和 [LlmPrefs] 的其他轻量状态一致。
 *
 * # 为什么不清理旧会话的键
 *
 * 会话删了以后留下一个几十字节的键，无害。真要做清理需要在删会话路径上
 * 挂一个回调，而那条路径已经有足够多的分支（云端/本地/远程）。
 */
class TodoStore(
    private val prefs: com.cjhsy.linkzone.core.storage.LlmPrefs,
    private val json: Json,
) {

    fun load(convId: String): List<TodoItem> {
        if (convId.isBlank()) return emptyList()
        val raw = prefs.getString(key(convId)) ?: return emptyList()
        // 反序列化失败当作没有清单：损坏的 JSON 不该让整个会话打开失败
        return runCatching {
            val arr = json.parseToJsonElement(raw).jsonArray
            arr.mapNotNull { el ->
                val o = el as? JsonObject ?: return@mapNotNull null
                val content = o["content"]?.jsonPrimitive?.contentOrNull?.trim().orEmpty()
                if (content.isBlank()) return@mapNotNull null
                val status = o["status"]?.jsonPrimitive?.contentOrNull
                TodoItem(content, status?.takeIf { it in TodoItem.STATUSES } ?: TodoItem.STATUS_PENDING)
            }
        }.getOrDefault(emptyList())
    }

    fun save(convId: String, todos: List<TodoItem>) {
        if (convId.isBlank()) return
        runCatching {
            // 手写序列化：只有两个字段，不值得为它引入 @Serializable
            // 的编译期插件依赖（新文件一旦注解缺失会导致整文件静默失效）。
            val arr = buildJsonArray {
                todos.forEach { t ->
                    add(buildJsonObject {
                        put("content", t.content)
                        put("status", t.status)
                    })
                }
            }
            prefs.putString(key(convId), arr.toString())
        }
    }

    fun clear(convId: String) {
        if (convId.isBlank()) return
        prefs.remove(key(convId))
    }

    private fun key(convId: String) = "${PREFIX}todos_$convId"

    private companion object {
        /** 与 LlmPrefs.clear() 的前缀一致，会被一并清理 */
        const val PREFIX = "llm_"
    }
}

/**
 * `todo_write` 工具。
 *
 * # 为什么是「整份替换」而不是增量
 *
 * 增量的 action（add/update/remove）需要模型为每一项编一个 id 并记住它，
 * 而它下一轮就可能记错。整份替换的代价只是多几个 token，换来的是
 * 「工具状态永远不会和模型以为的不一致」。
 *
 * 这也是 dsh-go 的选择：`todo_write` 收的是一个完整的 `todos` 数组。
 *
 * @param currentConvId 提供当前会话 id，工具执行时才知道往哪存
 * @param onChanged 每次写入后回调，供 UI 更新进度条
 */
fun buildTodoTools(
    json: Json,
    currentConvId: () -> String,
    onChanged: (List<TodoItem>) -> Unit,
): List<Tool> = listOf(
    Tool(
        name = "todo_write",
        description = """
            Maintain the task list for this conversation. Send the FULL list every time; it replaces the previous one.

            Use it when the request spans several steps (investigate, change, verify) or when the user asks for a plan.
            Skip it for a single-step question — an unnecessary list clutters the UI.

            - Keep each item short (one line, under 30 characters if possible).
            - Exactly one item may be in_progress at a time. Mark it completed before starting the next.
            - Update the list as you work instead of writing it once and leaving it stale.
            - The list is what the person sees as progress, so it must match what you are actually doing.
        """.trimIndent().replace("\n", " "),
        parameters = {
            InputSchema.Obj(
                properties = buildJsonObject {
                    put("todos", buildJsonObject {
                        put("type", "array")
                        put(
                            "description",
                            "The complete task list, in order. Empty array clears it.",
                        )
                        put("items", buildJsonObject {
                            put("type", "object")
                            put("properties", buildJsonObject {
                                put("content", buildJsonObject {
                                    put("type", "string")
                                    put("description", "One short line describing the task.")
                                })
                                put("status", buildJsonObject {
                                    put("type", "string")
                                    put(
                                        "enum",
                                        buildJsonArray {
                                            TodoItem.STATUSES.forEach { add(it) }
                                        },
                                    )
                                    put(
                                        "description",
                                        "pending = not started; in_progress = doing now (at most one); " +
                                            "completed = done and verified.",
                                    )
                                })
                            })
                            put("required", buildJsonArray {
                                add("content")
                                add("status")
                            })
                        })
                    })
                },
                required = listOf("todos"),
            )
        },
        execute = { args ->
            val convId = currentConvId()
            val arr = args.jsonObject["todos"] as? JsonArray
                ?: error("todos is required and must be an array")

            val todos = arr.mapNotNull { el ->
                val o = el as? JsonObject ?: return@mapNotNull null
                val content = o["content"]?.jsonPrimitive?.contentOrNull?.trim().orEmpty()
                if (content.isBlank()) return@mapNotNull null
                val raw = o["status"]?.jsonPrimitive?.contentOrNull
                // 未知状态归 pending 而不是丢弃：模型偶发拼错时，
                // 保留这一项比让它凭空消失更好（用户能看到这项还没做）。
                val status = raw?.takeIf { it in TodoItem.STATUSES } ?: TodoItem.STATUS_PENDING
                TodoItem(content = content.take(200), status = status)
            }

            // 多个 in_progress 是模型常见错误；只保留第一个，其余退回 pending。
            // 静默修正而不是报错：报错会让模型重试，结果通常还是一样。
            var seenActive = false
            val normalised = todos.map { t ->
                if (!t.isActive) t
                else if (!seenActive) {
                    seenActive = true
                    t
                } else {
                    t.copy(status = TodoItem.STATUS_PENDING)
                }
            }

            onChanged(normalised)

            val done = normalised.count { it.isDone }
            val active = normalised.firstOrNull { it.isActive }
            listOf(
                UIMessagePart.Text(
                    buildJsonObject {
                        put("success", true)
                        put("total", normalised.size)
                        put("completed", done)
                        if (active != null) put("in_progress", active.content)
                    }.toString()
                )
            )
        },
    )
)
