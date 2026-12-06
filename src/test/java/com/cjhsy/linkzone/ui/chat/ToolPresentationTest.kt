package com.cjhsy.linkzone.ui.chat

import com.cjhsy.linkzone.data.model.MessageSegment
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonPrimitive
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 工具卡展示层（动词 / 摘要 / 类别）的纯 JVM 测试。
 *
 * ## 为什么值得写
 *
 * 这一层最容易出两类错，都不会崩溃、只会在界面上「看起来有点怪」，
 * 所以人工测很难发现：
 *
 *  1. **动词漏配**：新增工具后忘记加进 `verbOf`，卡片标题显示成
 *     `workspace_foo_bar` 这种机器标识符。用户看到下划线字符串，
 *     以为是 bug。下面的用例遍历真实工具名，钉死「不能是下划线形式」。
 *  2. **摘要取错参数**：LinkZone 的参数名是 `path`，dsh-go 是 `file_path`。
 *     照抄 dsh-go 的映射会全部取到 null，摘要永远是空。
 *
 * ## 一条重要的边界
 *
 * 参数 JSON 在流式输出时是**不完整的**（`{"command":"cd /us`）。
 * 这里既有「能解析时走正规解析」的用例，也有「解析不了时从半截里抠」
 * 的用例——后者是用户唯一能看到「正在生成什么」的途径。
 */
class ToolPresentationTest {

    private fun p(name: String, input: String) = ToolPresentation(name, input)

    // ---------- 动词 ----------

    @Test
    fun `已知工具都有中文动词`() {
        val cases = mapOf(
            "workspace_shell" to "运行",
            "workspace_read_file" to "读取",
            "workspace_write_file" to "写入",
            "workspace_edit_file" to "编辑",
            "workspace_grep" to "搜索",
            "workspace_glob" to "查找文件",
            "search_web" to "联网搜索",
            "todo_write" to "更新待办",
            "subagent" to "委派子任务",
        )
        for ((tool, verb) in cases) {
            assertEquals("工具 $tool 的动词", verb, p(tool, "{}").verb)
        }
    }

    @Test
    fun `动词不能是下划线标识符`() {
        // 真实工具全集（见 data/ai/*.kt）。新增工具时若忘了配动词，
        // 这个用例会失败，提醒去补 verbOf。
        val tools = listOf(
            "workspace_shell", "workspace_read_file", "workspace_write_file",
            "workspace_edit_file", "workspace_grep", "workspace_glob",
            "search_web", "scrape_web", "http_request", "todo_write",
            "ask_user", "ask_user_for_photo", "subagent", "use_skill",
            "create_skill", "update_skill", "job_output", "job_list", "job_kill",
            "image_generate", "memory_tool", "get_time_info", "device_info",
            "phone_control", "get_location", "contacts_query", "sms_query",
            "call_log_query", "calendar_query", "calendar_create", "calendar_delete",
            "alarm_create", "alarm_show", "timer_create", "clipboard_tool",
            "conversation_search", "recent_chats", "photo_query", "usage_stats",
            "eval_javascript",
        )
        for (tool in tools) {
            val verb = p(tool, "{}").verb
            assertTrue(
                "工具 $tool 的动词是「$verb」，仍是下划线的机器标识符——" +
                    "应该在 ToolPresentation.verbOf 里补一条中文动词",
                verb != tool,
            )
        }
    }

    @Test
    fun `MCP 工具取最后一段做动词`() {
        // mcp__github__search_repos → search_repos（至少不要把整串显示出来）
        val verb = p("mcp__github__search_repos", "{}").verb
        assertTrue("MCP 工具动词不该保留 mcp__ 前缀", !verb.startsWith("mcp__"))
        assertTrue(verb.isNotBlank())
    }

    // ---------- 摘要 ----------

    @Test
    fun `shell 摘要取 command`() {
        val s = p("workspace_shell", """{"command":"flutter test test/auth"}""").summary
        assertEquals("flutter test test/auth", s)
    }

    @Test
    fun `文件工具摘要取 path 而不是 dsh-go 的 file_path`() {
        // LinkZone 的参数名是 path；照抄 dsh-go 的 file_path 会取到空串
        val s = p("workspace_read_file", """{"path":"notes/todo.md"}""").summary
        assertEquals("notes/todo.md", s)
    }

    @Test
    fun `shell 多行命令压成一行`() {
        val s = p(
            "workspace_shell",
            """{"command":"cd app\n&& ./gradlew build"}"""
        ).summary
        assertTrue("摘要里不该有换行（会把单行卡撑成两行）", !s.contains('\n'))
        assertTrue(s.contains("gradlew"))
    }

    @Test
    fun `grep 摘要带上搜索范围`() {
        val s = p(
            "workspace_grep",
            """{"pattern":"fun main","path":"src"}"""
        ).summary
        assertEquals("fun main · src", s)
    }

    @Test
    fun `长摘要在 120 字以内`() {
        val long = "x".repeat(500)
        val s = p("workspace_shell", """{"command":"$long"}""").summary
        assertTrue("摘要长度 ${s.length} 超过 120，会把单行卡撑爆", s.length <= 120)
    }

    // ---------- 流式（半截 JSON）----------

    @Test
    fun `半截 JSON 也能抠出摘要`() {
        // 参数还在流：合法的解析必然失败，但用户应该能看到路径在长出来
        val s = p("workspace_read_file", """{"path":"src/main/App""").summary
        assertEquals("src/main/App", s)
    }

    @Test
    fun `半截 JSON 的 args 为 null 但 summary 不崩`() {
        val tp = p("workspace_shell", """{"command":"cd /us""")
        assertNull("不完整 JSON 不该被解析成对象", tp.args)
        assertTrue("但摘要应该能从半截里抠出来", tp.summary.isNotBlank())
    }

    @Test
    fun `完整 JSON 能解析出 args`() {
        val tp = p("workspace_shell", """{"command":"ls"}""")
        assertNotNull(tp.args)
        assertEquals("ls", tp.args!!["command"]?.toString()?.trim('"'))
    }

    @Test
    fun `空参数不崩溃`() {
        for (input in listOf("", "{}", "null", "   ")) {
            val tp = p("workspace_shell", input)
            // 不抛异常即可；摘要允许为空
            tp.verb
            tp.summary
            tp.prettyInput
        }
    }

    // ---------- 类别 ----------

    @Test
    fun `类别按语义归而不是按前缀`() {
        assertEquals(ToolTone.Terminal, p("workspace_shell", "{}").tone)
        assertEquals(ToolTone.Terminal, p("job_output", "{}").tone)
        assertEquals(ToolTone.Read, p("workspace_read_file", "{}").tone)
        assertEquals(ToolTone.Edit, p("workspace_edit_file", "{}").tone)
        assertEquals(ToolTone.Search, p("workspace_grep", "{}").tone)
        assertEquals(ToolTone.Web, p("search_web", "{}").tone)
        // workspace_glob 归 Read（「取文件清单来看」），不是 Search
        assertEquals(ToolTone.Read, p("workspace_glob", "{}").tone)
    }

    @Test
    fun `未知工具回落到 neutral 且不崩溃`() {
        val tp = p("some_future_tool", """{"foo":"bar"}""")
        assertEquals(ToolTone.Neutral, tp.tone)
        assertEquals("some_future_tool", tp.verb)
    }

    // ---------- 分组摘要 ----------

    private fun toolSeg(
        name: String,
        input: String,
        ok: Boolean = true,
        status: String = "",
    ): MessageSegment {
        val data = linkedMapOf<String, JsonElement>(
            "call_id" to JsonPrimitive("c-$name-${input.hashCode()}"),
            "name" to JsonPrimitive(name),
            "input" to JsonPrimitive(input),
            "output" to JsonPrimitive(""),
            "ok" to JsonPrimitive(ok),
        )
        if (status.isNotEmpty()) data["status"] = JsonPrimitive(status)
        return MessageSegment("tool", data)
    }

    @Test
    fun `分组摘要按类别计数`() {
        val segs = listOf(
            toolSeg("workspace_shell", """{"command":"ls"}"""),
            toolSeg("workspace_shell", """{"command":"pwd"}"""),
            toolSeg("workspace_read_file", """{"path":"a.kt"}"""),
        )
        val s = summarizeToolGroup(segs)
        assertTrue("应包含命令数：$s", s.contains("执行 2 条命令"))
        assertTrue("应包含文件数：$s", s.contains("读了 1 个文件"))
    }

    @Test
    fun `重复读同一文件只算一次`() {
        // 读三次同一个文件，用户关心的是「碰了哪些文件」，不是「摸了几次」
        val segs = listOf(
            toolSeg("workspace_read_file", """{"path":"a.kt"}"""),
            toolSeg("workspace_read_file", """{"path":"a.kt"}"""),
            toolSeg("workspace_read_file", """{"path":"a.kt"}"""),
        )
        assertTrue(summarizeToolGroup(segs).contains("读了 1 个文件"))
    }

    @Test
    fun `失败的文件操作不算读过`() {
        val segs = listOf(
            toolSeg("workspace_read_file", """{"path":"a.kt"}""", ok = false),
            toolSeg("workspace_read_file", """{"path":"b.kt"}""", ok = true),
        )
        // 失败的 a.kt 不计入，只剩 b.kt
        assertTrue(summarizeToolGroup(segs).contains("读了 1 个文件"))
    }

    @Test
    fun `空分组不崩溃`() {
        assertEquals("0 次工具调用", summarizeToolGroup(emptyList()))
    }
}
