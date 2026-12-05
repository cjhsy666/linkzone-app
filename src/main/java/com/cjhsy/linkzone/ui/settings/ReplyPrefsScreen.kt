package com.cjhsy.linkzone.ui.settings

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Check
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Switch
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
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.cjhsy.linkzone.core.storage.LlmPrefs
import org.koin.compose.koinInject

/** 回复语言选项：value 写入 [LlmPrefs.KEY_REPLY_LANGUAGE]，空串表示跟随。 */
private data class ReplyLangOption(val label: String, val value: String)

private val REPLY_LANG_OPTIONS = listOf(
    ReplyLangOption("跟随（与用户/模型一致）", ""),
    ReplyLangOption("中文", "zh"),
    ReplyLangOption("English", "en"),
)

/**
 * 回复偏好：思考过程展示与回复语言。
 *
 * # 骨架阶段说明
 *
 * 偏好已写入 [LlmPrefs]。思考块默认展开的实际渲染接线、回复语言注入提示词，
 * 在后续提交接入对应渲染/请求点，避免一次性大改引发回归。
 */
@Composable
internal fun ReplyPrefsScreen(onBack: () -> Unit) {
    val llmPrefs = koinInject<LlmPrefs>()
    var thinkingExpanded by remember {
        mutableStateOf(llmPrefs.getBoolean(LlmPrefs.KEY_THINKING_EXPANDED, defValue = true))
    }
    var replyLang by remember {
        mutableStateOf(llmPrefs.getString(LlmPrefs.KEY_REPLY_LANGUAGE) ?: "")
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background)
            .safeDrawingPadding()
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 20.dp, vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                text = "回复偏好",
                style = MaterialTheme.typography.titleLarge,
                fontWeight = FontWeight.Bold,
            )
            Spacer(Modifier.weight(1f))
            TextButton(onClick = onBack) { Text("返回") }
        }

        LazyColumn(
            modifier = Modifier.fillMaxWidth(),
            contentPadding = androidx.compose.foundation.layout.PaddingValues(
                start = 20.dp, end = 20.dp, bottom = 32.dp
            ),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            item { SectionTitle("思考过程") }
            item {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(12.dp))
                        .background(MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.35f))
                        .padding(horizontal = 14.dp, vertical = 12.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Column(Modifier.weight(1f)) {
                        Text("默认展开思考过程", style = MaterialTheme.typography.bodyLarge)
                        Text(
                            text = "关闭时 AI 的思考块默认折叠，需手动点开查看",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    Switch(
                        checked = thinkingExpanded,
                        onCheckedChange = {
                            thinkingExpanded = it
                            llmPrefs.putBoolean(LlmPrefs.KEY_THINKING_EXPANDED, it)
                        },
                    )
                }
            }

            item { Spacer(Modifier.height(12.dp)) }
            item { SectionTitle("回复语言") }
            item {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    REPLY_LANG_OPTIONS.forEach { option ->
                        ReplyLangRow(
                            option = option,
                            selected = replyLang == option.value,
                            onClick = {
                                replyLang = option.value
                                llmPrefs.putString(LlmPrefs.KEY_REPLY_LANGUAGE, option.value)
                            },
                        )
                    }
                }
            }

            item { Spacer(Modifier.height(12.dp)) }
            item {
                Text(
                    text = "回复语言将在后续接入请求提示词；当前仅记录偏好。",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
    }
}

@Composable
private fun ReplyLangRow(
    option: ReplyLangOption,
    selected: Boolean,
    onClick: () -> Unit,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(12.dp))
            .background(MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.35f))
            .selectable(selected = selected, role = Role.RadioButton, onClick = onClick)
            .padding(horizontal = 14.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(option.label, style = MaterialTheme.typography.bodyLarge, modifier = Modifier.weight(1f))
        if (selected) {
            Icon(
                imageVector = Icons.Filled.Check,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.primary,
            )
        }
    }
}

@Composable
private fun SectionTitle(text: String) {
    Text(
        text = text,
        style = MaterialTheme.typography.labelLarge,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        modifier = Modifier.padding(start = 4.dp, top = 8.dp, bottom = 2.dp),
    )
}
