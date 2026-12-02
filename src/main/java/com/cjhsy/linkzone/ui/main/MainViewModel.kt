package com.cjhsy.linkzone.ui.main

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.cjhsy.linkzone.core.network.TokenHolder
import com.cjhsy.linkzone.data.model.UserProfile
import com.cjhsy.linkzone.data.remote.ChatSocketManager
import com.cjhsy.linkzone.data.repository.AuthRepository
import com.cjhsy.linkzone.data.repository.UserRepository
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

/**
 * 主界面 ViewModel：为左侧抽屉提供用户资料摘要，并处理登出。
 *
 * 全局监听 [TokenHolder.sessionExpired]：用户停留在聊天等任意 Tab 时，
 * 若 refresh token 也失效，同样能清会话并跳登录页（原先仅"我的"页监听）。
 */
class MainViewModel(
    private val userRepository: UserRepository,
    private val authRepository: AuthRepository,
    private val tokenHolder: TokenHolder,
    private val socketManager: ChatSocketManager,
    private val secureStore: com.cjhsy.linkzone.core.storage.SecureStore,
    private val cloudChatStore: com.cjhsy.linkzone.data.repository.CloudChatStore
) : ViewModel() {

    private val _profile = MutableStateFlow<UserProfile?>(null)
    val profile: StateFlow<UserProfile?> = _profile.asStateFlow()

    private val _loggedOut = MutableStateFlow(false)
    val loggedOut: StateFlow<Boolean> = _loggedOut.asStateFlow()

    /**
     * 是否游客（未登录）。
     *
     * 不能只看 `_profile == null`：登录用户在网络失败时 profile 也是 null，
     * 那会被误判成游客、把云端入口全藏起来。唯一的判据是本地有没有 refresh_token。
     */
    private val _guest = MutableStateFlow(false)
    val guest: StateFlow<Boolean> = _guest.asStateFlow()

    init {
        if (secureStore.isLoggedIn()) {
            // 登录后**不**立刻建连接：用户可能只想用本机通道。
            //
            // 之前的注释说「不依赖用户是否打开过聊天页」，理由是前台保活，
            // 但代价是每次打开 App 都连一次云端——包括只想用本机的人。
            // 连接改由「切到账号通道」触发（ChatViewModel.selectHost），
            // 以及云端发送失败时兜底重连。
            refresh()
            observeSessionExpired()
        } else {
            // 游客模式：绝不能调 loadProfile / connect。
            //
            // loadProfile 无 token 会 401 → TokenAuthenticator 尝试 refresh 也失败
            // → tokenHolder.sessionExpired = true → 上面 observeSessionExpired 把用户
            // 踢回登录页。也就是说「只是想用本地 AI」的人会被瞬间弹回登录墙。
            // connect 则会开一个永不成功的重连循环，白耗电。
            _guest.value = true
        }
    }

    private fun observeSessionExpired() {
        viewModelScope.launch {
            tokenHolder.sessionExpired.collect { expired ->
                if (expired) {
                    authRepository.clearSession()
                    userRepository.clear()
                    // 会话失效 = 无法确认这份缓存属于谁，直接丢弃。
                    // 权威副本在服务端，重新登录会整批拉回。
                    cloudChatStore.clearAll()
                    _profile.value = null
                    _loggedOut.value = true
                }
            }
        }
    }

    fun refresh() {
        viewModelScope.launch {
            _profile.value = userRepository.loadProfile().getOrNull()
        }
    }

    fun logout() {
        viewModelScope.launch {
            authRepository.logout()
            userRepository.clear()
            // 主动登出也清缓存：下一个登录的可能不是同一个人。
            // 同一个人再登录时，服务端会整批拉回——缓存本来就是可重建的。
            cloudChatStore.clearAll()
            _loggedOut.value = true
        }
    }
}
