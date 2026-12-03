package com.cjhsy.linkzone.ui.llm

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
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ArrowBack
import androidx.compose.material.icons.filled.Hub
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp

/**
 * AI 中心聚合页：本地 AI 能力的统一入口。
 *
 * 「LinkZone 平台服务」与「本机 AI 能力」在信息架构上分开：
 * 平台功能（钱包/签到/通知等）走个人中心，本地 AI 相关全部收纳于此，
 * 避免设置页膨胀，也让用户心智清晰。
 */
@Composable
fun AiHubScreen(
    onBack: () -> Unit,
    onNavigate: (String) -> Unit
) {
    Column(
        modifier = Modifier
            .fillMaxSize()
            .padding(horizontal = 20.dp, vertical = 16.dp)
    ) {
        // 顶栏
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            IconButton(onClick = onBack) {
                Icon(
                    imageVector = Icons.Filled.ArrowBack,
                    contentDescription = "返回",
                    tint = MaterialTheme.colorScheme.onSurface
                )
            }
            Text(
                text = "AI 中心",
                style = MaterialTheme.typography.headlineSmall,
                fontWeight = FontWeight.Bold
            )
            Spacer(Modifier.width(48.dp))
        }

        Spacer(Modifier.height(8.dp))

        // 说明
        Text(
            text = "本地 AI 能力：模型服务、智能体、扩展、MCP、搜索、记忆，全部数据仅存于本机。",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.padding(horizontal = 4.dp)
        )

        Spacer(Modifier.height(20.dp))

        // 功能网格（2 列，现代化卡片）
        LazyVerticalGrid(
            columns = GridCells.Fixed(2),
            horizontalArrangement = Arrangement.spacedBy(12.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            items(AiHubSpots) { spot ->
                AiHubCard(
                    spot = spot,
                    onClick = {
                        (spot.destination as? com.cjhsy.linkzone.ui.settings.SettingsDestination.Route)
                            ?.let { onNavigate(it.route) }
                    }
                )
            }
        }
    }
}

/**
 * AI 中心包含的条目 —— **直接筛索引**，不另写一份列表。
 *
 * 之前这里有一个 `aiHubEntries` 字面量列表，标题与设置索引各写一遍。
 * 结果是「AI 中心的卡片叫 X、搜索结果叫 Y」这类漂移，而且新增一项
 * 必须改两个文件。
 */
private val AiHubSpots: List<com.cjhsy.linkzone.ui.settings.SettingsSpot> =
    com.cjhsy.linkzone.ui.settings.SettingsSpot.entries.filter {
        it.group == com.cjhsy.linkzone.ui.settings.SettingsGroupKind.Ai ||
            it == com.cjhsy.linkzone.ui.settings.SettingsSpot.REMOTE_SERVERS ||
            it == com.cjhsy.linkzone.ui.settings.SettingsSpot.USAGE_STATS
    }

/** AI 中心功能卡片 */
@Composable
private fun AiHubCard(
    spot: com.cjhsy.linkzone.ui.settings.SettingsSpot,
    onClick: () -> Unit
) {
    Card(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(18.dp))
            .clickable(onClick = onClick),
        shape = RoundedCornerShape(18.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        elevation = CardDefaults.cardElevation(defaultElevation = 0.dp)
    ) {
        Column(modifier = Modifier.padding(16.dp)) {
            // 图标圆角背景
            Box(
                modifier = Modifier
                    .size(44.dp)
                    .clip(RoundedCornerShape(12.dp))
                    .background(MaterialTheme.colorScheme.primary.copy(alpha = 0.10f)),
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    imageVector = spot.icon,
                    contentDescription = spot.title,
                    tint = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.size(22.dp)
                )
            }
            Spacer(Modifier.height(12.dp))
            Text(
                text = spot.title,
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.SemiBold
            )
            Spacer(Modifier.height(4.dp))
            Text(
                text = spot.subtitle,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 2
            )
        }
    }
}

