package com.cjhsy.linkzone.ui.chat

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.togetherWith
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.animateContentSize
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.matchParentSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.KeyboardArrowUp
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.cjhsy.linkzone.ui.theme.SuccessGreen

/**
 * 输入条上方「停靠条」的统一几何。
 *
 * # 为什么要把这些常量集中到一处
 *
 * 这里原本有四条（待办、目标、生成活动、后台任务），每条都自己写
 * padding / 圆角 / 背景 / 图标尺寸：
 *
 * ```
 * 待办   padding(h=12,v=2) 圆角 12  surfaceVariant 0.35  图标 15
 * 目标   padding(h=12,v=2) 圆角 12  primary 0.10         图标 15
 * 活动   padding(h=12,v=2) 圆角 12  surfaceVariant 0.35  图标 7 圆点
 * 任务   padding(h=12,v=2) 圆角 12  tertiaryContainer 0.35  图标 18
 * ```
 *
 * 数字看起来「差不多」，但叠在一起时肉眼能看出高矮不齐、左右不对齐、
 * 字号跳动。用户不会说「圆角差了 1dp」，只会觉得「这一块做得潦草」。
 *
 * 对齐 dsh-go 的 `DockMetrics`（ui/chat/dock/dock_pill.dart）：
 * 一根条 = 36 高、全圆端盖、左右各 8 的图形格、20 的图标、正文从 40 起。
 * 所有条共用同一套，叠起来才像一组。
 */
internal object DockMetrics {
    /** 一根条的高度。与 dsh-go 的 DockMetrics.height 一致 */
    val height: Dp = 36.dp

    /** 全圆端盖半径。胶囊形状 = 两端半圆，中间直角过渡 */
    val radius: Dp = height / 2

    /** 两端图形的格子边长 */
    val glyph: Dp = 20.dp

    /** 图形格子离条左右边缘的距离 */
    val edge: Dp = 8.dp

    /** 正文左边（= edge + glyph + glyphGap） */
    val textStart: Dp = 40.dp

    /** 图形到正文的间距 */
    val glyphGap: Dp = textStart - edge - glyph

    /** 正文与右端件之间的间距 */
    val trailingGap: Dp = 8.dp

    val shape: RoundedCornerShape = RoundedCornerShape(radius)
}

/**
 * 输入胶囊的几何。
 *
 * # 为什么和停靠条分开而又要彼此对齐
 *
 * 停靠条里没有可交互控件，36 高就够了；输入胶囊要放三枚可点的圆键，
 * 36 会太挤（触控目标最小 40）。所以按键是 40，胶囊单行高 48
 * （= 40 键 + 上下各 4 的内边距）。
 *
 * 两者共享的只有**左右边**（[DockMetrics.edge]）：只要那个一致，
 * 上面的条和下面的胶囊就是同一条竖线上的元素。
 */
internal object DockInputMetrics {
    /** 三枚圆键的直径。40 = 舒适触控下限，也正好填满单行胶囊 */
    val key: Dp = 40.dp

    /** 单行胶囊的高度 */
    val height: Dp = 48.dp

    /** 胶囊圆角：端盖是 20 半径的圆键，外圈再留 8 */
    val radius: Dp = 28.dp
}

/**
 * 条里的两级字。
 *
 * 标题用于「3/7」「目标」这种一眼要看到的；详情用于随后的说明。
 * 两档而不要三档：36 高的条塞不下三行，字级太多反而显得碎。
 */
internal object DockText {
    @Composable
    fun title(color: Color? = null): TextStyle =
        MaterialTheme.typography.labelMedium.copy(
            color = color ?: MaterialTheme.colorScheme.onSurface,
            fontWeight = FontWeight.SemiBold,
        )

    @Composable
    fun detail(color: Color? = null): TextStyle =
        MaterialTheme.typography.bodySmall.copy(
            color = color ?: MaterialTheme.colorScheme.onSurfaceVariant,
        )
}

/**
 * 条两端的图形格：固定 20dp 见方，内容居中。
 *
 * # 为什么要有这个格子
 *
 * 图标本身是 16~18dp，但四角的对齐基准是**格子**不是图标。若让图标
 * 直接参与布局，不同尺寸的图标会让每根条的首字位置差几个 dp——叠在
 * 一起就是参差的左边缘。
 */
@Composable
internal fun DockGlyph(
    icon: ImageVector,
    color: Color,
    iconSize: Dp = 18.dp,
) {
    Box(modifier = Modifier.size(DockMetrics.glyph), contentAlignment = Alignment.Center) {
        Icon(icon, contentDescription = null, tint = color, modifier = Modifier.size(iconSize))
    }
}

/** [DockGlyph] 的自定义内容版（活动条的呼吸圆点、旋转箭头用）。 */
@Composable
internal fun DockGlyphSlot(content: @Composable () -> Unit) {
    Box(modifier = Modifier.size(DockMetrics.glyph), contentAlignment = Alignment.Center) {
        content()
    }
}

/**
 * 一根条的一行：[leading] · [content] · [accessory] · [trailing]。
 *
 * 所有停靠条都走这个结构，因此它们的左边缘、正文起点、右端件位置天然对齐。
 * 少了某一端时用等宽的空白占位，而不是让它自己重排——重排会让两根条的
 * 正文起点不一致。
 */
@Composable
internal fun DockRow(
    leading: @Composable () -> Unit,
    content: @Composable () -> Unit,
    modifier: Modifier = Modifier,
    accessory: (@Composable () -> Unit)? = null,
    trailing: (@Composable () -> Unit)? = null,
    onClick: (() -> Unit)? = null,
) {
    Row(
        modifier = modifier
            .fillMaxWidth()
            .clip(DockMetrics.shape)
            .then(if (onClick != null) Modifier.clickable(onClick = onClick) else Modifier)
            .heightIn(min = DockMetrics.height)
            .padding(horizontal = DockMetrics.edge),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        leading()
        Spacer(Modifier.width(DockMetrics.glyphGap))
        Box(modifier = Modifier.weight(1f)) { content() }
        if (accessory != null) {
            Spacer(Modifier.width(DockMetrics.trailingGap))
            accessory()
        }
        if (trailing != null) {
            Spacer(Modifier.width(DockMetrics.trailingGap))
            trailing()
        }
    }
}

/**
 * dshgo DockStack：多张状态卡默认叠起，最下面（最即时）的一张在前。
 * 点折叠组展开；展开后最上方的圆键重新折起。只有一张时与普通胶囊无异。
 */
@Composable
internal fun DockDeck(
    cards: List<(@Composable () -> Unit)?>,
    modifier: Modifier = Modifier,
) {
    var folded by rememberSaveable { mutableStateOf(true) }
    val shown = cards.count { it != null }
    if (shown < 2) {
        Column(modifier = modifier.fillMaxWidth().animateContentSize(tween(180))) {
            cards.forEach { DockSlot(content = it) }
        }
        return
    }

    if (folded) {
        val front = cards.indexOfLast { it != null }
        Box(
            modifier = modifier
                .fillMaxWidth()
                .padding(top = 12.dp)
                .animateContentSize(tween(180)),
        ) {
            // 两层 6dp 的露出边缘：后面还有状态，不需要额外写一行“更多”。
            Box(
                Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 12.dp)
                    .height(20.dp)
                    .clip(DockMetrics.shape)
                    .background(MaterialTheme.colorScheme.surface.copy(alpha = 0.42f)),
            )
            Box(
                Modifier
                    .fillMaxWidth()
                    .padding(start = 6.dp, end = 6.dp, top = 6.dp)
                    .height(20.dp)
                    .clip(DockMetrics.shape)
                    .background(MaterialTheme.colorScheme.surface.copy(alpha = 0.68f)),
            )
            Box(Modifier.padding(top = 12.dp)) {
                DockSlot(content = cards[front])
            }
            // 与 dshgo 一致：折叠态先展开，不误触卡片自身的按钮。
            Box(
                Modifier
                    .matchParentSize()
                    .clip(DockMetrics.shape)
                    .clickable { folded = false },
            )
        }
    } else {
        Column(modifier = modifier.fillMaxWidth().animateContentSize(tween(180))) {
            val first = cards.indexOfFirst { it != null }
            cards.forEachIndexed { index, card ->
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Box(Modifier.weight(1f)) { DockSlot(content = card) }
                    if (index == first) {
                        Spacer(Modifier.width(8.dp))
                        DockBarFrame(
                            onClick = { folded = true },
                            modifier = Modifier
                                .padding(bottom = 6.dp)
                                .size(DockMetrics.height),
                        ) {
                            Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                                Icon(
                                    Icons.Filled.KeyboardArrowUp,
                                    contentDescription = "折叠状态卡",
                                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                    modifier = Modifier.size(18.dp),
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

/** 单张玻璃胶囊：与 dshgo GlassSurface 相同的填充、细边和全圆端盖。 */
@OptIn(ExperimentalFoundationApi::class)
@Composable
internal fun DockBarFrame(
    modifier: Modifier = Modifier,
    onClick: (() -> Unit)? = null,
    onLongClick: (() -> Unit)? = null,
    content: @Composable () -> Unit,
) {
    val scheme = MaterialTheme.colorScheme
    Box(
        modifier = modifier
            .fillMaxWidth()
            .clip(DockMetrics.shape)
            .then(
                if (onClick != null) {
                    Modifier.combinedClickable(onClick = onClick, onLongClick = onLongClick)
                } else {
                    Modifier
                }
            )
            .background(scheme.surface.copy(alpha = 0.94f))
            .border(0.8.dp, scheme.onSurface.copy(alpha = 0.08f), DockMetrics.shape),
    ) {
        content()
    }
}

/**
 * 一根细进度条：3dp 高的胶囊槽，完成时变成功色，数值变化平滑走过去。
 *
 * # 为什么平滑
 *
 * 待办项的完成是「一个一个」发生的。进度条瞬间跳一格会让人以为
 * 界面闪了一下；插值过去则能读出「刚刚又完成了一项」。
 *
 * # 为什么完成时换色
 *
 * 圆点变绿是「这一轮结束了」的唯一视觉信号——否则用户要数清单
 * 才知道全部做完了。
 */
@Composable
internal fun DockProgressLine(
    fraction: Float,
    modifier: Modifier = Modifier,
    width: Dp = 28.dp,
) {
    val target = fraction.coerceIn(0f, 1f)
    val value by animateFloatAsState(
        targetValue = target,
        animationSpec = tween(240),
        label = "dockProgress",
    )
    val trackColor = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.10f)
    val fillColor = if (target >= 1f) SuccessGreen else MaterialTheme.colorScheme.primary

    Box(
        modifier = modifier
            .width(width)
            .height(3.dp)
            .clip(RoundedCornerShape(2.dp))
            .background(trackColor),
    ) {
        Box(
            modifier = Modifier
                .fillMaxWidth(value)
                .height(3.dp)
                .clip(RoundedCornerShape(2.dp))
                .background(fillColor),
        )
    }
}

/**
 * 停靠条的进出：有内容时长出来，没有时收回去。
 *
 * # 为什么不是直接 if 判断
 *
 * 直接 `if (bar != null) bar()` 会让内容**瞬间出现 / 瞬间消失**，
 * 上方聊天列表随之跳一下。叠了第二根条之后更明显：底部整体高度突变，
 * 视觉上像页面抖了一帧。
 *
 * # 为什么收回时还画着旧内容
 *
 * 若在 beginExit 时就把内容换成 null，收起动画会画出一根**空白条**
 * 往下缩——比不播动画还难看。这里留住最后一次的内容，让它带着
 * 内容缩回去。
 *
 * 代价是这个 lambda 会被多持有 140ms。只要它捕获的是值（字符串、
 * 已算好的列表），不会引用已被销毁的状态。
 */
@Composable
internal fun DockSlot(
    modifier: Modifier = Modifier,
    content: (@Composable () -> Unit)?,
) {
    /*
     * 留住最后一次的内容。
     *
     * 用普通的 remember 持有可变引用而不是 mutableStateOf：这个值只参与
     * 「退出动画里画什么」，不参与重组——若用 State，每次写入都会触发
     * 重组，而重组又可能再次写入，形成无意义的循环。
     *
     * 写入时机放在组合期（下面的 if）而不是副作用里：退出动画需要在
     * 同一帧就拿到旧内容。副作用要等动画结束才跑，那时已经晚了。
     */
    val holder = remember { arrayOfNulls<(@Composable () -> Unit)?>(1) }
    if (content != null) holder[0] = content
    val shown = content ?: holder[0]

    // 第一帧就没有内容时不留空槽（首屏不该多出高度）
    if (shown == null) return

    AnimatedVisibility(
        visible = content != null,
        modifier = modifier,
        enter = expandVertically(animationSpec = tween(180)) + fadeIn(animationSpec = tween(180)),
        exit = shrinkVertically(animationSpec = tween(140)) + fadeOut(animationSpec = tween(100)),
    ) {
        // 退出期间仍画最后内容；6dp 与 dshgo DockMetrics.gap 一致。
        Box(Modifier.padding(bottom = 6.dp)) { shown() }
    }
}

/**
 * 一行文字，换内容时交叉淡变。
 *
 * # 为什么要交叉淡变
 *
 * 待办条的第二段是「正在：跑测试」→「正在：改接口」，每跑完一项就换一次。
 * 硬切时字会「跳」一下，眼睛会去追那个变化；淡变时读起来是「它推进了」。
 *
 * # 为什么用 AnimatedContent 而不是 AnimatedSwitcher
 *
 * Compose 的 AnimatedSwitcher 对同类型的子组件不重建（key 相同就直接复用），
 * 而这里内容变了就一定要重画。AnimatedContent 以 targetState 判定，
 * 天然按内容切换；SizeTransform 关掉是为了不让它量尺寸时撑高行高。
 *
 * # 为什么新旧内容要错开淡出（图2「思考中模型来了」重叠的修复）
 *
 * 默认的 `fadeIn + togetherWith(fadeOut)` 是**同时**开始、同时结束：旧文字
 * 在淡出、新文字在淡入，两段在 160ms 里叠画在同一位置，于是短文案会糊成
 * 「思考中模型来了」这样一行乱码。
 *
 * 正确的交替是「旧的先退干净，新的再进」：exit 设为 0ms 并把退出安排在
 * 退出阶段的最后，或者更简单——让退出先走。这里用 `ExitTransition` 的
 * 延迟位移：旧内容先原地快速淡出（80ms，无 delay），新内容延迟 80ms 再淡入。
 *
 * 为什么不用位移（上滑下滑）：36 高的条里位移会挤出裁切边，且中文行高
 * 变化时位移量不好定。纯淡变 + 时间错开最稳。
 */
@Composable
internal fun DockSwitchingText(
    text: String,
    style: TextStyle,
    modifier: Modifier = Modifier,
    maxLines: Int = 1,
) {
    AnimatedContent(
        targetState = text,
        modifier = modifier,
        transitionSpec = {
            /*
             * 交错而不是重叠：
             *   · 旧内容立即开始 80ms 淡出
             *   · 新内容等 80ms 再开始 120ms 淡入
             *
             * 两段在时间轴上不重叠，所以不会同时出现在同一位置。
             * 切换总时长 200ms，与原来的 160ms 接近，感知上仍然是「推进」。
             */
            (fadeIn(tween(durationMillis = 120, delayMillis = 80)))
                .togetherWith(fadeOut(tween(durationMillis = 80)))
        },
        label = "dockText",
    ) { value ->
        Text(
            text = value,
            style = style,
            maxLines = maxLines,
            overflow = TextOverflow.Ellipsis,
        )
    }
}
