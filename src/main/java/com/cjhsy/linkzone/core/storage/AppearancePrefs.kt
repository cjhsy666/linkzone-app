package com.cjhsy.linkzone.core.storage

import android.content.Context

/**
 * 外观偏好：深色模式与动态取色。
 *
 * # 为什么单独一个类，不复用 [LlmPrefs]
 *
 * `LlmPrefs` 的键都带 `llm_` 前缀，`clear()` 会按前缀成批清空 —— 它是
 * AI 功能域的配置，登出/重置时会被连带清掉。外观是设备级偏好：
 * 换账号、退出登录都不该让它变回默认。
 */
class AppearancePrefs(context: Context) {

    private val prefs = context.applicationContext
        .getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

    var themeMode: ThemeMode
        get() = ThemeMode.fromKey(prefs.getString(KEY_THEME_MODE, null))
        set(v) { prefs.edit().putString(KEY_THEME_MODE, v.key).apply() }

    var dynamicColor: Boolean
        get() = prefs.getBoolean(KEY_DYNAMIC_COLOR, false)
        set(v) { prefs.edit().putBoolean(KEY_DYNAMIC_COLOR, v).apply() }

    private companion object {
        const val PREFS_NAME = "appearance"
        const val KEY_THEME_MODE = "theme_mode"
        const val KEY_DYNAMIC_COLOR = "dynamic_color"
    }
}

/**
 * 深色模式的三种选择。
 *
 * # 为什么不提供「定时切换」
 *
 * Android 系统本身就有「日落到日出」的深色模式，跟随系统即可覆盖这个需求；
 * App 内再实现一套日落时间需要定位权限，收益远小于代价。
 */
enum class ThemeMode(val key: String, val label: String) {
    System("system", "跟随系统"),
    Light("light", "浅色"),
    Dark("dark", "深色");

    companion object {
        fun fromKey(raw: String?): ThemeMode =
            entries.firstOrNull { it.key == raw } ?: System
    }
}
