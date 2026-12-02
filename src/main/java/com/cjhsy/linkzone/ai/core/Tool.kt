package com.cjhsy.linkzone.ai.core

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import com.cjhsy.linkzone.ai.provider.Model
import com.cjhsy.linkzone.ai.ui.UIMessage
import com.cjhsy.linkzone.ai.ui.UIMessagePart

data class Tool(
    val name: String,
    val description: String,
    val parameters: () -> InputSchema? = { null },
    val systemPrompt: (model: Model, messages: List<UIMessage>) -> String = { _, _ -> "" },
    val needsApproval: (JsonElement) -> Boolean = { false },
    val execute: suspend (JsonElement) -> List<UIMessagePart>
)

@Serializable
sealed class InputSchema {
    @Serializable
    @SerialName("object")
    data class Obj(
        val properties: JsonObject,
        val required: List<String>? = null,
        /**
         * 模型能否传 schema 之外的字段。默认 false。
         *
         * 不开这条时，模型会习惯性加 `"reason": "..."` 之类的字段来表达意图，
         * 工具解析时忽略，用户永远看不到——白白多花 token，还可能掩盖真实错误。
         * dsh-go 的每个 schema 都带 `'additionalProperties': false`。
         *
         * 声明为 false 而不是 null：null 会被 explicitNulls=false 省略，
         * 那时模型就又能加字段了。这里要的是「始终明确禁止」。
         */
        @SerialName("additionalProperties") val additionalProperties: Boolean = false,
    ) : InputSchema()
}
