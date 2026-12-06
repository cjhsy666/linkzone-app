package com.cjhsy.linkzone.data.ai

import com.cjhsy.linkzone.ai.core.InputSchema
import com.cjhsy.linkzone.ai.core.Tool
import com.cjhsy.linkzone.ai.ui.UIMessagePart
import com.cjhsy.linkzone.workspace.WorkspaceBackend
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.add
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put

/**
 * `apply_patch`：一次审批内完成「改 / 建 / 删 / 移」四类文件操作。
 *
 * # 为什么要有这个工具
 *
 * 在此之前，删除一个文件只能走 `workspace_shell("rm x")`，移动只能
 * `mv`。两个后果：
 *
 *   1. **审批语义错位**。用户看到的是「要运行 shell 命令 rm -f a.txt」，
 *      而不是「要删除文件 a.txt」。前者让人警惕（一条命令能做任何事），
 *      后者才让人能判断（这件事我同意不同意）。
 *   2. **批量操作要 N 次审批**。重命名十个文件就是十张确认卡，用户点
 *      到第八张就开始盲点。一次审批覆盖一组操作才是可用的。
 *
 * dsh-go 的 `apply_patch` 就是干这个的（它允许 Update / Create / Delete /
 * Move 四种操作）。这里对齐它的形状，但补上 LinkZone 自己的约束。
 *
 * # 为什么不做「全成功或全回滚」
 *
 * 跨文件事务在本地（java.io）和 SSH（sftp）上都没有。强行模拟要么需要
 * 把所有原内容读进内存再写回（大文件会炸），要么需要影子目录。更重要的
 * 是：**假装原子比部分成功更危险** —— 用户以为「它要么全做了要么全没做」，
 * 实际磁盘上是一半。
 *
 * 这里选择顺序执行、遇错即停、如实报告每一项的结果。模型拿到
 * `completed` / `failed_at` 就知道该从哪继续修。
 *
 * # 为什么审批在工具级而不是操作级
 *
 * 审批槽位是**每个会话一个**（`pendingToolApprovals` 以 convId 为键）。
 * 操作级审批必须在一次工具调用里串行排队，中途用户取消整轮还要清理
 * 已挂起的槽位。工具级一次审批、内部全做，既不卡也不留残局。
 */
fun buildApplyPatchTool(backend: WorkspaceBackend): Tool = Tool(
    name = "apply_patch",
    description = """
        Apply a batch of file operations inside the workspace '${backend.name}' (${backend.rootLabel}) in one step.

        Each operation has an `op` field:
        - "replace": edit a file in place. Needs `path`, `old_text`, `new_text`; optional `replace_all`.
          Same matching rules as workspace_edit_file (exact first, then whitespace-tolerant line match).
        - "write": create or overwrite a file. Needs `path`, `text`; optional `overwrite` (default true).
        - "delete": remove a file or directory. Needs `path`.
        - "move": move and/or rename. Needs `path` and `to` (full relative target path including the file name).
          Refuses to overwrite an existing target.

        Operations run in order and stop at the first failure. The result lists what completed,
        so you can retry only the remainder. Prefer this over shell for `rm` / `mv`, and over
        repeated single-file calls when several files change together.
    """.trimIndent().replace("\n", " "),
    // 与其它写工具一致：整个批次一次审批。
    needsApproval = { backend.requiresApproval },
    parameters = {
        InputSchema.Obj(
            properties = buildJsonObject {
                put("operations", buildJsonObject {
                    put("type", "array")
                    put("description", "Operations to apply, in order.")
                    put("items", buildJsonObject {
                        put("type", "object")
                        put("properties", buildJsonObject {
                            put("op", buildJsonObject {
                                put("type", "string")
                                put("enum", buildJsonArray {
                                    add("replace")
                                    add("write")
                                    add("delete")
                                    add("move")
                                })
                                put("description", "replace | write | delete | move")
                            })
                            put("path", buildJsonObject {
                                put("type", "string")
                                put("description", "Relative path inside the workspace")
                            })
                            put("old_text", buildJsonObject {
                                put("type", "string")
                                put("description", "For replace: exact text to find. Include enough context to be unique.")
                            })
                            put("new_text", buildJsonObject {
                                put("type", "string")
                                put("description", "For replace: replacement text. Empty string deletes the fragment.")
                            })
                            put("replace_all", buildJsonObject {
                                put("type", "boolean")
                                put("description", "For replace: replace every occurrence. Default false.")
                            })
                            put("text", buildJsonObject {
                                put("type", "string")
                                put("description", "For write: full UTF-8 content")
                            })
                            put("overwrite", buildJsonObject {
                                put("type", "boolean")
                                put("description", "For write: allow overwriting an existing file. Default true.")
                            })
                            put("to", buildJsonObject {
                                put("type", "string")
                                put("description", "For move: full relative target path, including the file name")
                            })
                        })
                        put("required", buildJsonArray { add("op"); add("path") })
                    })
                })
            },
            required = listOf("operations"),
        )
    },
    execute = { args ->
        val ops = args as? JsonObject
            ?: return@Tool listOf(UIMessagePart.Text(patchError("arguments must be an object")))
        val list = ops["operations"]
        if (list !is JsonArray || list.isEmpty()) {
            return@Tool listOf(UIMessagePart.Text(patchError("operations is required and must be a non-empty array")))
        }

        val completed = mutableListOf<String>()
        var failure: Pair<Int, String>? = null

        for ((index, element) in list.withIndex()) {
            val op = element as? JsonObject
            if (op == null) {
                failure = index to "operation must be an object"
                break
            }
            val kind = op.stringParam("op")?.trim()?.lowercase()
            val path = op.stringParam("path")?.trim().orEmpty()
            if (kind.isNullOrBlank()) {
                failure = index to "op is required"
                break
            }
            if (path.isBlank()) {
                failure = index to "path is required"
                break
            }
            // 与 present / shell 的 cwd 同一套浅检查：真正的越界防护在后端 resolve()
            if (path.contains("..")) {
                failure = index to "path must not contain '..': $path"
                break
            }

            try {
                val summary = when (kind) {
                    "replace" -> {
                        val oldText = op.stringParam("old_text")
                            ?: error("replace needs old_text")
                        if (oldText.isEmpty()) error("old_text must not be empty")
                        val newText = op.stringParam("new_text")
                            ?: error("replace needs new_text")
                        val replaceAll = op["replace_all"]?.jsonPrimitive?.booleanOrNull ?: false
                        val (count, size) = backend.editText(path, oldText, newText, replaceAll)
                        "replaced $path ($count occurrence(s), ${size}B)"
                    }

                    "write" -> {
                        val text = op.stringParam("text")
                            ?: error("write needs text")
                        val overwrite = op["overwrite"]?.jsonPrimitive?.booleanOrNull ?: true
                        val size = backend.writeText(path, text, overwrite)
                        "wrote $path (${size}B)"
                    }

                    "delete" -> {
                        backend.delete(path)
                        "deleted $path"
                    }

                    "move" -> {
                        val to = op.stringParam("to")?.trim().orEmpty()
                        if (to.isBlank()) error("move needs to")
                        if (to.contains("..")) error("to must not contain '..': $to")
                        backend.moveTo(path, to)
                        "moved $path -> $to"
                    }

                    else -> error("unknown op '$kind', must be one of [replace, write, delete, move]")
                }
                completed += summary
            } catch (e: kotlinx.coroutines.CancellationException) {
                // 用户停止生成：不吞取消，但它不是一个「操作失败」
                throw e
            } catch (e: Exception) {
                failure = index to (e.message ?: e.javaClass.simpleName)
                break
            }
        }

        val failed = failure
        val payload = buildJsonObject {
            put("total", list.size)
            put("completed_count", completed.size)
            put("completed", buildJsonArray { completed.forEach { add(it) } })
            if (failed != null) {
                put("success", false)
                put("failed_at", failed.first)
                put("error", failed.second)
                val remaining = list.size - failed.first - 1
                if (remaining > 0) {
                    put("skipped", remaining)
                }
                put(
                    "hint",
                    "Stopped at operation #${failed.first}. Operations before it were applied and are listed in `completed`. " +
                        "Fix that one and resend only it and the ones after it."
                )
            } else {
                put("success", true)
            }
        }
        listOf(UIMessagePart.Text(payload.toString()))
    },
)

/** 错误载荷（与其它工具一致的 `{"error": "..."}` 形状）。 */
private fun patchError(message: String): String =
    buildJsonObject { put("error", message) }.toString()
