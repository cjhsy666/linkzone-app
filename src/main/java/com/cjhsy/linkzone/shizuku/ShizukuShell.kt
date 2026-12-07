package com.cjhsy.linkzone.shizuku

import android.content.ComponentName
import android.content.Context
import android.content.ServiceConnection
import android.content.pm.PackageManager
import android.os.Bundle
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import rikka.shizuku.Shizuku
import rikka.sui.Sui
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit

/**
 * Shizuku 接入门面：状态查询、授权、绑定 UserService、以 shell(UID 2000) 执行命令。
 *
 * 设计要点（对齐 dshgo 参考实现 + Shizuku 13.1.5 实际 API）：
 * - `ShizukuProvider`（Manifest 声明）在 Application 之前接收 binder 并初始化 Sui，
 *   这里只注册 listener（sticky 会立即回放已收到的 binder）。
 * - `bindUserService` / `unbindUserService` 必须投递到主线程（回调走 main looper），
 *   调用方在 IO 线程用 CountDownLatch 等结果，不能阻塞主线程。
 * - 命令执行失败/代理死亡时失效缓存，下次自动重绑；都拿不到则返回 null，
 *   由 [buildAndroidShellTool] 回退到 app uid，保证工具始终可用。
 */
object ShizukuShell {

    private const val PACKAGE = "moe.shizuku.privileged.api"
    private const val PERMISSION_REQUEST_CODE = 4621
    private const val SERVICE_TAG = "linkzone.usershell"
    private const val SERVICE_VERSION = 1
    private const val PROCESS_SUFFIX = "usershell"
    private const val BIND_TIMEOUT_SECONDS = 15L

    private val main = Handler(Looper.getMainLooper())
    private val lock = Any()

    @Volatile private var appContext: Context? = null
    @Volatile private var listenersReady = false
    @Volatile private var proxy: IUserShell? = null
    private var connection: ServiceConnection? = null
    private var args: Shizuku.UserServiceArgs? = null

    private val _state = MutableStateFlow(ShizukuStatus())
    val state: StateFlow<ShizukuStatus> = _state.asStateFlow()

    /** Bundle 字段名：UserService 与本端解析共用，避免字面量漂移。 */
    object Keys {
        const val EXIT_CODE = "exit_code"
        const val STDOUT = "stdout"
        const val STDERR = "stderr"
        const val TIMED_OUT = "timed_out"
        const val UID = "uid"
    }

    /** 在 Application.onCreate 调用一次：注册 listener 并刷新状态。 */
    fun init(context: Context) {
        appContext = context.applicationContext
        if (listenersReady) { refresh(); return }
        listenersReady = true
        runCatching {
            // sticky：binder 若已在 provider 阶段收到，这里会立刻回调一次。
            Shizuku.addBinderReceivedListenerSticky { refresh() }
            Shizuku.addBinderDeadListener { invalidateProxy(); refresh() }
            Shizuku.addRequestPermissionResultListener { code, _ ->
                if (code == PERMISSION_REQUEST_CODE) refresh()
            }
        }
        refresh()
    }

    /** 重新读取当前状态并推送给 UI（切回前台等场景调用）。 */
    fun refresh() {
        val ctx = appContext ?: return
        _state.value = computeStatus(ctx)
    }

    private fun computeStatus(context: Context): ShizukuStatus {
        val sui = runCatching { Sui.isSui() }.getOrDefault(false)
        val installed = sui || runCatching {
            @Suppress("DEPRECATION")
            context.packageManager.getApplicationInfo(PACKAGE, 0)
            true
        }.getOrDefault(false)
        val running = runCatching { Shizuku.pingBinder() }.getOrDefault(false)
        val granted = running && runCatching {
            Shizuku.checkSelfPermission() == PackageManager.PERMISSION_GRANTED
        }.getOrDefault(false)
        val uid = if (granted) runCatching { Shizuku.getUid() }.getOrDefault(-1) else -1
        return ShizukuStatus(installed, running, granted, uid, sui)
    }

    /** 请求 Shizuku 授权；仅在服务已运行时有效，结果通过 [state] 反映。 */
    fun requestPermission(): Boolean {
        if (!runCatching { Shizuku.pingBinder() }.getOrDefault(false)) return false
        return runCatching {
            if (Looper.myLooper() == Looper.getMainLooper()) {
                Shizuku.requestPermission(PERMISSION_REQUEST_CODE)
            } else {
                main.post { runCatching { Shizuku.requestPermission(PERMISSION_REQUEST_CODE) } }
            }
            true
        }.getOrDefault(false)
    }

    /** 打开 Shizuku App（启动服务 / 管理授权）；未安装返回 false。 */
    fun openShizukuApp(context: Context): Boolean = runCatching {
        val intent = context.packageManager.getLaunchIntentForPackage(PACKAGE) ?: return false
        context.startActivity(intent.addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK))
        true
    }.getOrDefault(false)

    /**
     * 以 shell(UID 2000) 执行一条命令。
     * 未安装 / 未运行 / 未授权 / 绑定失败 → 返回 null，调用方回退到 app uid。
     */
    fun execute(context: Context, command: String, timeoutMs: Long, dir: String?): ShellResult? {
        if (!computeStatus(context).granted) return null
        // 失败一轮（代理死亡等）后重绑再试一次，仍失败才回退。
        repeat(2) {
            val remote = acquireProxy(context) ?: return null
            val bundle = runCatching { remote.execute(command, timeoutMs, dir) }.getOrNull()
            if (bundle != null) return ShellResult.from(bundle)
            invalidateProxy()
        }
        return null
    }

    private fun acquireProxy(context: Context): IUserShell? {
        proxy?.takeIf { it.asBinder().isBinderAlive }?.let { return it }
        synchronized(lock) {
            proxy?.takeIf { it.asBinder().isBinderAlive }?.let { return it }
            invalidateLocked()
            val binder = bind(context) ?: return null
            val p = IUserShell.Stub.asInterface(binder) ?: return null
            proxy = p
            return p
        }
    }

    /** 主线程发起 bind，当前（IO）线程等回调。 */
    private fun bind(context: Context): IBinder? {
        val a = Shizuku.UserServiceArgs(ComponentName(context, UserShellService::class.java))
            .tag(SERVICE_TAG)
            .version(SERVICE_VERSION)
            .processNameSuffix(PROCESS_SUFFIX)
            .daemon(false) // 非 daemon：App 进程死亡时服务随之退出，不留孤儿
        val latch = CountDownLatch(1)
        var out: IBinder? = null
        val conn = object : ServiceConnection {
            override fun onServiceConnected(name: ComponentName?, binder: IBinder?) {
                synchronized(lock) { out = binder }
                latch.countDown()
            }
            override fun onServiceDisconnected(name: ComponentName?) {
                invalidateProxy()
                latch.countDown()
            }
        }
        val posted = main.post {
            runCatching { Shizuku.bindUserService(a, conn) }.onFailure { latch.countDown() }
        }
        if (!posted) return null
        val got = try {
            latch.await(BIND_TIMEOUT_SECONDS, TimeUnit.SECONDS)
        } catch (_: InterruptedException) {
            Thread.currentThread().interrupt(); false
        }
        if (!got) {
            runCatching { main.post { unbindLocked() } }
            return null
        }
        synchronized(lock) {
            val b = out ?: return null
            args = a
            connection = conn
            return b
        }
    }

    private fun invalidateProxy() {
        synchronized(lock) { invalidateLocked() }
    }

    private fun invalidateLocked() {
        proxy = null
        args = null
        connection = null
    }

    private fun unbindLocked() {
        val a = args ?: return
        val c = connection ?: return
        runCatching { Shizuku.unbindUserService(a, c, true) }
    }
}

/** Shizuku 当前就绪阶段。 */
data class ShizukuStatus(
    val installed: Boolean = false,
    val running: Boolean = false,
    val granted: Boolean = false,
    val uid: Int = -1,
    val sui: Boolean = false,
) {
    enum class Phase { NOT_INSTALLED, NOT_RUNNING, NOT_GRANTED, GRANTED }
    val phase: Phase
        get() = when {
            !installed -> Phase.NOT_INSTALLED
            !running -> Phase.NOT_RUNNING
            !granted -> Phase.NOT_GRANTED
            else -> Phase.GRANTED
        }
}

/** 一次 shell 执行的结果（来自 UserService 返回的 Bundle）。 */
data class ShellResult(
    val exitCode: Int,
    val stdout: String,
    val stderr: String,
    val timedOut: Boolean,
    val uid: Int,
) {
    companion object {
        fun from(b: Bundle): ShellResult = ShellResult(
            exitCode = b.getInt(ShizukuShell.Keys.EXIT_CODE, -1),
            stdout = b.getString(ShizukuShell.Keys.STDOUT).orEmpty(),
            stderr = b.getString(ShizukuShell.Keys.STDERR).orEmpty(),
            timedOut = b.getBoolean(ShizukuShell.Keys.TIMED_OUT, false),
            uid = b.getInt(ShizukuShell.Keys.UID, -1),
        )
    }
}
