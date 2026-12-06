package com.cjhsy.linkzone.data.ai

import com.cjhsy.linkzone.ai.core.InputSchema
import com.cjhsy.linkzone.ai.core.Tool
import com.cjhsy.linkzone.ai.ui.UIMessagePart
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.add
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put

/**
 * 一个会话目标（`create_goal` / `get_goal` / `update_goal`）。
 *
 * # 和 [TodoItem] 的区别
 *
 * 待办是**这一轮**的分步清单，做完就没了；目标是**整段工作**的意图，
 * 跨轮存在。用户说「帮我把这个项目重构完」，那是目标——它要活过
 * 十几轮对话，且每轮开始时模型都该知道自己在为什么做事。
 *
 * 用一个字符串而不是结构化字段：目标是一句话意图，拆成
 * 「标题/描述/验收标准」只会让模型填一堆没用的空。
 *
 * # 为什么有 status
 *
 * 目标需要「完成」这个终态。没有它，模型做完也不会收尾，
 * 用户看到的永远是「进行中」，无法判断能不能开始新任务。
 * dsh-go 的目标投影也带 `phase` 字段（见 session_detail_state.dart）。
 */
data class SessionGoal(
    val text: String = "",
    val status: String = STATUS_ACTIVE,
    /** 已进行的轮次（由引擎侧累加，模型不用管） */
    val rounds: Int = 0,
    /** 创建时间（毫秒），用于 UI 显示「已进行 N 轮」 */
    val createdAt: Long = 0L,
) {
    val isActive: Boolean get() = status == STATUS_ACTIVE
    val isDone: Boolean get() = status == STATUS_DONE

    companion object {
        const val STATUS_ACTIVE = "active"
        const val STATUS_DONE = "done"
        const val STATUS_ABANDONED = "abandoned"
        val STATUSES = listOf(STATUS_ACTIVE, STATUS_DONE, STATUS_ABANDONED)
    }
}

/**
 * 会话目标的持久化。
 *
 * # 为什么按会话存，而不是按智能体
 *
 * 目标描述的是「这段对话要达成什么」。同一个智能体在不同会话里
 * 可能在做完全不同的事——一个会话在重构登录模块，另一个在查日志。
 * 共享一个目标会让两边都跑偏。
 *
 * # 为什么复用 [TodoStore] 的存储策略
 *
 * 理由完全相同：写入频率低、只保留最新一份、没有查询需求。
 * SharedPreferences 存 JSON 足够，为它新增 Room 表 + 迁移不值得。
 */
class GoalStore(
    private val prefs: com.cjhsy.linkzone.core.storage.LlmPrefs,
    private val json: Json,
) {

    fun load(convId: String): SessionGoal? {
        if (convId.isBlank()) return null
        val raw = prefs.getString(key(convId)) ?: return null
        // 损坏的 JSON 当作没有目标：不该让整个会话打开失败
        return runCatching {
            val o = json.parseToJsonElement(raw).jsonObject
            val text = o["text"]?.jsonPrimitive?.contentOrNull?.trim().orEmpty()
            if (text.isBlank()) return@runCatching null
            val status = o["status"]?.jsonPrimitive?.contentOrNull
            SessionGoal(
                text = text,
                status = status?.takeIf { it in SessionGoal.STATUSES } ?: SessionGoal.STATUS_ACTIVE,
                rounds = o["rounds"]?.jsonPrimitive?.contentOrNull?.toIntOrNull() ?: 0,
                createdAt = o["created_at"]?.jsonPrimitive?.contentOrNull?.toLongOrNull() ?: 0L,
            )
        }.getOrNull()
    }

    fun save(convId: String, goal: SessionGoal?) {
        if (convId.isBlank()) return
        runCatching {
            if (goal == null || goal.text.isBlank()) {
                prefs.remove(key(convId))
                return
            }
            val o = buildJsonObject {
                put("text", goal.text)
                put("status", goal.status)
                put("rounds", goal.rounds)
                put("created_at", goal.createdAt)
            }
            prefs.putString(key(convId), o.toString())
        }
    }

    fun clear(convId: String) {
        if (convId.isBlank()) return
        prefs.remove(key(convId))
    }

    private fun key(convId: String) = "${PREFIX}goal_$convId"

    private companion object {
        /** 与 LlmPrefs.clear() 的前缀一致，会被一并清理 */
        const val PREFIX = "llm_"
    }
}

/**
 * `create_goal` / `get_goal` / `update_goal` 三件套。
 *
 * # 为什么拆成三个工具而不是一个带 action 参数的工具
 *
 * 模型的调用意图是明确的（设一个新目标 / 看一眼当前目标 / 改它）。
 * 合成一个 `goal(action=...)` 会让 schema 里塞三个分支的联合，
 * 模型更容易传错字段；而拆开后每个工具的参数都是它真正需要的那两三个。
 * dsh-go 也是拆开的（`create_goal` / `get_goal` / `update_goal`）。
 *
 * # 为什么 update 不做成「随时可改」
 *
 * 目标一旦频繁改写就失去了约束力——模型遇到难度就会把目标改简单。
 * 这里允许改文字，但**完成要走 status**，且明确告诉模型
 * 「只有真正达成才标 done」。
 *
 * @param load 读当前会话的目标
 * @param save 写回（null = 删除）
 */
fun buildGoalTools(
    load: () -> SessionGoal?,
    save: (SessionGoal?) -> Unit,
    now: () -> Long = { System.currentTimeMillis() },
): List<Tool> {

    fun goalJson(goal: SessionGoal?): String = buildJsonObject {
        if (goal == null) {
            put("goal", kotlinx.serialization.json.JsonNull)
            put("hint", "当前会话还没有设定目标。用 create_goal 设定。")
        } else {
            put("goal", buildJsonObject {
                put("text", goal.text)
                put("status", goal.status)
                put("rounds", goal.rounds)
            })
        }
    }.toString()

    val create = Tool(
        name = "create_goal",
        description = """
            Set the goal for this conversation: one sentence describing what the whole piece of work
            must achieve. It survives across turns, so you can keep checking whether you are still on track.

            Use it when the user asks for something that spans many steps or many turns
            ("refactor the auth module", "make the tests pass"). Skip it for a single question.

            Do not restate the user's words verbatim — write what "done" looks like.
            Overwrites any existing goal.
        """.trimIndent().replace("\n", " "),
        parameters = {
            InputSchema.Obj(
                properties = buildJsonObject {
                    put("text", buildJsonObject {
                        put("type", "string")
                        put("description", "One sentence: what must be true when this work is finished.")
                    })
                },
                required = listOf("text"),
            )
        },
        needsApproval = { false },
        execute = { args ->
            val text = args.jsonObject["text"]?.jsonPrimitive?.contentOrNull?.trim()
            if (text.isNullOrBlank()) {
                return@Tool listOf(UIMessagePart.Text(errorJsonOf("text is required")))
            }
            val goal = SessionGoal(
                text = text.take(500),
                status = SessionGoal.STATUS_ACTIVE,
                rounds = 0,
                createdAt = now(),
            )
            save(goal)
            listOf(UIMessagePart.Text(buildJsonObject {
                put("success", true)
                put("text", goal.text)
            }.toString()))
        },
    )

    val get = Tool(
        name = "get_goal",
        description = """
            Read the goal of this conversation. Returns null when no goal has been set.
            Call it at the start of a turn if you are unsure whether the earlier plan still applies.
        """.trimIndent().replace("\n", " "),
        parameters = { InputSchema.Obj(properties = buildJsonObject {}) },
        needsApproval = { false },
        execute = { listOf(UIMessagePart.Text(goalJson(load()))) },
    )

    val update = Tool(
        name = "update_goal",
        description = """
            Update the goal of this conversation: rewrite its text, or mark it done.

            Mark status=done only when the goal is actually achieved — the user relies on this to know
            the work is over. Use status=abandoned when the user decides not to pursue it any more.

            Do not rewrite the goal merely because it turned out to be hard: narrowing the target to
            whatever you already did is losing, not finishing.
        """.trimIndent().replace("\n", " "),
        parameters = {
            InputSchema.Obj(
                properties = buildJsonObject {
                    put("text", buildJsonObject {
                        put("type", "string")
                        put("description", "New text. Omit to keep the current text.")
                    })
                    put("status", buildJsonObject {
                        put("type", "string")
                        put("enum", buildJsonArray { SessionGoal.STATUSES.forEach { add(it) } })
                        put("description", "active = still working; done = achieved; abandoned = dropped.")
                    })
                },
            )
        },
        needsApproval = { false },
        execute = { args ->
            val current = load()
                ?: return@Tool listOf(UIMessagePart.Text(errorJsonOf(
                    "还没有设定目标，先用 create_goal。"
                )))
            val o: JsonObject = args.jsonObject
            val newText = o["text"]?.jsonPrimitive?.contentOrNull?.trim()
            val newStatus = o["status"]?.jsonPrimitive?.contentOrNull
            val updated = current.copy(
                text = newText?.takeIf { it.isNotBlank() }?.take(500) ?: current.text,
                status = newStatus?.takeIf { it in SessionGoal.STATUSES } ?: current.status,
            )
            save(updated)
            listOf(UIMessagePart.Text(buildJsonObject {
                put("success", true)
                put("text", updated.text)
                put("status", updated.status)
            }.toString()))
        },
    )

    return listOf(create, get, update)
}

/**
 * 目标注入提示块：让模型在每一轮生成前就知道「这段对话要达成什么」。
 *
 * # 为什么必须有这个块
 *
 * 没有它，目标三件套（create/get/update_goal）就只是三个没人用的工具：
 *
 *   · 模型不会主动调 `get_goal` —— 它不知道有目标存在，没有理由去查
 *   · 于是「跨轮存活」这个唯一的设计目的完全落空
 *   · 目标条变成一条纯装饰：占着输入框上方一行，对生成零影响
 *
 * dsh-go 的 goal 由引擎侧注入（`dsh-goal` 的 round driver），不靠模型
 * 自觉。这里用同等效果的最简形式：把它拼进系统提示，和记忆块并列。
 *
 * # 为什么只注入 active
 *
 * done / abandoned 的目标不该再约束任何东西。继续注入会让模型对着一件
 * 已经结束的事「继续努力」，或者把用户的新请求往旧目标上套。
 *
 * # 为什么反复提醒「不要因为难就改小」
 *
 * 这是 goal 机制最容易被模型滥用的地方：任务变难时它倾向于把目标改写成
 * 自己已经做到的部分，看起来「完成了」。工具描述里已经警告过一次，
 * 这里是同一警告的第二次出现——因为它是这个机制失效的主要方式。
 */
fun buildGoalPrompt(goal: SessionGoal?): String {
    if (goal == null || !goal.isActive || goal.text.isBlank()) return ""
    return buildString {
        appendLine()
        append("**Goal**")
        appendLine()
        append("The user set a goal for this conversation: \"")
        append(goal.text)
        appendLine("\"")
        append("Keep working toward it, and use it to decide what to do next when the request is ambiguous.")
        append(" Call get_goal if you need the exact current text.")
        appendLine()
        append("When the goal is actually achieved, call update_goal with status=done — the user relies on that")
        append(" to know the work is over. Do not rewrite the goal merely because it turned out to be hard:")
        append(" narrowing the target to whatever you already did is losing, not finishing.")
        appendLine()
    }
}

/** 与 ChatViewModel 里的 errorJson 同形状：模型能从 `error` 字段认出失败。 */
private fun errorJsonOf(message: String): String =
    buildJsonObject { put("error", message) }.toString()
