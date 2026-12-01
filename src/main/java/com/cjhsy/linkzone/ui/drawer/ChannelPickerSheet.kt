package com.cjhsy.linkzone.ui.drawer

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Cloud
import androidx.compose.material.icons.filled.Dns
import androidx.compose.material.icons.filled.PhoneAndroid
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.cjhsy.linkzone.core.host.HostKind
import com.cjhsy.linkzone.core.host.HostRef
import com.cjhsy.linkzone.core.host.RemoteServerConfig

/**
 * 运行位置选择器：点抽屉底部的通道胶囊弹出。
 *
 * # 为什么放在 MainScreen 根层而不是抽屉内
 *
 * 抽屉是 `ModalNavigationDrawer` 的 `drawerContent`，它的绘制被限制在
 * 抽屉自己的图层里。在里面开 `ModalBottomSheet` 会被抽屉的 scrim 与
 * 裁剪遮住——实测表现是「点了没反应」，其实是弹层画在了看不见的地方。
 *
 * `EnginePickerSheet` 同样是在 MainScreen 根层渲染，这里沿用同一做法。
 *
 * # 为什么不是三个并排胶囊
 *
 * 并排时未选中的两个常年是灰的，用户容易误以为「另外两个坏了」。
 * 当前状态只需要一个答案，切换是低频动作，收进弹层。
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ChannelPickerSheet(
    activeHost: HostRef?,
    guest: Boolean,
    remoteServers: List<RemoteServerConfig>,
    onPick: (HostRef) -> Unit,
    onManageRemote: () -> Unit,
    onRequestLogin: () -> Unit,
    onDismiss: () -> Unit,
) {
    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
    ) {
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
                selected = activeHost?.kind == HostKind.Local,
                onClick = { onPick(HostRef.LocalChannel) },
            )

            ChannelOption(
                icon = Icons.Filled.Cloud,
                tint = MaterialTheme.colorScheme.tertiary,
                title = "我的账号",
                desc = if (guest) "登录后可用" else "云端对话 + 服务端智能体",
                selected = activeHost?.kind == HostKind.Account,
                locked = guest,
                onClick = {
                    if (guest) onRequestLogin() else onPick(HostRef.AccountChannel)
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
                remoteServers.size == 1 -> {
                    val server = remoteServers.first()
                    ChannelOption(
                        icon = Icons.Filled.Dns,
                        tint = MaterialTheme.colorScheme.secondary,
                        title = server.name.ifBlank { "远程服务器" },
                        desc = server.baseUrl,
                        selected = activeHost?.kind == HostKind.Remote &&
                            activeHost.serverId == server.id,
                        onClick = { onPick(HostRef.remoteChannel(server.id)) },
                    )
                }

                // 多台：逐台列出
                else -> remoteServers.forEach { server ->
                    ChannelOption(
                        icon = Icons.Filled.Dns,
                        tint = MaterialTheme.colorScheme.secondary,
                        title = server.name.ifBlank { server.baseUrl },
                        desc = server.baseUrl,
                        selected = activeHost?.kind == HostKind.Remote &&
                            activeHost.serverId == server.id,
                        onClick = { onPick(HostRef.remoteChannel(server.id)) },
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
    icon: ImageVector,
    tint: Color,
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
        androidx.compose.foundation.layout.Box(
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
