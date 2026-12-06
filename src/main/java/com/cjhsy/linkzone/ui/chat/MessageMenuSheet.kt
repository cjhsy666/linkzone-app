package com.cjhsy.linkzone.ui.chat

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
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Icon
import androidx.compose.material3.ExperimentalMaterial3Api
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
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import coil.compose.AsyncImage

/**
 * 消息长按菜单（对齐 dsh-go 的 `MessageMenuSheet`）。
 *
 * # 为什么换掉 DropdownMenu
 *
 * 旧实现是一个 10 项的 `DropdownMenu`：纯文字、无图标、无预览、无分组。
 * 用户长按后要先读一遍菜单才能确认自己按的是哪条消息——长对话里
 * 位置一偏就可能在错误的消息上执行「删除」。
 *
 * dsh-go 的做法是底部弹层：
 *
 * ```
 * ┌──────────────────────────────┐
 * │ 消息前三行预览（灰、截断）        │  ← 先确认「我按的是这条」
 * ├──────────────────────────────┤
 * │ 复制      ⧉                   │
 * │ 选择文字   ⌇                   │  ← 第一组：对这条消息做什么
 * │ 引用      ❝                   │
 * │ 朗读      🔊                   │
 * ├──────────────────────────────┤
 * │ 会开启一条新的对话                │
 * │ 重新生成   ↻                   │
 * │ 从这里分支  ⑂                   │  ← 第二组：会开新会话
 * │ 编辑重发   ✎                   │
 * ├──────────────────────────────┤
 * │ 删除（红）  🗑                 │  ← 破坏性操作单独放最后
 * └──────────────────────────────┘
 * ```
 *
 * 这个分组不是装饰：dsh-go 把「会新开会话的动作」放在第二组并加一句
 * 说明，因为「分支 / 编辑重发」看着像普通编辑，实际会分叉出一条新的
 * 对话线。不告知就点，用户会以为弄丢了原对话。
 *
 * # 与现有能力对齐
 *
 * 动作列表由调用方按「能力参数」拼装（`canReply` / `canRegenerate` …），
 * 这里只负责**呈现**。菜单显隐仍由 MessageBubble 决定，行为与旧版一致。
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun MessageMenuSheet(
    /** 预览文本：长按那条消息的正文 */
    preview: String,
    /** 预览是图片时传它的可访问 URL；非 null 时走图片预览 */
    previewImageUrl: String? = null,
    /** 图片名（图片预览时显示在右侧） */
    previewImageName: String? = null,
    /** 第一组：对这条消息本身的操作 */
    primary: List<MessageMenuAction>,
    /** 第二组：会产生新版本／新对话的操作（为空则不显示该组） */
    fork: List<MessageMenuAction> = emptyList(),
    /**
     * 第二组的标题。
     *
     * dsh-go 的原话是「会开启一条新的对话」——那是 DSH 的 fork 语义
     * （真的复制出一棵新会话树）。LinkZone 的「编辑重发」是在**同一条会话**
     * 里给这条消息追加一个新版本，原回复保留可回切。
     *
     * 两个语义不一样，标题就不能照抄：写成"会开启新对话"会让用户以为
     * 原对话会被搬走，从而不敢点。
     */
    forkTitle: String = "会生成新版本，原回复保留",
    /** 破坏性操作（删除），单独放最底部 */
    destructive: MessageMenuAction? = null,
    onDismiss: () -> Unit,
) {
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        containerColor = MaterialTheme.colorScheme.surfaceContainerLow,
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                // 动作多时（10 项）可能超过半屏：允许内部滚动而不是被裁掉。
                // dsh-go 用 isScrollControlled + SingleChildScrollView 达到同一效果。
                .verticalScroll(rememberScrollState())
                .padding(start = 20.dp, end = 20.dp, bottom = 24.dp),
        ) {
            // ---------- 预览 ----------
            if (previewImageUrl != null) {
                ImageMenuPreview(url = previewImageUrl, name = previewImageName)
            } else if (preview.isNotBlank()) {
                Text(
                    text = preview,
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 3,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            Spacer(Modifier.height(10.dp))

            // ---------- 第一组 ----------
            MenuGroupCard(primary, onDismiss)

            // ---------- 第二组：会开新会话 ----------
            if (fork.isNotEmpty()) {
                Spacer(Modifier.height(10.dp))
                Text(
                    text = forkTitle,
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(start = 8.dp, bottom = 6.dp),
                )
                MenuGroupCard(fork, onDismiss)
            }

            // ---------- 破坏性操作 ----------
            if (destructive != null) {
                Spacer(Modifier.height(10.dp))
                MenuGroupCard(
                    actions = listOf(destructive),
                    onDismiss = onDismiss,
                    tint = MaterialTheme.colorScheme.error,
                )
            }
        }
    }
}

/** 菜单里的一项：图标 + 标题 +（可选）副标题 + 点击行为。 */
internal data class MessageMenuAction(
    val icon: ImageVector,
    val label: String,
    /** 副标题：说明这个动作的后果，尤其是会分叉的那些 */
    val hint: String? = null,
    val onClick: () -> Unit,
)

/**
 * 图片预览：缩略图 + 文件名。
 *
 * 直接显示预览图而不是「[图片]」文字，是因为长图标消息在
 * 列表里可能只露出一角，缩略图是用户确认目标的唯一可靠线索。
 */
@Composable
private fun ImageMenuPreview(url: String, name: String?) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Box(
            Modifier
                .size(56.dp)
                .clip(RoundedCornerShape(10.dp))
                .background(MaterialTheme.colorScheme.onSurface.copy(alpha = 0.06f))
        ) {
            AsyncImage(
                model = url,
                contentDescription = name ?: "图片",
                contentScale = ContentScale.Crop,
                modifier = Modifier.size(56.dp),
            )
        }
        Spacer(Modifier.width(12.dp))
        Text(
            text = name?.takeIf { it.isNotBlank() } ?: "图片",
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

/**
 * 一组动作：圆角卡片 + 行间细分隔线。
 *
 * 用卡片把「这一组是一类操作」视觉化。dsh-go 的 SheetGroup 是玻璃卡，
 * 这里用 Material 的 surfaceContainerHigh，与项目其余 sheet 风格一致。
 */
@Composable
private fun MenuGroupCard(
    actions: List<MessageMenuAction>,
    onDismiss: () -> Unit,
    tint: Color? = null,
) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(16.dp))
            .background(MaterialTheme.colorScheme.surfaceContainerHigh)
    ) {
        actions.forEachIndexed { index, action ->
            if (index > 0) {
                Box(
                    Modifier
                        .padding(start = 52.dp)
                        .fillMaxWidth()
                        .height(0.5.dp)
                        .background(MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f))
                )
            }
            MenuRow(action, onDismiss, tint)
        }
    }
}

@Composable
private fun MenuRow(action: MessageMenuAction, onDismiss: () -> Unit, tint: Color?) {
    val fg = tint ?: MaterialTheme.colorScheme.onSurface
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable {
                // 先关面板再执行：动作可能开对话框/弹窗，两个浮层叠着会互相遮挡
                onDismiss()
                action.onClick()
            }
            .padding(horizontal = 16.dp, vertical = 14.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(
            action.icon,
            contentDescription = null,
            tint = fg.copy(alpha = 0.75f),
            modifier = Modifier.size(20.dp),
        )
        Spacer(Modifier.width(16.dp))
        Column(Modifier.weight(1f)) {
            Text(
                action.label,
                style = MaterialTheme.typography.bodyLarge,
                color = fg,
            )
            action.hint?.let { hint ->
                Spacer(Modifier.height(2.dp))
                Text(
                    hint,
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
    }
}

/**
 * 菜单预览的文本：去掉 markdown 记号、折叠空行。
 *
 * 为什么不直接显示原文：回复里常见 `## 标题` / `**重点**` / ``` 围栏，
 * 照搬进预览会显得排版坏了，也会让前三行里都是 `**` 而看不到内容。
 *
 * 与 dsh-go 的 `menuPreview` 逐条对齐：
 *  1. 去掉 `**` `__` 和反引号
 *  2. 去掉行首的 `#` 标题记号
 *  3. 连续空行压成一个换行
 */
internal fun menuPreviewText(text: String): String =
    text
        .replace(Regex("\\*\\*|__|`+"), "")
        .replace(Regex("(?m)^\\s{0,3}#{1,6}\\s+"), "")
        .replace(Regex("\\n\\s*\\n+"), "\n")
        .trim()
