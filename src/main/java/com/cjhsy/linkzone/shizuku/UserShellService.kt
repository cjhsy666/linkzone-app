package com.cjhsy.linkzone.shizuku

import android.content.Context
import android.os.Binder
import android.os.Bundle
import android.os.Process
import java.io.ByteArrayOutputStream
import java.io.File
import java.util.concurrent.TimeUnit

/**
 * Shizuku 实例化的 UserService：跑在 **shell(UID 2000)** 进程里，执行一条 sh 命令。
 *
 * 不是普通 Android Service：Shizuku 服务端用本 App 的 classloader 直接 new 出来，
 * 所以**不要**在 Manifest 里声明 `<service>`，也不要在里面调 registerReceiver /
 * ContentResolver 等「只有合法应用进程才支持」的 API（见 Shizuku.UserServiceArgs 文档）。
 *
 * 构造必须接收 Context（Shizuku 的约定）。
 */
class UserShellService(context: Context) : IUserShell.Stub() {

    private val appUid = context.applicationInfo.uid

    override fun execute(command: String?, timeoutMs: Long, dir: String?): Bundle {
        // Binder 只应发给本 App；防御性校验调用方身份，避免其它拿到 binder 的进程滥用。
        val caller = Binder.getCallingUid()
        if (caller != appUid && caller != Process.myUid()) {
            throw SecurityException("unexpected caller uid $caller")
        }
        val cmd = command?.trim().orEmpty()
        if (cmd.isEmpty()) return result(-1, "", "command is required", timedOut = false)

        val cwd = resolveDir(dir)
        val process = try {
            ProcessBuilder("/system/bin/sh", "-c", cmd)
                .directory(cwd)
                .redirectErrorStream(false)
                .start()
        } catch (e: Throwable) {
            return result(-1, "", "exec failed: ${e.message ?: e.javaClass.simpleName}", timedOut = false)
        }

        val outBuf = ByteArrayOutputStream()
        val errBuf = ByteArrayOutputStream()
        val outThread = daemonReader(process.inputStream, outBuf)
        val errThread = daemonReader(process.errorStream, errBuf)

        val finished = try {
            process.waitFor(timeoutMs.coerceAtLeast(1), TimeUnit.MILLISECONDS)
        } catch (_: InterruptedException) {
            Thread.currentThread().interrupt()
            false
        }
        val timedOut = !finished
        if (timedOut) {
            runCatching { process.destroyForcibly() }
        }
        // 进程结束/被杀后管道 EOF，读线程会自然收尾；给一点时间把缓冲数据收完。
        runCatching { outThread.join(2000); errThread.join(2000) }

        val exit = if (finished) runCatching { process.exitValue() }.getOrDefault(-1) else -1
        return result(
            exitCode = exit,
            stdout = outBuf.toString(Charsets.UTF_8),
            stderr = errBuf.toString(Charsets.UTF_8),
            timedOut = timedOut,
        )
    }

    /** 选一个 shell 进程可进入的工作目录：优先调用方指定，其次 /data/local/tmp，最后根目录。 */
    private fun resolveDir(dir: String?): File {
        val wanted = dir?.takeIf { it.isNotBlank() }?.let { File(it) }
        if (wanted != null && runCatching { wanted.isDirectory }.getOrDefault(false)) return wanted
        for (candidate in arrayOf("/data/local/tmp", "/sdcard", "/")) {
            val f = File(candidate)
            if (runCatching { f.isDirectory }.getOrDefault(false)) return f
        }
        return File("/")
    }

    private fun daemonReader(stream: java.io.InputStream, sink: ByteArrayOutputStream): Thread =
        Thread({
            val buf = ByteArray(8 * 1024)
            try {
                while (true) {
                    val n = stream.read(buf)
                    if (n <= 0) break
                    val room = MAX_CAPTURE - sink.size()
                    if (room > 0) sink.write(buf, 0, n.coerceAtMost(room))
                    // 超过上限后继续读但丢弃：否则管道写满会把命令阻塞住。
                }
            } catch (_: Throwable) {
                // 进程被杀时读取抛异常是预期的，忽略即可。
            }
        }, "usershell-reader").apply { isDaemon = true; start() }

    private fun result(exitCode: Int, stdout: String, stderr: String, timedOut: Boolean): Bundle =
        Bundle().apply {
            putInt(ShizukuShell.Keys.EXIT_CODE, exitCode)
            putString(ShizukuShell.Keys.STDOUT, stdout)
            putString(ShizukuShell.Keys.STDERR, stderr)
            putBoolean(ShizukuShell.Keys.TIMED_OUT, timedOut)
            putInt(ShizukuShell.Keys.UID, Process.myUid())
        }

    private companion object {
        /** 单流最多保留 1 MiB，避免某条命令刷屏把远端进程内存撑爆。 */
        const val MAX_CAPTURE = 1024 * 1024
    }
}
