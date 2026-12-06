package com.cjhsy.linkzone.data.ai

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 目标三件套（create_goal / get_goal / update_goal）。
 *
 * # 为什么这些规则需要钉
 *
 * 目标的价值全在「可信」上：模型说做完了，用户就以为做完了。
 * 所以有三条容易写错、错了也不会报错的规则：
 *
 *   1. create 必须**覆盖**旧目标而不是失败或被忽略——用户改主意是常事
 *   2. update 在没有目标时必须报错而不是静默创建——否则「更新」
 *      变成「新建」，模型会以为自己改的是原来那个
 *   3. 未知 status 必须回退而不是写进去——写进 "done "（带空格）
 *      会让 isDone 永远为 false，目标卡在「进行中」
 */
class GoalToolsTest {

    private fun tools(
        initial: SessionGoal? = null,
        now: () -> Long = { 1_000L },
    ): Triple<List<com.cjhsy.linkzone.ai.core.Tool>, () -> SessionGoal?, (SessionGoal?) -> Unit> {
        var stored = initial
        val list = buildGoalTools(
            load = { stored },
            save = { stored = it },
            now = now,
        )
        return Triple(list, { stored }, { stored = it })
    }

    private fun com.cjhsy.linkzone.ai.core.Tool.call(json: String) =
        kotlinx.coroutines.runBlocking { execute(Json.parseToJsonElement(json)) }

    private fun resultOf(parts: List<com.cjhsy.linkzone.ai.ui.UIMessagePart>): String =
        parts.filterIsInstance<com.cjhsy.linkzone.ai.ui.UIMessagePart.Text>().joinToString("") { it.text }

    @Test
    fun `create 设定新目标并落库`() {
        val (list, read, _) = tools()
        val create = list.first { it.name == "create_goal" }
        create.call("""{"text":"把登录模块重构完"}""")
        val goal = read()
        assertEquals("把登录模块重构完", goal?.text)
        assertEquals(SessionGoal.STATUS_ACTIVE, goal?.status)
    }

    @Test
    fun `create 覆盖已有目标而不是报错`() {
        // 用户改主意是常事；"已有目标就不能再设"会让模型卡死。
        val (list, read, _) = tools(SessionGoal(text = "旧目标"))
        val create = list.first { it.name == "create_goal" }
        create.call("""{"text":"新目标"}""")
        assertEquals("新目标", read()?.text)
    }

    @Test
    fun `create 重置轮次`() {
        // 换目标等于换工作，轮次该从 0 重新算。
        val (list, read, _) = tools(SessionGoal(text = "旧", rounds = 7))
        list.first { it.name == "create_goal" }.call("""{"text":"新"}""")
        assertEquals(0, read()?.rounds)
    }

    @Test
    fun `create 缺 text 报错且不写`() {
        val (list, read, _) = tools()
        val out = resultOf(list.first { it.name == "create_goal" }.call("{}"))
        assertTrue(out.contains("error"))
        assertNull(read())
    }

    @Test
    fun `get 无目标时返回 null 而不是空对象`() {
        // 返回 {} 会让模型以为「有个空目标」，进而以为自己已经设过。
        val (list, _, _) = tools()
        val out = resultOf(list.first { it.name == "get_goal" }.call("{}"))
        val obj = Json.parseToJsonElement(out).jsonObject
        assertTrue(obj["goal"].toString() == "null")
    }

    @Test
    fun `get 有目标时返回文本与状态`() {
        val (list, _, _) = tools(SessionGoal(text = "重构登录", rounds = 3))
        val out = resultOf(list.first { it.name == "get_goal" }.call("{}"))
        val goal = Json.parseToJsonElement(out).jsonObject["goal"]!!.jsonObject
        assertEquals("重构登录", goal["text"]?.jsonPrimitive?.content)
        assertEquals("3", goal["rounds"]?.jsonPrimitive?.content)
    }

    @Test
    fun `update 无目标时报错、不隐式创建`() {
        // 这是最关键的：静默创建会让模型以为自己改的是原来那个目标。
        val (list, read, _) = tools()
        val out = resultOf(list.first { it.name == "update_goal" }.call("""{"text":"新的"}"""))
        assertTrue("应提示先 create_goal，实际：$out", out.contains("error"))
        assertNull(read())
    }

    @Test
    fun `update 只改 status 时保留文本`() {
        val (list, read, _) = tools(SessionGoal(text = "重构登录"))
        list.first { it.name == "update_goal" }.call("""{"status":"done"}""")
        val goal = read()
        assertEquals("重构登录", goal?.text)
        assertTrue(goal?.isDone == true)
    }

    @Test
    fun `update 未知 status 回退为原值`() {
        // 写进 "done "（带空格）会让 isDone 永远 false，目标卡在进行中。
        val (list, read, _) = tools(SessionGoal(text = "重构", status = SessionGoal.STATUS_ACTIVE))
        list.first { it.name == "update_goal" }.call("""{"status":"done "}""")
        assertEquals(SessionGoal.STATUS_ACTIVE, read()?.status)
    }

    @Test
    fun `update 空 text 不覆盖原文本`() {
        val (list, read, _) = tools(SessionGoal(text = "原文本"))
        list.first { it.name == "update_goal" }.call("""{"text":"   "}""")
        assertEquals("原文本", read()?.text)
    }

    @Test
    fun `三个工具的 schema 都禁止额外字段`() {
        // 模型习惯加 "reason" 之类的字段说明意图；不禁止就是白花 token。
        val (list, _, _) = tools()
        list.forEach { tool ->
            val schema = tool.parameters() as com.cjhsy.linkzone.ai.core.InputSchema.Obj
            assertFalse("${tool.name} 应禁止额外字段", schema.additionalProperties)
        }
    }

    @Test
    fun `目标文本超长被截断而不是拒绝`() {
        // 拒绝会让模型重试并再写一遍长文本，多半还是一样长。
        val (list, read, _) = tools()
        val long = "x".repeat(2000)
        val args = buildJsonObject { put("text", long) }
        kotlinx.coroutines.runBlocking {
            list.first { it.name == "create_goal" }.execute(args)
        }
        assertEquals(500, read()?.text?.length)
    }
}
