package com.cjhsy.linkzone.ai.exec

import com.cjhsy.linkzone.ai.core.InputSchema
import com.cjhsy.linkzone.ai.core.Tool
import com.cjhsy.linkzone.ai.ui.UIMessagePart
import kotlinx.serialization.json.add
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put

/**
 * 一次子代理任务。
 *
 * # 与 dsh-go 的差别
 *
 * dsh-go 的 subagent 由引擎（Node）实现，有独立会话、谱系树、递归深度、
 * 并发上限、可进去接着聊。这里只做**单次只读委派** —— 它解决的是
 * 「一次读几百个文件会污染主上下文」这一类问题，而不是「开一个能对话的分身」。
 *
 * 为什么不做到谱系树那一步：那需要子代理有会话 id、可被外部中断、可被
 * 再次打开，等于引入第二套会话存储。在手机上该能力的实际收益远小于代价。
 */
data class SubagentRequest(
    /** 交给子代理的任务描述（自然语言） */
    val prompt: String,
    /** 指定模型；null = 沿用主代理的模型 */
    val modelId: String? = null,
    /** 子代理自己的工具循环上限 */
    val maxSteps: Int = 20,
)

/** 子代理的执行结果。失败不抛异常，由调用方转成给模型的错误 JSON。 */
data class SubagentOutcome(
    val ok: Boolean,
    val text: String,
    val steps: Int = 0,
    val error: String? = null,
)

/**
 * 子代理的执行器。由 [com.cjhsy.linkzone.ui.chat.ChatViewModel] 实现，
 * 因为只有它知道 provider、智能体配置与工具集。
 *
 * 引擎层只依赖这个接口，所以子代理可以复用同一个 [LocalExecutionEngine]。
 */
interface SubagentRunner {
    /**
     * 跑一次子代理。
     *
     * @param onProgress 可选的进度回调（工具名），供 UI 显示「子代理正在…」
     */
    suspend fun run(request: SubagentRequest, onProgress: (String) -> Unit = {}): SubagentOutcome
}

/**
 * `subagent` 工具：把一段独立任务委派出去，只拿结论回来。
 *
 * # depth 语义
 *
 * [depth] 是**持有这个工具的那一层代理**的层级（主代理 = 0）。
 * 它能派子代理的前提是 `depth < maxDepth`；实际派出的子代理在 `depth + 1` 层。
 * 工具执行时再检查一次，防止模型在边界上重试。
 *
 * # 为什么必须只读
 *
 * 子代理在后台跑，没有 UI 挂审批卡。写文件、改文件、shell 这些工具的
 * `needsApproval` 为 true，无法在子代理里走完审批流程 —— 所以它们不注入。
 *
 * dsh-go 的 l10n 里也有一条 `chatReadOnlySubagent`：「一次性子代理，只能查看」。
 * 同一个判断。
 */
fun buildSubagentTool(
    runner: SubagentRunner,
    /** 持有此工具的那一层代理的层级（主代理 = 0） */
    depth: Int,
    /** 允许的最大层级（含主代理） */
    maxDepth: Int,
    /** 可选的模型清单，用于 schema 的 enum 与描述 */
    availableModels: List<String> = emptyList(),
): Tool = Tool(
    name = "subagent",
    description = buildString {
        append(
            """
            Delegate a self-contained task to a sub-agent and get only its conclusion back.
            """.trimIndent().replace("\n", " ")
        )
        append(" ")
        append(
            """
            Use it when answering would require reading many files or long outputs: the
            sub-agent burns its own context and returns a short summary, so this
            conversation stays clean.
            """.trimIndent().replace("\n", " ")
        )
        append(" ")
        append(
            """
            The sub-agent cannot write files, run shell commands, or ask the user anything —
            it can only read. Give it a complete, standalone task description: it does not
            see this conversation.
            """.trimIndent().replace("\n", " ")
        )
        append(" ")
        append("Never use it as a way to talk to yourself; for a single lookup just read directly.")
    },
    parameters = {
        InputSchema.Obj(
            properties = buildJsonObject {
                put("task", buildJsonObject {
                    put("type", "string")
                    put(
                        "description",
                        "The full task, written as if to someone who cannot see this conversation. " +
                            "State what to look at and what to report back.",
                    )
                })
                if (availableModels.isNotEmpty()) {
                    put("model", buildJsonObject {
                        put("type", "string")
                        put("enum", buildJsonArray { availableModels.forEach { add(it) } })
                        put("description", "Model id to use. Omit to inherit the current one.")
                    })
                }
            },
            required = listOf("task"),
        )
    },
    // 子代理是只读的，不需要审批；它内部也不会有需要审批的工具
    needsApproval = { false },
    execute = { args ->
        val params = args.jsonObject
        val task = params["task"]?.jsonPrimitive?.contentOrNull?.trim()
        if (task.isNullOrBlank()) {
            return@Tool listOf(UIMessagePart.Text(errorJson("task is required")))
        }
        if (depth >= maxDepth) {
            return@Tool listOf(
                UIMessagePart.Text(
                    errorJson("已达最大委派深度 $maxDepth，不能再派子代理。请自己完成这个任务。")
                )
            )
        }
        val model = params["model"]?.jsonPrimitive?.contentOrNull?.takeIf { it.isNotBlank() }
        val outcome = runner.run(SubagentRequest(prompt = task, modelId = model))
        listOf(
            UIMessagePart.Text(
                if (outcome.ok) {
                    buildJsonObject {
                        put("success", true)
                        put("steps", outcome.steps)
                        put("result", outcome.text)
                    }.toString()
                } else {
                    errorJson(outcome.error ?: "子代理执行失败")
                }
            )
        )
    },
)

/** 与 ChatViewModel 里的 errorJson 同形状：模型能从 `error` 字段认出失败。 */
private fun errorJson(message: String): String =
    buildJsonObject { put("error", message) }.toString()
