package com.cjhsy.linkzone.ui.chat

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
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
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.CheckBox
import androidx.compose.material.icons.filled.CheckBoxOutlineBlank
import androidx.compose.material.icons.filled.HelpOutline
import androidx.compose.material.icons.filled.RadioButtonChecked
import androidx.compose.material.icons.filled.RadioButtonUnchecked
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.LocalTextStyle
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.ime

/**
 * ask_user 追问作答卡（HITL 浮层，对齐 dsh-go 的 `QuestionCard`）。
 *
 * 模型调用 `ask_user` 后生成挂起，这张卡浮在输入栏上方收集答案，
 * 提交后以 `{问题id: 答案}` 回传工具。
 *
 * # 键盘遮挡（本次修复的核心）
 *
 * 卡片原先直接放在带 `.imePadding()` 的 Column 里，高度不设上限。
 * 键盘弹起后 Column 可用高度骤减，而无 weight 的子项仍按自身高度
 * 排列——**超出部分会画到 Column 边界之外，也就是键盘后面**。
 * 表现为「输入时卡片不往上跑，反而被键盘挡住」，且题目越多越严重。
 *
 * 修法是把卡片改成三段式：头部固定、题目区可滚、按钮固定。
 * 高度上限按「屏幕高 - 键盘高 - 顶栏/输入栏」算，键盘越高卡片越矮，
 * 但按钮永远在可见区里。
 *
 * # 视觉（对齐 dsh-go 的 question_card.dart）
 *
 * ```
 * ┌────────────────────────────────┐
 * │ ? 智能体需要补充信息      跳过 │  头部固定，底部一条细线
 * ├────────────────────────────────┤
 * │ 1 · 多选                       │  题目区：可滚动
 * │ 你希望偏重哪方面？             │
 * │ ▢ 性能  □ 可读性  ▣ 兼容性     │  整行可点，单选/复选图标
 * │ ＋ 自定义答案                  │  展开后才出现输入框
 * │ 2                              │
 * │ 还有补充吗？                   │
 * │ [ 输入框 ]                     │  无选项的题默认展开
 * ├────────────────────────────────┤
 * │          [ 提交回答 ]          │  底部固定，答全才可点
 * └────────────────────────────────┘
 * ```
 */

/**
 * 卡片高度上限。
 *
 * @param screenHeightDp 当前屏幕高度
 * @param imeHeight 键盘高度，0 表示没弹起
 */
internal fun askUserCardMaxHeight(screenHeightDp: Int, imeHeight: Dp): Dp {
    // 顶栏约 56 + 输入胶囊约 64 + 上下留白约 24。
    // 这个估算宁可偏大一点：算小了卡片会矮得难用，
    // 算大了只是多留点白——而溢出到键盘后面才是真问题。
    val chrome = 144.dp
    val usable = screenHeightDp.dp - imeHeight - chrome
    // 再用 0.78 给消息区留一截：用户回答时往往要回看上下文，
    // 卡片吃满全屏会让人找不到「刚才在聊什么」。
    return (usable.coerceAtLeast(160.dp) * 0.78f).coerceAtLeast(140.dp)
}

/**
 * 这道题算不算已经作答。
 *
 * 选项或自定义文本任一非空即可。提交按钮用它逐题判断，
 * 避免像旧实现那样允许提交「（未作答）」。
 */
internal fun hasAskAnswer(picked: Collection<String>, custom: String?): Boolean =
    picked.isNotEmpty() || !custom.isNullOrBlank()

/**
 * 把一道题的选项与自定义文本拼成一个答案字符串。
 *
 * 两者都有时用「、」连接，顺序是先选项后手填——用户先点选项再补充，
 * 读起来与操作顺序一致。
 */
internal fun composeAskAnswer(picked: Collection<String>, custom: String?): String {
    val typed = custom?.trim().orEmpty()
    return (picked.toList() + listOfNotNull(typed.ifBlank { null })).joinToString("、")
}

@Composable
internal fun AskUserAnswerCard(
    prompt: AskUserPrompt,
    onSubmit: (Map<String, String>) -> Unit,
    onSkip: () -> Unit,
) {
    // 题目 id → 已选选项集合（single 为 0/1 项，multi 可多项）
    val selections = remember(prompt) { mutableStateMapOf<String, Set<String>>() }
    // 题目 id → 自定义文本
    val customs = remember(prompt) { mutableStateMapOf<String, String>() }
    // 题目 id → 自定义输入是否展开。
    // 没有选项的题默认展开：它就是唯一的作答方式，藏着反而要用户多找一步。
    val customOpen = remember(prompt) {
        mutableStateMapOf<String, Boolean>().apply {
            prompt.questions.forEach { put(it.id, it.options.isEmpty()) }
        }
    }

    // 键盘高度：卡片限高的关键输入。
    // 屏幕高从 LocalConfiguration 取（不含 ime），键盘高从 insets 取。
    val density = LocalDensity.current
    val screenHeightDp = LocalConfiguration.current.screenHeightDp
    val imeHeight = with(density) { WindowInsets.ime.getBottom(this).toDp() }
    val maxHeight = askUserCardMaxHeight(screenHeightDp, imeHeight)

    // 每题都答了才允许提交。
    // 读 mutableStateMap 的 key 会订阅该 key，输入或点击都会触发重组。
    val complete = prompt.questions.all { q ->
        hasAskAnswer(selections[q.id].orEmpty(), customs[q.id])
    }

    Surface(
        color = MaterialTheme.colorScheme.surface,
        contentColor = MaterialTheme.colorScheme.onSurface,
        shape = RoundedCornerShape(18.dp),
        shadowElevation = 3.dp,
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 12.dp, vertical = 4.dp),
    ) {
        Column(Modifier.heightIn(max = maxHeight)) {
            // ---------- 头部：固定 ----------
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(start = 14.dp, end = 6.dp, top = 10.dp, bottom = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Icon(
                    imageVector = Icons.Filled.HelpOutline,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.size(18.dp),
                )
                Spacer(Modifier.width(8.dp))
                Text(
                    text = titleFor(prompt.questions.size),
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.SemiBold,
                    modifier = Modifier.weight(1f),
                )
                TextButton(onClick = onSkip) {
                    Text("跳过", style = MaterialTheme.typography.labelMedium)
                }
            }
            HorizontalDivider(
                thickness = 0.5.dp,
                color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f),
            )

            // ---------- 题目区：可滚动 ----------
            //
            // weight(fill = false)：内容不超过限高时按内容高度，
            // 超过时压缩到剩余空间并在内部滚动——按钮因此永远可见。
            Column(
                modifier = Modifier
                    .weight(1f, fill = false)
                    .verticalScroll(rememberScrollState())
                    .padding(horizontal = 14.dp, vertical = 12.dp),
                verticalArrangement = Arrangement.spacedBy(18.dp),
            ) {
                prompt.questions.forEachIndexed { index, q ->
                    AskQuestionBlock(
                        index = if (prompt.questions.size > 1) index + 1 else null,
                        question = q,
                        picked = selections[q.id].orEmpty(),
                        custom = customs[q.id].orEmpty(),
                        customExpanded = customOpen[q.id] == true,
                        onToggleOption = { opt ->
                            val isSel = opt in (selections[q.id] ?: emptySet())
                            if (q.selectionType == "single") {
                                // 单选：再点已选中的项 = 取消；点别的项 = 换选。
                                if (isSel) {
                                    selections[q.id] = emptySet()
                                } else {
                                    selections[q.id] = setOf(opt)
                                    // 选了选项就收起自填。否则两份答案会一起提交，
                                    // 用户以为只选了一项，却连手填内容也带了上去
                                    // （dsh-go 在同一位置有同样的处理）。
                                    customs[q.id] = ""
                                    customOpen[q.id] = false
                                }
                            } else {
                                val current = selections[q.id] ?: emptySet()
                                selections[q.id] = if (isSel) current - opt else current + opt
                            }
                        },
                        onToggleCustom = { customOpen[q.id] = !(customOpen[q.id] ?: false) },
                        onCustomChange = { customs[q.id] = it },
                    )
                }
            }

            HorizontalDivider(
                thickness = 0.5.dp,
                color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f),
            )

            // ---------- 底部：固定 ----------
            Button(
                onClick = {
                    val answers = prompt.questions.associate { q ->
                        q.id to composeAskAnswer(selections[q.id].orEmpty(), customs[q.id])
                    }
                    onSubmit(answers)
                },
                enabled = complete,
                shape = RoundedCornerShape(12.dp),
                colors = ButtonDefaults.buttonColors(
                    containerColor = MaterialTheme.colorScheme.primary,
                ),
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 14.dp, vertical = 10.dp)
                    .height(42.dp),
            ) {
                Text("提交回答", style = MaterialTheme.typography.labelLarge)
            }
        }
    }
}

/** 标题：单题说「一个问题」，多题报数量（对齐 dsh-go 的 chatQuestionsTitle）。 */
private fun titleFor(count: Int): String =
    if (count <= 1) "智能体需要补充信息" else "智能体有 $count 个问题要问"

@Composable
private fun AskQuestionBlock(
    index: Int?,
    question: AskUserQuestion,
    picked: Set<String>,
    custom: String,
    customExpanded: Boolean,
    onToggleOption: (String) -> Unit,
    onToggleCustom: () -> Unit,
    onCustomChange: (String) -> Unit,
) {
    val multi = question.selectionType == "multi"

    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        // 题号 / 多选标记：多题时才给题号，否则是噪音。
        val eyebrow = listOfNotNull(
            index?.toString(),
            if (multi) "多选" else null,
        ).joinToString(" · ")
        if (eyebrow.isNotBlank()) {
            Text(
                text = eyebrow,
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.8f),
            )
        }

        Text(
            text = question.question,
            style = MaterialTheme.typography.bodyMedium,
            fontWeight = FontWeight.Medium,
        )

        // 选项：整行可点，比横向 chips 更符合阅读方向，
        // 也不会因为选项多而在边缘被截断。
        question.options.forEach { opt ->
            AskOptionRow(
                label = opt,
                selected = opt in picked,
                multi = multi,
                onClick = { onToggleOption(opt) },
            )
        }

        // 「自定义答案」入口：只在有选项时出现。
        // 没有选项的题本来就是纯输入，不需要这一步。
        if (question.options.isNotEmpty()) {
            TextButton(
                onClick = onToggleCustom,
                contentPadding = androidx.compose.foundation.layout.PaddingValues(
                    horizontal = 6.dp,
                    vertical = 4.dp,
                ),
                modifier = Modifier.heightIn(min = 32.dp),
            ) {
                val turns by animateFloatAsState(
                    targetValue = if (customExpanded) 0.125f else 0f,
                    animationSpec = tween(180),
                    label = "customToggle",
                )
                // ＋ 转 45° 成 ×：同一个图形转一下，不换图标。
                Icon(
                    imageVector = Icons.Filled.Add,
                    contentDescription = null,
                    modifier = Modifier
                        .size(16.dp)
                        .rotate(turns * 360f),
                )
                Spacer(Modifier.width(4.dp))
                Text("自定义答案", style = MaterialTheme.typography.labelMedium)
            }
        }

        AnimatedVisibility(
            visible = customExpanded,
            enter = expandVertically(tween(180)) + fadeIn(tween(180)),
            exit = shrinkVertically(tween(180)) + fadeOut(tween(150)),
        ) {
            OutlinedTextField(
                value = custom,
                onValueChange = onCustomChange,
                placeholder = {
                    Text(
                        "在这里输入…",
                        style = LocalTextStyle.current.copy(
                            fontSize = MaterialTheme.typography.bodySmall.fontSize,
                        ),
                    )
                },
                textStyle = MaterialTheme.typography.bodySmall,
                shape = RoundedCornerShape(12.dp),
                minLines = 1,
                maxLines = 4,
                modifier = Modifier.fillMaxWidth(),
            )
        }
    }
}

/**
 * 一个可选项：整行、左侧单选/复选图标、选中用主色浅底 + 主色细线。
 *
 * # 为什么不用 chip
 *
 * 旧实现是横向 `LazyRow` 的 chips。选项一多就跑到屏幕外，用户得
 * 横着划才知道还有没有别的；而「有哪些选项」正是回答这道题的前提。
 * 纵向整行把全部选项摆在眼前，也更好点。
 */
@Composable
private fun AskOptionRow(
    label: String,
    selected: Boolean,
    multi: Boolean,
    onClick: () -> Unit,
) {
    val colors = MaterialTheme.colorScheme
    val shape = RoundedCornerShape(12.dp)
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(shape)
            .background(
                if (selected) colors.primaryContainer.copy(alpha = 0.55f)
                else colors.onSurface.copy(alpha = 0.03f)
            )
            .border(
                BorderStroke(
                    width = 0.8.dp,
                    color = if (selected) colors.primary.copy(alpha = 0.5f)
                    else colors.outlineVariant.copy(alpha = 0.7f),
                ),
                shape,
            )
            .clickable(onClick = onClick)
            .padding(horizontal = 12.dp, vertical = 11.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(
            imageVector = when {
                selected && multi -> Icons.Filled.CheckBox
                selected -> Icons.Filled.RadioButtonChecked
                multi -> Icons.Filled.CheckBoxOutlineBlank
                else -> Icons.Filled.RadioButtonUnchecked
            },
            contentDescription = null,
            tint = if (selected) colors.primary else colors.onSurfaceVariant.copy(alpha = 0.75f),
            modifier = Modifier.size(20.dp),
        )
        Spacer(Modifier.width(11.dp))
        Text(
            text = label,
            style = MaterialTheme.typography.bodyMedium,
            fontWeight = if (selected) FontWeight.Medium else FontWeight.Normal,
            color = if (selected) colors.onPrimaryContainer else colors.onSurface,
            modifier = Modifier.weight(1f),
        )
    }
}
