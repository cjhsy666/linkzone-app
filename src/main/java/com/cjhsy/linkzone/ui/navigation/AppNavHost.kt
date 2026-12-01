package com.cjhsy.linkzone.ui.navigation

import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.navigation.NavHostController
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.rememberNavController
import com.cjhsy.linkzone.core.storage.SecureStore
import com.cjhsy.linkzone.ui.auth.LoginScreen
import com.cjhsy.linkzone.ui.auth.ForgotPasswordScreen
import com.cjhsy.linkzone.ui.llm.AiHubScreen
import com.cjhsy.linkzone.ui.llm.LlmAgentScreen
import com.cjhsy.linkzone.ui.llm.LlmExtensionScreen
import com.cjhsy.linkzone.ui.llm.LlmLocalToolsScreen
import com.cjhsy.linkzone.ui.llm.LlmMcpScreen
import com.cjhsy.linkzone.ui.llm.LlmMemoryScreen
import com.cjhsy.linkzone.ui.llm.LlmProviderScreen
import com.cjhsy.linkzone.ui.llm.LlmSearchScreen
import com.cjhsy.linkzone.ui.main.MainScreen
import com.cjhsy.linkzone.ui.notification.NotificationScreen
import com.cjhsy.linkzone.ui.profile.ProfileEditScreen
import com.cjhsy.linkzone.ui.profile.ProfileScreen
import com.cjhsy.linkzone.ui.remote.RemoteServersScreen
import com.cjhsy.linkzone.ui.settings.AppSettingsScreen
import com.cjhsy.linkzone.ui.settings.SettingsScreen
import com.cjhsy.linkzone.ui.signin.SignInScreen
import com.cjhsy.linkzone.ui.wallet.WalletScreen
import com.cjhsy.linkzone.ui.workspace.WorkspaceScreen
import org.koin.core.component.KoinComponent
import org.koin.core.component.inject

/** 路由常量 */
object Routes {
    const val LOGIN = "login"
    const val FORGOT = "forgot"
    const val MAIN = "main"
    /** 游客态主界面：无账号，只用本地智能体（与 MAIN 并列，不复用它的登录副作用） */
    const val GUEST_MAIN = "guest_main"
    const val PROFILE = "profile"
    const val PROFILE_EDIT = "profile_edit"
    const val WALLET = "wallet"
    const val SIGNIN = "signin"
    const val NOTIFICATION = "notification"
    const val SETTINGS = "settings"
    /** 设置中心：抽屉 ⚙ 的落点（分组入口 + 关于） */
    const val APP_SETTINGS = "app_settings"
    const val LLM_HUB = "llm_hub"
    const val LLM_PROVIDERS = "llm_providers"
    const val LLM_AGENTS = "llm_agents"
    const val LLM_EXTENSIONS = "llm_extensions"
    const val LLM_MCP = "llm_mcp"
    const val LLM_SEARCH = "llm_search"
    const val LLM_MEMORY = "llm_memory"
    const val LLM_WORKSPACE = "llm_workspace"
    const val LLM_LOCAL_TOOLS = "llm_local_tools"
    /** 远程 harness 服务器（别人的服务器 + 那台的 admin token） */
    const val REMOTE_SERVERS = "remote_servers"
    const val STATS = "stats"
}

/** 导航转场时长（毫秒） */
private const val NAV_ANIM_MS = 260

/**
 * 游客模式的入口。
 *
 * 设计取舍：**不改 [Routes.MAIN] 的语义**，而是新增一条与它并列的路由。
 * 理由是 MAIN 上挂着 MainViewModel 的「登录用户」行为（建 WS、拉 profile、
 * 监听 sessionExpired），游客走那条路必然 401 并被踢回登录页。
 * 两条路由各自组装自己的 ViewModel 依赖，比在一个 ViewModel 里塞两种模式清楚。
 *
 * 登录成功后从 GUEST_MAIN 出发时，popUpTo(0) 清空返回栈再进 MAIN，
 * 避免用户按返回键回到游客态。
 */

/**
 * 通过 KoinComponent 获取依赖，避免依赖 Koin Compose 扩展（版本差异较大）。
 * inject() 来自 koin-core，API 稳定。
 */
private object NavDeps : KoinComponent {
    val secureStore: SecureStore by inject()
}

/**
 * 导航宿主 + 路由守卫。
 *
 * 启动时检查本地是否存有 refresh_token：
 * - 有 → 直接进入主界面（底部导航）
 * - 无 → 进入登录页
 *
 * 登录成功 / 会话失效时切换目的地并清空返回栈，避免返回到上一状态。
 */
@Composable
fun AppNavHost(
    navController: NavHostController = rememberNavController()
) {
    val startDestination = remember {
        // 有 refresh_token → 登录态主界面；否则进游客主界面（本地智能体可用）。
        // 登录页不再是启动目的地：它降级为「从设置/侧栏主动进入」的功能页。
        if (NavDeps.secureStore.isLoggedIn()) Routes.MAIN else Routes.GUEST_MAIN
    }

    // 全局页面转场：新页面自右轻推淡入；返回时逆放。时长 260ms。
    // 沉浸式：不加全局安全区 padding（否则等于没沉浸），由各页面自行处理避让——
    // 聊天页顶栏背景延伸到状态栏（QQ 效果），其余页面根布局 safeDrawingPadding。
    NavHost(
        navController = navController,
        startDestination = startDestination,
        enterTransition = {
            slideInHorizontally(tween(NAV_ANIM_MS)) { it / 6 } + fadeIn(tween(NAV_ANIM_MS))
        },
        exitTransition = {
            slideOutHorizontally(tween(NAV_ANIM_MS)) { -it / 8 } + fadeOut(tween(NAV_ANIM_MS))
        },
        popEnterTransition = {
            slideInHorizontally(tween(NAV_ANIM_MS)) { -it / 8 } + fadeIn(tween(NAV_ANIM_MS))
        },
        popExitTransition = {
            slideOutHorizontally(tween(NAV_ANIM_MS)) { it / 6 } + fadeOut(tween(NAV_ANIM_MS))
        }
    ) {
        composable(Routes.LOGIN) {
            LoginScreen(
                onLoginSuccess = {
                    // 登录成功：清空返回栈进 MAIN，避免返回到游客态
                    navController.navigate(Routes.MAIN) {
                        popUpTo(0) { inclusive = true }
                        launchSingleTop = true
                    }
                },
                onForgotPassword = { navController.navigate(Routes.FORGOT) }
            )
        }

        composable(Routes.FORGOT) {
            ForgotPasswordScreen(
                onBack = { navController.popBackStack() },
                onDone = {
                    navController.navigate(Routes.LOGIN) {
                        popUpTo(Routes.LOGIN) { inclusive = true }
                        launchSingleTop = true
                    }
                }
            )
        }

        composable(Routes.MAIN) {
            MainScreen(
                onNavigate = { route -> navController.navigate(route) },
                onLoggedOut = {
                    // 登出/会话失效 → 回到游客态而不是登录墙：
                    // 本地智能体仍然可用，用户不必为了继续用本机功能而重新登录。
                    navController.navigate(Routes.GUEST_MAIN) {
                        popUpTo(0) { inclusive = true }
                        launchSingleTop = true
                    }
                }
            )
        }

        // 游客主界面：与 MAIN 同一套界面，但 ViewModel 不碰云端。
        // 登录从抽屉/设置进入 LOGIN，成功后清栈进 MAIN。
        composable(Routes.GUEST_MAIN) {
            MainScreen(
                onNavigate = { route -> navController.navigate(route) },
                onLoggedOut = { /* 游客态无会话可失效，no-op */ },
                onLoginClick = {
                    navController.navigate(Routes.LOGIN) { launchSingleTop = true }
                }
            )
        }

        composable(Routes.PROFILE) {
            ProfileScreen(
                onLoggedOut = {
                    navController.navigate(Routes.LOGIN) {
                        popUpTo(0) { inclusive = true }
                        launchSingleTop = true
                    }
                },
                onNavigate = { route -> navController.navigate(route) },
                onBack = { navController.popBackStack() }
            )
        }

        composable(Routes.PROFILE_EDIT) {
            ProfileEditScreen(
                onBack = { navController.popBackStack() },
                onSaved = { navController.popBackStack() }
            )
        }

        composable(Routes.WALLET) {
            WalletScreen(onBack = { navController.popBackStack() })
        }

        composable(Routes.SIGNIN) {
            SignInScreen(onBack = { navController.popBackStack() })
        }

        composable(Routes.NOTIFICATION) {
            NotificationScreen(onBack = { navController.popBackStack() })
        }

        composable(Routes.APP_SETTINGS) {
            AppSettingsScreen(
                onBack = { navController.popBackStack() },
                onLocalSettings = { navController.navigate(Routes.SETTINGS) },
                onAiHub = { navController.navigate(Routes.LLM_HUB) },
                onProfile = { navController.navigate(Routes.PROFILE) },
                onRemoteServers = { navController.navigate(Routes.REMOTE_SERVERS) },
                onStats = { navController.navigate(Routes.STATS) },
            )
        }

        composable(Routes.SETTINGS) {
            SettingsScreen(
                onBack = { navController.popBackStack() },
                onChangePassword = { navController.navigate(Routes.PROFILE_EDIT) },
                onAiHub = { navController.navigate(Routes.LLM_HUB) },
                onStats = { navController.navigate(Routes.STATS) },
                onLoggedOut = {
                    navController.navigate(Routes.LOGIN) {
                        popUpTo(0) { inclusive = true }
                        launchSingleTop = true
                    }
                }
            )
        }

        composable(Routes.LLM_HUB) {
            AiHubScreen(
                onBack = { navController.popBackStack() },
                onNavigate = { route -> navController.navigate(route) }
            )
        }

        composable(Routes.LLM_PROVIDERS) {
            LlmProviderScreen(onBack = { navController.popBackStack() })
        }

        composable(Routes.LLM_AGENTS) {
            LlmAgentScreen(
                onBack = { navController.popBackStack() },
                onNavigate = { route -> navController.navigate(route) }
            )
        }

        composable(Routes.LLM_EXTENSIONS) {
            LlmExtensionScreen(onBack = { navController.popBackStack() })
        }

        composable(Routes.LLM_MCP) {
            LlmMcpScreen(onBack = { navController.popBackStack() })
        }

        composable(Routes.LLM_SEARCH) {
            LlmSearchScreen(onBack = { navController.popBackStack() })
        }

        composable(Routes.LLM_MEMORY) {
            LlmMemoryScreen(onBack = { navController.popBackStack() })
        }

        composable(Routes.LLM_WORKSPACE) {
            WorkspaceScreen(onBack = { navController.popBackStack() })
        }

        composable(Routes.REMOTE_SERVERS) {
            RemoteServersScreen(onBack = { navController.popBackStack() })
        }

        composable(Routes.LLM_LOCAL_TOOLS) {
            LlmLocalToolsScreen(onBack = { navController.popBackStack() })
        }

        composable(Routes.STATS) {
            com.cjhsy.linkzone.ui.stats.StatsScreen(onBack = { navController.popBackStack() })
        }
    }
}
