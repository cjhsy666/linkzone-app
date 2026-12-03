package com.cjhsy.linkzone.workspace

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job as CoroutineJob
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import java.util.UUID

/**
 * 工作区后台任务表：把 `workspace_shell` 里跑得久的那类命令挪到后台。
 *
 * # 为什么需要
 *
 * `WorkspaceBackend.exec` 是**阻塞到命令结束**的：`npm install` 跑五分钟，
 * 生成循环就卡五分钟，用户看不到任何输出，也没法继续问别的。
 *
 * 有了这张表，命令在独立协程里跑，工具立刻返回一个 job id；
 * 模型随后用 `job_output` 轮询，用 `job_kill` 中止。
 *
 * # 为什么是单例
 *
 * 后台任务要活过「一次生成」：用户切走会话、甚至停止生成，任务都该继续。
 * 挂在某个 ViewModel 实例上会随它一起死。
 *
 * # 这一版做不到什么
 *
 * **输出是结束后才可读的。** 执行器（PRoot / SSH / 宿主 sh）都是
 * 「跑完一次性返回 stdout/stderr」，没有流式管道。所以 `job_output`
 * 在命令结束前只能报告「还在跑 + 已跑多久」，拿不到半截输出。
 *
 * 要支持实时输出需要改 runner 为逐行回调，那是另一层改动。
 * 但「不阻塞对话」这个主要价值现在就成立。
 *
 * # kill 的真实语义
 *
 * `kill` 取消协程。如果命令正卡在 `Process.waitFor()` 这类不可中断的
 * 系统调用里，进程仍会跑完 —— 只是结果被丢弃、状态标记为 Killed。
 * 这一点在工具描述里对模型讲清楚了，免得它以为进程真死了。
 */
class JobRegistry {

    enum class Status { Running, Completed, Failed, Killed }

    class Job(
        val id: String,
        val workspaceId: String,
        val workspaceName: String,
        val command: String,
        val cwd: String,
        val startedAt: Long,
        val timeoutMs: Long,
        @Volatile var status: Status = Status.Running,
        @Volatile var result: WorkspaceExecResult? = null,
        @Volatile var finishedAt: Long = 0L,
        @Volatile var error: String? = null,
    ) {
        val isRunning: Boolean get() = status == Status.Running
    }

    /** 任务跑在这里：与任何 ViewModel 的生命周期无关 */
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    /**
     * 任务表的版本号。
     *
     * UI 需要一个可订阅的信号来知道「有任务变了」。与其把整个任务表
     * 做成 StateFlow（每次变更都要复制整表），不如只递增版本号 ——
     * UI 看到变化再调 [list] 拿当前的。任务数本来就是个位数。
     */
    private val _revision = kotlinx.coroutines.flow.MutableStateFlow(0)
    val revision: kotlinx.coroutines.flow.StateFlow<Int> = _revision

    private fun bump() { _revision.value = _revision.value + 1 }

    private val jobs = LinkedHashMap<String, Job>()
    private val handles = HashMap<String, CoroutineJob>() // 协程句柄，与 jobs 同 key

    /**
     * 启动一个后台任务并立刻返回。
     *
     * @param timeoutMs 自动超时。后台任务不该无限跑：默认给 30 分钟，
     *                  调用方可传更短的值。
     */
    @Synchronized
    fun start(
        backend: WorkspaceBackend,
        command: String,
        cwd: String,
        timeoutMs: Long = DEFAULT_TIMEOUT_MS,
    ): Job {
        pruneFinished()
        val job = Job(
            id = "job-" + UUID.randomUUID().toString().take(8),
            workspaceId = backend.id,
            workspaceName = backend.name,
            command = command,
            cwd = cwd,
            startedAt = System.currentTimeMillis(),
            timeoutMs = timeoutMs,
        )
        jobs[job.id] = job
        bump()
        val handle = scope.launch {
            try {
                val r = backend.exec(command, cwd, timeoutMs)
                if (job.status == Status.Killed) return@launch
                job.result = r
                job.status = if (r.timedOut) Status.Failed else Status.Completed
                if (r.timedOut) job.error = "超时（${timeoutMs / 1000}s）"
            } catch (e: kotlinx.coroutines.CancellationException) {
                // 用户 kill 或进程退出：状态已由 kill() 设好，不要覆盖
                throw e
            } catch (e: Exception) {
                if (job.status == Status.Killed) return@launch
                job.status = Status.Failed
                job.error = e.message ?: e.javaClass.simpleName
            } finally {
                if (job.finishedAt == 0L) job.finishedAt = System.currentTimeMillis()
                synchronized(this@JobRegistry) {
                    handles.remove(job.id)
                    bump()
                }
            }
        }
        handles[job.id] = handle
        return job
    }

    @Synchronized
    fun list(workspaceId: String? = null): List<Job> =
        jobs.values.filter { workspaceId == null || it.workspaceId == workspaceId }

    @Synchronized
    fun get(id: String): Job? = jobs[id]

    /**
     * 中止任务。
     *
     * @return true = 之前确实在跑（无论进程是否真的立刻停下）
     */
    @Synchronized
    fun kill(id: String): Boolean {
        val job = jobs[id] ?: return false
        if (!job.isRunning) return false
        job.status = Status.Killed
        job.finishedAt = System.currentTimeMillis()
        handles.remove(id)?.cancel()
        bump()
        return true
    }

    /** 清掉已完成的任务（会话结束或用户手动清理时调用） */
    @Synchronized
    fun clearFinished() {
        val before = jobs.size
        jobs.values.removeAll { !it.isRunning }
        if (jobs.size != before) bump()
    }

    /** 已完成任务只保留最近 [MAX_FINISHED]，避免长跑之后表无限增长 */
    private fun pruneFinished() {
        val finished = jobs.values.filter { !it.isRunning }
        if (finished.size <= MAX_FINISHED) return
        finished.sortedBy { it.finishedAt }
            .take(finished.size - MAX_FINISHED)
            .forEach {
                jobs.remove(it.id)
                handles.remove(it.id)
            }
    }

    companion object {
        /** 单例：后台任务要活过任意一次生成 */
        val shared: JobRegistry by lazy { JobRegistry() }

        const val MAX_FINISHED = 30

        /** 后台任务默认上限 30 分钟：比前台 shell 的 30 秒宽得多，但仍有边界 */
        const val DEFAULT_TIMEOUT_MS = 30L * 60 * 1000

        /** 同时跑的任务上限：再多就是在拿手机当服务器，反而更慢 */
        const val MAX_RUNNING = 4
    }

    /** 还能不能再起一个 */
    @Synchronized
    fun hasCapacity(): Boolean = jobs.values.count { it.isRunning } < MAX_RUNNING
}
