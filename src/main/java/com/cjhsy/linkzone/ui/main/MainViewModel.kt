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
    private val secureStore: com.cjhsy.linkzone.core.storage.SecureStore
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
            // 登录进入主界面即建立实时连接并启动前台保活，
            // 不依赖用户是否打开过聊天页；connect 幂等。
            socketManager.connect()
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
            _loggedOut.value = true
        }
    }
}
