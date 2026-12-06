package com.cjhsy.linkzone.ui.chat

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.setValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.delay

/**
 * 轻量确认浮条（对齐 dsh-go 的 `briefNoticeBar`）。
 *
 * # 为什么不直接用 Snackbar
 *
 * ChatScreen 没有 `Scaffold`（它是 Surface + Column 手工搭的），
 * 要接 Material 的 `SnackbarHost` 得再补一层 Scaffold 或自己算 insets
 * —— 为了一条「已复制」不值得动页面骨架。
 *
 * 但这个浮条**按 Snackbar 的规范做**，观感与 dsh-go 一致：
 *
 * ```
 * ┌────────────────────────────┐
 * │  已复制                      │   inverseSurface 底 + 圆角 16
 * └────────────────────────────┘
 *         ↑ 距底 16，左右 16
 * ```
 *
 * # 三个从 dsh-go 抄来的行为
 *
 * 1. **时长随文字长度伸缩**：`700 + 宽度 * 30`，中日韩字符算 2 个宽度，
 *    夹在 1000~2000ms。短提示 1 秒够看，长提示（带文件路径那种）
 *    给到 2 秒，不至于读一半就消失。
 * 2. **新提示顶掉旧的**，不排队。连点两次复制不该叠两条。
 * 3. **点一下立即消失**。等它自己走完是最烦的等待。
 *
 * @param message 当前要显示的文案；null = 不显示
 * @param onDismiss 到时或点击后回调，调用方把 message 置空
 */
@Composable
internal fun BriefNoticeBar(
    message: String?,
    onDismiss: () -> Unit,
    modifier: Modifier = Modifier,
) {
    // AnimatedVisibility 而非 if(message != null)：
    // 后者会让浮条"啪"地消失，没有退出动画。
    AnimatedVisibility(
        visible = message != null,
        enter = slideInVertically(tween(220)) { it / 2 } + fadeIn(tween(220)),
        exit = slideOutVertically(tween(180)) { it / 2 } + fadeOut(tween(180)),
    ) {
        // LaunchedEffect(message) 让「换文案」重置计时：连点两次复制，
        // 第二次要重新计满时长，而不是沿用第一次的剩余时间。
        LaunchedEffect(message) {
            val text = message ?: return@LaunchedEffect
            delay(briefNoticeDurationMs(text))
            onDismiss()
        }
        Row(
            modifier = modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 8.dp)
                .clip(RoundedCornerShape(16.dp))
                // inverseSurface / inverseOnSurface 是 M3 里对比度最高的一对，
                // 保证浮条压在任何背景上都读得清（消息区、输入框、图片）。
                .background(MaterialTheme.colorScheme.inverseSurface)
                .clickable(onClick = onDismiss)
                .padding(horizontal = 16.dp, vertical = 14.dp),
            horizontalArrangement = Arrangement.Center,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                text = message.orEmpty(),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.inverseOnSurface,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}

/**
 * 「弹一条短提示」的全局出入口。
 *
 * # 为什么用 object 而不是 CompositionLocal
 *
 * 触发点在很深的地方：消息气泡 → 长按菜单 → 菜单项点击。要让一个
 * 回调从 ChatScreen 传到那里，得穿过 MessageList → MessageItemView
 * → MessageMenuSheet 三层参数列表，而中间每一层都不关心这件事。
 *
 * 一开始用 CompositionLocal 下发，但 `CompositionLocalProvider` 包在
 * ChatScreen 这种几百行的 Composable 里会把整个子树的作用域搞复杂——
 * 出问题时编译器只会含糊地报「ChatTopBar 找不到」这类无关符号，
 * 排查成本远高于收益。
 *
 * 这里照搬项目里 `TtsPlayer.currentKey` 的既有模式：object 持有
 * mutableState，读取方自动重组。同样的角色，同样的写法。
 *
 * # 为什么是单一槽位而不是队列
 *
 * dsh-go 的 `showBriefNotice` 也是先 `removeCurrentSnackBar` 再 show：
 * 连点两次复制不该排队叠两条提示，第二次直接顶掉第一次。
 */
internal object BriefNoticeCenter {

    /** 当前显示的文案；null = 不显示。读取它的 Composable 会自动重组。 */
    var message by mutableStateOf<String?>(null)
        private set

    fun show(text: String) {
        message = text
    }

    fun clear() {
        message = null
    }
}

/**
 * 浮条停留时长，抄 dsh-go 的 `briefNoticeDuration`：
 *
 * ```dart
 * var units = 0;
 * for (final rune in text.runes) {
 *   units += rune >= 0x2E80 ? 2 : 1;   // 中日韩字符算两个宽度
 * }
 * (700 + units * 30).clamp(1000, 2000)
 * ```
 *
 * 为什么按长度伸缩：固定 1 秒对「已复制」够用，但
 * 「已保存到 /storage/emulated/0/Download/LinkZone/x.jpg」这种
 * 长文案 1 秒读不完，用户会以为没成功又点一次。
 *
 * 为什么中文算双倍：阅读速度按视觉宽度算，不是按字符数。
 */
internal fun briefNoticeDurationMs(text: String): Long {
    // 按 code point 遍历而不是按 char：emoji 在 Kotlin 里占两个 char，
    // 用 length 会把一个 emoji 当成两个字符，时长偏长。
    var units = 0
    var i = 0
    while (i < text.length) {
        val cp = text.codePointAt(i)
        units += if (cp >= 0x2E80) 2 else 1
        i += Character.charCount(cp)
    }
    return (700 + units * 30).coerceIn(1000, 2000).toLong()
}
