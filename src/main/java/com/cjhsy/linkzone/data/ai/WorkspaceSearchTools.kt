package com.cjhsy.linkzone.data.ai

import com.cjhsy.linkzone.ai.core.InputSchema
import com.cjhsy.linkzone.ai.core.Tool
import com.cjhsy.linkzone.ai.ui.UIMessagePart
import com.cjhsy.linkzone.workspace.WorkspaceBackend
import com.cjhsy.linkzone.workspace.isBinaryPath
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put

/**
 * 工作区搜索工具：`workspace_glob` 与 `workspace_grep`。
 *
 * # 为什么不让模型用 workspace_shell
 *
 * `shell` 跑 `grep -rn` / `find` 有三个问题：
 *   1. 要用户审批 —— 而查找是只读操作，每次都确认会打断思路
 *   2. 输出格式取决于系统工具（BusyBox 与 GNU 的参数甚至不兼容）
 *   3. SSH 后端要另开命令通道，比 sftp 遍历慢且更易超时
 *
 * 这两个工具走 [WorkspaceBackend.listDir] + [WorkspaceBackend.readText]，
 * 在本地与 SSH 上行为完全一致，输出是结构化 JSON。
 *
 * # 与 dsh-go 的对应
 *
 * dsh-go 有独立的 `dsh-tool-fs-search` 包，提供 `grep`（按内容）与
 * `glob`（按路径）。这里用的是同一组语义，加上 `workspace_` 前缀
 * 与已有的四个文件工具保持一致。
 */

/** 单次遍历的最大条目数：防止在巨大仓库里卡住 */
private const val MAX_SCAN_ENTRIES = 5_000

/** 单次返回的最大命中数 */
private const val MAX_RESULTS = 100

/** 跳过这些目录：不是源码，且体量往往最大 */
private val SKIP_DIRS = setOf(
    ".git", ".svn", ".hg", "node_modules", "build", "dist", "out",
    "__pycache__", ".gradle", ".idea", ".vscode", "target", "vendor",
)

/** 单个文件参与 grep 的大小上限：超过的通常是数据文件或压缩产物 */
private const val MAX_GREP_FILE_CHARS = 2 * 1024 * 1024

/**
 * 把 glob 模式转成正则。
 *
 * 只支持三种通配：`**`（任意层目录）、`*`（单层任意字符）、`?`（单字符）。
 * 完整 glob 规范（`[a-z]`、`{a,b}`）没有实现 —— 模型几乎只用前三种，
 * 而多实现一种就多一种行为不一致的可能。
 */
internal fun globToRegex(pattern: String): Regex {
    val sb = StringBuilder("^")
    var i = 0
    while (i < pattern.length) {
        val c = pattern[i]
        when {
            // 双星号匹配任意层（含零层）：`**` + `/x` 也能匹配 `x`
            c == '*' && i + 1 < pattern.length && pattern[i + 1] == '*' -> {
                i += 2
                if (i < pattern.length && pattern[i] == '/') {
                    sb.append("(?:.*/)?")
                    i++
                } else {
                    sb.append(".*")
                }
                continue
            }
            c == '*' -> sb.append("[^/]*")
            c == '?' -> sb.append("[^/]")
            // 其余字符一律转义：模式里的 `.` `(` 等要当字面量
            else -> sb.append(Regex.escape(c.toString()))
        }
        i++
    }
    sb.append("$")
    return Regex(sb.toString())
}

/**
 * 递归列出 [root] 下的文件（路径相对工作区根），跳过 SKIP_DIRS。
 *
 * 用显式栈而不是递归：仓库嵌套很深时递归会爆栈，
 * 而这里没有「深度上限」这种业务约束可以依赖。
 */
private suspend fun walkFiles(
    backend: WorkspaceBackend,
    root: String,
): List<String> {
    val out = mutableListOf<String>()
    val stack = ArrayDeque<String>()
    stack.addLast(root.ifBlank { "." })
    var visited = 0
    while (stack.isNotEmpty() && visited < MAX_SCAN_ENTRIES) {
        val dir = stack.removeLast()
        val entries = runCatching { backend.listDir(dir) }.getOrDefault(emptyList())
        for (e in entries) {
            if (visited++ >= MAX_SCAN_ENTRIES) break
            val child = if (dir == ".") e.name else "$dir/${e.name}"
            if (e.isDir) {
                if (e.name !in SKIP_DIRS) stack.addLast(child)
            } else {
                out += child
            }
        }
    }
    return out
}

/**
 * `workspace_glob`：按路径模式找文件。
 *
 * 例：`src/main` 下的 md 文件、`scripts` 下的 sh 文件，
 * 以及「双星号 + 斜杠 + 扩展名」形式（匹配任意层目录下的同类文件）。
 *
 * 注意：本文档注释里不能出现「斜杠 + 星号」相邻，否则 Kotlin 会当成
 * 嵌套块注释的开始，整段注释一直不闭合。
 */
fun buildGlobTool(backend: WorkspaceBackend): Tool = Tool(
    name = "workspace_glob",
    description = """
        Find files by path pattern inside the workspace '${backend.name}' (${backend.rootLabel}).
        Supports ** (any depth), * (within one directory) and ? (single character), e.g. "**" + "/" + "*.kt" (every Kotlin file at any depth).
        Read-only, no approval needed.
        Use this before workspace_read_file when you do not know the exact file name.
        Results are capped at $MAX_RESULTS files; narrow the pattern if it hits the cap.
    """.trimIndent().replace("\n", " "),
    parameters = {
        InputSchema.Obj(
            properties = buildJsonObject {
                put("pattern", buildJsonObject {
                    put("type", "string")
                    put("description", "Glob pattern relative to the workspace root. Example: *.kt for every " +
                        "Kotlin file in the root, or two stars then a slash then *.ts " +
                        "for all TypeScript files at any depth.")
                })
                put("path", buildJsonObject {
                    put("type", "string")
                    put("description", "Directory to search under. Default: workspace root.")
                })
            },
            required = listOf("pattern"),
        )
    },
    execute = { args ->
        val pattern = args.jsonObject.stringParam("pattern")?.trim()
            ?: error("pattern is required")
        val root = args.jsonObject.stringParam("path")?.trim().orEmpty().ifBlank { "." }
        val regex = runCatching { globToRegex(pattern) }
            .getOrElse { error("Invalid pattern '$pattern': ${it.message}") }

        val matched = walkFiles(backend, root)
            .filter { regex.matches(it) }
            .take(MAX_RESULTS)

        val payload = buildJsonObject {
            put("count", matched.size)
            put("truncated", matched.size >= MAX_RESULTS)
            put("files", buildJsonArray { matched.forEach { add(JsonPrimitive(it)) } })
        }
        listOf(UIMessagePart.Text(payload.toString()))
    },
)

/**
 * `workspace_grep`：按内容搜索。
 *
 * 用 Kotlin 的 [Regex] 而不是调系统 grep：本地与 SSH 结果一致，
 * 且不需要用户为只读操作点确认。
 */
fun buildGrepTool(backend: WorkspaceBackend): Tool = Tool(
    name = "workspace_grep",
    description = """
        Search file contents inside the workspace '${backend.name}' (${backend.rootLabel}) with a regular expression.
        Read-only, no approval needed.
        Returns matching lines with their file path and 1-based line number.
        Skips binary files, files over 2MB, and build/vendor directories (.git, node_modules, build, dist, ...).
        Use "glob" to restrict which files are searched, e.g. "*.kt".
        Results are capped at $MAX_RESULTS matches — narrow the pattern or the glob if it hits the cap.
    """.trimIndent().replace("\n", " "),
    parameters = {
        InputSchema.Obj(
            properties = buildJsonObject {
                put("pattern", buildJsonObject {
                    put("type", "string")
                    put("description", "Regular expression to match against each line.")
                })
                put("path", buildJsonObject {
                    put("type", "string")
                    put("description", "Directory to search under. Default: workspace root.")
                })
                put("glob", buildJsonObject {
                    put("type", "string")
                    put("description", "Only search files whose path matches this glob, e.g. \"*.kt\". Default: all text files.")
                })
                put("ignore_case", buildJsonObject {
                    put("type", "boolean")
                    put("description", "Case-insensitive match. Default false.")
                })
            },
            required = listOf("pattern"),
        )
    },
    execute = { args ->
        val rawPattern = args.jsonObject.stringParam("pattern")?.trim()
            ?: error("pattern is required")
        val root = args.jsonObject.stringParam("path")?.trim().orEmpty().ifBlank { "." }
        val glob = args.jsonObject.stringParam("glob")?.trim().orEmpty()
        val ignoreCase = args.jsonObject["ignore_case"]?.jsonPrimitive?.let {
            if (it is JsonNull) false else it.content == "true"
        } ?: false

        val regex = runCatching {
            val opts = mutableSetOf<RegexOption>()
            if (ignoreCase) opts += RegexOption.IGNORE_CASE
            Regex(rawPattern, opts)
        }.getOrElse { error("Invalid regular expression: ${it.message}") }

        val fileFilter = glob.takeIf { it.isNotBlank() }?.let { globToRegex(it) }

        val hits = buildJsonArray {
            var count = 0
            outer@ for (file in walkFiles(backend, root)) {
                if (count >= MAX_RESULTS) break@outer
                if (fileFilter != null && !fileFilter.matches(file)) continue
                if (isBinaryPath(file)) continue

                val text = runCatching { backend.readText(file) }.getOrNull() ?: continue
                // 超大文件跳过：正则逐行扫两百万字符会明显卡顿
                if (text.length > MAX_GREP_FILE_CHARS) continue

                text.lineSequence().forEachIndexed { idx, line ->
                    if (count < MAX_RESULTS && regex.containsMatchIn(line)) {
                        add(
                            buildJsonObject {
                                put("path", file)
                                put("line", idx + 1)
                                put("text", line.trim().take(300))
                            },
                        )
                        count++
                    }
                }
            }
        }

        val payload = buildJsonObject {
            put("matches", hits)
            put("truncated", hits.size >= MAX_RESULTS)
        }
        listOf(UIMessagePart.Text(payload.toString()))
    },
)
