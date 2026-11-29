package com.cjhsy.linkzone.core.storage

import android.content.Context
import android.content.SharedPreferences
import androidx.security.crypto.EncryptedSharedPreferences
import androidx.security.crypto.MasterKey

/**
 * 密钥存储：保存用户自带的 API Key / 私钥（LLM provider、联网搜索服务）。
 *
 * ## 为什么与 [SecureStore] 分开
 *
 * [SecureStore] 存的是**登录凭证**（refresh_token / user_id），登出时必须清空。
 * 而 API Key 是**用户自己的资产**——登出、换账号、甚至卸载重装前都不该被顺带删掉。
 * 混在一个 SharedPreferences 里，`clear()` 会把两者一起清掉；独立文件让
 * 「清登录态」与「清密钥」是两个互不干扰的动作。
 *
 * ## 为什么需要它
 *
 * 这些 key 原本明文序列化进 Room（`llm_provider.json` / `llm_search_provider.json`）。
 * Room 文件没有任何加密，root 设备、ADB backup、以及 `fallbackToDestructiveMigration`
 * 之前的残留副本都能直接读到。而用户的 OpenAI/Claude key 通常绑着信用卡。
 *
 * ## 降级策略与 [SecureStore] 一致
 *
 * 国产 ROM 上 Keystore 可能损坏（MasterKey/EncryptedPrefs 构造抛
 * GeneralSecurityException、IOException 等，是常见启动闪退源）。此时降级为
 * 普通 SharedPreferences，保证不闪退——安全性与可用性之间取可用性，
 * 因为「打不开 APP」对用户是更确定的损失。
 */
class SecretStore(context: Context) {

    private val appContext = context.applicationContext

    private val prefs: SharedPreferences = createEncrypted() ?: createPlain()

    private fun createEncrypted(): SharedPreferences? = runCatching {
        val masterKey = MasterKey.Builder(appContext)
            .setKeyScheme(MasterKey.KeyScheme.AES256_GCM)
            .build()
        EncryptedSharedPreferences.create(
            appContext,
            PREFS_NAME,
            masterKey,
            EncryptedSharedPreferences.PrefKeyEncryptionScheme.AES256_SIV,
            EncryptedSharedPreferences.PrefValueEncryptionScheme.AES256_GCM
        )
    }.getOrNull()

    private fun createPlain(): SharedPreferences =
        appContext.getSharedPreferences(PLAIN_PREFS_NAME, Context.MODE_PRIVATE)

    /** 写入一个密钥；空串等价于删除（避免存量空值占用条目） */
    fun put(key: String, value: String) {
        if (key.isEmpty()) return
        runCatching {
            if (value.isEmpty()) {
                prefs.edit().remove(key).apply()
            } else {
                prefs.edit().putString(key, value).apply()
            }
        }
    }

    /** 读取密钥，不存在或解密失败返回 null */
    fun get(key: String): String? =
        runCatching { prefs.getString(key, null) }.getOrNull()

    fun remove(key: String) {
        runCatching { prefs.edit().remove(key).apply() }
    }

    /**
     * 清空全部密钥。**只应在用户显式「清除所有配置」时调用**——
     * 登出、切换账号都不该走这里（见类注释）。
     */
    fun clear() {
        runCatching { prefs.edit().clear().apply() }
    }

    companion object {
        private const val PREFS_NAME = "linkzone_secret_prefs"
        private const val PLAIN_PREFS_NAME = "linkzone_secret_plain_prefs"

        /** LLM provider 的 apiKey 键名 */
        fun providerApiKey(id: String): String = "provider.$id.apiKey"

        /** LLM provider 的私钥（Vertex 服务账号）键名 */
        fun providerPrivateKey(id: String): String = "provider.$id.privateKey"

        /** 联网搜索服务的 apiKey 键名 */
        fun searchApiKey(id: String): String = "search.$id.apiKey"

        /** SearXNG 的密码键名（用户名不敏感，随 JSON 存） */
        fun searchPassword(id: String): String = "search.$id.password"
    }
}
