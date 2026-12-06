package com.cjhsy.linkzone.core.storage

import android.content.Context

/**
 * 侧边栏（抽屉）的视图偏好。
 *
 * # 为什么单独一个类，不复用 [LlmPrefs]
 *
 * `LlmPrefs` 的键带 `llm_` 前缀，`clear()` 会整批清空 —— 那是 AI 功能域配置，
 * 退出登录时会被连带清掉。侧边栏「按时间 / 按智能体」是**设备级视图偏好**：
 * 换个账号、重新登录，用户对列表的阅读习惯不该被重置回默认。
 *
 * 与 [AppearancePrefs] 同属设备级，但按功能域分文件：设置页的主题改动和
 * 抽屉的排序改动互不相干，混在一个文件里只会让「重置外观」误伤排序。
 */
class DrawerPrefs(context: Context) {

    private val prefs = context.applicationContext
        .getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

    /**
     * 会话列表是否按智能体分组。
     *
     * 默认 **true**（按智能体）：
     *
     *   - 一个会话属于哪个智能体，是用户找会话时**最常用的分类维度**
     *     （「昨天跟 CS 那段」比「前天下午那段」更好定位）；时间轴适合
     *     浏览近期动静，不适合「我要找某个智能体的会话」。
     *   - 按时间分组的价值在会话量大时才体现，而智能体分组在**任何**规模
     *     下都能把列表切成更短的可扫行。
     *
     * 但仍然是**可记忆的**：用户切到「按时间」后写回 false，下次开抽屉
     * 直接是时间轴，不必再点。默认只是首次启动的初始值，不是强制策略。
     */
    var groupByAgent: Boolean
        get() = prefs.getBoolean(KEY_GROUP_BY_AGENT, true)
        set(v) { prefs.edit().putBoolean(KEY_GROUP_BY_AGENT, v).apply() }

    private companion object {
        const val PREFS_NAME = "drawer_prefs"
        const val KEY_GROUP_BY_AGENT = "group_by_agent"
    }
}
