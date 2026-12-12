package com.cjhsy.linkzone

import android.app.Application
import coil.ImageLoader
import coil.ImageLoaderFactory
import coil.decode.GifDecoder
import coil.decode.ImageDecoderDecoder
import com.cjhsy.linkzone.core.network.MediaAuth
import com.cjhsy.linkzone.di.appModule
import com.cjhsy.linkzone.shizuku.ShizukuShell
import okhttp3.OkHttpClient
import org.koin.android.ext.koin.androidContext
import org.koin.core.context.startKoin
import kotlinx.coroutines.launch

class LinkZoneApp : Application(), ImageLoaderFactory {

    override fun onCreate() {
        super.onCreate()
        installCrashLogger()
        // 必须**最先**装：晚于 startKoin 的话，Koin 里某些单例的初始化
        // 协程若抛异常仍是闪退。
        com.cjhsy.linkzone.core.coroutine.SafeCoroutine.install()
        // 必须早于 startKoin：Koin 构造 Retrofit 时要读 baseUrl。
        // 晚一步就会用出厂地址建好客户端，用户配的地址永远不生效
        // ——表现是「填了地址但连的还是默认服务器」。
        com.cjhsy.linkzone.core.network.ServerConfig.init(this)
        startKoin {
            androidContext(this@LinkZoneApp)
            modules(appModule)
        }
        migrateLegacyPlaintextSecrets()
        // Shizuku：注册 binder / 授权状态监听，供 android_shell 选用 shell(UID 2000) 执行。
        // ShizukuProvider 在 Application 之前已接收 binder，sticky 监听会立即回放当前状态。
        ShizukuShell.init(this)
    }

    /**
     * 存量明文 API Key 迁移（后台线程，失败不影响启动）。
     *
     * 旧版本把 provider/search 的密钥明文存进 Room JSON。这次改动把它们搬到
     * EncryptedSharedPreferences，并清空 JSON 里的字段。放在启动时跑一次
     * （带版本标记，幂等），而不是依赖某个页面被打开——否则用户只要不进
     * 设置页，明文就一直留在库里。
     */
    private fun migrateLegacyPlaintextSecrets() {
        val repo = org.koin.core.context.GlobalContext.get().get<com.cjhsy.linkzone.data.repository.LlmRepository>()
        kotlinx.coroutines.CoroutineScope(kotlinx.coroutines.Dispatchers.IO).launch {
            runCatching { repo.migrateLegacyPlaintextSecretsIfNeeded() }
        }
    }

    /** 崩溃落盘：下次启动由 MainActivity 弹窗展示，便于无 adb 环境定位闪退 */
    /**
     * 全局协程兜底。见 [com.cjhsy.linkzone.core.coroutine.SafeCoroutineScope] 的说明：
     * viewModelScope 没有 CoroutineExceptionHandler，任何漏 try 的网络调用
     * 都会在断网时变成闪退（真实发生过的崩溃就是这么来的）。
     */
    private fun installCrashLogger() {
        val previous = Thread.getDefaultUncaughtExceptionHandler()
        Thread.setDefaultUncaughtExceptionHandler { thread, throwable ->
            runCatching {
                val text = buildString {
                    append("thread: ").append(thread.name).append('\n')
                    append("time: ").append(java.text.SimpleDateFormat("yyyy-MM-dd HH:mm:ss", java.util.Locale.US).format(java.util.Date())).append('\n')
                    append("device: ").append(android.os.Build.MODEL).append(" / Android ").append(android.os.Build.VERSION.RELEASE).append(" (API ").append(android.os.Build.VERSION.SDK_INT).append(")\n")
                    append("abi: ").append(android.os.Build.SUPPORTED_ABIS.joinToString()).append('\n')
                    append('\n')
                    append(android.util.Log.getStackTraceString(throwable))
                }
                java.io.File(filesDir, "last_crash.txt").writeText(text)
            }
            previous?.uncaughtException(thread, throwable)
        }
    }

    /**
     * Coil 全局 ImageLoader：注册 GIF/动图 WebP 解码（API 28+ 走 ImageDecoder，以下走 GifDecoder）。
     * 经 OkHttp 拦截器为本机服务器的媒体请求（/public/uploads/ 等已需登录鉴权）附带 Bearer token；
     * 外部 URL 由 MediaAuth 自动跳过，不向第三方泄漏凭证。
     */
    override fun newImageLoader(): ImageLoader =
        ImageLoader.Builder(this)
            .okHttpClient(
                OkHttpClient.Builder()
                    .addInterceptor { chain ->
                        val req = chain.request()
                        val headers = MediaAuth.headersFor(req.url.toString())
                        if (headers.isEmpty()) {
                            chain.proceed(req)
                        } else {
                            chain.proceed(req.newBuilder().apply {
                                headers.forEach { (k, v) -> header(k, v) }
                            }.build())
                        }
                    }
                    .build()
            )
            .components {
                if (android.os.Build.VERSION.SDK_INT >= 28) {
                    add(ImageDecoderDecoder.Factory())
                } else {
                    add(GifDecoder.Factory())
                }
            }
            .build()
}
