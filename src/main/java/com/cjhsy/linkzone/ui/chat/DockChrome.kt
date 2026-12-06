package com.cjhsy.linkzone.ui.chat

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.togetherWith
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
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

    /** 上下相邻两根条之间的间距 */
    val gap: Dp = 6.dp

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
 * 条的外观：一层实色 surface + 一圈低调的边线。
 *
 * # 为什么不用「淡色 + 描边」
 *
 * 上一版是 `surfaceVariant.copy(alpha = 0.40f)` 加
 * `outlineVariant.copy(alpha = 0.35f)`。暗色下这两个色值分别是
 * `#1E293B` 和 `#243044`，而页面背景是 `#0B1120`：
 *
 *   填充：0x1E293B 叠 40% 到 0x0B1120 → #131B2B，和背景只差 8~11 级
 *   描边：#243044 叠 35% → 几乎与填充同色
 *
 * 两层同时失效，条就「散进背景」了 —— 只剩文字浮在页面上。
 *
 * dsh-go 敢用这么淡的填充，是因为它底下是 `GlassSurface`，有**真实的
 * 背景模糊**；淡色也能读出一层玻璃。Compose 没有廉价的实时模糊
 * （RenderEffect 在低端机是掉帧源），照抄透明度等于照抄一个
 * 不存在的前提。所以这里换依据：**用 surface 本身的实色，让填充
 * 与背景的色差承担分层，边线只负责收边。**
 *
 * # 为什么和下方的输入胶囊几乎同色
 *
 * 胶囊是 `surface` 全实色 + 16dp 投影，条是 `surface` 92% + 细边。
 * 两者同属「底部浮起的一列」，材质应当一致；胶囊因为投影更重，
 * 自然浮在上面。让它们用不同底色反而会让这一列看起来是两种东西。
 */
@Composable
internal fun DockSurface(
    modifier: Modifier = Modifier,
    content: @Composable () -> Unit,
) {
    val scheme = MaterialTheme.colorScheme
    Box(
        modifier = modifier
            .fillMaxWidth()
            .clip(DockMetrics.shape)
            /*
             * 0.92 而不是 1.0：留一点背景透出来，让条「贴」在页面上而不是
             * 独立的一块板。这个数值不能再低 —— 暗色下 surface 与 background
             * 本来只有十几级差，降到 0.8 左右就又散进背景了。
             */
            .background(scheme.surface.copy(alpha = 0.92f))
            .border(
                // 用 onSurface 而不是 outlineVariant：后者在这个主题里
                // 和填充几乎同色（见上方注释），起不到收边作用。
                width = 0.8.dp,
                color = scheme.onSurface.copy(alpha = 0.08f),
                shape = DockMetrics.shape,
            ),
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

    // 第一帧就没有内容时不留空槽（首屏不该多出 6dp）
    if (shown == null) return

    AnimatedVisibility(
        visible = content != null,
        modifier = modifier,
        enter = expandVertically(animationSpec = tween(180)) + fadeIn(animationSpec = tween(180)),
        exit = shrinkVertically(animationSpec = tween(140)) + fadeOut(animationSpec = tween(100)),
    ) {
        // 退出期间 content 已是 null，但 shown 还指着旧内容
        Box(modifier = Modifier.padding(bottom = DockMetrics.gap)) { shown() }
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
            (fadeIn(tween(160))).togetherWith(fadeOut(tween(120)))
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
