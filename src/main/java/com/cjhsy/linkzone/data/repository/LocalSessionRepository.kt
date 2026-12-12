package com.cjhsy.linkzone.data.repository

import com.cjhsy.linkzone.core.network.TokenHolder
import com.cjhsy.linkzone.core.storage.SecureStore
import com.cjhsy.linkzone.data.model.LocalSessionResponse
import com.cjhsy.linkzone.data.remote.UserApi
import com.cjhsy.linkzone.data.remote.ChatSocketManager

/**
 * 单机模式的免密换票。
 *
 * # 它与 [AuthRepository.login] 的关系
 *
 * 拿到的票**完全相同**，落库路径也相同：access token 进 TokenHolder、
 * refresh token 进 SecureStore、用户 ID 进 SecureStore。之后的每个请求
 * 都走同一套 AuthInterceptor / TokenAuthenticator，没有第二条链路。
 *
 * 差异只在前置条件：
 *
 * | | 密码登录 | 单机换票 |
 * |---|---|---|
 * | 需要用户输入 | 账号 + 密码 | 无 |
 * | 服务端要求 | 用户已注册 | 开单机模式 |
 * | 失败语义 | 凭证错误（401） | 不是单机部署（404） |
 *
 * # 404 不是错误
 *
 * 服务端未开单机模式时这条路由**根本没注册**，调用得到 404。那不是
 * 「换票失败」，而是「这台服务器是多租户部署，请用密码登录」。
 * 调用方（[AutoLogin]）据此回落到登录页，而不是弹「网络错误」。
 */
class LocalSessionRepository(
    private val userApi: UserApi,
    private val secureStore: SecureStore,
    private val tokenHolder: TokenHolder,
    private val socketManager: ChatSocketManager,
) {

    /**
     * 尝试免密换票。
     *
     * @return 成功返回响应（含 single_user_mode）；
     *         服务器不是单机部署时返回 null（调用方回落到密码登录）；
     *         其它失败抛异常。
     */
    suspend fun tryLocalSession(): LocalSessionResponse? {
        val envelope = try {
            userApi.localSession()
        } catch (e: retrofit2.HttpException) {
            // 404 = 端点未注册 = 这台服务器是多租户部署。这是正常分支。
            if (e.code() == 404) return null
            throw e
        }
        // 包络式 404：Envelope401Interceptor 只改写 401，业务码 404 由这里判。
        if (!envelope.isSuccess) {
            if (envelope.code == 404) return null
            throw envelope.toException()
        }
        val data = envelope.requireData()

        // 与 AuthRepository.login 的落库步骤逐字一致 —— 刻意重复这几行
        // 而不是抽公共方法：抽出来会变成「登录流程」和「换票流程」共享
        // 一个半私有函数，而两者的失败语义不同（见类注释表格）。
        // 重复的代价是 5 行，抽错的代价是日后改 TTL 时只改了一侧。
        socketManager.disconnect()
        tokenHolder.update(data.token, data.expiresAt)
        secureStore.saveRefreshToken(data.refreshToken)
        data.user?.linkzoneId?.takeIf { it.isNotEmpty() }?.let { secureStore.saveUserId(it) }
        return data
    }
}
