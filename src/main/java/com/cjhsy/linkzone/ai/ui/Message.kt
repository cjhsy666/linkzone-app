package com.cjhsy.linkzone.ai.ui

import kotlinx.serialization.Serializable
import kotlinx.serialization.Transient
import kotlinx.serialization.encodeToString
import com.cjhsy.linkzone.ai.core.MessageRole
import com.cjhsy.linkzone.ai.core.TokenUsage
import com.cjhsy.linkzone.ai.provider.Model
import com.cjhsy.linkzone.ai.util.LocalDateTimeSerializer
import com.cjhsy.linkzone.ai.util.json
import java.time.LocalDateTime
import java.time.ZoneId
import java.time.Instant
import kotlin.math.roundToInt

// 公共消息抽象, 具体的Provider实现会转换为API接口需要的DTO
@Serializable
data class UIMessage(
    val id: String = java.util.UUID.randomUUID().toString(),
    val role: MessageRole,
    val parts: List<UIMessagePart>,
    val annotations: List<UIMessageAnnotation> = emptyList(),
    @Serializable(with = LocalDateTimeSerializer::class)
    val createdAt: LocalDateTime = LocalDateTime.now(ZoneId.systemDefault()),
    @Serializable(with = LocalDateTimeSerializer::class)
    val finishedAt: LocalDateTime? = null,
    val modelId: String? = null,
    // 模型名称的快照：modelId 指向的模型被删除后，靠它继续显示这条消息由谁生成
    val modelSnapshot: ModelSnapshot? = null,
    val usage: TokenUsage? = null,
    val translation: String? = null,
    // 压缩检查点：此消息是它之前全部历史的摘要，组装请求时从最后一个检查点开始取
    val isContextCheckpoint: Boolean = false,
    // 请求期间生成的内部消息；该标记仅在内存中使用
    @Transient
    val isSynthetic: Boolean = false,
) {
    fun summaryAsText(maxLength: Int = Int.MAX_VALUE): String {
        val text = "[${role.name}]: " + parts.joinToString(separator = "\n") { part ->
            when (part) {
                is UIMessagePart.Text -> part.text
                else -> ""
            }
        }
        return if (text.length > maxLength) text.take(maxLength) + "..." else text
    }

    fun toText() = parts.joinToString(separator = "\n") { part ->
        when (part) {
            is UIMessagePart.Text -> part.text
            else -> ""
        }
    }

    fun getTools() = parts.filterIsInstance<UIMessagePart.Tool>()

    fun isValidToUpload() = parts.any { part ->
        when (part) {
            is UIMessagePart.Text -> part.text.isNotBlank()
            is UIMessagePart.Image -> part.url.isNotBlank()
            is UIMessagePart.Video -> part.url.isNotBlank()
            is UIMessagePart.Audio -> part.url.isNotBlank()
            is UIMessagePart.Document -> part.url.isNotBlank()
            is UIMessagePart.Reasoning -> part.reasoning.isNotBlank()
            else -> true
        }
    }

    inline fun <reified P : UIMessagePart> hasPart(): Boolean {
        return parts.any {
            it is P
        }
    }

    fun hasBase64Part(): Boolean = parts.any {
        it is UIMessagePart.Image && it.url.startsWith("data:")
    }

    /**
     * 用快照还原出一个只用于展示名称和图标的 [Model]
     *
     * 仅在按 [modelId] 查不到模型时使用；其余字段都是默认值，不能拿它发起请求。
     */
    fun snapshotModel(): Model? {
        val id = modelId ?: return null
        val snapshot = modelSnapshot ?: return null
        return Model(modelId = snapshot.modelId, displayName = snapshot.displayName, id = id)
    }

    companion object {
        fun system(prompt: String) = UIMessage(
            role = MessageRole.SYSTEM,
            parts = listOf(UIMessagePart.Text(prompt))
        )

        fun user(prompt: String) = UIMessage(
            role = MessageRole.USER,
            parts = listOf(UIMessagePart.Text(prompt))
        )

        fun assistant(prompt: String) = UIMessage(
            role = MessageRole.ASSISTANT,
            parts = listOf(UIMessagePart.Text(prompt))
        )
    }
}

/**
 * 消息上保存的模型名称快照, 对应 [Model.modelId] 与 [Model.displayName]
 */
@Serializable
data class ModelSnapshot(
    val modelId: String,
    val displayName: String,
)

/**
 * 判断这个消息是否有有任何用户**可输入内容**
 *
 * 例如: 文本，图片, 文档
 */
fun List<UIMessagePart>.isEmptyInputMessage(): Boolean {
    if (this.isEmpty()) return true
    return this.all { message ->
        when (message) {
            is UIMessagePart.Text -> message.text.isBlank()
            is UIMessagePart.Image -> message.url.isBlank()
            is UIMessagePart.Document -> message.url.isBlank()
            is UIMessagePart.Video -> message.url.isBlank()
            is UIMessagePart.Audio -> message.url.isBlank()
            else -> true
        }
    }
}

/**
 * 判断这个消息在UI上是否显示任何内容
 */
fun List<UIMessagePart>.isEmptyUIMessage(): Boolean {
    if (this.isEmpty()) return true
    return this.all { message ->
        when (message) {
            is UIMessagePart.Text -> message.text.isBlank()
            is UIMessagePart.Image -> message.url.isBlank()
            is UIMessagePart.Document -> message.url.isBlank()
            is UIMessagePart.Reasoning -> message.reasoning.isBlank()
            is UIMessagePart.Video -> message.url.isBlank()
            is UIMessagePart.Audio -> message.url.isBlank()
            is UIMessagePart.Tool,
            is UIMessagePart.ServerTool,
                -> false
            else -> true
        }
    }
}

/**
 * 截断后保留的消息条数占上限的比例
 *
 * 越小则截断点前进的步幅越大, 连续命中缓存的轮数越多, 但一次丢弃的上下文也越多
 */
private const val CONTEXT_KEEP_RATIO = 0.5f

/**
 * 字符数 → token 数的保守折算系数。
 *
 * 实测本 App 的中文+代码会话是 2.82 字符/token。取 2.5（更小 = 假设每个
 * token 吃掉更少字符 = 算出的预算更保守），保证「估算不超真实窗口」。
 *
 * 为什么不用 4：那是纯英文的典型值。中文、代码、JSON 都远低于 4，
 * 用 4 会让预算虚高近一倍，正是「算着刚好、实际 400」的来源。
 */
private const val CHARS_PER_TOKEN = 2.5

/**
 * 按 token 预算换算出字符预算（供 [limitByBudget] 使用）。
 *
 * 为什么要有这一步而不是直接用 token：我们的估算器数的是字符，
 * 没有词表就无法精确 tokenize。用保守系数折算，误差方向始终是「少装」，
 * 不会出现「以为装下了、其实超了」。
 */
fun charBudgetFor(tokenBudget: Int): Int =
    (tokenBudget * CHARS_PER_TOKEN).toInt().coerceAtLeast(4_000)

/**
 * 兜底字符预算：模型窗口未知、调用方也没传预算时使用。
 *
 * 按 128k 窗口推出来（见 [com.cjhsy.linkzone.ai.provider.resolveInputTokenBudget]），
 * 只作最后一道防线，正常路径都会传入按模型算好的预算。
 */
const val CONTEXT_CHAR_BUDGET = 240_000

/**
 * 估算一条消息在请求体里的字符量。
 *
 * 只求量级正确，不做精确 tokenize（那要引入词表，代价远大于收益）。
 * 图片按内联后的 base64 长度折算：一张 1024px 的 JPEG 大约 8k 字符。
 */
fun UIMessage.estimatedChars(): Int = parts.sumOf { part ->
    when (part) {
        is UIMessagePart.Text -> part.text.length
        is UIMessagePart.Reasoning -> part.reasoning.length
        is UIMessagePart.Tool -> part.input.length + part.output.sumOf { out ->
            when (out) {
                is UIMessagePart.Text -> out.text.length
                is UIMessagePart.Image -> IMAGE_EQUIV_CHARS
                else -> 64
            }
        }
        is UIMessagePart.Image -> IMAGE_EQUIV_CHARS
        is UIMessagePart.Video, is UIMessagePart.Audio -> IMAGE_EQUIV_CHARS
        is UIMessagePart.Document -> 4_000 + part.fileName.length
        is UIMessagePart.ServerTool -> 512
        is UIMessagePart.ToolCall, is UIMessagePart.ToolResult -> 256
        is UIMessagePart.Search -> 256
    }
}

private const val IMAGE_EQUIV_CHARS = 8_000

/**
 * 按字符预算截断上下文（条数截断之外的第二道闸）。
 *
 * 保留策略与 [limitContext] 一致：system 在前、压缩检查点必留、从尾部往前装。
 * 唯一区别是装到超预算为止，而不是数到 limit 条为止。
 *
 * 截断点仍走 [alignContextStart]，不会把 tool call 和它的结果拆散——
 * 拆散的请求会被上游直接判为非法。
 */
fun List<UIMessage>.limitByBudget(maxChars: Int = CONTEXT_CHAR_BUDGET): List<UIMessage> {
    if (maxChars <= 0 || isEmpty()) return this
    // 先做一次总量判断：没超预算就原样返回。
    // 少了这一步，「刚好装得下」的路径会走到下面的拼接，把第一条 system 拼两遍。
    if (sumOf { it.estimatedChars() } <= maxChars) return this

    val checkpointIndex = indexOfLast { it.isContextCheckpoint }
    val head = if (checkpointIndex >= 0) listOf(this[checkpointIndex]) else emptyList()
    val bodyStart = if (checkpointIndex >= 0) checkpointIndex + 1 else 0
    // 只钉住第一条 system：它是 agent 的人格与规则，丢了整轮都会跑偏。
    // 后续注入的合成 system 属于历史的一部分，可以随窗口一起滚出去。
    val pinnedSystem = when {
        this[0].role != MessageRole.SYSTEM -> emptyList()
        checkpointIndex == 0 -> emptyList() // 与 head 重复
        else -> listOf(this[0])
    }

    var used = head.sumOf { it.estimatedChars() } + pinnedSystem.sumOf { it.estimatedChars() }
    var start = size
    // 第一条 system 已计入 used 并在结果里单独拼在最前，循环里不能再重复装一次
    val pinnedIndex = if (pinnedSystem.isEmpty()) -1 else 0
    for (i in (size - 1) downTo bodyStart) {
        if (i == pinnedIndex) continue
        val cost = this[i].estimatedChars()
        // 至少要留一条消息，否则请求体里只剩 system，模型无从下手
        if (used + cost > maxChars && start < size) break
        used += cost
        start = i
    }
    if (start >= size) return this

    // 本轮意图保护（dshgo 的 latestUser 规则）：
    // 最后一条 user 消息是这次请求要回答的东西，丢掉它等于答非所问。
    // 超预算也要带上——预算超一点会被服务端压缩/容忍，答非所问则是直接的错误答案。
    val latestUserIndex = (size - 1 downTo bodyStart)
        .firstOrNull { this[it].role == MessageRole.USER }
    if (latestUserIndex != null && start > latestUserIndex) {
        start = latestUserIndex
    }
    // 回退到安全点：不能在 tool 结果处开窗（它的 tool_call 被丢掉的话上游直接拒绝）。
    // 必须在**完整列表**上回退，子列表上的下标已经失去前文，退不回去。
    //
    // 下界有两重约束：
    //  - bodyStart：回退越过压缩检查点会让它被拼两次
    //  - pinnedSystem 占用的下标（0）：它已单独拼在最前，subList 不能再包含一次
    val lowerBound = maxOf(bodyStart, if (pinnedSystem.isEmpty()) 0 else 1)
    val alignedStart = alignContextStart(start.coerceIn(lowerBound, size - 1))
        .coerceIn(lowerBound, size - 1)
    return pinnedSystem + head + subList(alignedStart, size)
}

/**
 * 压缩单条工具结果的长度。
 *
 * 为什么在「组装上下文」时做，而不是落库时做：
 * 落库的 `tool` 段已经截到 2000 字符（给历史回放用），但**本轮刚执行完**的
 * 工具结果还完整躺在内存的 `messages` 里，是 32KB 级别的原文。一轮里跑五个
 * `workspace_shell` 就会把 160KB 直接塞进下一次请求——正是"流式一直超时"的
 * 直接原因之一。
 *
 * 保留头尾（报错信息通常在尾部），中间标注省略量，模型可据此再 grep。
 */
fun List<UIMessage>.clampToolOutputs(maxCharsPerTool: Int = 6_000): List<UIMessage> =
    map outer@{ msg ->
        if (msg.parts.none { it is UIMessagePart.Tool }) return@outer msg
        msg.copy(parts = msg.parts.map inner@{ part ->
            if (part !is UIMessagePart.Tool) return@inner part
            val texts = part.output.filterIsInstance<UIMessagePart.Text>()
            val joined = texts.joinToString("\n") { it.text }
            if (joined.length <= maxCharsPerTool) return@inner part
            val head = maxCharsPerTool * 3 / 4
            val tail = maxCharsPerTool - head
            val omitted = joined.length - head - tail
            val clipped = buildString {
                append(joined, 0, head)
                append("\n[… ").append(omitted)
                append(" chars omitted; narrow the command (grep/sed/head) to read the middle …]\n")
                append(joined, joined.length - tail, joined.length)
            }
            // 只替换文本部分：工具产出的图片（image_generate 等）必须原样保留，
            // 否则模型和用户都会看不到图，而且没有任何报错。
            val nonText = part.output.filter { it !is UIMessagePart.Text }
            part.copy(output = listOf(UIMessagePart.Text(clipped)) + nonText)
        })
    }

/**
 * 截取实际发送给模型的上下文
 *
 * 先丢弃最后一个压缩检查点之前的消息(它们只保留给用户查看), 再按 [limit] 限制条数。
 * 检查点本身是被压缩历史的唯一来源, 始终保留, 条数限制只作用于它之后的消息。
 *
 * @param limit 触发截断的消息条数上限, 小于等于 0 表示不限制
 */
fun List<UIMessage>.limitContext(limit: Int): List<UIMessage> {
    val checkpointIndex = indexOfLast { it.isContextCheckpoint }
    if (checkpointIndex < 0) return limitMessageCount(limit)
    return listOf(this[checkpointIndex]) + subList(checkpointIndex + 1, size).limitMessageCount(limit)
}

/**
 * 按阶梯式(滞回)策略限制上下文消息数量
 *
 * 与每轮平移一条的滑动窗口不同, 截断点只在消息数越过 [limit] 时才前进一大步,
 * 在此之后的连续多轮里保持不动, 使请求前缀保持稳定, 从而命中提示词缓存。
 * 截断点仅由消息条数推导, 不需要额外持久化状态, 且对追加消息天然稳定。
 *
 * 保留的条数始终落在 `[limit * CONTEXT_KEEP_RATIO, limit)` 区间内。
 *
 * @param limit 触发截断的消息条数上限, 小于等于 0 表示不限制
 */
private fun List<UIMessage>.limitMessageCount(limit: Int): List<UIMessage> {
    if (limit <= 0 || this.size <= limit) return this

    // 截断后回落到的目标条数, 以及两次截断之间截断点前进的步幅
    // limit 为 1 时无法构造滞回(步幅至少为 1), 此时退化为逐条平移的滑动窗口
    val target = (limit * CONTEXT_KEEP_RATIO).roundToInt().coerceIn(1, limit)
    val stride = (limit - target).coerceAtLeast(1)

    // 每越过一级台阶, 截断点前进 stride 条; 台阶之内截断点不动
    // 上界兜底保证至少保留一条消息, 正常路径(limit >= 2)不会触发
    val startIndex = (((this.size - limit) / stride + 1) * stride).coerceAtMost(this.size - 1)

    return this.subList(alignContextStart(startIndex), this.size)
}

/**
 * 将截断起点回退到安全边界, 避免把 tool call 与其结果拆散, 或让上下文从半截的工具调用开始
 *
 * 只会向前(下标减小)调整, 因此不会破坏 [limitMessageCount] 保留条数的下界。
 * 调整只依赖 `[0, startIndex]` 区间内的消息, 这部分在追加新消息时不会变化, 结果因此保持稳定。
 */
private fun List<UIMessage>.alignContextStart(startIndex: Int): Int {
    var adjustedStartIndex = startIndex

    // 循环往前查找, 直到满足所有依赖条件
    var needsAdjustment = true
    val visitedIndices = mutableSetOf<Int>()

    while (needsAdjustment && adjustedStartIndex > 0) {
        needsAdjustment = false

        // 防止无限循环
        if (adjustedStartIndex in visitedIndices) break
        visitedIndices.add(adjustedStartIndex)

        val currentMessage = this[adjustedStartIndex]

        // 如果当前消息包含已执行的tool（有output），往前查找对应的tool call
        if (currentMessage.getTools().any { it.isExecuted }) {
            for (i in adjustedStartIndex - 1 downTo 0) {
                if (this[i].getTools().any { !it.isExecuted }) {
                    adjustedStartIndex = i
                    needsAdjustment = true
                    break
                }
            }
        }

        // 如果当前消息包含未执行的tool call，往前查找对应的用户消息
        if (currentMessage.getTools().any { !it.isExecuted }) {
            for (i in adjustedStartIndex - 1 downTo 0) {
                if (this[i].role == MessageRole.USER) {
                    adjustedStartIndex = i
                    needsAdjustment = true
                    break
                }
            }
        }
    }

    return adjustedStartIndex
}

/**
 * Sort message parts by type priority:
 * - Reasoning (-1): shown first
 * - Text, Tool, ServerTool, ToolCall, ToolResult, Search (0): middle
 * - Image, Video, Audio, Document (1): shown last
 *
 * WARNING: This function is intended for migration only.
 * Do not use for new messages as it may break the semantic order
 * when a message contains multiple Reasoning/Text parts.
 */
@Deprecated(
    message = "Only use for migration. May break semantic order for messages with multiple Reasoning/Text parts.",
    level = DeprecationLevel.WARNING
)
fun List<UIMessagePart>.toSortedMessageParts(): List<UIMessagePart> {
    // Skip sorting if multiple Reasoning or Text parts exist to preserve semantic order
    val reasoningCount = count { it is UIMessagePart.Reasoning }
    val textCount = count { it is UIMessagePart.Text }
    if (reasoningCount > 1 || textCount > 1) {
        return this
    }
    return sortedBy { part ->
        when (part) {
            is UIMessagePart.Reasoning -> -1
            is UIMessagePart.Text -> 0
            is UIMessagePart.Tool -> 0
            is UIMessagePart.ServerTool -> 0
            is UIMessagePart.ToolCall -> 0
            is UIMessagePart.ToolResult -> 0
            is UIMessagePart.Search -> 0
            is UIMessagePart.Image -> 1
            is UIMessagePart.Video -> 1
            is UIMessagePart.Audio -> 1
            is UIMessagePart.Document -> 1
        }
    }
}

fun UIMessage.finishReasoning(): UIMessage {
    return copy(
        parts = parts.map { part ->
            when (part) {
                is UIMessagePart.Reasoning -> {
                    if (part.finishedAt == null) {
                        part.copy(
                            finishedAt = Instant.now()
                        )
                    } else {
                        part
                    }
                }

                else -> part
            }
        }
    )
}

fun UIMessage.finishPendingTools(
    transform: (UIMessagePart.Tool) -> UIMessagePart.Tool
): UIMessage {
    val updatedParts = parts.map { part ->
        if (part is UIMessagePart.Tool && !part.isExecuted) {
            transform(part)
        } else {
            part
        }
    }

    if (updatedParts == parts) {
        return this
    }

    return copy(
        parts = updatedParts,
        finishedAt = LocalDateTime.now(ZoneId.systemDefault())
    ).finishReasoning()
}

/**
 * Migrate legacy ToolCall parts to new Tool type within a single message.
 * This converts ToolCall parts to Tool parts with empty output.
 */
@Suppress("DEPRECATION")
private fun UIMessage.migrateToolParts(): UIMessage {
    val toolCalls = parts.filterIsInstance<UIMessagePart.ToolCall>()
    if (toolCalls.isEmpty()) {
        // Even if no ToolCall migration needed, ensure parts are sorted
        val sortedParts = parts.toSortedMessageParts()
        return if (sortedParts != parts) copy(parts = sortedParts) else this
    }

    val migratedParts = parts.map { part ->
        if (part is UIMessagePart.ToolCall) {
            UIMessagePart.Tool(
                toolCallId = part.toolCallId,
                toolName = part.toolName,
                input = part.arguments,
                output = emptyList(),
                approvalState = part.approvalState,
                metadata = part.metadata
            )
        } else {
            part
        }
    }
    return copy(parts = migratedParts.toSortedMessageParts())
}

/**
 * Migrate TOOL role messages into previous ASSISTANT messages by
 * merging ToolResult parts into corresponding Tool parts.
 * Returns the migrated list with TOOL messages removed.
 */
@Suppress("DEPRECATION")
fun List<UIMessage>.migrateToolMessages(): List<UIMessage> {
    val result = mutableListOf<UIMessage>()
    var i = 0

    while (i < size) {
        val message = this[i]

        // If this is a TOOL role message, merge its results into previous ASSISTANT message
        if (message.role == MessageRole.TOOL) {
            val toolResults = message.parts.filterIsInstance<UIMessagePart.ToolResult>()
            if (result.isNotEmpty() && result.last().role == MessageRole.ASSISTANT) {
                // Find the last ASSISTANT message and update its Tool parts with results
                val lastAssistant = result.removeAt(result.lastIndex)
                val updatedParts = lastAssistant.parts.map { part ->
                    if (part is UIMessagePart.Tool && !part.isExecuted) {
                        val matchingResult = toolResults.find { result -> result.toolCallId == part.toolCallId }
                        if (matchingResult != null) {
                            part.copy(
                                output = listOf(
                                    UIMessagePart.Text(
                                        json.encodeToString(matchingResult.content)
                                    )
                                )
                            )
                        } else {
                            part
                        }
                    } else if (part is UIMessagePart.ToolCall) {
                        // Also handle legacy ToolCall parts
                        val matchingResult = toolResults.find { result -> result.toolCallId == part.toolCallId }
                        if (matchingResult != null) {
                            UIMessagePart.Tool(
                                toolCallId = part.toolCallId,
                                toolName = part.toolName,
                                input = part.arguments,
                                output = listOf(
                                    UIMessagePart.Text(
                                        json.encodeToString(matchingResult.content)
                                    )
                                ),
                                approvalState = part.approvalState,
                                metadata = part.metadata
                            )
                        } else {
                            UIMessagePart.Tool(
                                toolCallId = part.toolCallId,
                                toolName = part.toolName,
                                input = part.arguments,
                                output = emptyList(),
                                approvalState = part.approvalState,
                                metadata = part.metadata
                            )
                        }
                    } else {
                        part
                    }
                }
                result.add(lastAssistant.copy(parts = updatedParts.toSortedMessageParts()))
            }
            // Skip the TOOL message (don't add it to result)
            i++
            continue
        }

        // For other messages, migrate their tool parts first
        result.add(message.migrateToolParts())
        i++
    }

    return result
}
