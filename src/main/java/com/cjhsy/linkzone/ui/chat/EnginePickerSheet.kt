package com.cjhsy.linkzone.ui.chat

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Cloud
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.ChevronRight
import androidx.compose.material.icons.filled.Dns
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.cjhsy.linkzone.data.model.LlmAgent

/**
 * 对话引擎选择器（顶栏引擎 chip / 抽屉「新建对话」共用）：
 * - ☁️ LinkZone 云端对话：唯一云端入口（服务端代理，走 LinkZone 适配器）
 * - 🤖 本地智能体：用户自建（RikkaHub 式），本机直连 AI 服务商，不依赖服务器
 * - ＋新建/管理智能体：跳转智能体管理页
 *
 * 当前引擎高亮；选中行为由外部决定（新建 or 切换引擎分叉）。
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun EnginePickerSheet(
    localAgents: List<LlmAgent>,
    /** 当前会话是否本地引擎（高亮用） */
    currentIsLocal: Boolean,
    /** 当前本地会话绑定的 agent id（高亮用） */
    currentAgentId: String? = null,
    /**
     * 游客态（未登录）。
     *
     * 注意：**不隐藏**云端与 harness 入口，而是渲染成锁定态。
     *
     * 这个取舍参考 dsh 的「切换主机」：它把「本机 / 远程」两个选项都列出来，
     * 连不上就显示状态而不是消失。隐藏会让新用户根本不知道 App 还有
     * 服务端引擎——而那正是本产品的差异点（服务端工具、跨设备记忆、审批）。
     */
    guest: Boolean = false,
    /** 游客态点了「需要登录」的引擎 → 导航层跳登录页 */
    onRequestLogin: () -> Unit = {},
    /**
     * 服务端智能体列表（harness）。
     *
     * 与 [localAgents] 并列的第二个分组：前者在本机直连 AI 服务商，
     * 后者由 LinkZone 服务器执行（有工具、审批、跨设备记忆）。
     * 未登录时为空——这些智能体属于账号。
     */
    serverAgents: List<com.cjhsy.linkzone.data.remote.HarnessAgent> = emptyList(),
    /** 当前会话是否为服务端智能体（高亮用） */
    currentIsHarness: Boolean = false,
    /** 当前服务端会话绑定的 agentId（高亮用） */
    currentHarnessAgentId: String? = null,
    onPickServer: (com.cjhsy.linkzone.data.remote.HarnessAgent) -> Unit = {},

    /**
     * 远程 harness 服务器（别人的服务器）。空表示还没配置。
     *
     * 与「我的账号」的服务端智能体分开列：它们的 token 不同、服务器不同，
     * 混在一起会让用户以为「同一个智能体在两台机器上」。
     */
    remoteServers: List<com.cjhsy.linkzone.core.host.RemoteServerConfig> = emptyList(),
    /** 已展开的远程服务器 id（按需拉智能体，避免打开选择器就请求所有服务器） */
    expandedRemoteId: String? = null,
    /** 该服务器上可用的智能体（未展开时为空） */
    remoteAgents: List<com.cjhsy.linkzone.data.remote.HarnessAgent> = emptyList(),
    /** 当前是否某个远程会话（高亮用） */
    currentRemoteServerId: String? = null,
    currentRemoteAgentId: String? = null,
    /** 展开/收起某台服务器 */
    onToggleRemote: (serverId: String) -> Unit = {},
    onPickRemote: (serverId: String, agent: com.cjhsy.linkzone.data.remote.HarnessAgent) -> Unit =
        { _, _ -> },
    /** 去配置远程服务器（没有任何一台时显示） */
    onManageRemoteServers: () -> Unit = {},
    /**
     * 段可见性。默认全开（顶栏标题点开的「切换引擎」）。
     *
     * 「抽屉 + 号」会关掉其他通道：当前在本机就只该看到本地智能体，
     * 而不是把云端/远程全列出来让用户再选一次位置。
     *
     * 用三个布尔而不是一个 kind 参数：云端不是独立 kind，它是
     * HostKind.Account 下 id=cloud 的特例，只有一个枚举表达不出来。
     */
    showCloud: Boolean = true,
    showServerAgents: Boolean = true,
    showRemote: Boolean = true,
    showLocal: Boolean = true,
    onPickCloud: () -> Unit,
    onPickLocal: (LlmAgent) -> Unit,
    onManageAgents: () -> Unit,
    onDismiss: () -> Unit
) {
    ModalBottomSheet(
        onDismissRequest = onDismiss,
        // 跳过半展开锚点：内容较高时默认状态会走 partial→expand 两段动画，表现为打开时卡一下
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
        // 关闭 sheet 拖拽手势，避免内层列表 fling 过界与 sheet 拖拽互抢导致跳动；
        // 点空白/返回键仍可关闭
        sheetGesturesEnabled = false
    ) {
        BottomSheetNoOverscroll {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(start = 16.dp, end = 16.dp, bottom = 20.dp)
        ) {
            Text(
                text = "对话引擎",
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.SemiBold,
                modifier = Modifier.padding(start = 4.dp, bottom = 10.dp)
            )

            if (showCloud) {
                // ---------- 入口 1：云端对话 ----------
                // 走 LinkZone 适配器的 IM 管线，消息由框架内的插件/智能体处理。
                EngineRow(
                    title = "LinkZone 云端对话",
                    subtitle = "唯一的 IM 主会话 · 消息由服务端插件处理",
                    selected = !currentIsLocal && !currentIsHarness,
                    locked = guest,
                    onClick = if (guest) onRequestLogin else onPickCloud,
                    leading = {
                        EngineIcon {
                            Icon(
                                imageVector = Icons.Filled.Cloud,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.primary,
                                modifier = Modifier.size(20.dp)
                            )
                        }
                    }
                )

            }
            if (showServerAgents) {
            // ---------- 入口 2：服务端智能体（harness 直连） ----------
            //
            // 与上面的「云端对话」同属账号通道：
            //   · 云端：唯一的 IM 主会话（消息由框架插件处理）
            //   · 服务端智能体：harness 内核，每 agent 一个会话空间，
            //     能调服务端工具/记忆/审批
            // 两者并列展示——用户在一个通道里就能看到「我在这台服务器上
            // 能用的一切」，而不用切两次位置。
            Text(
                text = "我的智能体 · 由服务器执行（SSE 直连）",
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(start = 4.dp, top = 14.dp, bottom = 6.dp)
            )
                when {
                    guest -> Text(
                        text = "登录后可用 · 需要 LinkZone 账号 Token",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(start = 4.dp, top = 2.dp, bottom = 2.dp)
                    )
                    serverAgents.isEmpty() -> Text(
                        text = "没有可用的服务端智能体（需管理员设为公开，或自己创建）",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(start = 4.dp, top = 2.dp, bottom = 2.dp)
                    )
                    else -> LazyColumn(
                        modifier = Modifier.heightIn(max = 200.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        items(serverAgents, key = { it.id }) { agent ->
                            EngineRow(
                                title = agent.name.ifBlank { "未命名智能体" },
                                subtitle = buildString {
                                    append(agent.model.ifBlank { "默认模型" })
                                    if (agent.isPublic) append(" · 公开")
                                    if (agent.ownerId.isNotBlank()) append(" · 我创建的")
                                },
                                selected = currentIsHarness && agent.id == currentHarnessAgentId,
                                onClick = { onPickServer(agent) },
                                leading = {
                                    EngineIcon {
                                        Icon(
                                            imageVector = Icons.Filled.Cloud,
                                            contentDescription = null,
                                            tint = MaterialTheme.colorScheme.tertiary,
                                            modifier = Modifier.size(20.dp)
                                        )
                                    }
                                }
                            )
                        }
                    }
                }

            }
            if (showRemote) {
                // ---------- 入口 3：远程服务器（别人的 LinkZone，admin token） ----------
                //
                // 与「服务端智能体」并列但独立：那组用你的账号 token 调你的服务器，
                // 这组用那台的 admin token 调那台。用户心智上它们是两个地方。
                Text(
                    text = "远程服务器 · 用管理端 Token",
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(start = 4.dp, top = 14.dp, bottom = 6.dp)
                )
                if (remoteServers.isEmpty()) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(12.dp))
                            .clickable(onClick = onManageRemoteServers)
                            .padding(horizontal = 12.dp, vertical = 10.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Icon(
                            imageVector = Icons.Filled.Add,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.size(18.dp)
                        )
                        Spacer(Modifier.width(8.dp))
                        Text(
                            "添加远程服务器",
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.primary
                        )
                    }
                } else {
                    remoteServers.filter { it.enabled }.forEach { server ->
                        val expanded = server.id == expandedRemoteId
                        EngineRow(
                            title = server.name.ifBlank { "未命名服务器" },
                            subtitle = server.baseUrl,
                            selected = currentRemoteServerId == server.id,
                            onClick = { onToggleRemote(server.id) },
                            leading = {
                                EngineIcon {
                                    Icon(
                                        imageVector = if (expanded) Icons.Filled.KeyboardArrowDown
                                        else Icons.Filled.ChevronRight,
                                        contentDescription = null,
                                        tint = MaterialTheme.colorScheme.secondary,
                                        modifier = Modifier.size(20.dp)
                                    )
                                }
                            }
                        )
                        if (expanded) {
                            if (remoteAgents.isEmpty()) {
                                Text(
                                    text = "这台服务器上没有可用智能体（或 token 无效）",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    modifier = Modifier.padding(start = 46.dp, top = 2.dp, bottom = 4.dp)
                                )
                            } else {
                                remoteAgents.forEach { agent ->
                                    Box(Modifier.padding(start = 20.dp)) {
                                        EngineRow(
                                            title = agent.name.ifBlank { "未命名智能体" },
                                            subtitle = agent.model.ifBlank { "默认模型" },
                                            selected = currentRemoteServerId == server.id &&
                                                agent.id == currentRemoteAgentId,
                                            onClick = { onPickRemote(server.id, agent) },
                                            leading = {
                                                EngineIcon {
                                                    Icon(
                                                        imageVector = Icons.Filled.Dns,
                                                        contentDescription = null,
                                                        tint = MaterialTheme.colorScheme.secondary,
                                                        modifier = Modifier.size(18.dp)
                                                    )
                                                }
                                            }
                                        )
                                    }
                                }
                            }
                        }
                    }
                    TextButton(onClick = onManageRemoteServers, modifier = Modifier.padding(start = 4.dp)) {
                        Text("管理远程服务器", style = MaterialTheme.typography.labelSmall)
                    }
                }

            }
            if (showLocal) {
                // ---------- 入口 4：本地智能体（无需登录，始终可用） ----------
                Text(
                    text = "本地智能体 · 直连 AI 服务商（无需登录）",
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(start = 4.dp, top = 14.dp, bottom = 6.dp)
                )
                if (localAgents.isEmpty()) {
                    Text(
                        text = "还没有智能体，点下方按钮创建一个吧",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier
                            .padding(start = 4.dp, top = 4.dp, bottom = 4.dp)
                    )
                } else {
                    LazyColumn(
                        modifier = Modifier.heightIn(max = 320.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        items(localAgents, key = { it.id }) { agent ->
                            EngineRow(
                                title = agent.name.ifBlank { "未命名智能体" },
                                subtitle = agent.chatModelId
                                    ?.let { com.cjhsy.linkzone.ai.provider.ModelRef.decode(it)?.second ?: it }
                                    ?.ifBlank { null }
                                    ?: "默认模型",
                                selected = currentIsLocal && agent.id == currentAgentId,
                                onClick = { onPickLocal(agent) },
                                leading = {
                                    EngineIcon {
                                        Text(
                                            text = agent.avatarEmoji.ifBlank { "🤖" },
                                            fontSize = 18.sp
                                        )
                                    }
                                }
                            )
                        }
                    }
                }

                // ---------- 管理入口 ----------
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(top = 10.dp)
                        .clip(RoundedCornerShape(14.dp))
                        .clickable(onClick = onManageAgents)
                        .padding(horizontal = 12.dp, vertical = 10.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    EngineIcon {
                        Icon(
                            imageVector = Icons.Filled.Add,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.size(20.dp)
                        )
                    }
                    Spacer(Modifier.width(10.dp))
                    Column {
                        Text(
                            text = "新建 / 管理智能体",
                            style = MaterialTheme.typography.bodyLarge,
                            fontWeight = FontWeight.Medium
                        )
                        Text(
                            text = "提示词 · 模型 · 记忆 · 联网 · MCP",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
            }
        }
        }
    }
}

/** 引擎行：圆形图标 + 标题/副标题 + 当前项对勾 */
@Composable
private fun EngineRow(
    title: String,
    subtitle: String,
    selected: Boolean,
    onClick: () -> Unit,
    /** 需要登录才能使用：整行变淡 + 右侧「需登录」徽标 */
    locked: Boolean = false,
    leading: @Composable () -> Unit
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(14.dp))
            .background(
                if (selected) MaterialTheme.colorScheme.primary.copy(alpha = 0.12f)
                else MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.4f)
            )
            .clickable(onClick = onClick)
            .padding(horizontal = 12.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        leading()
        Spacer(Modifier.width(10.dp))
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = title,
                style = MaterialTheme.typography.bodyLarge,
                fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Medium,
                color = if (locked) MaterialTheme.colorScheme.onSurface.copy(alpha = 0.5f)
                else if (selected) MaterialTheme.colorScheme.primary
                else MaterialTheme.colorScheme.onSurface,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            Text(
                text = subtitle,
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
        if (selected) {
            Spacer(Modifier.width(8.dp))
            Icon(
                imageVector = Icons.Filled.CheckCircle,
                contentDescription = "当前引擎",
                tint = MaterialTheme.colorScheme.primary,
                modifier = Modifier.size(18.dp)
            )
        }
    }
}

/** 圆形底色图标容器（与抽屉/会话项视觉统一） */
@Composable
private fun EngineIcon(content: @Composable () -> Unit) {
    Box(
        modifier = Modifier
            .size(36.dp)
            .clip(CircleShape)
            .background(MaterialTheme.colorScheme.primary.copy(alpha = 0.10f)),
        contentAlignment = Alignment.Center
    ) {
        content()
    }
}
