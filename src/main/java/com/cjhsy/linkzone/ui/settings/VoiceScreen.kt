package com.cjhsy.linkzone.ui.settings

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Stop
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Slider
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.cjhsy.linkzone.core.storage.VoicePrefs
import com.cjhsy.linkzone.ui.chat.TtsPlayer

/**
 * 朗读设置：语速与音高。
 *
 * # 为什么只有这两个
 *
 * 音色（哪套嗓音）由系统 TTS 引擎决定，App 只能从
 * `TextToSpeech.voices` 里选，而那套列表在各家 ROM 上差异极大
 * （有的只有一套、有的把「中文女声」拆成十几个 regional 变体）。
 * 做一个「音色选择」列表，用户看到的多半是一堆看不懂的引擎内部名。
 *
 * 语速和音高是**所有引擎都支持、且用户真的会调**的两个维度。
 * 音色留给系统设置。
 *
 * # 为什么带试听
 *
 * 语速是主观参数：1.2 倍对新闻播报正好、对有术语的技术内容就太快。
 * 不试听就只能反复进消息里点朗读按钮，再回来调 —— 那太远了。
 */
@Composable
internal fun VoiceScreen(onBack: () -> Unit) {
    val context = LocalContext.current
    val prefs = remember { VoicePrefs(context) }
    var rate by remember { mutableFloatStateOf(prefs.speechRate) }
    var pitch by remember { mutableFloatStateOf(prefs.pitch) }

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
                text = "朗读",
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
            item { SectionTitle("语速") }
            item {
                ValueSlider(
                    value = rate,
                    range = 0.5f..2.5f,
                    steps = 19,
                    label = "%.1f×".format(rate),
                    onChange = {
                        rate = it
                        prefs.speechRate = it
                        TtsPlayer.applyVoiceSettings(rate, pitch)
                    },
                )
            }

            item { Spacer(Modifier.height(12.dp)) }
            item { SectionTitle("音高") }
            item {
                ValueSlider(
                    value = pitch,
                    range = 0.5f..2.0f,
                    steps = 14,
                    label = "%.1f×".format(pitch),
                    onChange = {
                        pitch = it
                        prefs.pitch = it
                        TtsPlayer.applyVoiceSettings(rate, pitch)
                    },
                )
            }

            item { Spacer(Modifier.height(12.dp)) }
            item { SectionTitle("试听") }
            item { PreviewRow() }

            item { Spacer(Modifier.height(16.dp)) }
            item {
                Text(
                    text = "音色由系统的文字转语音引擎决定，可在「系统设置 → 无障碍 → " +
                        "文字转语音输出」里更换。",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
    }
}

@Composable
private fun ValueSlider(
    value: Float,
    range: ClosedFloatingPointRange<Float>,
    steps: Int,
    label: String,
    onChange: (Float) -> Unit,
) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(12.dp))
            .background(MaterialTheme.colorScheme.surface)
            .padding(horizontal = 14.dp, vertical = 10.dp)
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Spacer(Modifier.weight(1f))
            Text(
                text = label,
                style = MaterialTheme.typography.labelLarge,
                color = MaterialTheme.colorScheme.primary,
            )
        }
        Slider(
            value = value,
            onValueChange = onChange,
            valueRange = range,
            steps = steps,
        )
    }
}

/** 试听：用一段包含中英文与数字的话，能同时听出语速和断句 */
@Composable
private fun PreviewRow() {
    val context = LocalContext.current
    val key = "voice-preview"
    val playing = TtsPlayer.currentKey == key

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(12.dp))
            .background(MaterialTheme.colorScheme.surface)
            .clickable {
                TtsPlayer.toggle(
                    context,
                    key,
                    "这是一段试听。语速 1.2 倍、音高 1.0 倍时，听起来是这样的。",
                )
            }
            .padding(horizontal = 14.dp, vertical = 14.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(
            imageVector = if (playing) Icons.Filled.Stop else Icons.Filled.PlayArrow,
            contentDescription = null,
            tint = MaterialTheme.colorScheme.primary,
        )
        Spacer(Modifier.width(10.dp))
        Text(
            text = if (playing) "停止" else "试听当前设置",
            style = MaterialTheme.typography.bodyLarge,
        )
    }
}

/** 与外观页同一个视觉语言的段标题 */
@Composable
private fun SectionTitle(text: String) {
    Text(
        text = text,
        style = MaterialTheme.typography.labelLarge,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        modifier = Modifier.padding(start = 4.dp, top = 4.dp, bottom = 2.dp),
    )
}
