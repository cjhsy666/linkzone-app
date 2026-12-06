package com.cjhsy.linkzone.ui.chat

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.dp

/**
 * 详情区里一段可能很长的等宽文本：限高滚动；太长时只排头尾，中间一行
 * 「省略 N 行」，底部给「查看全部」。
 *
 * # 为什么是这个形状（来自 dsh-go 的 `LongTextWell`）
 *
 * 直接 `Text(上万行)` 会让这一帧的排版成本爆炸——列表滚动时每一帧都要
 * 重新量一遍文本，掉帧就是这么来的。而「只显示头尾 + 一个省略提示」把
 * 排版量压到常数级，同时保留了两个真正有用的部分：
 *
 *  - **开头**：命令做了什么（`$ npm test`、路径前缀）
 *  - **结尾**：结果与报错（`FAILED`、堆栈最内层）
 *
 * 中间被省掉的部分不是消失了——点「查看全部」能看到，而且**数据本身在
 * 落库时就没有被截断**（见 ChatViewModel.toToolSegment）。
 *
 * # 与旧实现的差别
 *
 * 旧实现是 `take(MAX_RENDER_LINES)`，只留开头。命令的报错恰好总在末尾，
 * 所以那个实现稳定地切掉了用户唯一想看的内容。
 */
@Composable
internal fun ClippedTextWell(
    text: String,
    onSurface: Color,
    title: String,
    modifier: Modifier = Modifier,
    maxHeightDp: Int = DETAIL_MAX_DP,
    ansi: Boolean = false,
    colorFor: (Color) -> Color = { it },
    render: @Composable (String, Color) -> Unit,
) {
    val clip = remember(text, ansi) { clipLongText(text, ansi = ansi) }
    val fg = colorFor(onSurface)
    var showAll by remember { mutableStateOf(false) }

    Column(modifier) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(max = maxHeightDp.dp)
                .clip(RoundedCornerShape(8.dp))
                .background(onSurface.copy(alpha = 0.035f))
                .verticalScroll(rememberScrollState())
        ) {
            Column {
                render(clip.head, fg)
                if (clip.clipped) {
                    TapRow(label = omittedLabel(clip), onClick = { showAll = true })
                    // 续接被切开的颜色：不加这段，尾部会「颜色莫名消失」
                    render(clip.tailSgr + clip.tail, fg)
                }
            }
        }
        if (clip.clipped) {
            Text(
                text = "查看全部（${clip.totalLines} 行）",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.primary,
                modifier = Modifier
                    .align(Alignment.End)
                    .padding(top = 4.dp)
                    .clickable { showAll = true },
            )
        }
    }

    if (showAll) {
        FullTextDialog(
            title = title,
            text = text,
            ansi = ansi,
            onDismiss = { showAll = false },
        )
    }
}

/** 省略了多少：优先说行数（用户是按行思考的），单行超长时才说字数。 */
private fun omittedLabel(clip: ClippedText): String = when {
    clip.hiddenLines > 0 -> "⋯ 省略 ${clip.hiddenLines} 行，点此查看全部"
    clip.hiddenChars > 0 -> "⋯ 省略 ${clip.hiddenChars} 字符，点此查看全部"
    else -> "⋯ 点此查看全部"
}

/**
 * 折叠提示行：可点，整行点击都算。
 *
 * 做成单独的 Composable 而不是内联 Row，是为了让「省略 N 行」在
 * diff / 代码 / ANSI 三种视图里长得完全一样——它们的语义相同，
 * 外观不该有差异。
 */
@Composable
internal fun TapRow(label: String, onClick: () -> Unit) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick)
            .padding(vertical = 6.dp),
        horizontalArrangement = Arrangement.Center,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.primary.copy(alpha = 0.9f),
        )
    }
}

/**
 * 「查看全部」弹窗。
 *
 * 用对话框而不是新页面：工具详情是上下文里的一个附属面板，跳走再回来会让
 * 用户丢掉「我看到第几行」。对话框盖在上面，关掉就回到原位。
 */
@Composable
internal fun FullTextDialog(
    title: String,
    text: String,
    ansi: Boolean,
    onDismiss: () -> Unit,
) {
    // 只数换行，不为标题另建一份逐行字符串列表。
    val lineCount = remember(text) { text.count { it == '\n' } + 1 }
    val body = remember(text, ansi) {
        if (ansi) parseAnsi(text) else listOf(AnsiSpan(text, null))
    }
    val clipboard = LocalClipboardManager.current
    var copied by remember { mutableStateOf(false) }
    AlertDialog(
        onDismissRequest = onDismiss,
        confirmButton = { TextButton(onClick = onDismiss) { Text("关闭") } },
        dismissButton = {
            TextButton(onClick = {
                val plain = if (ansi) AnsiCarry.stripAnsi(text) else text
                clipboard.setText(AnnotatedString(plain))
                copied = true
            }) {
                Text(if (copied) "已复制" else "复制")
            }
        },
        title = {
            Text("$title · $lineCount 行", style = MaterialTheme.typography.titleSmall)
        },
        text = {
            Box(
                Modifier
                    .fillMaxWidth()
                    .heightIn(max = 480.dp)
                    .clip(RoundedCornerShape(8.dp))
                    .background(MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.4f))
                    .verticalScroll(rememberScrollState())
                    .padding(8.dp)
            ) {
                Text(
                    text = ansiSpansToAnnotated(body),
                    style = MaterialTheme.typography.bodySmall.copy(
                        fontFamily = FontFamily.Monospace,
                        lineHeight = MaterialTheme.typography.bodySmall.fontSize * 1.45f,
                    ),
                    color = MaterialTheme.colorScheme.onSurface,
                    softWrap = true,
                )
            }
        },
    )
}
