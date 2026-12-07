package com.cjhsy.linkzone.data.ai

import com.cjhsy.linkzone.ai.core.InputSchema
import com.cjhsy.linkzone.ai.core.Tool
import com.cjhsy.linkzone.ai.ui.UIMessagePart
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put
import okhttp3.OkHttpClient
import okhttp3.Request
import org.jsoup.Jsoup
import java.util.concurrent.TimeUnit

/** 单次返回上限，避免整页 HTML 撑爆上下文 */
private const val WEB_FETCH_MAX_CHARS = 20_000

private val webFetchClient: OkHttpClient by lazy {
    OkHttpClient.Builder()
        .connectTimeout(15, TimeUnit.SECONDS)
        .readTimeout(30, TimeUnit.SECONDS)
        .followRedirects(true)
        .followSslRedirects(true)
        .build()
}

/**
 * `web_fetch` —— 直接抓取一个已知 URL，并把 HTML 抽成可读纯文本。
 *
 * # 与 scrape_web 的分工
 *
 * `scrape_web` 走搜索服务商（Tavily / Exa）的抓取接口，未配置搜索服务时
 * 整个搜索工具集都不会注入；`web_fetch` 用本机网络直连，只要用户打开了
 * 「联网搜索」开关就可用，解决「给了我一个链接，但我没有搜索服务商」的场景。
 *
 * 它不做网页发现 —— 那仍然是 `search_web` 的职责。
 */
fun buildWebFetchTool(): Tool = Tool(
    name = "web_fetch",
    description = """
        Fetch a specific URL and return its readable text content.
        Use this when the user gives an exact link or when the URL is already known.
        HTML pages are cleaned into plain text; JSON and plain text are returned as-is.
        This tool cannot discover pages — use search_web when you only have keywords.
        Content is truncated to $WEB_FETCH_MAX_CHARS characters.
    """.trimIndent().replace("\n", " "),
    parameters = {
        InputSchema.Obj(
            properties = buildJsonObject {
                put("url", buildJsonObject {
                    put("type", "string")
                    put("description", "Absolute http/https URL to fetch.")
                })
                put("max_chars", buildJsonObject {
                    put("type", "integer")
                    put("description", "Optional truncation limit. Default $WEB_FETCH_MAX_CHARS, max 60000.")
                })
            },
            required = listOf("url")
        )
    },
    execute = { args ->
        val params = args.jsonObject
        val url = params["url"]?.jsonPrimitive?.contentOrNull?.trim().orEmpty()
        if (url.isEmpty()) error("url is required")
        if (!url.startsWith("http://") && !url.startsWith("https://")) {
            error("url must start with http:// or https://")
        }
        val limit = (params["max_chars"]?.jsonPrimitive?.intOrNull ?: WEB_FETCH_MAX_CHARS)
            .coerceIn(1_000, 60_000)

        val request = Request.Builder()
            .url(url)
            .header("User-Agent", "Mozilla/5.0 (Linux; Android 14) LinkZone/1.0")
            .header(
                "Accept",
                "text/html,application/xhtml+xml,application/json,text/plain;q=0.9,*/*;q=0.8"
            )
            .get()
            .build()

        val payload = withContext(Dispatchers.IO) {
            runCatching {
                webFetchClient.newCall(request).execute().use { resp ->
                    val raw = resp.body?.string().orEmpty()
                    val contentType = resp.header("Content-Type").orEmpty().lowercase()
                    val text = if ("html" in contentType || raw.trimStart().startsWith("<")) {
                        htmlToText(raw, url)
                    } else {
                        raw
                    }
                    buildJsonObject {
                        put("ok", resp.isSuccessful)
                        put("status", resp.code)
                        put("url", resp.request.url.toString())
                        put("content_type", contentType)
                        put("truncated", text.length > limit)
                        put("text", text.take(limit))
                    }
                }
            }.getOrElse { e ->
                buildJsonObject {
                    put("ok", false)
                    put("url", url)
                    put("error", e.message ?: e.javaClass.simpleName)
                }
            }
        }
        listOf(UIMessagePart.Text(payload.toString()))
    }
)

/**
 * HTML → 纯文本。
 *
 * 去掉脚本、样式、导航、页脚等噪声后，优先取 `<article>` / `<main>`，
 * 再退回 `<body>`。`wholeText()` 保留块级元素的换行，比 `text()`
 * 把整页压成一行更利于模型阅读。
 */
private fun htmlToText(html: String, baseUrl: String): String {
    val doc = Jsoup.parse(html, baseUrl)
    doc.select("script,style,noscript,svg,iframe,nav,footer,header,aside,form,button").remove()
    val root = doc.selectFirst("article") ?: doc.selectFirst("main") ?: doc.body()
    return root.wholeText()
        .lines()
        .map { it.trim() }
        .filter { it.isNotEmpty() }
        .joinToString("\n")
}
