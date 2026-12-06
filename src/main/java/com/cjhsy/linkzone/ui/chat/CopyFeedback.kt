package com.cjhsy.linkzone.ui.chat

import android.widget.Toast
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.delay

/**
 * 「复制」的反馈（对齐 dsh-go）。
 *
 * # dsh-go 的做法
 *
 * 核心是一条 `copyMessage`：
 *
 * ```dart
 * Future<void> copyMessage(context, text, {bool toast = true}) async {
 *   Feel.tap();                    // 轻触感
 *   await Clipboard.setData(...);
 *   if (toast) messenger?.showBriefNotice(l10n.commonCopied);   // 「已复制」
 * }
 * ```
 *
 * 但消息底下的操作行**不弹提示**，而是让图标原地变成 ✓：
 *
 * ```dart
 * void _copy() {
 *   copyMessage(context, widget.text(), toast: false);
 *   setState(() => _copied = true);
 *   Future.delayed(Duration(milliseconds: 1400), () => setState(() => _copied = false));
 * }
 * ```
 *
 * 为什么分成两种：
 *
 * - **操作行在手指旁边**。图标变 ✓ 是「就在按下处」的反馈；
 *   弹底部提示反而要人抬头去找，比没有更烦。
 * - **长按菜单在屏幕底部**，且点完菜单就消失。没有提示的话
 *   用户根本不知道复制成没成功。
 *
 * # LinkZone 旧实现的问题
 *
 * 只有 `clipboard.setText(...)` 一行，**零反馈**。用户要么去粘贴
 * 试一下，要么只能相信它。这里补上。
 */

/**
 * 复制后 ✓ 停留时长。与 dsh-go 的 1400ms 一致。
 *
 * internal 而不仅是 private：单测要引用同一个来源，避免
 * 「测试写 1400、实现改成 1200」这类假绿灯。
 */
internal const val COPY_HOLD_MS = 1400L

/** 复制成功后的提示文案，同时也是 ✓ 图标的无障碍描述。 */
internal const val COPY_DONE_LABEL = "已复制"

/**
 * 该不该额外弹「已复制」提示。
 *
 * # 这条规则为什么需要被测
 *
 * 它不是随手写的开关，而是 dsh-go 两套反馈的分界：
 *
 * · 操作行**有**原地反馈（图标变 ✓）→ 不弹提示
 *   两个反馈同时出现，同一个动作被报告两次。而且操作行就在指尖，
 *   底部再冒一条只会让人抬眼去找。
 * · 长按菜单**没有**原地反馈（菜单点完即关闭）→ 弹提示
 *   不弹的话用户无从知道复制成没成功。
 *
 * @param showCopyButtonState 该处是否有「图标变 ✓」这种原地反馈
 */
internal fun shouldToast(showCopyButtonState: Boolean): Boolean = !showCopyButtonState

/**
 * 复制文本 + 触感（可选底部提示）。
 *
 * 触感先于剪贴板写入触发：`setText` 走一次 IPC，实测有几十毫秒延迟，
 * 先给触感用户才确认「按到了」。
 *
 * @param toast 是否额外弹底部「已复制」。操作行传 false（它自己会变 ✓），
 *              长按菜单传 true（菜单会关闭，需要独立确认）。
 */
@Composable
internal fun rememberCopyAction(toast: Boolean = false): (String) -> Unit {
    val clipboard = LocalClipboardManager.current
    val haptic = LocalHapticFeedback.current
    val context = LocalContext.current
    return remember(clipboard, haptic, context, toast) {
        { text: String ->
            runCatching { haptic.performHapticFeedback(HapticFeedbackType.ContextClick) }
            clipboard.setText(AnnotatedString(text))
            if (toast) {
                // 用系统 Toast 而不是 Snackbar：项目各页面没有统一的
                // Scaffold/SnackbarHost，Toast 是不引入宿主就能用的最小方案，
                // 且项目里已有「链接已复制」用 Toast 的先例。
                Toast.makeText(context, COPY_DONE_LABEL, Toast.LENGTH_SHORT).show()
            }
        }
    }
}

/**
 * 带「复制 → ✓」原地切换的图标按钮。
 *
 * # 为什么用 AnimatedContent 而不是直接换 icon
 *
 * 图标原地突变读起来像「按钮闪了一下」。从 0.7 放大淡入过来，
 * 才是「它变成了 ✓」。dsh-go 的 `swap()` 也是
 * `FadeTransition + ScaleTransition(0.7 → 1.0)`。
 *
 * # 复位用 LaunchedEffect 而非点击里 delay
 *
 * `delay` 写在 onClick 里会在组件已离开组合后继续跑（例如用户马上
 * 切走会话），那时写 state 是往一个已销毁的 scope 上写。
 * `LaunchedEffect(copied)` 随组合销毁自动取消。
 *
 * @param text 复制时才算文本。传 lambda 而不是 String：流式期间这条
 *             气泡每 40~140ms 重组一次，提前拼全文是纯浪费。
 * @param label 无障碍描述。复制瞬间变成「已复制」，让读屏用户也能
 *              得到反馈（视觉上的 ✓ 对读屏不可见）。
 */
@Composable
internal fun CopyIconButton(
    text: () -> String,
    modifier: Modifier = Modifier,
    icon: ImageVector = Icons.Filled.ContentCopy,
    label: String = "复制",
    iconSize: Dp = 16.dp,
    buttonSize: Dp = 28.dp,
    tint: Color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.8f),
) {
    var copied by remember { mutableStateOf(false) }
    LaunchedEffect(copied) {
        if (copied) {
            delay(COPY_HOLD_MS)
            copied = false
        }
    }
    val copy = rememberCopyAction(toast = false)

    IconButton(
        onClick = {
            copy(text())
            copied = true
        },
        modifier = modifier.then(Modifier.size(buttonSize)),
    ) {
        AnimatedContent(
            targetState = copied,
            transitionSpec = {
                (fadeIn(tween(120)) + scaleIn(tween(120), initialScale = 0.7f)) togetherWith
                    (fadeOut(tween(90)) + scaleOut(tween(90), targetScale = 0.7f))
            },
            label = "copyIcon",
        ) { isCopied ->
            Icon(
                imageVector = if (isCopied) Icons.Filled.Check else icon,
                contentDescription = if (isCopied) COPY_DONE_LABEL else label,
                tint = if (isCopied) MaterialTheme.colorScheme.primary else tint,
                modifier = Modifier.size(iconSize),
            )
        }
    }
}
