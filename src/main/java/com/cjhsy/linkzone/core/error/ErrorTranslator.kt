package com.cjhsy.linkzone.core.error

import com.cjhsy.linkzone.core.network.ApiException
import java.net.ConnectException
import java.net.SocketTimeoutException
import java.net.UnknownHostException
import javax.net.ssl.SSLException

/**
 * 全局异常翻译器：把任意 Throwable 映射为面向用户的中文消息。
 *
 * 覆盖三类来源：
 * 1. 业务异常 [ApiException] —— 服务端 message 优先（服务端应返回中文业务文案）
 * 2. 网络异常（超时 / 断连 / 域名解析失败 / SSL）—— 按类型翻译
 * 3. LLM Provider / MCP / 解析等内部英文异常 —— 按消息关键字翻译
 *
 * 无法识别时透传原始 message（保留诊断信息），仅当 message 为空时返回 [fallback]。
 */
fun Throwable.toUserMessage(fallback: String = ErrorMessages.GENERIC): String {
    // 协程取消：不应展示错误
    if (this is kotlinx.coroutines.CancellationException) return fallback

    // 1. 业务异常：服务端 message 优先；特定 code 覆盖
    if (this is ApiException) {
        val serverMsg = message?.takeIf { it.isNotBlank() }
        return when (code) {
            ApiException.CODE_UNAUTHORIZED -> ErrorMessages.AUTH_EXPIRED
            ApiException.CODE_FORBIDDEN -> ErrorMessages.AUTH_FORBIDDEN
            ApiException.CODE_NOT_FOUND -> ErrorMessages.AUTH_NOT_FOUND
            ApiException.CODE_SERVER_ERROR -> serverMsg ?: ErrorMessages.SERVER_ERROR
            else -> serverMsg ?: fallback
        }
    }

    val raw = (message ?: "").trim()

    // 2. 网络异常：按类型优先
    when (this) {
        is SocketTimeoutException -> return ErrorMessages.NETWORK_TIMEOUT
        is UnknownHostException -> return ErrorMessages.NETWORK_UNREACHABLE
        is ConnectException -> return ErrorMessages.NETWORK_UNREACHABLE
        is SSLException -> return "网络安全连接失败，请检查时间设置后重试"
        is java.io.IOException -> return ErrorMessages.NETWORK
    }

    return raw.toUserMessageByKeyword(fallback)
}

/**
 * 把一段**原始错误文本**翻译成用户文案。
 *
 * 为什么需要 String 版本：`ExecutionEvent.Failed` 携带的是引擎从
 * provider/网关捕获到的一句 `String`（例如 `stream timeout: no data
 * received within 2m0s`），已经脱离了 Throwable。没有这个重载时，调用方
 * 只能把它原样贴到界面上，用户看到的就是服务端内部英文文案。
 *
 * 两个入口共用同一份关键字表，避免「异常路径翻译了、字符串路径没翻译」
 * 这种只在一半路径上生效的修补。
 */
fun String.toUserMessage(fallback: String = ErrorMessages.GENERIC): String {
    val raw = trim()
    if (raw.isBlank()) return fallback
    return raw.toUserMessageByKeyword(fallback)
}

// 3. 按关键字翻译（只保留精准匹配，宽泛匹配宁可透传原文）
private fun String.toUserMessageByKeyword(fallback: String): String {
    val raw = this
    return when {
        // HTTP 状态码透出
        raw.contains("401") -> ErrorMessages.AUTH_EXPIRED
        raw.contains("403") -> ErrorMessages.AUTH_FORBIDDEN
        raw.contains("429") || raw.contains("rate limit", ignoreCase = true)
            || raw.contains("too many requests", ignoreCase = true) -> ErrorMessages.RATE_LIMITED
        raw.contains("insufficient", ignoreCase = true)
            || raw.contains("quota", ignoreCase = true)
            || raw.contains("balance", ignoreCase = true) -> ErrorMessages.MODEL_NO_BALANCE

        // 模型服务
        raw.contains("Failed to get response", ignoreCase = true) -> ErrorMessages.MODEL_RESPONSE_FAIL
        raw.contains("Stream failed", ignoreCase = true) -> ErrorMessages.MODEL_STREAM_FAIL
        // 服务端 llm 层的三类流中断。文案必须区分开：
        // 「idle timeout」才是上游真的不说话；「aborted: caller ctx deadline」
        // 是网关/请求预算到期（配置问题，不是网络差）；「truncated」是上游提前断流。
        raw.contains("stream idle timeout", ignoreCase = true)
            || raw.contains("stream timeout", ignoreCase = true) -> ErrorMessages.MODEL_STREAM_TIMEOUT
        raw.contains("stream aborted", ignoreCase = true) -> ErrorMessages.MODEL_STREAM_TIMEOUT
        raw.contains("stream truncated", ignoreCase = true) -> ErrorMessages.MODEL_STREAM_FAIL
        raw.contains("context_length_exceeded", ignoreCase = true)
            || raw.contains("maximum context length", ignoreCase = true)
            || raw.contains("too many tokens", ignoreCase = true) -> ErrorMessages.MODEL_CONTEXT_TOO_LARGE

        // 工具
        raw.contains("MCP", ignoreCase = true) -> ErrorMessages.MCP_EXEC_FAIL
        raw.contains("timed out", ignoreCase = true) -> ErrorMessages.NETWORK_TIMEOUT
        raw.contains("timeout", ignoreCase = true) -> ErrorMessages.NETWORK_TIMEOUT
        raw.contains("connection reset", ignoreCase = true)
            || raw.contains("broken pipe", ignoreCase = true) -> ErrorMessages.NETWORK
        // Android 上服务端重启/连接被中间设备掐断时的典型报错，
        // 原生文案是「Software caused connection abort」，用户完全看不懂。
        raw.contains("connection abort", ignoreCase = true)
            || raw.contains("connection closed", ignoreCase = true)
            || raw.contains("unexpected end of stream", ignoreCase = true) -> ErrorMessages.NETWORK
        raw.contains("unable to resolve host", ignoreCase = true)
            || raw.contains("no address associated", ignoreCase = true) -> ErrorMessages.NETWORK_UNREACHABLE

        // 解析
        raw.contains("Failed to decode", ignoreCase = true) -> "数据解析失败"
        raw.contains("Unable to find", ignoreCase = true) -> ErrorMessages.DOC_PARSE_FAIL

        // 已是中文或包含中文 → 直接用原文
        raw.any { it.code in 0x4E00..0x9FFF } -> raw

        // 识别不了：透传原文，便于用户/开发者定位真实原因
        else -> raw
    }
}
