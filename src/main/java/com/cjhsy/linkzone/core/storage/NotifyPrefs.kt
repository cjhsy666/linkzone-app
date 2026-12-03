package com.cjhsy.linkzone.core.storage

import android.content.Context

/**
 * 通知偏好。设备级设置，独立于 [LlmPrefs]（后者会随登出成批清空）。
 */
class NotifyPrefs(context: Context) {

    private val prefs = context.applicationContext
        .getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

    /**
     * 后台完成回复时提醒。
     *
     * 默认开启：生成可能要几分钟，用户锁屏等待时没有任何反馈是更差
     * 的默认值。觉得吵的用户会自己关掉。
     */
    var notifyOnTurnDone: Boolean
        get() = prefs.getBoolean(KEY_TURN_DONE, true)
        set(value) = prefs.edit().putBoolean(KEY_TURN_DONE, value).apply()

    private companion object {
        const val PREFS_NAME = "notify_prefs"
        const val KEY_TURN_DONE = "turn_done"
    }
}
