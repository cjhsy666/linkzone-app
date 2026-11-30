package com.cjhsy.linkzone.ui.main

import android.widget.Toast
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.DrawerValue
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalDrawerSheet
import androidx.compose.material3.ModalNavigationDrawer
import androidx.compose.material3.Surface
import androidx.compose.material3.rememberDrawerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.cjhsy.linkzone.ui.chat.ChatScreen
import com.cjhsy.linkzone.ui.chat.ChatViewModel
import com.cjhsy.linkzone.ui.chat.EnginePickerSheet
import com.cjhsy.linkzone.ui.drawer.AppDrawer
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import org.koin.androidx.compose.koinViewModel

/** 抽屉/引擎选择器所需的会话摘要（与聊天高频状态隔离） */
private data class DrawerChatData(
    val currentConvId: String = "",
    /** 当前会话的 bot_id：HostRef 靠它补齐本地会话的 agentId */
    val currentBotId: String = "",
    /** 当前本地会话绑定的智能体 id（引擎选择器高亮用；云端会话为 null） */
    val currentAgentId: String? = null,
    /** 当前本地会话绑定的智能体名称（抽屉「运行位置」栏显示用） */
    val currentAgentName: String = "",
    val connected: Boolean = false
)

/**
 * 主界面（豆包式）：首页即聊天，无底部 Tab；
 * 智能体 / 我的等全部入口收纳在左侧抽屉与抽屉跳转的子页面中。
 *
 * @param onNavigate 跳转子页面路由
 * @param onLoggedOut 会话失效/登出时回到登录页
 */
@Composable
fun MainScreen(
    onNavigate: (String) -> Unit,
    onLoggedOut: () -> Unit,
    /** 游客态时底部资料卡显示「登录」而不是「我的」 */
    onLoginClick: (() -> Unit)? = null,
    viewModel: MainViewModel = koinViewModel()
) {
    val drawerState = rememberDrawerState(DrawerValue.Closed)
    val scope = rememberCoroutineScope()

    val profile by viewModel.profile.collectAsStateWithLifecycle()
    val loggedOut by viewModel.loggedOut.collectAsStateWithLifecycle()
    val guest by viewModel.guest.collectAsStateWithLifecycle()

    // ChatViewModel 提升至此层：抽屉与会话页共享同一实例。
    // 只订阅抽屉/引擎选择器所需的少量字段（distinctUntilChanged 去重），
    // 消息流/sending 等高频变化不会引起本层重组
    val chatViewModel: ChatViewModel = koinViewModel()
    // 抽屉固定置顶的唯一云端主会话 + 本地会话历史列表
    val drawerMainConv by chatViewModel.mainConv.collectAsStateWithLifecycle()
    val drawerConversations by chatViewModel.localConversations.collectAsStateWithLifecycle()
    val drawerChat by remember(chatViewModel) {
        chatViewModel.state
            .map {
                DrawerChatData(
                    currentConvId = it.currentConvId,
                    currentBotId = it.currentBotId,
                    currentAgentId = it.currentAgent?.id,
                    currentAgentName = it.currentAgent?.name.orEmpty(),
                    connected = it.connected
                )
            }
            .distinctUntilChanged()
    }.collectAsStateWithLifecycle(DrawerChatData())
    val localAgents by chatViewModel.localAgents.collectAsStateWithLifecycle()
    // 服务端智能体（harness）：登录后拉取，游客态为空
    val serverAgents by chatViewModel.harnessAgents.collectAsStateWithLifecycle()
    LaunchedEffect(guest) {
        if (!guest) chatViewModel.refreshHarnessAgents()
    }
    // DeepSeek 聊天记录导入结果提示
    val chatImportNotice by chatViewModel.chatImportNotice.collectAsStateWithLifecycle()
    val context = LocalContext.current
    LaunchedEffect(chatImportNotice) {
        chatImportNotice?.let {
            Toast.makeText(context, it, Toast.LENGTH_SHORT).show()
            chatViewModel.consumeChatImportNotice()
        }
    }

    // 对话引擎选择器：抽屉「新建对话」= 新建；顶栏引擎 chip = 切换（换引擎分叉）
    var showEnginePicker by remember { mutableStateOf(false) }
    var pickerForNew by remember { mutableStateOf(true) }
    // 宿主判定统一走 HostRef（含 agentId 补齐）
    val currentHost = com.cjhsy.linkzone.core.host.HostRef.of(
        drawerChat.currentConvId,
        drawerChat.currentBotId,
    )
    val currentIsLocal = currentHost?.isLocal == true
    val currentIsHarness = currentHost?.isServer == true
    // 服务端会话的 agentId 由 HostRef 从会话 id 解析
    val currentHarnessAgentId = currentHost?.takeIf { it.isServer }?.id
    val currentPickerAgentId = drawerChat.currentAgentId.takeIf { currentIsLocal }
    // 当前 harness 会话对应的智能体（抽屉「运行位置」栏显示名称用）
    val currentHarnessAgent = remember(currentHarnessAgentId, serverAgents) {
        serverAgents.firstOrNull { it.id == currentHarnessAgentId }
    }

    LaunchedEffect(loggedOut) {
        if (loggedOut) onLoggedOut()
    }

    val closeDrawer = { scope.launch { drawerState.close() } }

    ModalNavigationDrawer(
        drawerState = drawerState,
        drawerContent = {
            ModalDrawerSheet(
                // 限宽圆角，避免占满整屏；顶部 insets 由抽屉内部处理
                modifier = Modifier.fillMaxWidth(0.84f),
                windowInsets = WindowInsets(0, 0, 0, 0)
            ) {
                AppDrawer(
                    profile = profile,
                    guest = guest,
                    onLoginClick = onLoginClick,
                    // 运行位置栏：当前会话的引擎 → 名称 + 状态
                    engineLabel = when {
                        currentIsHarness -> currentHarnessAgent?.name?.ifBlank { "服务端智能体" } ?: "服务端智能体"
                        currentIsLocal -> drawerChat.currentAgentName.ifBlank { "本地智能体" }
                        guest -> "本机"
                        else -> "LinkZone 云端"
                    },
                    engineState = when {
                        guest -> "未登录 · 仅本地可用"
                        currentIsHarness -> "服务端 · SSE"
                        currentIsLocal -> "本机 · 直连 AI"
                        else -> if (drawerChat.connected) "已连接" else "未连接"
                    },
                    engineOnline = when {
                        guest -> false
                        currentIsHarness -> true
                        currentIsLocal -> true
                        else -> drawerChat.connected
                    },
                    onOpenEnginePicker = {
                        scope.launch {
                            drawerState.close()
                            pickerForNew = false
                            showEnginePicker = true
                        }
                    },
                    mainConv = drawerMainConv,
                    conversations = drawerConversations,
                    agents = localAgents,
                    serverAgents = serverAgents,
                    currentConvId = drawerChat.currentConvId,
                    connected = drawerChat.connected,
                    onOpenMainConversation = {
                        closeDrawer()
                        chatViewModel.openMainConversation()
                    },
                    onSwitchConversation = { convId ->
                        closeDrawer()
                        chatViewModel.switchConversation(convId)
                    },
                    onDeleteConversation = { convId ->
                        chatViewModel.deleteConversation(convId)
                    },
                    onPinConversation = { convId, pinned ->
                        chatViewModel.pinConversation(convId, pinned)
                    },
                    onRenameConversation = { convId, name ->
                        chatViewModel.renameConversation(convId, name)
                    },
                    onClearMainConversation = {
                        chatViewModel.clearMainConversation()
                    },
                    onNewLocalConversation = {
                        // 串行化动画：drawerState.close() 挂起直到抽屉收起动画结束，
                        // 再弹引擎选择器。否则抽屉滑出 + sheet 滑入两个全屏动画同帧抢渲染，
                        // 压在消息列表上会明显掉帧
                        scope.launch {
                            drawerState.close()
                            pickerForNew = true
                            showEnginePicker = true
                        }
                    },
                    onImportDeepSeekChats = { uri ->
                        Toast.makeText(context, "正在导入 DeepSeek 聊天记录…", Toast.LENGTH_SHORT).show()
                        closeDrawer()
                        chatViewModel.importDeepSeekChats(uri)
                    },
                    onNavigate = { route ->
                        closeDrawer()
                        onNavigate(route)
                    }
                )
            }
        }
    ) {
        Surface(
            modifier = Modifier.fillMaxSize(),
            color = MaterialTheme.colorScheme.background
        ) {
            // 统一聊天页：云端 LinkZone / 本地智能体共用同一套 ChatScreen，
            // 引擎差异在页面内部通过能力参数与插槽收敛，切换会话不再重建整屏
            ChatScreen(
                onOpenDrawer = { scope.launch { drawerState.open() } },
                onOpenEnginePicker = {
                    pickerForNew = false
                    showEnginePicker = true
                },
                onNewConversation = {
                    pickerForNew = true
                    showEnginePicker = true
                },
                onManageAgents = { onNavigate("llm_hub") },
                onOpenWorkspace = { onNavigate("llm_workspace") },
                viewModel = chatViewModel
            )
        }
    }

    // ---------- 对话引擎选择器（云端 / 本地智能体） ----------
    if (showEnginePicker) {
        EnginePickerSheet(
            localAgents = localAgents,
            currentIsLocal = currentIsLocal,
            currentAgentId = currentPickerAgentId,
            guest = guest,
            onRequestLogin = {
                showEnginePicker = false
                onLoginClick?.invoke()
            },
            serverAgents = serverAgents,
            currentIsHarness = currentIsHarness,
            currentHarnessAgentId = currentHarnessAgentId,
            onPickServer = { agent ->
                showEnginePicker = false
                chatViewModel.createHarnessConversation(agent.id, agent.name)
            },
            onPickCloud = {
                showEnginePicker = false
                // 云端有且只有一个主会话：无论"新建"还是"切换"，都回到主会话
                chatViewModel.openMainConversation()
            },
            onPickLocal = { agent ->
                showEnginePicker = false
                if (pickerForNew) chatViewModel.createLocalConversation(agent) else chatViewModel.switchEngineToLocal(agent)
            },
            onManageAgents = {
                showEnginePicker = false
                onNavigate("llm_agents")
            },
            onDismiss = { showEnginePicker = false }
        )
    }
}
