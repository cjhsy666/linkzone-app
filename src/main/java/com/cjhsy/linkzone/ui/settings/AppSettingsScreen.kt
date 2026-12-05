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
    /** 朗读：语速与音高 */
    onVoice: () -> Unit,
    /** 通知：回复完成提醒 */
    onNotificationPrefs: () -> Unit,
    /** 性能：动画与渲染节流 */
    onPerformance: () -> Unit,
    /** 回复偏好：思考展示与回复语言 */
    onReplyPrefs: () -> Unit,
    /** 隐私：数据导出与清除 */
    onPrivacy: () -> Unit,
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
                SettingsSpotRow(SettingsSpot.LOCAL_SETTINGS, onLocalSettings)
                SettingsSpotRow(SettingsSpot.AI_HUB, onAiHub)
            }
        }

        // ---------- 外观 ----------
        item {
            SettingsGroup(title = "外观") {
                SettingsSpotRow(SettingsSpot.APPEARANCE, onAppearance)
                SettingsSpotRow(SettingsSpot.VOICE_SETTINGS, onVoice)
                SettingsSpotRow(SettingsSpot.NOTIFICATION_SETTINGS, onNotificationPrefs)
                SettingsSpotRow(SettingsSpot.PERFORMANCE, onPerformance)
                SettingsSpotRow(SettingsSpot.REPLY_PREFERENCES, onReplyPrefs)
            }
        }

        // ---------- 数据 ----------
        item {
            SettingsGroup(title = "数据") {
                SettingsSpotRow(SettingsSpot.USAGE_STATS, onStats)
                SettingsSpotRow(SettingsSpot.PRIVACY, onPrivacy)
            }
        }

        // ---------- 连接的其他地方 ----------
        item {
            SettingsGroup(title = "连接") {
                if (!guest) {
                    SettingsSpotRow(SettingsSpot.ACCOUNT, onProfile)
                }
                SettingsSpotRow(SettingsSpot.REMOTE_SERVERS, onRemoteServers)
            }
        }

        // ---------- 关于 ----------
        item {
            SettingsGroup(title = "关于") {
                SettingsSpotRow(SettingsSpot.ABOUT, {})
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

