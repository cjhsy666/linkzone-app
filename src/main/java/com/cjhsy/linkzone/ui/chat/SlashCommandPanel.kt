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
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.AutoAwesome
import androidx.compose.material.icons.filled.Memory
import androidx.compose.material.icons.filled.AddComment
import androidx.compose.material.icons.filled.Extension
import androidx.compose.material.icons.filled.Cloud
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp

/**
 * 斜杠命令面板：贴在输入胶囊正上方。
 *
 * 形态参考 dsh-go 的 `slash_palette.dart` 与常见的命令面板（Slack / Discord）：
 * 图标 + 命令名 + 一行说明，最多 5 行，超出可滚。
 *
 * 不显示分组标题：命令总数通常不到 10 条，分组反而增加视觉噪声。
 * 技能排在最后（kind 字段决定图标），因为它们数量不确定。
 */
@Composable
internal fun SlashCommandPanel(
    commands: List<SlashCommand>,
    onPick: (SlashCommand) -> Unit,
    modifier: Modifier = Modifier,
) {
    if (commands.isEmpty()) return
    Column(
        modifier = modifier
            .fillMaxWidth()
            .padding(horizontal = 12.dp, vertical = 2.dp)
            .clip(RoundedCornerShape(14.dp))
            .background(MaterialTheme.colorScheme.surface)
            .padding(vertical = 4.dp),
    ) {
        LazyColumn(modifier = Modifier.heightIn(max = 260.dp)) {
            items(commands.take(20), key = { it.kind.name + ":" + it.name }) { cmd ->
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clickable { onPick(cmd) }
                        .padding(horizontal = 12.dp, vertical = 9.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Box(
                        modifier = Modifier
                            .size(28.dp)
                            .clip(RoundedCornerShape(8.dp))
                            .background(
                                if (cmd.kind == SlashCommand.Kind.Skill)
                                    MaterialTheme.colorScheme.tertiary.copy(alpha = 0.14f)
                                else MaterialTheme.colorScheme.primary.copy(alpha = 0.12f)
                            ),
                        contentAlignment = Alignment.Center,
                    ) {
                        Icon(
                            imageVector = cmd.icon(),
                            contentDescription = null,
                            tint = if (cmd.kind == SlashCommand.Kind.Skill)
                                MaterialTheme.colorScheme.tertiary
                            else MaterialTheme.colorScheme.primary,
                            modifier = Modifier.size(16.dp),
                        )
                    }
                    Spacer(Modifier.width(10.dp))
                    Column(Modifier.weight(1f)) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text(
                                text = cmd.title,
                                style = MaterialTheme.typography.bodyMedium,
                                fontWeight = FontWeight.Medium,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                            if (cmd.label.isNotBlank() && cmd.label != cmd.name) {
                                Spacer(Modifier.width(6.dp))
                                Text(
                                    text = "/${cmd.name}",
                                    style = MaterialTheme.typography.labelSmall,
                                    fontFamily = FontFamily.Monospace,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                        .copy(alpha = 0.65f),
                                    maxLines = 1,
                                )
                            }
                        }
                        if (cmd.description.isNotBlank()) {
                            Text(
                                text = cmd.description,
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                                    .copy(alpha = 0.8f),
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                    }
                }
            }
        }
    }
}

/** 每个命令的图标：按名字挑，技能统一用星星表示「可执行的东西」 */
private fun SlashCommand.icon(): ImageVector = when (kind) {
    SlashCommand.Kind.Skill -> Icons.Filled.AutoAwesome
    else -> when (name) {
        "compact" -> Icons.Filled.Memory
        "new" -> Icons.Filled.AddComment
        "extensions" -> Icons.Filled.Extension
        "models" -> Icons.Filled.Cloud
        else -> Icons.Filled.AutoAwesome
    }
}
