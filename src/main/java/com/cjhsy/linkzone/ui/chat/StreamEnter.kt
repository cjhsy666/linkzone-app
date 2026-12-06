package com.cjhsy.linkzone.ui.chat

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.dp

/**
 * 流式过程行的入场动画：淡入 + 上移 8dp + **高度从 0 长到全高**。
 *
 * # 为什么要长高度，而不是只淡入
 *
 * 只做透明度时，新行一出现就立刻占满高度：贴底跟随的列表会**瞬间被顶上去
 * 一截**。用户正在读上一行，视野突然跳一下，这在连续 20 次工具调用时非常
 * 明显（dsh-go 的注释把这个现象叫「整列顿地跳上去」）。
 *
 * 高度也从 0 长起来时，上方内容随之前平滑上移，视觉上像是「长出来」。
 *
 * # 移植自 dsh-go（`stream_motion.dart` 的 `StreamFadeIn`）
 *
 * 关键细节是**首次测量到高度之后再开始动画**：没测到之前高度是 0，
 * 直接播动画会从 0 弹到 0（看起来像没动），测到之后才开始才有意义。
 */
@Composable
internal fun StreamEnter(
    enabled: Boolean = true,
    index: Int = 0,
    content: @Composable () -> Unit,
) {
    if (!enabled) {
        content()
        return
    }
    // 先量出自然高度（不可见），再按百分比从 0 长到它。
    var fullHeight by remember { mutableStateOf(0) }
    var measured by remember { mutableStateOf(false) }
    val progress = remember { Animatable(0f) }
    val density = LocalDensity.current

    // 每项晚 30ms，最多累计 9 项（270ms 上限）：长列表一次性插入时
    // 齐刷刷同时淡入反而显得呆板，错开一点更自然，但不能无限错开。
    val staggerMs = index.coerceIn(0, 8) * 30

    LaunchedEffect(fullHeight) {
        if (fullHeight > 0 && !measured) {
            measured = true
            progress.snapTo(0f)
            progress.animateTo(
                targetValue = 1f,
                animationSpec = tween(
                    durationMillis = STREAM_ENTER_MS + staggerMs,
                    delayMillis = staggerMs,
                    easing = FastOutSlowInEasing,
                ),
            )
        }
    }

    val t = progress.value.coerceIn(0f, 1f)

    Box(
        modifier = Modifier
            .fillMaxWidth()
            // 高度还没长满时内容会溢出到下一行，必须裁掉；
            // 不裁的话「长高」看起来只是下面被推开了，文字仍然瞬间全出。
            .then(if (measured && t < 1f) Modifier.clipToBounds() else Modifier)
            // 只在动画**进行中**固定高度。
            //
            // 动画结束后必须摘掉 height：工具行是可展开的（点开看参数/结果），
            // 高度一旦被锁在首次测量的值上，展开的详情会永远被裁掉——
            // 而且不报错，表现为「点了没反应」。
            .then(
                if (measured && t < 1f) Modifier.height(with(density) { (fullHeight * t).toDp() })
                else Modifier
            )
            .alpha(t),
        contentAlignment = Alignment.TopStart,
    ) {
        Box(
            modifier = Modifier.onSizeChanged {
                if (!measured && it.height > 0) fullHeight = it.height
            }
        ) {
            content()
        }
    }
}

/** 入场动画时长（不含 stagger）。dsh-go 的 standard 是 240ms。 */
private const val STREAM_ENTER_MS = 240
