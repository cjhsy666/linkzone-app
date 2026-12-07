package com.cjhsy.linkzone.ui.components

import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.unit.dp

/**
 * 全 App 统一的菜单浮层。
 *
 * M3 的 DropdownMenu 默认容器取 `surfaceContainer`（未覆写时是基线的紫灰色），
 * 放在本应用的冷白 / 深蓝背景上会发粉、发紫，和页面明显不搭；默认圆角也只有 4dp。
 *
 * 这里统一成中性浮层：颜色取主题的 `surfaceContainerLow`（浅色近白、深色比背景亮一档），
 * 圆角 14，去掉 tonal 叠加，只留一层柔和阴影。
 */
@Composable
fun LzDropdownMenu(
    expanded: Boolean,
    onDismissRequest: () -> Unit,
    shape: Shape = RoundedCornerShape(14.dp),
    content: @Composable ColumnScope.() -> Unit,
) {
    DropdownMenu(
        expanded = expanded,
        onDismissRequest = onDismissRequest,
        shape = shape,
        containerColor = MaterialTheme.colorScheme.surfaceContainerLow,
        tonalElevation = 0.dp,
        shadowElevation = 6.dp,
        content = content,
    )
}
