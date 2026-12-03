package com.cjhsy.linkzone.data.ai

import com.cjhsy.linkzone.ai.core.InputSchema
import com.cjhsy.linkzone.ai.core.Tool
import com.cjhsy.linkzone.ai.ui.UIMessagePart
import com.cjhsy.linkzone.workspace.JobRegistry
import com.cjhsy.linkzone.workspace.WorkspaceBackend
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.put

/**
 * 工作区后台任务工具：`job_output` / `job_list` / `job_kill`。
 *
 * # 为什么不把 background 塞进 workspace_shell 的返回
 *
 * 前台 shell 的语义是「跑完给我结果」。加 `background: true` 之后同一个
 * 工具会有两种返回形状（结果 / job id），模型很容易混淆后续动作。
 * 启动走 shell 的一个布尔参数，查询与中止是三件独立的工具。
 *
 * # 输出为什么不是实时的
 *
 * 执行器（PRoot / SSH / 宿主 sh）都是「跑完一次性返回 stdout/stderr」。
 * 所以命令结束前只能报告「还在跑 + 已跑多久」。主要价值 —— 不阻塞对话 ——
 * 在这一版已经成立；实时输出需要把 runner 改成逐行回调，是另一层改动。
 */
fun createWorkspaceJobTools(
    registry: JobRegistry = JobRegistry.shared,
): List<Tool> = listOf(
    buildJobOutputTool(registry),
    buildJobListTool(registry),
    buildJobKillTool(registry),
)

/**
 * 后台启动：由 `workspace_shell` 的 `background` 分支调用。
 *
 * 需要 [WorkspaceBackend]（真正的执行者）与 [JobRegistry]（任务表），
 * 二者都不在 shell 工具自身的闭包里，所以单独抽出来。
 *
 * @return null 表示已达并发上限
 */
internal fun startBackgroundJob(
    backend: WorkspaceBackend,
    command: String,
    cwd: String,
    timeoutMs: Long,
    registry: JobRegistry,
): JobRegistry.Job? {
    if (!registry.hasCapacity()) return null
    return registry.start(backend, command, cwd, timeoutMs)
}

private fun buildJobOutputTool(registry: JobRegistry): Tool = Tool(
    name = "job_output",
    description = """
        Read the state and output of a background job started by workspace_shell with background=true.
        Returns status (running / completed / failed / killed), elapsed time, and — once finished — exit code, stdout and stderr.
        While a job is still running you only get status and elapsed time: the shell collects output at the end, so partial output is unavailable.
        Poll a few seconds apart instead of spinning.
        Long output keeps the first and last ${JOB_HEAD_CHARS / 1024}KB with the middle marked as omitted.
    """.trimIndent().replace("\n", " "),
    parameters = {
        InputSchema.Obj(
            properties = buildJsonObject {
                put("job_id", buildJsonObject {
                    put("type", "string")
                    put("description", "Job id returned by workspace_shell(background=true)")
                })
            },
            required = listOf("job_id")
        )
    },
    execute = { args ->
        val id = args.jsonObject.stringParam("job_id")?.trim()
            ?: error("job_id is required")
        val job = registry.get(id)
        if (job == null) {
            listOf(UIMessagePart.Text(
                buildJsonObject { put("error", "没有这个 job：$id。可能已被清理，用 job_list 查看当前任务。") }.toString()
            ))
        } else {
            val now = System.currentTimeMillis()
            val elapsed = ((if (job.isRunning) now else job.finishedAt) - job.startedAt).coerceAtLeast(0)
            val payload = buildJsonObject {
                put("job_id", job.id)
                put("status", job.status.name.lowercase())
                put("command", job.command)
                put("workspace", job.workspaceName)
                put("elapsed_ms", elapsed)
                job.result?.let { r ->
                    put("exit_code", r.exitCode)
                    put("timed_out", r.timedOut)
                    if (r.stdout.isNotBlank()) {
                        put("stdout", headTailKeep(r.stdout, JOB_HEAD_CHARS, JOB_TAIL_CHARS))
                    }
                    if (r.stderr.isNotBlank()) {
                        put("stderr", headTailKeep(r.stderr, JOB_HEAD_CHARS, JOB_TAIL_CHARS))
                    }
                }
                job.error?.let { put("error", it) }
                if (job.isRunning) {
                    put("hint", "仍在运行。稍后再用 job_output 查询，或 job_kill 中止。")
                }
            }
            listOf(UIMessagePart.Text(payload.toString()))
        }
    }
)

private fun buildJobListTool(registry: JobRegistry): Tool = Tool(
    name = "job_list",
    description = """
        List background jobs: running ones first, then recently finished ones.
        Use it when unsure which job id is which, or to check whether an earlier job still runs before starting a duplicate.
    """.trimIndent().replace("\n", " "),
    parameters = {
        InputSchema.Obj(properties = buildJsonObject { })
    },
    execute = {
        val now = System.currentTimeMillis()
        val jobs = registry.list().sortedWith(
            compareByDescending<JobRegistry.Job> { it.isRunning }
                .thenByDescending { it.startedAt }
        )
        val arr = buildJsonArray {
            jobs.forEach { job ->
                add(buildJsonObject {
                    put("job_id", job.id)
                    put("status", job.status.name.lowercase())
                    put("command", job.command)
                    put("workspace", job.workspaceName)
                    put(
                        "elapsed_ms",
                        ((if (job.isRunning) now else job.finishedAt) - job.startedAt).coerceAtLeast(0)
                    )
                    job.result?.let { r -> put("exit_code", r.exitCode) }
                })
            }
        }
        listOf(UIMessagePart.Text(buildJsonObject {
            put("count", jobs.size)
            put("jobs", arr)
        }.toString()))
    }
)

private fun buildJobKillTool(registry: JobRegistry): Tool = Tool(
    name = "job_kill",
    description = """
        Stop a running background job. Returns whether it was still running.
        Cancellation is cooperative: a command blocked inside the shell process may still finish on its own, but its output is discarded and the job stays marked killed.
        Check with job_output afterwards instead of assuming the process died.
    """.trimIndent().replace("\n", " "),
    parameters = {
        InputSchema.Obj(
            properties = buildJsonObject {
                put("job_id", buildJsonObject {
                    put("type", "string")
                    put("description", "Job id to stop")
                })
            },
            required = listOf("job_id")
        )
    },
    execute = { args ->
        val id = args.jsonObject.stringParam("job_id")?.trim()
            ?: error("job_id is required")
        val wasRunning = registry.kill(id)
        listOf(UIMessagePart.Text(buildJsonObject {
            put("job_id", id)
            put("killed", wasRunning)
            if (!wasRunning) {
                put(
                    "note",
                    if (registry.get(id) == null) "没有这个 job。" else "该 job 已经结束，无需中止。"
                )
            }
        }.toString()))
    }
)

/** 后台任务输出保留量：比前台 shell 小，因为它是被轮询而非一次性阅读的 */
private const val JOB_HEAD_CHARS = 8 * 1024
private const val JOB_TAIL_CHARS = 8 * 1024
