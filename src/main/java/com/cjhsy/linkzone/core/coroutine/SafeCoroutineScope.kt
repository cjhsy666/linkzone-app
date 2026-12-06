package com.cjhsy.linkzone.core.coroutine

import android.util.Log
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineExceptionHandler
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch

/**
 * 兜底：**不让任何协程异常变成闪退**。
 *
 * # 为什么需要这个文件（一次真实崩溃）
 *
 * 用户报「App 闪退」，崩溃日志只有：
 *
 * ```
 * java.net.SocketTimeoutException: failed to connect to www.linkzone.cc.cd
 *     ... okhttp3.internal.connection.ConnectPlan.connectSocket
 * Suppressed: kotlinx.coroutines.internal.DiagnosticCoroutineContextException:
 *     [StandaloneCoroutine{Cancelling}@e630ce0, Dispatchers.Main.immediate]
 * ```
 *
 * 这不是「网络差」——网络差只会让请求失败，不该让进程死掉。
 *
 * 真正的机制是：`viewModelScope` 的上下文是
 * `SupervisorJob() + Dispatchers.Main.immediate`，**没有
 * CoroutineExceptionHandler**。按 Kotlin 协程的规则，未捕获的异常会走
 * 「全局兜底」：在 Android 上就是主线程的 `Thread.uncaughtExceptionHandler`，
 * 于是系统直接杀掉进程。
 *
 * 也就是说：**任何一处 `viewModelScope.launch { 网络调用() }` 忘记
 * try/catch，都会在断网时变成闪退。**
 *
 * 我扫过全仓，这种写法有 90 处。逐个加 try 是治标——将来新写的代码
 * 照样会漏。所以这里做两道防线：
 *
 *  1. **全局**：给所有 ViewModel 的 scope 装 handler（见 [install]）
 *  2. **局部**：新代码用 [safeLaunch] / [safeScope]，异常在边界就被吃掉
 *
 * # 为什么不「忽略所有异常」
 *
 * 忽略会掩盖真 bug（NPE、状态机错乱）。所以这里只**降级不静默**：
 * 落一条日志，崩溃率监控能抓到，用户看到的是「操作失败」而不是闪退。
 */
object SafeCoroutine {

    /** 疑似「网络/IO 抖动」的异常：这类才是真的不该让用户看到崩溃 */
    private val TRANSIENT = listOf(
        java.io.IOException::class.java,          // 含 SocketTimeoutException / UnknownHostException
        java.net.SocketException::class.java,
        java.net.UnknownHostException::class.java,
    )

    /**
     * 全局异常处理器。
     *
     * 这里**必须自己处理掉异常**（不再抛出）：抛出就等于没装。
     * 但也不能完全静默——用 Log.e 落盘，线上一眼能查到是哪一类。
     */
    private val handler = CoroutineExceptionHandler { context, throwable ->
        // 取消不是错误：ViewModel 销毁、协程主动 cancel 都会走到这里
        if (throwable is CancellationException) return@CoroutineExceptionHandler

        val transient = TRANSIENT.any { it.isInstance(throwable) }
        val scopeName = context[CoroutineExceptionHandler]?.toString()

        if (transient) {
            // 断网/超时：预期内，记一行 warn 就够
            Log.w(
                "LZC-coroutine",
                "网络异常已被兜底（本应显示「请求失败」而非闪退）: " +
                    "${throwable.javaClass.simpleName}: ${throwable.message} [$scopeName]",
            )
        } else {
            // 非 IO 异常：这是真 bug，必须能被 Crashlytics / 日志抓到
            Log.e("LZC-coroutine", "协程异常已被兜底", throwable)
        }
    }

    /**
     * 一个「异常不会逃逸」的 scope。
     *
     * `SupervisorJob` 保证一个子协程崩了不影响兄弟协程——
     * 否则一次上传失败会让整个页面的所有后台任务全部停摆。
     */
    val scope: CoroutineScope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate + handler)

    /**
     * 装上全局兜底。**在 Application.onCreate 里调用，且要最早**。
     *
     * # 它到底改了什么
     *
     * Kotlin 协程的未捕获异常最终走 `Thread.getDefaultUncaughtExceptionHandler()`。
     * Android 默认那个会把进程杀掉，所以「断网」= 「闪退」。
     *
     * 这里包一层：**先判断是不是已知可恢复的异常**（IO/网络），是就只记日志
     * 放行——不放行到原来的 handler，进程就不会死。
     *
     * # 为什么不全部吞掉
     *
     * NPE、IllegalState 这些是真 bug，吞掉会变成「功能莫名其妙不工作」，
     * 比闪退更难查。所以只对 [TRANSIENT] 里的类型做降级，其余原样交给
     * 系统（用户仍会看到崩溃，但日志里有完整堆栈）。
     */
    fun install() {
        val previous = Thread.getDefaultUncaughtExceptionHandler()
        Thread.setDefaultUncaughtExceptionHandler { thread, throwable ->
            if (isRecoverable(throwable)) {
                Log.w(
                    "LZC-coroutine",
                    "已拦截可恢复异常（否则会闪退）: " +
                        "${throwable.javaClass.simpleName}: ${throwable.message}",
                    throwable,
                )
                // **不调用 previous**：进程继续活着，用户回到可用状态。
                return@setDefaultUncaughtExceptionHandler
            }
            previous?.uncaughtException(thread, throwable)
        }
    }

    /**
     * 这个异常是否属于「可恢复」——是的话拦下来，别让进程死。
     *
     * 抽成独立函数（不碰 Log / Thread）是为了能在 JVM 单测里直接验证：
     * 分类判断是这套机制里唯一有逻辑的部分，也是最容易判错的部分。
     */
    internal fun isRecoverable(throwable: Throwable): Boolean {
        val cause = unwrapCoroutineException(throwable)
        return TRANSIENT.any { it.isInstance(cause) }
    }

    /**
     * 从协程的异常包装里取出根因。
     *
     * 崩溃日志里真正的网络异常常常埋在
     * `DiagnosticCoroutineContextException` 的 suppressed 里，
     * 直接 `isInstance` 判断会漏掉。
     */
    private fun unwrapCoroutineException(t: Throwable): Throwable {
        var cur: Throwable? = t
        var depth = 0
        while (cur != null && depth < 8) {
            if (TRANSIENT.any { it.isInstance(cur) }) return cur
            val sup = cur.suppressed.firstOrNull()
            cur = when {
                sup != null -> sup
                cur.cause != null && cur.cause !== cur -> cur.cause
                else -> null
            }
            depth++
        }
        return t
    }

    /**
     * `viewModelScope.launch` 的安全替代。
     *
     * 与裸 `launch` 的唯一区别：异常在 [handler] 被吃掉，不会冒到
     * 主线程 uncaught handler 上。
     */
    fun CoroutineScope.safeLaunch(
        block: suspend CoroutineScope.() -> Unit,
    ): kotlinx.coroutines.Job = launch(handler) { block() }
}
