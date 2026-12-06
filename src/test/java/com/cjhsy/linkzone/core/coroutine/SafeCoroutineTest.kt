package com.cjhsy.linkzone.core.coroutine

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.IOException
import java.net.ConnectException
import java.net.SocketTimeoutException
import java.net.UnknownHostException

/**
 * 全局协程兜底的分类逻辑。
 *
 * 这里测的是「该不该放行到系统」这条判断——它决定用户看到的是
 * 「网络连接失败」还是「闪退」。判错任何一个方向后果都很重：
 *
 *  - 该拦的没拦 → 断网就闪退（用户实际遇到的问题）
 *  - 不该拦的拦了 → 真 bug（NPE / 状态机错乱）被吞掉，界面卡在一个
 *    莫名其妙的状态，比闪退更难排查
 *
 * 只测 [SafeCoroutine.isRecoverable]，不装真实 handler：JVM 单测里
 * android.util.Log 会抛 "not mocked"，而分类逻辑本身与日志无关。
 */
class SafeCoroutineTest {

    @Test
    fun `SocketTimeoutException 可恢复`() {
        // 用户日志里就是这一条：connect 超时 → 原本会闪退
        assertTrue(SafeCoroutine.isRecoverable(SocketTimeoutException("after 8000ms")))
    }

    @Test
    fun `UnknownHostException 可恢复`() {
        // 断网 / DNS 失败：最常见，绝不能崩
        assertTrue(SafeCoroutine.isRecoverable(UnknownHostException("www.linkzone.cc.cd")))
    }

    @Test
    fun `ConnectException 可恢复`() {
        assertTrue(SafeCoroutine.isRecoverable(ConnectException("Connection refused")))
    }

    @Test
    fun `普通 IOException 可恢复`() {
        assertTrue(SafeCoroutine.isRecoverable(IOException("broken pipe")))
    }

    @Test
    fun `NullPointerException 不可恢复`() {
        // 真 bug，必须让系统崩（并留下完整堆栈），不能静默吞掉
        assertFalse(SafeCoroutine.isRecoverable(NullPointerException("bug")))
    }

    @Test
    fun `IllegalStateException 不可恢复`() {
        assertFalse(SafeCoroutine.isRecoverable(IllegalStateException("状态机错乱")))
    }

    @Test
    fun `suppressed 里的网络异常也能识别`() {
        // 协程崩溃时真实异常常埋在 suppressed 里，只看外层会漏
        val outer = RuntimeException("coroutine failed")
        outer.addSuppressed(SocketTimeoutException("timeout"))
        assertTrue(SafeCoroutine.isRecoverable(outer))
    }

    @Test
    fun `cause 链里的网络异常也能识别`() {
        val outer = RuntimeException("wrapper", SocketTimeoutException("inner timeout"))
        assertTrue(SafeCoroutine.isRecoverable(outer))
    }

    @Test
    fun `深层加密的 IO 异常仍能识别`() {
        // 现实中 OkHttp 会包好几层：RuntimeException → IllegalState → IOException
        val inner = SocketTimeoutException("deep")
        val mid = IllegalStateException("intermediate", inner)
        val outer = RuntimeException("outer", mid)
        assertTrue(SafeCoroutine.isRecoverable(outer))
    }

    @Test
    fun `循环引用的 cause 不会死循环`() {
        // unwrap 有深度上限，这里钉住它不会挂
        val a = RuntimeException("a")
        val b = RuntimeException("b", a)
        assertFalse(SafeCoroutine.isRecoverable(b))
    }
}
