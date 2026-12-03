package com.cjhsy.linkzone.ui.theme

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.cjhsy.linkzone.core.storage.AppearancePrefs
import com.cjhsy.linkzone.core.storage.ThemeMode

/**
 * 外观设置的唯一可变来源（Compose 侧）。
 *
 * # 为什么需要它
 *
 * [com.cjhsy.linkzone.core.storage.AppearancePrefs] 是纯读写，不参与重组。
 * 用户改完深色模式要立刻生效，就得有人把「值变了」这件事告诉 Compose。
 *
 * 用 `mutableStateOf` 而不是 Flow：它只在一次组合里被读写，
 * 不需要跨进程/跨线程的订阅语义。
 *
 * # 为什么不用 CompositionLocal 传 Store
 *
 * 设置页要能改，主题要能读 —— 用 CompositionLocal 传这个 controller，
 * 比把 prefs 一路当参数传下去少改十几个签名。
 */
class AppearanceController(private val prefs: AppearancePrefs) {

    var themeMode: ThemeMode by mutableStateOf(prefs.themeMode)
        private set

    var dynamicColor: Boolean by mutableStateOf(prefs.dynamicColor)
        private set

    fun updateThemeMode(mode: ThemeMode) {
        themeMode = mode
        prefs.themeMode = mode
    }

    fun updateDynamicColor(enabled: Boolean) {
        dynamicColor = enabled
        prefs.dynamicColor = enabled
    }

    /**
     * 当前是否该用深色。
     *
     * [ThemeMode.System] 时读系统设置 —— 必须是 `@Composable`：
     * `isSystemInDarkTheme()` 会在系统主题变化时触发重组，
     * 用户把系统切到深色，App 也立刻跟着变。
     */
    @Composable
    fun resolveDark(): Boolean = when (themeMode) {
        ThemeMode.System -> isSystemInDarkTheme()
        ThemeMode.Light -> false
        ThemeMode.Dark -> true
    }
}

/**
 * 全局唯一的外观 controller。
 *
 * 没有默认值：忘了在 [com.cjhsy.linkzone.MainActivity] 提供就会立刻崩，
 * 而不是悄悄用一套假配置渲染出错误的主题。
 */
val LocalAppearance = compositionLocalOf<AppearanceController> {
    error("LocalAppearance 未提供：MainActivity 必须用 CompositionLocalProvider 包裹")
}
