package com.cjhsy.linkzone.di

import com.cjhsy.linkzone.core.network.AuthInterceptor
import com.cjhsy.linkzone.core.network.Envelope401Interceptor
import com.cjhsy.linkzone.core.network.TokenAuthenticator
import com.cjhsy.linkzone.core.network.TokenHolder
import com.cjhsy.linkzone.core.storage.SecureStore
import com.cjhsy.linkzone.ai.provider.ProviderManager
import com.cjhsy.linkzone.data.db.AppDatabase
import com.cjhsy.linkzone.data.remote.ChatApi
import com.cjhsy.linkzone.data.remote.ChatSocketManager
import com.cjhsy.linkzone.data.remote.RefreshApi
import com.cjhsy.linkzone.data.remote.UserApi
import com.cjhsy.linkzone.data.ai.mcp.McpManager
import com.cjhsy.linkzone.data.repository.AgentRepository
import com.cjhsy.linkzone.data.repository.AssetRepository
import com.cjhsy.linkzone.data.repository.AuthRepository
import com.cjhsy.linkzone.data.repository.ChatRepository
import com.cjhsy.linkzone.data.repository.EngageRepository
import com.cjhsy.linkzone.data.repository.FavoriteRepository
import com.cjhsy.linkzone.data.repository.LlmRepository
import com.cjhsy.linkzone.data.repository.LocalChatStore
import com.cjhsy.linkzone.data.repository.UserRepository
import com.cjhsy.linkzone.ui.auth.ForgotPasswordViewModel
import com.cjhsy.linkzone.ui.auth.LoginViewModel
import com.cjhsy.linkzone.ui.chat.ChatViewModel
import com.cjhsy.linkzone.ui.main.MainViewModel
import com.cjhsy.linkzone.ui.llm.LlmAgentViewModel
import com.cjhsy.linkzone.ui.llm.LlmExtensionViewModel
import com.cjhsy.linkzone.ui.llm.LlmMcpViewModel
import com.cjhsy.linkzone.ui.llm.LlmMemoryViewModel
import com.cjhsy.linkzone.ui.llm.LlmProviderViewModel
import com.cjhsy.linkzone.ui.llm.LlmSearchViewModel
import com.cjhsy.linkzone.ui.notification.NotificationViewModel
import com.cjhsy.linkzone.ui.profile.ProfileEditViewModel
import com.cjhsy.linkzone.ui.profile.ProfileViewModel
import com.cjhsy.linkzone.ui.settings.SettingsViewModel
import com.cjhsy.linkzone.ui.signin.SignInViewModel
import com.cjhsy.linkzone.ui.wallet.WalletViewModel
import androidx.room.Room
import kotlinx.serialization.json.Json
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.logging.HttpLoggingInterceptor
import org.koin.android.ext.koin.androidContext
import org.koin.core.module.dsl.viewModel
import org.koin.core.qualifier.named
import org.koin.dsl.module
import retrofit2.Retrofit
import retrofit2.converter.kotlinx.serialization.asConverterFactory
import java.util.concurrent.TimeUnit

/**
 * 后端 Base URL 的**兼容入口**。
 *
 * # 为什么还留着这个名字
 *
 * 它原先是一个真正的编译期常量，被 9 个文件、21 处引用。改成运行时可配
 * 之后，那些引用点（头像 URL 拼接、媒体鉴权、SSE 地址）仍然需要「当前地址」。
 *
 * 这里保留同名属性，但值改为读 [ServerConfig] —— 于是所有既有调用点
 * 一行不改就自动跟着用户配置走。若删掉它再逐个改成 `ServerConfig.baseUrl`，
 * 21 处里漏一处就是「头像加载不出来」这种难定位的问题（那处会用出厂地址
 * 去取一个只存在于用户自己服务器上的资源）。
 *
 * # 代价
 *
 * 它不再是编译期常量，不能用在 `when` 分支或注解里。实测现有 21 处都是
 * 运行时读取（URL 拼接、请求构造），没有一处是编译期用途。
 */
val BASE_URL: String get() = com.cjhsy.linkzone.core.network.ServerConfig.baseUrl

private const val REFRESH_QUALIFIER = "refresh_api"

/**
 * 连接超时（秒）。
 *
 * # 为什么从 15 降到 8
 *
 * 用户报「闪退」时附的崩溃日志里是 `after 15000ms`——那正是这个值。15 秒对
 * 移动网络太长了：链路不通时用户盯着转圈十五秒，观感就是「App 卡死了」，
 * 然后（在修掉协程兜底之前）直接变成闪退。
 *
 * 8 秒能覆盖绝大多数正常的首包建连（实测公网连本项目约 1~4ms，
 * 就算绕一圈运营商也很少超过 3 秒）。真连不上时，早失败比晚失败好：
 * 用户能立刻看到「网络连接失败」并切网络/换服务器。
 *
 * 长耗时场景（LLM 流式、SSE）不受影响：它们的 readTimeout 是 0，瓶颈不在建连。
 */
private const val CONNECT_TIMEOUT_SECONDS = 8L

private fun OkHttpClient.Builder.defaultTimeouts(): OkHttpClient.Builder = apply {
    connectTimeout(CONNECT_TIMEOUT_SECONDS, TimeUnit.SECONDS)
    readTimeout(30, TimeUnit.SECONDS)
    writeTimeout(30, TimeUnit.SECONDS)
    retryOnConnectionFailure(true)
}

val appModule = module {

    // ---------- 基础组件 ----------
    single { SecureStore(androidContext()) }
    // 密钥存储：与 SecureStore 分开——登出不该清掉用户自己的 API Key
    single { com.cjhsy.linkzone.core.storage.SecretStore(androidContext()) }
    single { TokenHolder() }

    single {
        Json {
            ignoreUnknownKeys = true
            coerceInputValues = true
            isLenient = true
            explicitNulls = false
            // 必须开启：否则值等于默认值的字段会被跳过不序列化。
            // 例如 CreateConvRequest.type="private"（默认值）会被省略，
            // 后端收不到 type 字段报 "missing id/type/target_id"
            encodeDefaults = true
        }
    }

    // ---------- 刷新 Token 专用 Retrofit ----------
    // 关键：不挂 AuthInterceptor、不挂 TokenAuthenticator，
    // 刷新请求本身永远不会再次触发 401 刷新，从根源上杜绝死循环。
    single<RefreshApi>(named(REFRESH_QUALIFIER)) {
        Retrofit.Builder()
            .baseUrl(BASE_URL)
            .client(OkHttpClient.Builder().defaultTimeouts().build())
            .addConverterFactory(get<Json>().asConverterFactory("application/json".toMediaType()))
            .build()
            .create(RefreshApi::class.java)
    }

    // ---------- 鉴权链 ----------
    single { AuthInterceptor(get()) }

    single {
        TokenAuthenticator(
            secureStore = get(),
            tokenHolder = get(),
            refreshApiProvider = { get<RefreshApi>(named(REFRESH_QUALIFIER)) }
        )
    }

    single {
        OkHttpClient.Builder()
            .addInterceptor(get<AuthInterceptor>())
            .authenticator(get<TokenAuthenticator>())
            // 包络式 401 → 真实 HTTP 401，使 TokenAuthenticator 对业务码 401 同样生效
            .addNetworkInterceptor(Envelope401Interceptor())
            .addInterceptor(
                HttpLoggingInterceptor().apply {
                    level = HttpLoggingInterceptor.Level.BASIC
                }
            )
            .defaultTimeouts()
            .build()
    }

    // ---------- 业务 Retrofit ----------
    single {
        Retrofit.Builder()
            .baseUrl(BASE_URL)
            .client(get())
            .addConverterFactory(get<Json>().asConverterFactory("application/json".toMediaType()))
            .build()
    }

    single<UserApi> { get<Retrofit>().create(UserApi::class.java) }
    single<ChatApi> { get<Retrofit>().create(ChatApi::class.java) }
    single<com.cjhsy.linkzone.data.remote.HarnessApi> {
        get<Retrofit>().create(com.cjhsy.linkzone.data.remote.HarnessApi::class.java)
    }

    // ---------- 聊天 WebSocket ----------
    // 专用客户端：WS 认证走 URL token，不需要 AuthInterceptor/Authenticator；
    // pingInterval 发送协议层 ping（服务端 gorilla 自动回 pong），
    // 穿透运营商 NAT（移动网络常静默回收空闲连接）；读写不设超时由心跳与重连负责。
    // 注意：不能挂 HttpLoggingInterceptor——WS URL 携带 ?token=，BASIC 级别会
    // 把 access_token 写进 logcat。
    single(named("ws_client")) {
        OkHttpClient.Builder()
            .connectTimeout(CONNECT_TIMEOUT_SECONDS, TimeUnit.SECONDS)
            .readTimeout(0, TimeUnit.SECONDS)
            .writeTimeout(15, TimeUnit.SECONDS)
            .pingInterval(20, TimeUnit.SECONDS)
            .build()
    }
    single {
        ChatSocketManager(
            okHttpClient = get(named("ws_client")),
            tokenHolder = get(),
            json = get(),
            secureStore = get(),
            // WS 自恢复路径复用独立刷新接口（无 AuthInterceptor/Authenticator）
            refreshApiProvider = { get<RefreshApi>(named(REFRESH_QUALIFIER)) }
        )
    }

    // ---------- 本地 LLM（RikkaHub 移植） ----------
    // LLM 专用客户端：流式响应 readTimeout 必须为 0（token 间隔可能远超 30s）。
    // 禁止挂 HttpLoggingInterceptor——BASIC 级别会把请求行/头里的 apiKey 泄露进 logcat。
    single(named("llm_client")) {
        OkHttpClient.Builder()
            .connectTimeout(CONNECT_TIMEOUT_SECONDS, TimeUnit.SECONDS)
            .readTimeout(0, TimeUnit.SECONDS)
            .writeTimeout(30, TimeUnit.SECONDS)
            .build()
    }

    single { ProviderManager(client = get(named("llm_client")), context = androidContext()) }

    // ---------- 服务端智能体（harness SSE） ----------
    // 用独立客户端：SSE 是长连接，readTimeout 必须为 0，
    // 且不能挂 AuthInterceptor（它只加 Bearer，这里自己做，避免 401 重试链互相干扰）。
    single(named("harness_client")) {
        OkHttpClient.Builder()
            .connectTimeout(CONNECT_TIMEOUT_SECONDS, TimeUnit.SECONDS)
            .readTimeout(0, TimeUnit.SECONDS)
            .writeTimeout(30, TimeUnit.SECONDS)
            .build()
    }
    single { com.cjhsy.linkzone.data.remote.HarnessStreamClient(
            client = get(named("harness_client")),
            tokenHolder = get(),
            json = get(),
        ) }

    // ---------- 远程 harness（别人的服务器，管理端 API） ----------
    //
    // 配置进 SharedPreferences、token 进 SecretStore —— 与 dsh-go 的
    // SshHostConfig（配置）/ SshSecrets（私钥）是同一个划分。
    single {
        com.cjhsy.linkzone.core.host.RemoteServerStore(
            prefs = object : com.cjhsy.linkzone.core.host.RemoteServerStore.PrefsLike {
                private val p = androidContext()
                    .getSharedPreferences("remote_servers", android.content.Context.MODE_PRIVATE)
                override fun getString(key: String): String? = p.getString(key, null)
                override fun putString(key: String, value: String?) {
                    p.edit().apply { if (value == null) remove(key) else putString(key, value) }.apply()
                }
            },
            secretStore = get(),
            json = get(),
        )
    }
    single {
        val store = get<com.cjhsy.linkzone.core.host.RemoteServerStore>()
        com.cjhsy.linkzone.data.remote.RemoteHarnessClient(
            client = get(named("harness_client")),
            json = get(),
        ).also { c ->
            // token 每次请求现读：用户可能在设置页改了它，而客户端是单例
            c.tokenProvider = { serverId -> store.getToken(serverId) }
        }
    }

    // AI 代码工作区（filesDir/workspaces）
    single { com.cjhsy.linkzone.workspace.WorkspaceManager(androidContext()) }

    // 统一工作区视图：本地目录 + SSH 远端合并为同一份列表
    single { com.cjhsy.linkzone.workspace.UnifiedWorkspaceRepository(get(), get()) }

    single {
        // 在 Room 打开前先看一眼会不会触发销毁式迁移；会的话先备份一份。
        // 游客模式（不登录）的本机会话是唯一副本，这一步是它们的最后防线。
        com.cjhsy.linkzone.data.db.DbSafety.backupIfNeeded(
            androidContext(),
            AppDatabase.DB_NAME
        )
        Room.databaseBuilder(androidContext(), AppDatabase::class.java, AppDatabase.DB_NAME)
            .addMigrations(
                AppDatabase.MIGRATION_1_2,
                AppDatabase.MIGRATION_2_3,
                AppDatabase.MIGRATION_3_4,
                AppDatabase.MIGRATION_4_5,
                AppDatabase.MIGRATION_5_6,
                AppDatabase.MIGRATION_6_7,
                AppDatabase.MIGRATION_7_8,
                AppDatabase.MIGRATION_8_9,
                AppDatabase.MIGRATION_9_10,
                AppDatabase.MIGRATION_10_11,
                AppDatabase.MIGRATION_11_12
            )
            .fallbackToDestructiveMigration()
            .build()
    }

    // 依赖倒置：HarnessApi / HarnessStreamClient / LocalChatStore
    single { com.cjhsy.linkzone.data.repository.HarnessChatStore(get(), get(), get(), get(), get()) }

    // 单机模式的免密换票。与 AuthRepository 并列：两者拿到的票完全相同，
    // 只是前置条件不同（无需账号 vs 需账号）。
    single {
        com.cjhsy.linkzone.data.repository.LocalSessionRepository(
            userApi = get(), secureStore = get(), tokenHolder = get(), socketManager = get()
        )
    }

    single { LlmRepository(androidContext(), get(), get()) }

    // LLM 功能域偏好（WebDAV/翻译/历史保留工具调用等开关）
    single { com.cjhsy.linkzone.core.storage.LlmPrefs(androidContext(), get()) }

    // 本地智能体会话存储（RikkaHub 式，完全脱离服务器）
    single { LocalChatStore(get(), get()) }

    // 云端会话本地缓存（QQ 式本地为主：先显缓存秒开，网络结果幂等 upsert）
    single { com.cjhsy.linkzone.data.repository.CloudChatStore(get(), get()) }

    // MCP：管理器内部自建 OkHttpClient（长超时）/状态存储/OAuth 协调器/会话注册表
    single { McpManager(get()) }

    // Token 用量统计（filesDir/usage_stats.json，本地会话生成完成后由 ChatViewModel 记录）
    single { com.cjhsy.linkzone.data.stats.UsageStatsStore(androidContext(), get()) }

    // ---------- 仓库 ----------
    single { AuthRepository(get(), get(), get(), get()) }
    single { UserRepository(get(), get(), get()) }
    single { AssetRepository(get(), get()) }
    single { EngageRepository(get(), get()) }
    single { AgentRepository(get(), get()) }
    single { ChatRepository(get(), get()) }
    single { FavoriteRepository(get()) }

    // ---------- ViewModel ----------
    viewModel { LoginViewModel(get()) }
    viewModel { ForgotPasswordViewModel(get()) }
    viewModel { ProfileViewModel(get(), get(), get()) }
    viewModel { ProfileEditViewModel(get()) }
    viewModel { WalletViewModel(get()) }
    viewModel { SignInViewModel(get()) }
    viewModel { NotificationViewModel(get()) }
    viewModel { MainViewModel(get(), get(), get(), get(), get(), get(), get()) }
    viewModel { ChatViewModel(get(), get(), get(), get(), get(), get(), get(), get(), get(), get(), get(), get(), get(), androidContext()) }
    viewModel { LlmProviderViewModel(get(), get()) }
    viewModel { LlmAgentViewModel(get(), get()) }
    viewModel { LlmExtensionViewModel(androidContext(), get()) }
    viewModel { LlmMcpViewModel(get(), get()) }

    // 远程 harness 服务器管理（配置 + 连通性探测）
    viewModel {
        com.cjhsy.linkzone.ui.remote.RemoteServersViewModel(
            get(), get()
        )
    }
    viewModel { LlmSearchViewModel(get()) }
    viewModel { LlmMemoryViewModel(get()) }
    viewModel { com.cjhsy.linkzone.ui.stats.StatsViewModel(get()) }
    viewModel { com.cjhsy.linkzone.ui.workspace.WorkspaceViewModel(androidContext(), get()) }
    viewModel { SettingsViewModel(get(), get(), get()) }
}
