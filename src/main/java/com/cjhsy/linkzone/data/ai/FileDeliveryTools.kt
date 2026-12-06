package com.cjhsy.linkzone.data.ai

import com.cjhsy.linkzone.ai.core.InputSchema
import com.cjhsy.linkzone.ai.core.Tool
import com.cjhsy.linkzone.ai.ui.UIMessagePart
import com.cjhsy.linkzone.workspace.WorkspaceBackend
import kotlinx.serialization.json.add
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put

/**
 * `read_image`：让模型**主动**看一张工作区里的图片。
 *
 * # 和用户附图的区别
 *
 * 用户附图是「模型被动收到」；这个工具是「模型主动去取」。差别在于
 * 模型可以先跑一次脚本生成图表、或先 grep 找到截图路径，再决定看哪一张。
 * 没有它，模型只能看到用户已经贴进来的图。
 *
 * # 为什么限 4MB
 *
 * 视觉模型的请求体里图片是 base64，4MB 原图编码后约 5.4MB。再大
 * 就会顶到多数 provider 的单请求上限（常见 10MB 或 20MB，但叠加
 * 对话历史后余量很小）。
 *
 * 遇到超限**不缩放**：手机上做图像缩放要引 BitmapFactory + 内存峰值，
 * 而模型通常只需要「这是什么图」，让它自己去 shell 里用 ImageMagick
 * 之类更可控。这里只报错并说明上限。
 *
 * # 为什么需要视觉模型
 *
 * 不支持图像输入的模型收到 Image part 会直接 400。所以这个工具
 * 只在 `supportsImageInput` 为真时注入（由调用方控制）。
 */
fun buildReadImageTool(
    backend: WorkspaceBackend,
    /** 单次读取上限（字节）。超过则报错而不是静默截断——截断的图片是坏数据 */
    maxBytes: Long = 4L * 1024 * 1024,
): Tool = Tool(
    name = "workspace_read_image",
    description = """
        Read an image file from the workspace and look at it.

        Use it when you need to see a screenshot, a diagram, a chart, or a rendered result.
        Paths are relative to the workspace root. Max ${maxBytes / 1024 / 1024}MB per image.

        Supported: png, jpeg, gif, webp. For anything else use workspace_read_file (text only).
        Do not guess what an image shows — read it.
    """.trimIndent().replace("\n", " "),
    parameters = {
        InputSchema.Obj(
            properties = buildJsonObject {
                put("path", buildJsonObject {
                    put("type", "string")
                    put("description", "Image path relative to the workspace root, e.g. \"docs/chart.png\".")
                })
            },
            required = listOf("path"),
        )
    },
    // 只读，不改变任何东西
    needsApproval = { false },
    execute = { args ->
        val path = args.jsonObject["path"]?.jsonPrimitive?.contentOrNull?.trim()
        if (path.isNullOrBlank()) {
            return@Tool listOf(UIMessagePart.Text(errorJsonOf2("path is required")))
        }
        val mime = imageMimeOf(path)
        if (mime == null) {
            return@Tool listOf(UIMessagePart.Text(errorJsonOf2(
                "不是支持的图片格式（只支持 png/jpeg/gif/webp）：$path"
            )))
        }
        val bytes = runCatching { backend.readBytes(path, maxBytes) }
            .getOrElse { e ->
                return@Tool listOf(UIMessagePart.Text(errorJsonOf2(
                    "读取失败：${e.message ?: e.javaClass.simpleName}"
                )))
            }
        if (bytes.isEmpty()) {
            return@Tool listOf(UIMessagePart.Text(errorJsonOf2("文件是空的：$path")))
        }
        // 用 data URL 而不是临时文件路径：Image part 在 provider 层统一按
        // data: / http: 两种形式编码，data URL 不需要额外的文件生命周期管理。
        val b64 = android.util.Base64.encodeToString(bytes, android.util.Base64.NO_WRAP)
        listOf(
            UIMessagePart.Text(
                buildJsonObject {
                    put("success", true)
                    put("path", path)
                    put("mime", mime)
                    put("bytes", bytes.size)
                }.toString()
            ),
            UIMessagePart.Image(url = "data:$mime;base64,$b64"),
        )
    },
)

/** 按扩展名判 MIME；不支持的格式返回 null。 */
internal fun imageMimeOf(path: String): String? =
    when (path.substringAfterLast('.', "").lowercase()) {
        "png" -> "image/png"
        "jpg", "jpeg" -> "image/jpeg"
        "gif" -> "image/gif"
        "webp" -> "image/webp"
        else -> null
    }

/**
 * `present`：把文件**交付**到用户眼前。
 *
 * # 为什么需要它
 *
 * 「它说生成了 report.md，但我找不到」是这个 App 里最常见的困惑。
 * 模型只会吐一个路径字符串，用户得自己开工作区、逐层点进目录。
 *
 * `present` 把这件事变成一张卡片：文件名 + 说明 + 点击直接打开。
 * 模型声明「这就是我给你的东西」，UI 就能把它们画在回答下方。
 *
 * # 和 workspace_read_file 的区别
 *
 * 读文件是模型自己看；present 是**给用户看**。同一个文件可以既读又交付，
 * 但语义不同、渲染不同——present 的要渲染成卡片而不是工具行。
 *
 * # 为什么接受多个文件
 *
 * 一次任务常产出「代码 + 报告 + 截图」。分三次 present 会插三张卡片，
 * 视觉上割裂；一次传数组能画成一组。
 */
fun buildPresentTool(): Tool = Tool(
    name = "present",
    description = """
        Hand files to the person: they appear as cards under your reply, and tapping one opens it.

        Use it when you have produced something the person should look at or keep —
        a report, a script, a generated image, a diff file.

        Do not use it for files you only read yourself; that is workspace_read_file.
        Only present files that exist inside the workspace.
    """.trimIndent().replace("\n", " "),
    parameters = {
        InputSchema.Obj(
            properties = buildJsonObject {
                put("files", buildJsonObject {
                    put("type", "array")
                    put("description", "The deliverables, in the order they should be shown.")
                    put("items", buildJsonObject {
                        put("type", "object")
                        put("properties", buildJsonObject {
                            put("path", buildJsonObject {
                                put("type", "string")
                                put("description", "Path relative to the workspace root.")
                            })
                            put("description", buildJsonObject {
                                put("type", "string")
                                put("description", "Optional one-line note on what this file is.")
                            })
                        })
                        put("required", buildJsonArray { add("path") })
                    })
                })
            },
            required = listOf("files"),
        )
    },
    needsApproval = { false },
    execute = { args ->
        val arr = args.jsonObject["files"]?.jsonArray
            ?: return@Tool listOf(UIMessagePart.Text(errorJsonOf2("files is required and must be an array")))
        if (arr.isEmpty()) {
            return@Tool listOf(UIMessagePart.Text(errorJsonOf2("files is empty")))
        }
        val presented = mutableListOf<Pair<String, String>>()
        val rejected = mutableListOf<String>()
        arr.forEach { el ->
            val o = el as? kotlinx.serialization.json.JsonObject ?: return@forEach
            val raw = o["path"]?.jsonPrimitive?.contentOrNull?.trim()
            if (raw.isNullOrBlank()) return@forEach
            val note = o["description"]?.jsonPrimitive?.contentOrNull?.trim().orEmpty()
            // 规范化：拦掉越界路径。这层只是防止把明显的错路径画成卡片，
            // 真正的安全检查在 WorkspaceBackend。
            if (raw.contains("..")) {
                rejected.add(raw)
                return@forEach
            }
            presented.add(raw.trimStart('/') to note)
        }
        if (presented.isEmpty()) {
            return@Tool listOf(UIMessagePart.Text(errorJsonOf2(
                "没有可交付的路径" + if (rejected.isNotEmpty()) "（含 .. 的路径不允许：${rejected.joinToString("、")}）" else ""
            )))
        }
        listOf(
            UIMessagePart.Text(
                buildJsonObject {
                    put("success", true)
                    put("count", presented.size)
                    if (rejected.isNotEmpty()) {
                        put("rejected", buildJsonArray { rejected.forEach { add(it) } })
                    }
                    put("hint", "这些文件已经显示在回答下方，点开即可查看。")
                }.toString()
            ),
        )
    },
)

/**
 * `working_directory`：读 / 切工作目录。
 *
 * # 为什么不只是「读」
 *
 * 模型读了一堆 `src/main/foo.kt`、`lib/bar.kt` 之后，需要知道「我现在
 * 站在哪」才能正确解析相对路径。`pwd` 一次就够；但如果工作区根在
 * shell 里映射成 `/workspace` 而宿主是 `/root/linkzone`，模型很容易
 * 把两者搞混。这个工具把三个概念一次说清：
 *
 *   · 工作区根（宿主的绝对路径，仅用于展示）
 *   · shell 里可达的路径（模型真正要 cd 进去的那个）
 *   · 当前目录（相对工作区根）
 *
 * # 「切」的语义
 *
 * 只影响**后续这个工具自己的报告**，不影响 shell（shell 每次都是
 * 新进程，cwd 由参数给）。这一点必须在描述里讲明白，否则模型会以为
 * 切了目录之后 `workspace_shell` 也跟着变——那是错的。
 *
 * 如果要让 shell 真正在子目录里跑，用 `workspace_shell` 的 `cwd` 参数。
 *
 * # 为什么带 cwd 状态却没有持久化
 *
 * 「当前目录」是**这一轮**的临时状态，跨会话没有意义；模型下一轮
 * 重新问一次成本极低（一次调用）。为它引入存储和同步不值得。
 */
fun buildWorkingDirectoryTool(
    backend: WorkspaceBackend,
    /** 当前目录（相对工作区根，空串 = 根）。读写这个状态 */
    current: () -> String,
    setCurrent: (String) -> Unit,
): Tool = Tool(
    name = "working_directory",
    description = """
        Report or change the directory this toolset is working in, relative to the workspace root.

        Calling it with no arguments returns: the workspace root (as the host sees it),
        the path the shell can actually reach, and the current directory.

        Passing `path` changes the current directory reported by later calls — it does NOT change
        workspace_shell, which always starts at the workspace root. To run a command in a
        subdirectory, pass cwd to workspace_shell instead.
    """.trimIndent().replace("\n", " "),
    parameters = {
        InputSchema.Obj(
            properties = buildJsonObject {
                put("path", buildJsonObject {
                    put("type", "string")
                    put("description", "New directory relative to the workspace root. Omit to just read.")
                })
            },
        )
    },
    // 只改模型自己的视角，不动文件
    needsApproval = { false },
    execute = { args ->
        val raw = args.jsonObject["path"]?.jsonPrimitive?.contentOrNull?.trim()
        if (!raw.isNullOrBlank()) {
            if (raw.contains("..")) {
                return@Tool listOf(UIMessagePart.Text(errorJsonOf2("path must not contain '..'")))
            }
            // 用后端列目录验证存在：readText 对目录会失败，listDir 才是对的探测
            val ok = runCatching { backend.listDir(raw) }.isSuccess
            if (!ok) {
                return@Tool listOf(UIMessagePart.Text(errorJsonOf2(
                    "目录不存在：$raw"
                )))
            }
            setCurrent(raw.trimEnd('/'))
        }
        val cur = current()
        listOf(UIMessagePart.Text(buildJsonObject {
            put("workspace_root", backend.rootLabel)
            put("shell_path", backend.shellWorkspacePath)
            put("current", cur.ifBlank { "." })
            put("current_absolute", if (cur.isBlank()) backend.shellWorkspacePath
                else "${backend.shellWorkspacePath.trimEnd('/')}/$cur")
        }.toString()))
    },
)

private fun errorJsonOf2(message: String): String =
    buildJsonObject { put("error", message) }.toString()
