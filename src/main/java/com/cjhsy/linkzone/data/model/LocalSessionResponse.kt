package com.cjhsy.linkzone.data.model

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

/**
 * POST /api/v1/user/session/local 的响应。
 *
 * # 为什么需要这样一个端点
 *
 * 单机部署（一台机器一个主人）里用户没有账号可登，但服务端 /user/*
 * 下的每个端点都要 Bearer token —— 包括 APP 连服务端智能体用的
 * SSE（`/user/agents/:id/sessions/:conv/events`）。
 *
 * 这个端点免密签发一枚**真实** token，后续链路与密码登录完全一致：
 * 中间件照常校验、会话隔离照常用用户 ID 拼前缀、SSE 照常推送。
 *
 * # 字段与 [LoginResponse] 的关系
 *
 * 前者是后者的超集：多一个 `single_user_mode`。刻意不复用同一个
 * data class —— 若复用，多租户登录的响应里也会出现一个恒为 false 的
 * 字段，读代码的人会以为「登录也能返回单机模式」。类型上分开表达
 * 「这个响应只可能来自单机换票」。
 */
@Serializable
data class LocalSessionResponse(
    val token: String = "",
    @SerialName("refresh_token") val refreshToken: String = "",
    @SerialName("expires_at") val expiresAt: Long = 0L,
    val user: UserProfile? = null,
    /**
     * 恒为 true（能走到这个响应就说明服务端开着单机模式）。
     *
     * APP 据此把「退出登录」「注册新账号」这类多租户语义的入口藏起来：
     * 单机模式下没有第二个账号可登，留着这些按钮只会让人点进去看到
     * 一个必然失败的流程。
     *
     * 它是**提示**而不是权限依据：真正的边界在服务端（端点是否注册）。
     */
    @SerialName("single_user_mode") val singleUserMode: Boolean = false,
)
