package com.cjhsy.linkzone.ui.settings

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.BarChart
import androidx.compose.material.icons.filled.ChevronRight
import androidx.compose.material.icons.filled.Cloud
import androidx.compose.material.icons.filled.Dns
import androidx.compose.material.icons.filled.Hub
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.Palette
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Person
import androidx.compose.material.icons.filled.SmartToy
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp

/**
 * 设置中心（抽屉右下角 ⚙ 的落点）。
 *
 * # 与 [SettingsScreen] 的分工
 *
 * | 页面 | 管什么 | 入口 |
 * |---|---|---|
 * | 本页（AppSettingsScreen） | 应用级：分组入口 + 关于 | 抽屉 ⚙ |
 * | [SettingsScreen] | 本机设置：模型服务、工具、智能体、历史保留 | 本页「本机设置」 |
 * | 我的（ProfileScreen） | 账号：资料、钱包、签到、退出 | 抽屉左侧头像 / 本页「我的账号」 |
 *
 * # 为什么不再把头像单列在底部栏
 *
 * dsh-go 的底部栏只有「当前主机 + 全部功能 + 设置」三个键，没有头像——
 * 身份信息已经在胶囊的左侧图标里了（点它看详情）。抽屉底部再留一个
 * 头像按钮，等于同一行表达两遍「我是谁」。
 */
@Composable
fun AppSettingsScreen(
    onBack: () -> Unit,
    /** 本机设置：模型服务 / 工具 / 智能体 */
    onLocalSettings: () -> Unit,
    /** AI 中心：技能、MCP、搜索、记忆、工作区 */
    onAiHub: () -> Unit,
    /** 我的账号 */
    onProfile: () -> Unit,
    /** 远程服务器管理 */
    onRemoteServers: () -> Unit,
    /** 用量统计 */
    onStats: () -> Unit,
    /** 外观：深色模式与动态取色 */
    onAppearance: () -> Unit,
    /** 设置搜索：跨页面查找设置项 */
    onSearchSettings: () -> Unit,
    /** 是否已登录：游客态隐藏账号相关入口（点了会 401） */
    guest: Boolean = false,
) {
    LazyColumn(
        modifier = Modifier
            .fillMaxSize()
            .safeDrawingPadding(),
        verticalArrangement = Arrangement.spacedBy(12.dp),
        contentPadding = androidx.compose.foundation.layout.PaddingValues(
            horizontal = 20.dp,
            vertical = 16.dp
        )
    ) {
        item {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = "设置",
                    style = MaterialTheme.typography.headlineSmall,
                    fontWeight = FontWeight.Bold
                )
                TextButton(onClick = onBack) { Text("返回") }
            }
        }

        // ---------- 搜索：设置项多了之后，「这项在哪一页」比翻页更贵 ----------
        item {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(14.dp))
                    .background(MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.4f))
                    .clickable(onClick = onSearchSettings)
                    .padding(horizontal = 14.dp, vertical = 13.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Icon(
                    imageVector = Icons.Filled.Search,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.size(19.dp),
                )
                Spacer(Modifier.width(10.dp))
                Text(
                    text = "搜索设置",
                    style = MaterialTheme.typography.bodyLarge,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }

        // ---------- 本机与 AI 能力 ----------
        item {
            SettingsGroup(title = "本机") {
                SettingsRow(
                    icon = Icons.Filled.SmartToy,
                    title = "本机设置",
                    desc = "模型服务、本地智能体、工具与历史保留",
                    onClick = onLocalSettings
                )
                SettingsRow(
                    icon = Icons.Filled.Hub,
                    title = "AI 中心",
                    desc = "技能、MCP 服务器、联网搜索、长期记忆、代码工作区",
                    onClick = onAiHub
                )
                SettingsRow(
                    icon = Icons.Filled.BarChart,
                    title = "用量统计",
                    desc = "Token 用量、请求数与每日趋势",
                    onClick = onStats
                )
            }
        }

        // ---------- 外观 ----------
        item {
            SettingsGroup(title = "外观") {
                SettingsRow(
                    icon = Icons.Filled.Palette,
                    title = "外观",
                    desc = "深色模式、动态取色",
                    onClick = onAppearance
                )
            }
        }

        // ---------- 连接的其他地方 ----------
        item {
            SettingsGroup(title = "连接") {
                if (!guest) {
                    SettingsRow(
                        icon = Icons.Filled.Person,
                        title = "我的账号",
                        desc = "个人资料、钱包、签到",
                        onClick = onProfile
                    )
                }
                SettingsRow(
                    icon = Icons.Filled.Dns,
                    title = "远程服务器",
                    desc = "用别人的 LinkZone 服务器上的智能体",
                    onClick = onRemoteServers
                )
            }
        }

        // ---------- 关于 ----------
        item {
            SettingsGroup(title = "关于") {
                SettingsRow(
                    icon = Icons.Filled.Info,
                    title = "关于",
                    desc = "LinkZone · 本地优先的 AI 助手",
                    onClick = {}
                )
            }
        }
    }
}

@Composable
private fun SettingsGroup(
    title: String,
    content: @Composable () -> Unit,
) {
    Column {
        Text(
            text = title,
            style = MaterialTheme.typography.labelMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.7f),
            modifier = Modifier.padding(start = 8.dp, bottom = 6.dp)
        )
        Card(
            modifier = Modifier.fillMaxWidth(),
            shape = RoundedCornerShape(20.dp),
            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
            elevation = CardDefaults.cardElevation(defaultElevation = 0.dp)
        ) {
            Column(modifier = Modifier.padding(vertical = 4.dp)) {
                content()
            }
        }
    }
}

@Composable
private fun SettingsRow(
    icon: ImageVector,
    title: String,
    desc: String,
    onClick: () -> Unit,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick)
            .padding(horizontal = 14.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Box(
            modifier = Modifier
                .size(34.dp)
                .clip(CircleShape)
                .background(MaterialTheme.colorScheme.primary.copy(alpha = 0.10f)),
            contentAlignment = Alignment.Center
        ) {
            Icon(
                imageVector = icon,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.primary,
                modifier = Modifier.size(18.dp)
            )
        }
        Spacer(Modifier.width(12.dp))
        Column(Modifier.weight(1f)) {
            Text(
                text = title,
                style = MaterialTheme.typography.bodyLarge,
                color = MaterialTheme.colorScheme.onSurface
            )
            Text(
                text = desc,
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.75f),
                maxLines = 1
            )
        }
        Icon(
            imageVector = Icons.Filled.ChevronRight,
            contentDescription = null,
            tint = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.4f),
            modifier = Modifier.size(18.dp)
        )
    }
}
