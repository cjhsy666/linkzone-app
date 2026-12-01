package com.cjhsy.linkzone.ui.drawer

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Cloud
import androidx.compose.material.icons.filled.Dns
import androidx.compose.material.icons.filled.PhoneAndroid
import com.cjhsy.linkzone.ui.theme.SuccessGreen
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.ChevronRight
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material.icons.filled.SmartToy
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.Person
import androidx.compose.material.icons.filled.PushPin
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.outlined.PushPin
import androidx.compose.material3.Button
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import com.cjhsy.linkzone.data.model.ConvItem
import com.cjhsy.linkzone.data.model.LlmAgent
import com.cjhsy.linkzone.ui.components.LzConfirmDialog

/**
 * 左侧抽屉菜单（豆包式）：
 * - 顶部会话搜索框 + 唯一云端主会话（固定置顶，不可删/不可置顶）+ 本地会话历史列表
 * - 本地会话按智能体可折叠分组（组头：图标+名称+数量+箭头），长按会话可重命名/置顶/删除
 * - 底部：设置 + 渐变资料卡（点击进入「我的」）
 * - 新建对话入口在聊天页顶栏右上角（仅本地智能体；云端唯一主会话不可新建）
 */
@OptIn(androidx.compose.material3.ExperimentalMaterial3Api::class)
@Composable
fun AppDrawer(
    /**
     * 当前宿主的会话（**唯一列表数据源**）。
     *
     * 按 dsh-go 的模型：会话列表只显示 activeHost 的会话，切换宿主整个列表换掉。
     * 三种会话（云端 / 服务端 / 本地）不再混在一个列表里——
     * 那会让「切换引擎」和「切换会话」在界面上无法区分。
     */
    conversations: List<ConvItem>,
    /** 当前宿主（决定列表里显示谁、以及运行位置栏的图标/名称） */
    activeHost: com.cjhsy.linkzone.core.host.HostRef? = null,
    /** 每个会话的活动状态（运行中/待确认/未读），决定筛选与角标 */
    activities: Map<String, Set<com.cjhsy.linkzone.core.host.ConvActivity>> = emptyMap(),
    /** 切换宿主（点「运行位置」栏或选择器条目） */
    onSelectHost: (com.cjhsy.linkzone.core.host.HostRef) -> Unit = {},
    /**
     * 游客模式（未登录）。
     *
     * 为 true 时隐藏所有云端入口（云端主会话卡、钱包、签到、通知、
     * 「我的」），只留本地智能体 + 模型设置 + 登录按钮。
     * 这些入口在后端都会 401，留着只会让用户点了报错。
     */
    guest: Boolean = false,
    /** 游客态点击「登录」，由导航层跳 LOGIN */
    onLoginClick: (() -> Unit)? = null,
    /**
     * 当前「运行位置」状态文案（英文后缀形式，如「已连接」/「服务端 · SSE」）。
     *
     * 名称与图标不在这里传：它们由 [activeHost] 决定，AppDrawer 内部渲染。
     */
    remoteServerCount: Int = 0,
    /** 点击运行位置栏 → 打开引擎选择器 */
    onOpenEnginePicker: () -> Unit = {},
    /** 本地智能体清单（二级 tab 分组用，按 id → 名称映射） */
    agents: List<LlmAgent> = emptyList(),
    /** 服务端智能体清单（用于给 harness 会话分组命名） */
    serverAgents: List<com.cjhsy.linkzone.data.remote.HarnessAgent> = emptyList(),
    /** 远程服务器上的智能体（用于给远程会话分组命名；可能跨多台，按 id 去重） */
    remoteAgents: List<com.cjhsy.linkzone.data.remote.HarnessAgent> = emptyList(),
    /** 已配置的远程服务器（通道选择器里逐台列出） */
    remoteServers: List<com.cjhsy.linkzone.core.host.RemoteServerConfig> = emptyList(),
    currentConvId: String,
    onSwitchConversation: (String) -> Unit,
    onDeleteConversation: (String) -> Unit,
    onPinConversation: (String, Boolean) -> Unit = { _, _ -> },
    onRenameConversation: (String, String) -> Unit = { _, _ -> },
    /** 清空云端主会话的聊天记录（云端宿主下会话行长按菜单） */
    onClearMainConversation: () -> Unit = {},
    /** 搜索框后「+」按钮：新建本地智能体对话（弹智能体选择器） */
    onNewLocalConversation: () -> Unit = {},
    /** 「导入」按钮：导入 DeepSeek 聊天记录（JSON / ZIP） */
    onImportDeepSeekChats: (android.net.Uri) -> Unit = {},
    onNavigate: (String) -> Unit,
    modifier: Modifier = Modifier
) {
    // 待确认删除的会话（非空时弹确认框）
    var pendingDelete by remember { mutableStateOf<ConvItem?>(null) }
    // 待确认「清空云端聊天记录」（云端单例只能清空，不能删除）
    var pendingClearMain by remember { mutableStateOf(false) }
    // 通道选择器可见性（底部胶囊点击打开）
    var showChannelPicker by remember { mutableStateOf(false) }
    // 长按菜单打开的会话（重命名/置顶/删除）
    var menuConv by remember { mutableStateOf<ConvItem?>(null) }
    // 重命名对话框目标（非空时弹输入框）
    var renamingConv by remember { mutableStateOf<ConvItem?>(null) }
    // 会话搜索关键词（按会话名过滤）
    var searchQuery by remember { mutableStateOf("") }
    // 收起的时间轴分组（默认全部展开）
    val collapsedBuckets = remember { mutableStateListOf<String>() }

    /** conv.target_id（bot-local-{agentId}）→ agentId；认不出返回空串 */
    fun agentIdOf(conv: ConvItem): String =
        ConversationHostGrouping.hostOf(conv).id.orEmpty()

    // 会话区视图：按时间（默认，对齐 DeepSeek）/ 按智能体
    var groupByAgent by remember { mutableStateOf(false) }
    // 收起的智能体分组（默认全部展开）
    val collapsedAgents = remember { mutableStateListOf<String>() }

    // 列表可见会话：先按搜索词过滤，再按活动状态筛选（见下方 listable）。
    var filter by remember { mutableStateOf(com.cjhsy.linkzone.core.host.ConvFilter.All) }
    // 切宿主时把筛选重置为「全部」：沿用旧筛选会看到空列表，
    // 用户会误以为该宿主下没有会话（dsh-go 的 DrawerFilterController 同样如此）。
    LaunchedEffect(activeHost) { filter = com.cjhsy.linkzone.core.host.ConvFilter.All }

    // 列表可见会话：只按搜索词与状态筛选。
    //
    // 宿主过滤已在 ViewModel（activeConversations）完成——抽屉拿到的就是
    // 当前宿主的会话。这里不再按前缀二次过滤：那正是「服务端会话建完就消失」
    // 的成因（harness- 前缀被 local-conv- 的条件排除）。
    //
    // 云端会话也不再排除：它只是 Account 宿主下的一条普通会话，
    // 由时间轴分组正常展示（原先给它单独一张固定卡，与「只显示当前宿主」冲突）。
    val searched = remember(searchQuery, conversations) {
        if (searchQuery.isBlank()) conversations
        else conversations.filter { it.name.contains(searchQuery, ignoreCase = true) }
    }
    val listable = remember(searched, activities, filter) {
        com.cjhsy.linkzone.core.host.ConvActivityState.filter(searched, activities, filter)
    }
    // 各筛选项的条数（显示在胶囊上，如「待确认 3」）
    val filterCounts = remember(searched, activities) {
        com.cjhsy.linkzone.core.host.ConvActivityState.counts(searched, activities)
    }
    val pinned = remember(listable) { listable.filter { it.pinned } }
    val normal = remember(listable) { listable.filter { !it.pinned } }

    // 智能体分组：列表内可能有多个智能体（通道级 activeHost 收全部）
    val agentGroups = remember(listable, agents, serverAgents) {
        com.cjhsy.linkzone.ui.drawer.ConversationHostGrouping.group(
            listable,
            serverAgentNames = (serverAgents + remoteAgents).distinctBy { it.id }
                .associate { it.id to it.name },
            localAgentNames = agents.associate { it.id to it.name },
            fallbackLabel = "其他会话",
        )
    }

    // 时间轴分组（今天 / 昨天 / 7 天内 / 30 天内 / 按月）
    // 仅分「未置顶」会话：置顶项固定在列表最前，不参与时间归档，
    // 否则置顶的老会话会带着「今天」的组头出现在最上方，语义混乱。
    val timelineGroups = remember(listable) {
        ConversationTimeline.group(listable.filter { !it.pinned })
    }

    // 会话行渲染：搜索拍平与智能体分组两种模式共用；indent=true 时缩进对齐分组标题文本
    val convRow: @Composable (ConvItem, Boolean) -> Unit = { conv, indent ->
        Box(Modifier.padding(start = if (indent) 34.dp else 0.dp)) {
            ConversationDrawerItem(
                conv = conv,
                leadingDot = indent,
                activity = activities[conv.id] ?: emptySet(),
                selected = conv.id == currentConvId,
                onClick = { onSwitchConversation(conv.id) },
                onLongClick = { menuConv = conv },
                menuOpen = menuConv?.id == conv.id,
                onDismissMenu = { menuConv = null },
                onRename = {
                    menuConv = null
                    renamingConv = conv
                },
                onPin = {
                    menuConv = null
                    onPinConversation(conv.id, !conv.pinned)
                },
                onDelete = {
                    menuConv = null
                    pendingDelete = conv
                },
                // 云端主会话：菜单显示「清空」而非「删除」。
                // 判定走 HostRef 而不是名字/前缀，避免"名字叫 LinkZone 对话"误判。
                isMainConv = ConversationHostGrouping.hostOf(conv).isCloud,
                onClear = {
                    menuConv = null
                    pendingClearMain = true
                }
            )
        }
    }

    // DeepSeek 聊天记录导入：JSON / JSONL / ZIP（部分文件管理器不报标准 MIME，放开为任意文件）
    val importLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.OpenDocument()
    ) { uri ->
        if (uri != null) onImportDeepSeekChats(uri)
    }

    Column(
        modifier = modifier
            .fillMaxHeight()
            .background(MaterialTheme.colorScheme.surface)
    ) {
        // ---------- 顶部：轻量搜索框 + 新建本地对话按钮 ----------
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .statusBarsPadding()
                .padding(start = 16.dp, end = 16.dp, top = 10.dp, bottom = 10.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Row(
                modifier = Modifier
                    .weight(1f)
                    .height(40.dp)
                    .clip(RoundedCornerShape(12.dp))
                    .background(MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.45f))
                    .padding(horizontal = 12.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Icon(
                    imageVector = Icons.Filled.Search,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.7f),
                    modifier = Modifier.size(16.dp)
                )
                Spacer(Modifier.width(8.dp))
                Box(Modifier.weight(1f), contentAlignment = Alignment.CenterStart) {
                    if (searchQuery.isEmpty()) {
                        Text(
                            text = "搜索会话",
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.7f)
                        )
                    }
                    BasicTextField(
                        value = searchQuery,
                        onValueChange = { searchQuery = it },
                        singleLine = true,
                        textStyle = MaterialTheme.typography.bodyMedium.copy(
                            color = MaterialTheme.colorScheme.onSurface
                        ),
                        cursorBrush = SolidColor(MaterialTheme.colorScheme.primary),
                        modifier = Modifier.fillMaxWidth()
                    )
                }
            }
            Spacer(Modifier.width(10.dp))
            // 新建本地对话：与搜索框同尺寸同底色的圆角按钮
            Box(
                modifier = Modifier
                    .size(40.dp)
                    .clip(RoundedCornerShape(12.dp))
                    .background(MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.45f))
                    .clickable(onClick = onNewLocalConversation),
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    imageVector = Icons.Filled.Add,
                    contentDescription = "新建本地对话",
                    tint = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.8f),
                    modifier = Modifier.size(20.dp)
                )
            }
        }

        // ---------- 会话列表 ----------
        //
        // # 为什么这里没有「LinkZone 云端」固定卡
        //
        // 曾经有一张常驻卡（LinkZoneMainCard）独占云端主会话，理由是
        // 「它不可删除、只能清空，交互与普通会话行不同」。
        //
        // 引入 activeHost 之后这条理由不再成立：云端只是三种宿主之一
        // （Account 下 id=cloud 的保留值），不再是「永远可见的主会话」。
        // 保留那张卡的结果是——当用户在「本机 / 远程」宿主下时，
        // 抽屉里仍常驻一条**不属于当前宿主**的会话，与
        // 「列表只显示当前宿主」（dsh-go 的模型）直接冲突。
        //
        // 现在云端会话就在「我的账号」宿主的列表里（时间轴分组内）。
        // 「清空聊天记录」也随之变成该会话行的长按菜单项（见 ConversationItemMenu）。
        // 切到云端：点下方「运行位置」栏 → 选「我的账号」。

        SectionLabel(if (searchQuery.isBlank()) "会话" else "搜索结果") {
            if (searchQuery.isBlank()) {
                // 视图切换：按时间 / 按智能体
                Text(
                    text = if (groupByAgent) "按时间" else "按智能体",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.primary,
                    modifier = Modifier
                        .clip(RoundedCornerShape(8.dp))
                        .clickable { groupByAgent = !groupByAgent }
                        .padding(horizontal = 6.dp, vertical = 2.dp)
                )
                Spacer(Modifier.width(2.dp))
                Text(
                    text = "导入 DeepSeek 聊天",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.primary,
                    modifier = Modifier
                        .clip(RoundedCornerShape(8.dp))
                        .clickable { importLauncher.launch(arrayOf("*/*")) }
                        .padding(horizontal = 6.dp, vertical = 2.dp)
                )
            }
        }

        // ---------- 状态筛选胶囊（全部 / 运行中 / 待确认 / 未读） ----------
        // 只在有会话时出现：空列表下摆一排「0」没有信息量。
        if (conversations.isNotEmpty()) {
            ConvFilterBar(
                selected = filter,
                counts = filterCounts,
                onSelect = { filter = it }
            )
        }

        // ---------- 会话区（搜索时拍平；否则按智能体分组折叠） ----------
        if (listable.isEmpty()) {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .weight(1f),
                contentAlignment = Alignment.Center
            ) {
                Text(
                    text = when {
                        searchQuery.isNotBlank() -> "没有匹配的会话"
                        // 云端是单例主会话：没建立时不该说「暂无会话」，
                        // 而应告诉用户怎么建（点「＋」或发第一条消息即可）
                        activeHost?.isCloud == true -> "还没有云端对话"
                        else -> "暂无会话"
                    },
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        } else {
            LazyColumn(
                modifier = Modifier
                    .weight(1f)
                    .padding(horizontal = 12.dp),
                verticalArrangement = Arrangement.spacedBy(2.dp)
            ) {
                if (searchQuery.isNotBlank()) {
                    // 搜索结果拍平展示（置顶优先，图钉标记区分）
                    if (pinned.isNotEmpty()) {
                        items(pinned, key = { "p-" + it.id }) { conv -> convRow(conv, false) }
                    }
                    if (normal.isNotEmpty()) {
                        if (pinned.isNotEmpty()) {
                            item(key = "divider") { Spacer(Modifier.height(6.dp)) }
                        }
                        items(normal, key = { it.id }) { conv -> convRow(conv, false) }
                    }
                } else if (groupByAgent) {
                    // 按智能体分组：组头可折叠，组内保持置顶优先 + 最近优先
                    agentGroups.forEach { group ->
                        val key = "ag-" + group.host.encode()
                        val expanded = key !in collapsedAgents
                        item(key = key) {
                            AgentGroupHeader(
                                name = group.label,
                                count = group.conversations.size,
                                expanded = expanded,
                                onClick = {
                                    if (expanded) collapsedAgents.add(key)
                                    else collapsedAgents.remove(key)
                                }
                            )
                        }
                        if (expanded) {
                            items(group.conversations, key = { it.id }) { conv ->
                                convRow(conv, true)
                            }
                        }
                    }
                } else {
                    // 时间轴：置顶项固定在最前（无组头），其余按今天/昨天/7 天/30 天/按月归档
                    if (pinned.isNotEmpty()) {
                        items(pinned, key = { "p-" + it.id }) { conv -> convRow(conv, false) }
                        if (timelineGroups.isNotEmpty()) {
                            item(key = "tl-divider") { Spacer(Modifier.height(6.dp)) }
                        }
                    }
                    timelineGroups.forEach { group ->
                        val expanded = group.key !in collapsedBuckets
                        item(key = "t-" + group.key) {
                            TimelineGroupHeader(
                                label = group.label,
                                expanded = expanded,
                                onClick = {
                                    if (expanded) collapsedBuckets.add(group.key)
                                    else collapsedBuckets.remove(group.key)
                                }
                            )
                        }
                        if (expanded) {
                            items(group.convs, key = { it.id }) { conv -> convRow(conv, false) }
                        }
                    }
                }
            }
        }

        // 删除会话确认框
        pendingDelete?.let { conv ->
            LzConfirmDialog(
                title = "删除会话",
                message = "确定删除「${conv.name.ifBlank { "新对话" }}」吗？会话内的消息将一并删除。",
                confirmText = "删除",
                danger = true,
                onConfirm = {
                    pendingDelete = null
                    onDeleteConversation(conv.id)
                },
                onDismiss = { pendingDelete = null }
            )
        }

        // 清空云端主会话确认框。
        // 与「删除」分开的理由：云端会话是单例，删掉后下次进来自动重建，
        // 用户会以为删除没生效；而清空保留会话与入口，只是消息没了。
        if (pendingClearMain) {
            LzConfirmDialog(
                title = "清空聊天记录",
                message = "确定清空「LinkZone 对话」的全部聊天记录吗？此操作不可恢复，但对话本身会保留。",
                confirmText = "清空",
                danger = true,
                onConfirm = {
                    pendingClearMain = false
                    onClearMainConversation()
                },
                onDismiss = { pendingClearMain = false }
            )
        }

        // 重命名会话对话框（默认标题 = 首条用户消息，可随时改）
        renamingConv?.let { conv ->
            var nameInput by remember(conv.id) { mutableStateOf(conv.name) }
            Dialog(onDismissRequest = { renamingConv = null }) {
                Surface(
                    shape = RoundedCornerShape(24.dp),
                    color = MaterialTheme.colorScheme.surface,
                    tonalElevation = 0.dp,
                    shadowElevation = 8.dp
                ) {
                    Column(Modifier.padding(horizontal = 22.dp, vertical = 20.dp)) {
                        Text(
                            text = "重命名会话",
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.SemiBold,
                            color = MaterialTheme.colorScheme.onSurface
                        )
                        Spacer(Modifier.height(14.dp))
                        OutlinedTextField(
                            value = nameInput,
                            onValueChange = { nameInput = it.take(RENAME_MAX_LEN) },
                            singleLine = true,
                            placeholder = { Text("会话标题") },
                            shape = RoundedCornerShape(14.dp),
                            modifier = Modifier.fillMaxWidth()
                        )
                        Spacer(Modifier.height(20.dp))
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.End,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            TextButton(onClick = { renamingConv = null }) {
                                Text("取消", color = MaterialTheme.colorScheme.onSurfaceVariant)
                            }
                            Spacer(Modifier.width(8.dp))
                            Button(
                                onClick = {
                                    renamingConv = null
                                    onRenameConversation(conv.id, nameInput)
                                },
                                enabled = nameInput.isNotBlank(),
                                shape = RoundedCornerShape(12.dp),
                                modifier = Modifier.heightIn(min = 40.dp)
                            ) {
                                Text("保存", fontWeight = FontWeight.Medium)
                            }
                        }
                    }
                }
            }
        }

        // ---------- 底部身份栏：只显示当前通道，点击展开切换 ----------
        IdentityBar(
            activeHost = activeHost,
            guest = guest,
            remoteServerCount = remoteServerCount,
            onOpenChannelPicker = { showChannelPicker = true },
            onProfile = {
                if (guest) onLoginClick?.invoke() else onNavigate("profile")
            },
            onSettings = { onNavigate("settings") }
        )
    }

    // ---------- 通道选择器：点底部胶囊弹出，选完即切换 ----------
    if (showChannelPicker) {
        ChannelPickerSheet(
            activeHost = activeHost,
            guest = guest,
            remoteServers = remoteServers,
            onPick = { host ->
                showChannelPicker = false
                onSelectHost(host)
            },
            onManageRemote = {
                showChannelPicker = false
                onNavigate("remote_servers")
            },
            onRequestLogin = {
                showChannelPicker = false
                onLoginClick?.invoke()
            },
            onDismiss = { showChannelPicker = false },
        )
    }
    }
}

/**
 * 底部身份栏：**只显示当前通道**，点击展开切换。
 *
 * # 为什么不是一个通道一个胶囊
 *
 * 三个并排看起来「一眼可见」，实际有个副作用：未选中项常年显示为灰点，
 * 用户会以为「另外两个坏了」。而它们大多数时候只是没在用。
 *
 * 当前状态本来就只需要一个答案——「我刚才那句话发给谁了」。
 * 所以这里只显示答案，切换是低频动作，收进弹层。
 *
 * 这与 dsh-go 的 IdentityBar 一致（`sessions_drawer.dart` 的 `● 本机 · 运行中 ⌄`）：
 * 一个胶囊表达当前位置，点开才看到全部选项。
 *
 * # 高度
 *
 * 44dp：既能放下两行（名称 + 状态），也够手指点。比纯文字按钮高，
 * 因为它是这一栏唯一的主入口。
 */
@Composable
private fun IdentityBar(
    activeHost: com.cjhsy.linkzone.core.host.HostRef?,
    guest: Boolean,
    remoteServerCount: Int,
    onOpenChannelPicker: () -> Unit,
    onProfile: () -> Unit,
    onSettings: () -> Unit,
) {
    HorizontalDivider(
        thickness = 0.5.dp,
        color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.08f)
    )
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .navigationBarsPadding()
            .padding(start = 10.dp, end = 6.dp, top = 9.dp, bottom = 13.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        // 当前通道胶囊：图标 + 名称 + 状态，右侧 chevron 表示可展开
        Row(
            modifier = Modifier
                .weight(1f)
                .height(44.dp)
                .clip(RoundedCornerShape(22.dp))
                .background(MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.40f))
                .clickable(onClick = onOpenChannelPicker)
                .padding(start = 5.dp, end = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Box(
                modifier = Modifier
                    .size(34.dp)
                    .clip(CircleShape)
                    .background(channelTint(activeHost).copy(alpha = 0.18f)),
                contentAlignment = Alignment.Center,
            ) {
                Icon(
                    imageVector = channelIcon(activeHost),
                    contentDescription = null,
                    tint = channelTint(activeHost),
                    modifier = Modifier.size(18.dp),
                )
            }
            Spacer(Modifier.width(9.dp))
            Column(Modifier.weight(1f)) {
                Text(
                    text = channelLabel(activeHost, remoteServerCount, guest),
                    style = MaterialTheme.typography.bodyMedium,
                    fontWeight = FontWeight.Medium,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    color = MaterialTheme.colorScheme.onSurface,
                )
                Spacer(Modifier.height(1.dp))
                Text(
                    text = channelHint(activeHost, guest),
                    style = MaterialTheme.typography.labelSmall,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.75f),
                )
            }
            Icon(
                imageVector = Icons.Filled.KeyboardArrowDown,
                contentDescription = "切换运行位置",
                tint = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.7f),
                modifier = Modifier.size(18.dp),
            )
        }
        Spacer(Modifier.width(4.dp))
        IconButton(onClick = onProfile, modifier = Modifier.size(38.dp)) {
            Icon(
                imageVector = Icons.Filled.Person,
                contentDescription = if (guest) "登录" else "我的",
                tint = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.8f),
                modifier = Modifier.size(19.dp)
            )
        }
        IconButton(onClick = onSettings, modifier = Modifier.size(38.dp)) {
            Icon(
                imageVector = Icons.Filled.Settings,
                contentDescription = "设置",
                tint = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.8f),
                modifier = Modifier.size(19.dp)
            )
        }
    }
}

/** 通道图标（与 dsh-go 的 hostKindIcon 对应） */
private fun channelIcon(host: com.cjhsy.linkzone.core.host.HostRef?): androidx.compose.ui.graphics.vector.ImageVector =
    when (host?.kind) {
        com.cjhsy.linkzone.core.host.HostKind.Account -> Icons.Filled.Cloud
        com.cjhsy.linkzone.core.host.HostKind.Remote -> Icons.Filled.Dns
        else -> Icons.Filled.PhoneAndroid
    }

/** 通道主色：本机蓝、账号紫、远程青——让用户一眼分辨当前在哪 */
@Composable
private fun channelTint(host: com.cjhsy.linkzone.core.host.HostRef?): androidx.compose.ui.graphics.Color =
    when (host?.kind) {
        com.cjhsy.linkzone.core.host.HostKind.Account -> MaterialTheme.colorScheme.tertiary
        com.cjhsy.linkzone.core.host.HostKind.Remote -> MaterialTheme.colorScheme.secondary
        else -> MaterialTheme.colorScheme.primary
    }

/** 胶囊上行：通道名（远程多台时带台数） */
private fun channelLabel(
    host: com.cjhsy.linkzone.core.host.HostRef?,
    remoteServerCount: Int,
    guest: Boolean,
): String = when {
    host == null -> "选择运行位置"
    host.kind == com.cjhsy.linkzone.core.host.HostKind.Account -> "我的账号"
    host.kind == com.cjhsy.linkzone.core.host.HostKind.Remote ->
        if (remoteServerCount > 1) "远程 · $remoteServerCount 台" else "远程服务器"
    else -> "本机"
}

/** 胶囊下行：一句状态说明 */
private fun channelHint(host: com.cjhsy.linkzone.core.host.HostRef?, guest: Boolean): String = when {
    guest -> "未登录 · 仅本机可用"
    host == null -> "点击选择"
    host.kind == com.cjhsy.linkzone.core.host.HostKind.Account -> "云端 + 服务端智能体"
    host.kind == com.cjhsy.linkzone.core.host.HostKind.Remote -> "管理端 token"
    else -> "本地智能体 · 直连 AI"
}

/**
 * 通道选择器：底部胶囊点开的三选一。
 *
 * 用 ModalBottomSheet 而不是 DropdownMenu：抽屉本身已经在屏幕左侧、
 * 贴边弹出会超出屏幕；而且三项各带一行说明，菜单项太窄。
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun ChannelPickerSheet(
    activeHost: com.cjhsy.linkzone.core.host.HostRef?,
    guest: Boolean,
    remoteServers: List<com.cjhsy.linkzone.core.host.RemoteServerConfig>,
    onPick: (com.cjhsy.linkzone.core.host.HostRef) -> Unit,
    onManageRemote: () -> Unit,
    onRequestLogin: () -> Unit,
    onDismiss: () -> Unit,
) {
    com.cjhsy.linkzone.ui.chat.BottomSheetNoOverscroll {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(start = 16.dp, end = 16.dp, bottom = 20.dp),
        ) {
            Text(
                text = "运行位置",
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.SemiBold,
                modifier = Modifier.padding(start = 4.dp, bottom = 10.dp),
            )
            ChannelOption(
                icon = Icons.Filled.PhoneAndroid,
                tint = MaterialTheme.colorScheme.primary,
                title = "本机",
                desc = "本地智能体 · 消息不出设备",
                selected = activeHost?.kind == com.cjhsy.linkzone.core.host.HostKind.Local,
                onClick = { onPick(com.cjhsy.linkzone.core.host.HostRef.LocalChannel) },
            )
            ChannelOption(
                icon = Icons.Filled.Cloud,
                tint = MaterialTheme.colorScheme.tertiary,
                title = "我的账号",
                desc = if (guest) "登录后可用" else "云端对话 + 服务端智能体",
                selected = activeHost?.kind == com.cjhsy.linkzone.core.host.HostKind.Account,
                locked = guest,
                onClick = {
                    if (guest) onRequestLogin()
                    else onPick(com.cjhsy.linkzone.core.host.HostRef.AccountChannel)
                },
            )
            when {
                guest -> ChannelOption(
                    icon = Icons.Filled.Dns,
                    tint = MaterialTheme.colorScheme.secondary,
                    title = "远程服务器",
                    desc = "登录后可用",
                    selected = false,
                    locked = true,
                    onClick = onRequestLogin,
                )
                remoteServers.isEmpty() -> ChannelOption(
                    icon = Icons.Filled.Dns,
                    tint = MaterialTheme.colorScheme.secondary,
                    title = "远程服务器",
                    desc = "还没配置 · 点击添加",
                    selected = false,
                    onClick = onManageRemote,
                )
                // 只有一台：直接切过去，不必再选一次
                remoteServers.size == 1 -> ChannelOption(
                    icon = Icons.Filled.Dns,
                    tint = MaterialTheme.colorScheme.secondary,
                    title = remoteServers.first().name.ifBlank { "远程服务器" },
                    desc = remoteServers.first().baseUrl,
                    selected = activeHost?.kind == com.cjhsy.linkzone.core.host.HostKind.Remote,
                    onClick = {
                        onPick(
                            com.cjhsy.linkzone.core.host.HostRef.remoteChannel(
                                remoteServers.first().id
                            )
                        )
                    },
                )
                // 多台：逐台列出
                else -> remoteServers.forEach { server ->
                    ChannelOption(
                        icon = Icons.Filled.Dns,
                        tint = MaterialTheme.colorScheme.secondary,
                        title = server.name.ifBlank { server.baseUrl },
                        desc = server.baseUrl,
                        selected = activeHost?.kind == com.cjhsy.linkzone.core.host.HostKind.Remote &&
                            activeHost.serverId == server.id,
                        onClick = {
                            onPick(com.cjhsy.linkzone.core.host.HostRef.remoteChannel(server.id))
                        },
                    )
                }
            }
            if (remoteServers.isNotEmpty() && !guest) {
                Text(
                    text = "管理远程服务器",
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.primary,
                    modifier = Modifier
                        .padding(start = 4.dp, top = 10.dp)
                        .clip(RoundedCornerShape(8.dp))
                        .clickable(onClick = onManageRemote)
                        .padding(horizontal = 6.dp, vertical = 4.dp),
                )
            }
        }
    }
}

/** 选择器里的一行：图标 + 标题/说明 + 选中对勾 */
@Composable
private fun ChannelOption(
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    tint: androidx.compose.ui.graphics.Color,
    title: String,
    desc: String,
    selected: Boolean,
    locked: Boolean = false,
    onClick: () -> Unit,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 3.dp)
            .clip(RoundedCornerShape(14.dp))
            .background(
                if (selected) MaterialTheme.colorScheme.primary.copy(alpha = 0.12f)
                else MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.40f)
            )
            .clickable(onClick = onClick)
            .padding(horizontal = 12.dp, vertical = 11.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(
            modifier = Modifier
                .size(34.dp)
                .clip(CircleShape)
                .background(tint.copy(alpha = if (locked) 0.10f else 0.18f)),
            contentAlignment = Alignment.Center,
        ) {
            Icon(
                imageVector = icon,
                contentDescription = null,
                tint = if (locked) tint.copy(alpha = 0.45f) else tint,
                modifier = Modifier.size(18.dp),
            )
        }
        Spacer(Modifier.width(10.dp))
        Column(Modifier.weight(1f)) {
            Text(
                text = title,
                style = MaterialTheme.typography.bodyLarge,
                fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Medium,
                color = if (selected) MaterialTheme.colorScheme.primary
                else if (locked) MaterialTheme.colorScheme.onSurface.copy(alpha = 0.5f)
                else MaterialTheme.colorScheme.onSurface,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Text(
                text = desc,
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
        if (selected) {
            Icon(
                imageVector = Icons.Filled.CheckCircle,
                contentDescription = "当前运行位置",
                tint = MaterialTheme.colorScheme.primary,
                modifier = Modifier.size(18.dp),
            )
        }
    }
}

/** 分区小标题：极小、淡色 */
/**
 * 状态筛选胶囊行：全部 / 运行中 / 待确认 / 未读。
 *
 * 数字只在非零时显示（对应 dsh-go 的「待确认 3」）。
 * 选中态用主色淡填充，未选中用中性底——这一行属于「控制」，
 * 不做视觉焦点，避免压过下面的会话列表。
 */
@Composable
private fun ConvFilterBar(
    selected: com.cjhsy.linkzone.core.host.ConvFilter,
    counts: Map<com.cjhsy.linkzone.core.host.ConvFilter, Int>,
    onSelect: (com.cjhsy.linkzone.core.host.ConvFilter) -> Unit,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(start = 18.dp, end = 16.dp, bottom = 4.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        com.cjhsy.linkzone.core.host.ConvFilter.entries.forEach { f ->
            val n = counts[f] ?: 0
            // 「全部」不显示数字：它等于列表长度，没有信息量
            val label = if (f == com.cjhsy.linkzone.core.host.ConvFilter.All || n == 0) {
                f.label
            } else {
                "${f.label} $n"
            }
            val active = f == selected
            Text(
                text = label,
                style = MaterialTheme.typography.labelMedium,
                color = if (active) MaterialTheme.colorScheme.primary
                else MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier
                    .clip(RoundedCornerShape(50))
                    .background(
                        if (active) MaterialTheme.colorScheme.primary.copy(alpha = 0.12f)
                        else MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.35f)
                    )
                    .clickable { onSelect(f) }
                    .padding(horizontal = 11.dp, vertical = 5.dp)
            )
        }
    }
}

@Composable
private fun SectionLabel(text: String, trailing: (@Composable () -> Unit)? = null) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(start = 22.dp, end = 16.dp, top = 16.dp, bottom = 4.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(
            text = text,
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.6f)
        )
        if (trailing != null) {
            Spacer(Modifier.weight(1f))
            trailing()
        }
    }
}

/**
 * 「LinkZone 对话」主会话卡片：40dp 主色图标盒 + 主标题 + 「云端助手」副标题。
 * 点击进入云端主会话；长按弹「清空聊天记录」菜单（不可删除）。
 */
@OptIn(ExperimentalFoundationApi::class)
/**
 * 智能体分组头：36dp 圆角图标盒 + 名称/会话数两行 + 右侧收展箭头。
 *
 * 与 [TimelineGroupHeader] 的区别：时间只是分隔标签，不占图标盒；
 * 而智能体是有实体的（有头像/有配置），值得一个图标位。
 */
@Composable
private fun AgentGroupHeader(
    name: String,
    count: Int,
    expanded: Boolean,
    onClick: () -> Unit
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(10.dp))
            .clickable(onClick = onClick)
            .padding(horizontal = 10.dp, vertical = 7.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Box(
            modifier = Modifier
                .size(26.dp)
                .clip(RoundedCornerShape(8.dp))
                .background(MaterialTheme.colorScheme.primary.copy(alpha = 0.10f)),
            contentAlignment = Alignment.Center
        ) {
            Icon(
                imageVector = Icons.Filled.SmartToy,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.primary,
                modifier = Modifier.size(15.dp)
            )
        }
        Spacer(Modifier.width(8.dp))
        Text(
            text = name,
            style = MaterialTheme.typography.labelLarge,
            fontWeight = FontWeight.Medium,
            color = MaterialTheme.colorScheme.onSurface,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f)
        )
        Text(
            text = count.toString(),
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.7f)
        )
        Spacer(Modifier.width(4.dp))
        Icon(
            imageVector = if (expanded) Icons.Filled.KeyboardArrowDown
            else Icons.Filled.ChevronRight,
            contentDescription = if (expanded) "收起" else "展开",
            tint = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.6f),
            modifier = Modifier.size(16.dp)
        )
    }
}

/**
 * 时间轴分组标题（今天 / 昨天 / 7 天内 / …）。
 *
 * 时间只是分隔标签，没有实体含义，因此不占图标盒，
 * 只用小号文字 + 可点击折叠的箭头。
 */
@Composable
private fun TimelineGroupHeader(label: String, expanded: Boolean, onClick: () -> Unit) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(8.dp))
            .clickable(onClick = onClick)
            .padding(start = 12.dp, end = 10.dp, top = 10.dp, bottom = 4.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.labelSmall,
            fontWeight = FontWeight.Medium,
            color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.7f)
        )
        Spacer(Modifier.weight(1f))
        Icon(
            imageVector = if (expanded) Icons.Filled.KeyboardArrowDown else Icons.Filled.ChevronRight,
            contentDescription = if (expanded) "收起" else "展开",
            tint = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.5f),
            modifier = Modifier.size(16.dp)
        )
    }
}

/** 手动重命名标题上限（与 ChatViewModel.RENAME_MAX_LEN 一致） */
private const val RENAME_MAX_LEN = 50

/** 抽屉中的历史会话项（点击切换，长按重命名/置顶/删除菜单） */
@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun ConversationDrawerItem(
    conv: ConvItem,
    selected: Boolean,
    onClick: () -> Unit,
    onLongClick: () -> Unit,
    /** 该会话的活动状态（运行中/待确认/未读），决定行尾的状态点 */
    activity: Set<com.cjhsy.linkzone.core.host.ConvActivity> = emptySet(),
    menuOpen: Boolean = false,
    onDismissMenu: () -> Unit = {},
    onRename: () -> Unit = {},
    onPin: () -> Unit = {},
    onDelete: () -> Unit = {},
    /**
     * 是否云端主会话。
     *
     * 云端是单例：删掉会自动重建，所以菜单里换成「清空聊天记录」而不是「删除」。
     * 这两者的区别是真实的——清空保留会话与入口，删除后再进来是全新的一轮。
     */
    isMainConv: Boolean = false,
    /** 清空聊天记录（仅 [isMainConv] 时显示） */
    onClear: () -> Unit = {},
    /** 组内会话：标题前显示小圆点，表达文件树层级 */
    leadingDot: Boolean = false
) {
    val container = if (selected) {
        MaterialTheme.colorScheme.primary.copy(alpha = 0.10f)
    } else {
        Color.Transparent
    }
    Box {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(10.dp))
                .background(container)
                .combinedClickable(onClick = onClick, onLongClick = onLongClick)
                .padding(start = 12.dp, end = 10.dp, top = 9.dp, bottom = 9.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            if (leadingDot) {
                Box(
                    modifier = Modifier
                        .padding(end = 9.dp)
                        .size(4.dp)
                        .clip(CircleShape)
                        .background(
                            if (selected) MaterialTheme.colorScheme.primary
                            else MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.4f)
                        )
                )
            }
            Text(
                text = conv.name.ifBlank { "新对话" },
                style = MaterialTheme.typography.bodyMedium,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f),
                color = if (selected) MaterialTheme.colorScheme.primary
                else MaterialTheme.colorScheme.onSurface.copy(alpha = 0.9f),
                fontWeight = if (selected) FontWeight.Medium else FontWeight.Normal
            )
            // 活动状态点：运行中（主色脉动）/ 待确认（橙）/ 未读（主色实心）
            // 三者互斥显示，优先级 运行中 > 待确认 > 未读——同时成立时
            // 只画最重要的那个，避免一行两个点却看不出哪个更要紧。
            when {
                com.cjhsy.linkzone.core.host.ConvActivity.Running in activity -> {
                    Spacer(Modifier.width(6.dp))
                    Box(
                        modifier = Modifier
                            .size(7.dp)
                            .clip(CircleShape)
                            .background(MaterialTheme.colorScheme.primary)
                    )
                }
                com.cjhsy.linkzone.core.host.ConvActivity.Pending in activity -> {
                    Spacer(Modifier.width(6.dp))
                    Box(
                        modifier = Modifier
                            .size(7.dp)
                            .clip(CircleShape)
                            .background(MaterialTheme.colorScheme.tertiary)
                    )
                }
                com.cjhsy.linkzone.core.host.ConvActivity.Unread in activity -> {
                    Spacer(Modifier.width(6.dp))
                    Box(
                        modifier = Modifier
                            .size(7.dp)
                            .clip(CircleShape)
                            .background(MaterialTheme.colorScheme.primary.copy(alpha = 0.55f))
                    )
                }
            }
            // 置顶标记
            if (conv.pinned) {
                Icon(
                    imageVector = Icons.Filled.PushPin,
                    contentDescription = "已置顶",
                    tint = MaterialTheme.colorScheme.primary.copy(alpha = 0.8f),
                    modifier = Modifier
                        .padding(end = 4.dp)
                        .size(13.dp)
                )
            }
            if (conv.unread > 0) {
                Spacer(Modifier.width(6.dp))
                val badge = if (conv.unread > 99) "99+" else conv.unread.toString()
                Box(
                    modifier = Modifier
                        .height(18.dp)
                        .widthIn(min = 18.dp)
                        .clip(CircleShape)
                        .background(MaterialTheme.colorScheme.error)
                        .padding(horizontal = 5.dp),
                    contentAlignment = Alignment.Center
                ) {
                    Text(
                        text = badge,
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onError,
                        fontWeight = FontWeight.Bold,
                        textAlign = TextAlign.Center
                    )
                }
            }
        }

        // 长按菜单：重命名 + 置顶/取消置顶 + 删除（锚定到会话项）
        DropdownMenu(
            expanded = menuOpen,
            onDismissRequest = onDismissMenu,
            shape = RoundedCornerShape(16.dp)
        ) {
            DropdownMenuItem(
                text = { Text("重命名") },
                leadingIcon = {
                    Icon(
                        imageVector = Icons.Filled.Edit,
                        contentDescription = null,
                        modifier = Modifier.size(17.dp)
                    )
                },
                onClick = onRename
            )
            DropdownMenuItem(
                text = { Text(if (conv.pinned) "取消置顶" else "置顶") },
                leadingIcon = {
                    Icon(
                        imageVector = if (conv.pinned) Icons.Outlined.PushPin else Icons.Filled.PushPin,
                        contentDescription = null,
                        modifier = Modifier.size(17.dp)
                    )
                },
                onClick = onPin
            )
            if (isMainConv) {
                // 云端单例：只能清空，不能删除（删了下次进来自动重建，
                // 用户会以为"删除没生效"）。清空保留会话与入口。
                DropdownMenuItem(
                    text = { Text("清空聊天记录", color = MaterialTheme.colorScheme.error) },
                    leadingIcon = {
                        Icon(
                            imageVector = Icons.Filled.Delete,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.error,
                            modifier = Modifier.size(17.dp)
                        )
                    },
                    onClick = onClear
                )
            } else {
                DropdownMenuItem(
                    text = { Text("删除", color = MaterialTheme.colorScheme.error) },
                    leadingIcon = {
                        Icon(
                            imageVector = Icons.Filled.Delete,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.error,
                            modifier = Modifier.size(17.dp)
                        )
                    },
                    onClick = onDelete
                )
            }
        }
    }
}