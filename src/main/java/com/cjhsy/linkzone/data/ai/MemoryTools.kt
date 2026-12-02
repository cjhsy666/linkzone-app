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
 */
fun buildMemoryTools(
    json: Json,
    onCreation: suspend (String) -> AssistantMemory,
    onUpdate: suspend (Int, String) -> AssistantMemory,
    onDelete: suspend (Int) -> Unit,
): List<Tool> = listOf(
    Tool(
        name = "memory_tool",
        description = """
            Store long-term information that should persist across conversations.
            `action` selects the operation:
            - create: add a new memory, needs `content`
            - edit:   rewrite an existing memory, needs `id` + `content`
            - delete: remove an existing memory, needs `id`

            Use `id` values that were actually given to you in the <memories> block or by a
            previous create/edit result. Never invent an id, and never delete or edit a record
            you have not seen — if you cannot identify it, search the memories first or ask.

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
                            }
                        )
                        put("description", "Operation to perform: create, edit, or delete")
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

                else -> error("unknown action: $action, must be one of [create, edit, delete]")
            }
            listOf(UIMessagePart.Text(payload.toString()))
        }
    )
)

/**
 * 记忆注入提示块（RikkaHub buildMemoryPrompt 对齐）：以 JSON 数组形式
 * 列出 id 与 content，追加进系统提示。
 */
fun buildMemoryPrompt(memories: List<AssistantMemory>): String = buildString {
    appendLine()
    append("**Memories**")
    appendLine()
    append("These are memories stored via the memory_tool that you can reference in future conversations.")
    appendLine()
    val json = buildJsonArray {
        memories.forEach { memory ->
            add(buildJsonObject {
                put("id", memory.id)
                put("content", memory.content)
            })
        }
    }
    append(json.toString())
    appendLine()
}
