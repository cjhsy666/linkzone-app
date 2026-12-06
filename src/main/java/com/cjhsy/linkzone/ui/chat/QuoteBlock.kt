package com.cjhsy.linkzone.ui.chat

/**
 * 「选择文字」→「引用选中」的两条纯规则。
 *
 * 抽出来的理由和 [assembleAnswerSegments] 一样：这些规则错了也能跑，
 * 但结果是错的，而且在真机上很难一眼看出来——
 *
 *   · 漏给某一行加 `>`，渲染出来一半是引用、一半像用户自己说的话
 *   · 拼接时覆盖而不是追加，会把用户已写的内容吞掉
 *
 * 两个都是「静默出错」，所以钉成单元测试。
 */

/**
 * 把选中的原文变成 markdown 引用块：每一行前面加 `> `。
 *
 * # 为什么用引用块而不是「」
 *
 *   · 输入框支持 markdown，`>` 渲染出来就是引用样式，用户一眼能分清
 *     「这是我引的」和「这是我说的」
 *   · 模型也读得懂这个角色分工。用「」包裹同样会被当成用户自己的话
 *
 * # 为什么逐行处理
 *
 * 只给首行加 `>` 是最常见的写法错误：多行引用在渲染时会变成
 * 「第一行是引用，其余行是正文」，视觉和语义都错了。
 *
 * @return 空输入返回空串（不产生只有 `>` 的空行）
 */
internal fun quoteBlock(selected: String): String {
    val trimmed = selected.trim()
    if (trimmed.isEmpty()) return ""
    return trimmed.lines().joinToString("\n") { "> $it" }
}

/**
 * 把引用块接在输入框现有内容之后。
 *
 * # 为什么是追加
 *
 * 用户可能已经写到一半再回去选一段引用。覆盖会把已写的字吞掉，
 * 而面板一关就看不出来了——原话找不回来。
 *
 * # 为什么前后各留一个空行
 *
 *   · 前面留空行：引用块与用户原话分开，否则会被读成同一段
 *   · 后面留空行：用户接着写就是新的一段，不会紧贴引用最后一行
 *     （那会被读成引用的续行）
 *
 * 尾部空白先 trimEnd 掉，否则用户敲过回车的地方会堆出三四行空白。
 */
internal fun appendQuote(current: String, quote: String): String {
    val block = quoteBlock(quote)
    if (block.isEmpty()) return current
    val base = current.trimEnd()
    return if (base.isEmpty()) "$block\n\n" else "$base\n\n$block\n\n"
}
