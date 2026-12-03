package com.cjhsy.linkzone.ui.settings

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.unit.dp

/**
 * 设置行 —— 标题/描述/图标全部取自 [SettingsSpot]。
 *
 * # 为什么要单独抽出来
 *
 * 「页面标题」和「搜索索引」必须是同一份数据。原先页面里手写
 * `title = "本机设置"`、索引里再写一遍，改一处忘一处就会出现
 * 「页面叫 A、搜出来是 B」，或者更糟：新增了设置项但搜索里没有。
 *
 * 现在页面只写 [SettingsSpot] 的枚举名，文字从索引来。
 *
 * # 两种视觉
 *
 * 卡片内（设置页的主列表）用主色圆形图标；搜索页与独立页面用中性方块。
 * 两处同源，只是容器不同。
 */
@Composable
internal fun SettingsSpotRow(
    spot: SettingsSpot,
    onClick: () -> Unit,
    /** 卡片内用主色圆形图标；列表/搜索页用中性方块 */
    primaryCircle: Boolean = true,
    /** 搜索页传入查询词，标题里的命中片段会被标成主色 */
    highlight: String = "",
    modifier: Modifier = Modifier,
) {
    Row(
        modifier = modifier
            .fillMaxWidth()
            .clickable(onClick = onClick)
            .padding(horizontal = 14.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (primaryCircle) {
            Box(
                modifier = Modifier
                    .size(34.dp)
                    .clip(CircleShape)
                    .background(MaterialTheme.colorScheme.primary.copy(alpha = 0.10f)),
                contentAlignment = Alignment.Center,
            ) {
                Icon(
                    imageVector = spot.icon,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.size(18.dp),
                )
            }
        } else {
            Box(
                modifier = Modifier
                    .size(36.dp)
                    .clip(RoundedCornerShape(10.dp))
                    .background(MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.5f)),
                contentAlignment = Alignment.Center,
            ) {
                Icon(
                    imageVector = spot.icon,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.size(19.dp),
                )
            }
        }
        Spacer(Modifier.width(12.dp))
        Column(Modifier.weight(1f)) {
            if (highlight.isBlank()) {
                Text(
                    text = spot.title,
                    style = MaterialTheme.typography.bodyLarge,
                    color = MaterialTheme.colorScheme.onSurface,
                )
            } else {
                HighlightedText(
                    text = spot.title,
                    query = highlight,
                    style = MaterialTheme.typography.bodyLarge,
                )
            }
            Spacer(Modifier.height(1.dp))
            Text(
                text = spot.subtitle,
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.78f),
                maxLines = 2,
            )
        }
    }
}
