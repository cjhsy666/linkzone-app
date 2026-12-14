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
import com.cjhsy.linkzone.ui.drawer.ChannelPickerSheet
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
    /** 未登录时点云端/远程通道 → 跳登录页 */
    onLoginClick: () -> Unit,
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
    /** 当前宿主（dsh-go activeHost 的等价物）：决定抽屉列表与运行位置栏 */
    val activeHostState by chatViewModel.activeHost.collectAsStateWithLifecycle()
    /** 远程智能体名缓存（`serverId:agentId → 名称`）：抽屉分组标题用 */
    val remoteAgentNames by chatViewModel.remoteAgentNames.collectAsStateWithLifecycle()
    /** 每个会话的活动状态（运行中/待确认/未读），驱动抽屉筛选与状态点 */
    val convActivities by chatViewModel.convActivities.collectAsStateWithLifecycle()
    /** 当前宿主的会话列表（抽屉唯一数据源） */
    val drawerConversations by chatViewModel.activeConversations.collectAsStateWithLifecycle()
    /** 已归档的本地会话 id：抽屉用它把归档项从主列表剔除、折叠到最底部 */
    val archivedConvIds by chatViewModel.archivedIds.collectAsStateWithLifecycle()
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

    // 宿主选择器可见性（「切换运行位置」）
    var showEnginePicker by remember { mutableStateOf(false) }
    // 本次打开选择器是否要「限制在当前通道」：
    //   · 顶栏标题点开 → false，看全部四段（这是「切换运行位置」）
    //   · 抽屉 + 号 → true，只看当前通道的智能体（这是「在当前位置新建」）
    var pickerChannelOnly by remember { mutableStateOf(false) }
    // 通道选择器可见性：必须在根层渲染 ModalBottomSheet，见 ChannelPickerSheet 的注释
    var showChannelPicker by remember { mutableStateOf(false) }
    // 宿主判定统一走 activeHost（dsh-go 模型）：
    // 「当前在哪个引擎」是独立状态，不再从会话 id 反推——
    // 否则「还没建会话」时无从判断，新建对话便需要先弹选择器。
    val currentIsLocal = activeHostState?.isLocal == true
    val currentIsHarness = activeHostState?.isServer == true
    val currentHarnessAgentId = activeHostState?.takeIf { it.isServer }?.id
    val currentPickerAgentId = activeHostState?.takeIf { it.isLocal }?.id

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
                    guest = guest,
                    userName = profile?.username.orEmpty(),
                    userAccountId = profile?.linkzoneId.orEmpty(),
                    onLoginClick = onLoginClick,
                    // 底部只显示当前通道；点击弹 ChannelPickerSheet（在根层渲染）
                    activeHost = activeHostState,
                    onSelectHost = { chatViewModel.selectHost(it) },
                    // 不关抽屉：弹层在根层渲染，抽屉留在下面当背景。
                    // 关掉再弹会让用户看到「抽屉滑走 → 弹层升起」两段动画，
                    // 而他点的只是「切换运行位置」，不该丢掉抽屉。
                    onOpenChannelPicker = { showChannelPicker = true },
                    remoteServerCount = chatViewModel.remoteServerCount(),
                    remoteServers = chatViewModel.remoteServerList(),
                    conversations = drawerConversations,
                    activities = convActivities,
                    agents = localAgents,
                    serverAgents = serverAgents,
                    remoteAgentNames = remoteAgentNames,
                    currentConvId = drawerChat.currentConvId,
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
                    archivedConvIds = archivedConvIds,
                    onArchiveConversation = { convId, archived ->
                        chatViewModel.archiveConversation(convId, archived)
                    },
                    onRenameConversation = { convId, name ->
                        chatViewModel.renameConversation(convId, name)
                    },
                    onClearMainConversation = {
                        chatViewModel.clearMainConversation()
                    },
                    onOpenMainConversation = {
                        closeDrawer()
                        chatViewModel.openMainConversation()
                    },
                    // 抽屉「+」：从**所有智能体**里挑一个（不限当前通道）。
                    // 用户在这里的意图是「新建一个会话」，位置可以在选择器里一并改。
                    onNewLocalConversation = {
                        // 抽屉「+」：选**当前引擎**的智能体，再建会话。
                        // 用户已经用底部胶囊定好了位置，这里只挑「找谁聊」。
                        // 要换位置请走底部胶囊，那是另一件事。
                        scope.launch {
                            drawerState.close()
                            pickerChannelOnly = true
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
                // 点标题 = 换运行位置：选择器显示四个通道的全部选项。
                onOpenEnginePicker = {
                    pickerChannelOnly = false
                    showEnginePicker = true
                },
                // 顶栏「+」= 用**当前智能体**直接再开一条会话，不弹选择器。
                // 用户已经在跟这个智能体对话，「再来一条」不该再问一次找谁。
                onNewConversation = {
                    scope.launch { chatViewModel.newConversationForCurrentAgent() }
                },
                onManageAgents = { onNavigate("llm_hub") },
                onOpenWorkspace = { onNavigate("llm_workspace") },
                onNavigate = onNavigate,
                viewModel = chatViewModel
            )
        }
    }

    // ---------- 通道选择器（本机 / 我的账号 / 远程） ----------
    // 在根层渲染 ModalBottomSheet：放进抽屉内部会被 scrim/裁剪遮住，
    // 表现为「点了没反应」。
    if (showChannelPicker) {
        ChannelPickerSheet(
            activeHost = activeHostState,
            guest = guest,
            remoteServers = chatViewModel.remoteServerList(),
            onPick = { host ->
                showChannelPicker = false
                chatViewModel.selectHost(host)
            },
            onManageRemote = {
                showChannelPicker = false
                onNavigate("remote_servers")
            },
            onRequestLogin = {
                showChannelPicker = false
                onLoginClick()
            },
            onDismiss = { showChannelPicker = false },
        )
    }

    // ---------- 对话引擎选择器（云端 / 本地智能体） ----------
    if (showEnginePicker) {
        EnginePickerSheet(
            localAgents = localAgents,
            // 只显示当前通道：抽屉/顶栏「+」走这条路时，用户已经选定位置了，
            // 再让他从云端/远程里挑一次等于把「切换位置」又做一遍。
            // 「账号」通道里云端对话与服务端智能体是**并列**的：
            // 前者是唯一的 IM 主会话，后者是 harness 智能体清单。
            // 之前按 isCloud 二选一，导致在账号通道里只能看到其中一个。
            showCloud = !pickerChannelOnly ||
                activeHostState?.kind == com.cjhsy.linkzone.core.host.HostKind.Account,
            showServerAgents = !pickerChannelOnly ||
                activeHostState?.kind == com.cjhsy.linkzone.core.host.HostKind.Account,
            showRemote = !pickerChannelOnly ||
                activeHostState?.kind == com.cjhsy.linkzone.core.host.HostKind.Remote,
            showLocal = !pickerChannelOnly ||
                (activeHostState?.kind ?: com.cjhsy.linkzone.core.host.HostKind.Local) ==
                com.cjhsy.linkzone.core.host.HostKind.Local,
            currentIsLocal = currentIsLocal,
            currentAgentId = currentPickerAgentId,
            guest = guest,
            onRequestLogin = {
                showEnginePicker = false
                onLoginClick()
            },
            serverAgents = serverAgents,
            currentIsHarness = currentIsHarness,
            currentHarnessAgentId = currentHarnessAgentId,
            onPickServer = { agent ->
                showEnginePicker = false
                chatViewModel.openAgent(
                    com.cjhsy.linkzone.core.host.HostRef.account(agent.id),
                    startNew = pickerChannelOnly,
                )
            },
            onPickCloud = {
                showEnginePicker = false
                chatViewModel.openMainConversation()
            },
            onPickLocal = { agent ->
                showEnginePicker = false
                chatViewModel.openAgent(
                    com.cjhsy.linkzone.core.host.HostRef.local(agent.id),
                    startNew = pickerChannelOnly,
                )
            },
            onPickRemote = { serverId, agent ->
                showEnginePicker = false
                chatViewModel.openAgent(
                    com.cjhsy.linkzone.core.host.HostRef.remote(serverId, agent.id),
                    startNew = pickerChannelOnly,
                )
            },
            onManageAgents = {
                showEnginePicker = false
                onNavigate("llm_agents")
            },
            onDismiss = { showEnginePicker = false }
        )
    }
}
