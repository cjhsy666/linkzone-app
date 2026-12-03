package com.cjhsy.linkzone.core.storage

import android.content.Context

/**
 * 朗读偏好：语速与音高。
 *
 * 与 [LlmPrefs] 分开：那里的键都带 llm_ 前缀且 clear() 按前缀成批清空，
 * 登出/重置会连带清掉这些偏好。朗读是设备级设置，换账号不该变回默认。
 */
class VoicePrefs(context: Context) {

    private val prefs = context.applicationContext
        .getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

    /** 语速倍率，1.0 = 正常。范围 0.5–2.5。 */
    var speechRate: Float
        get() = prefs.getFloat(KEY_RATE, 1.0f)
        set(value) = prefs.edit().putFloat(KEY_RATE, value).apply()

    /** 音高倍率，1.0 = 原声。范围 0.5–2.0。 */
    var pitch: Float
        get() = prefs.getFloat(KEY_PITCH, 1.0f)
        set(value) = prefs.edit().putFloat(KEY_PITCH, value).apply()

    private companion object {
        const val PREFS_NAME = "voice_prefs"
        const val KEY_RATE = "speech_rate"
        const val KEY_PITCH = "pitch"
    }
}
