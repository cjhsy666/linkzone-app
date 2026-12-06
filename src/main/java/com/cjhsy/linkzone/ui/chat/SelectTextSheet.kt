package com.cjhsy.linkzone.ui.chat

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.text.selection.SelectionState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.FormatQuote
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.cjhsy.linkzone.ui.chat.md.MarkdownContent
import kotlinx.coroutines.delay

/**
 * 「选择文字」面板（对齐 dsh-go 的 `_SelectTextSheet`）。
 *
 * # 为什么不再用「自由复制」
 *
 * 旧实现是给消息气泡换一个模式：点「自由复制」后整条消息变成
 * `SelectionContainer`，再点空白退出。
 *
 * 问题有三层，都来自「在原位改模式」：
 *
 *   1. **没有可见的状态**。进入后界面上唯一的差别是能划选了，
 *      用户不知道自己在什么模式里，也不知道怎么退出。
 *   2. **退出方式不可发现**。退出是「点空白」，但点气泡里的文字
 *      也会退出 —— 想调整选区时一按就没了。
 *   3. **和长按冲突**。划选靠长按起手，而长按在正常模式下弹菜单。
 *      模式切换是为了让这两件事不打架，代价是整条消息的交互都变了。
 *
 * 面板把这件事挪进一个独立空间：
 *
 *     ┌────────────────────────────┐
 *     │ 选择文字        全部复制   │
 *     ├────────────────────────────┤
 *     │  消息正文（可自由划选）     │
 *     │                            │
 *     ├────────────────────────────┤
 *     │  [ 引用选中 ]  ← 有选中才出现│
 *     └────────────────────────────┘
 *
 * 划选就是普通的划选，关面板就是普通的关面板（下滑 / 点遮罩），
 * 原位交互一点没变。
 *
 * # 和「复制」的分工
 *
 *   · **复制**：一次拿到整条正文，零交互。九成情况下这就是想要的
 *   · **选择文字**：需要其中一段（引用、贴到别处、查证）。多一层
 *     面板，换来精确定位和「引用选中」
 *
 * 所以两个都留，不是重复 —— 但旧的「自由复制」把第二件事做得
 * 半成品（不能引用、状态不可见），现在才补齐。
 *
 * @param text 面板里展示与复制的原文（markdown 源码，不是去记号文本）
 * @param markdown true 时按 markdown 渲染（AI 回复 / 富文本用户消息），
 *        false 时按纯文本直出（提示、命令等）
 * @param onCopyAll 复制整条正文
 * @param onQuote 引用选中片段；null 时不显示该按钮（云端 IM 没有引用段落）
 * @param onDismiss 关闭面板
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun SelectTextSheet(
    text: String,
    markdown: Boolean,
    onCopyAll: () -> Unit,
    onQuote: ((String) -> Unit)? = null,
    onDismiss: () -> Unit,
) {
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        containerColor = MaterialTheme.colorScheme.surfaceContainerLow,
    ) {
        Column(Modifier.fillMaxWidth()) {
            // ---------- 头部：标题 + 全部复制 ----------
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(start = 20.dp, end = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    text = "选择文字",
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.SemiBold,
                    modifier = Modifier.weight(1f),
                )
                TextButton(onClick = onCopyAll) {
                    Icon(
                        imageVector = Icons.Filled.ContentCopy,
                        contentDescription = null,
                        modifier = Modifier.size(16.dp),
                    )
                    Spacer(Modifier.width(6.dp))
                    Text("全部复制", style = MaterialTheme.typography.labelMedium)
                }
            }
            HorizontalDivider(
                thickness = 0.5.dp,
                color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f),
            )

            // ---------- 正文：可划选 ----------
            //
            // SelectionState 由我们自己持有，才能在「有选中」时露出
            // 引用按钮。`selectedTexts` 是公开 API（Compose 1.6+），
            // 不需要 internal 的 getSelectedText。
            val selection = remember { SelectionState() }
            // selectedTexts 不是 snapshot state（内部用 mutableStateList
            // 但读法并不触发重组），所以用轮询把「有没有选中」同步到本地
            // 状态。120ms 足够跟手，也比每次选区变化都重组整块便宜。
            var selectedText by remember { mutableStateOf("") }
            LaunchedEffect(selection) {
                while (true) {
                    val t = selection.selectedTexts.joinToString("\n") { it.text }
                    if (t != selectedText) selectedText = t
                    delay(120)
                }
            }

            // 位置参数：公开重载是 (selectionState, modifier, content)。
            // 命名参数写 `selection =` 编译不过 —— 公开签名里没有这个参数名。
            SelectionContainer(
                selection,
                Modifier
                    .weight(1f, fill = false)
                    .heightIn(max = 420.dp)
                    .verticalScroll(rememberScrollState())
                    .padding(horizontal = 20.dp, vertical = 12.dp),
            ) {
                if (markdown) {
                    MarkdownContent(
                        markdown = text,
                        textColor = MaterialTheme.colorScheme.onSurface,
                        linkColor = MaterialTheme.colorScheme.primary,
                        fillWidth = true,
                    )
                } else {
                    Text(
                        text = text,
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurface,
                    )
                }
            }

            // ---------- 底部：引用选中 ----------
            //
            // 没有选中就整行不出现：一个永远灰着的按钮比没有更让人困惑
            // （用户会以为坏了）。有选中时它同时充当「你选中了 N 个字」的
            // 反馈 —— 在面板里划选本来就没有别的地方能确认选对了。
            if (onQuote != null && selectedText.isNotBlank()) {
                HorizontalDivider(
                    thickness = 0.5.dp,
                    color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f),
                )
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 12.dp, vertical = 8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        text = "已选 ${selectedText.length} 字",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier
                            .weight(1f)
                            .padding(start = 8.dp),
                    )
                    TextButton(onClick = { onQuote(selectedText) }) {
                        Icon(
                            imageVector = Icons.Filled.FormatQuote,
                            contentDescription = null,
                            modifier = Modifier.size(16.dp),
                        )
                        Spacer(Modifier.width(6.dp))
                        Text("引用选中", style = MaterialTheme.typography.labelMedium)
                    }
                }
            }

            Spacer(Modifier.height(12.dp))
        }
    }
}
