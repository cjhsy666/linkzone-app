package com.cjhsy.linkzone.ai.provider

import com.cjhsy.linkzone.ai.registry.ModelRegistry
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

@Serializable
data class Model(
    val modelId: String = "",
    val displayName: String = "",
    val id: String = java.util.UUID.randomUUID().toString(),
    val type: ModelType = ModelType.CHAT,
    val customHeaders: List<CustomHeader> = emptyList(),
    val customBodies: List<CustomBody> = emptyList(),
    val inputModalities: List<Modality> = listOf(Modality.TEXT),
    val outputModalities: List<Modality> = listOf(Modality.TEXT),
    val abilities: List<ModelAbility> = emptyList(),
    val tools: Set<BuiltInTools> = emptySet(),
    val providerOverwrite: ProviderSetting? = null,
    /**
     * 上下文窗口（token）。0 = 未知，按 [ModelRegistry.MODEL_CONTEXT_LENGTH] 或
     * 保守默认值兜底，见 [resolveContextTokens]。
     *
     * 为什么必须按模型而不是全局常量：窗口从 128k 到 1M 差 8 倍。
     * 全局常量要么对 1M 模型浪费 7/8 的窗口，要么对 128k 模型直接超限报 400。
     */
    val contextTokens: Int = 0,
)

@Serializable
enum class ModelType {
    CHAT,
    IMAGE,
    EMBEDDING,
}

@Serializable
enum class Modality {
    TEXT,
    IMAGE,
}

@Serializable
enum class ModelAbility {
    TOOL,
    REASONING,
}

// 模型(提供商)提供的内置工具选项
@Serializable
sealed class BuiltInTools {
    // https://ai.google.dev/gemini-api/docs/google-search?hl=zh-cn
    @Serializable
    @SerialName("search")
    data object Search : BuiltInTools()

    // https://ai.google.dev/gemini-api/docs/url-context?hl=zh-cn
    @Serializable
    @SerialName("url_context")
    data object UrlContext : BuiltInTools()

    @Serializable
    @SerialName("image_generation")
    data object ImageGeneration : BuiltInTools()
}

/**
 * 模型是否支持函数工具（决定是否向 API 发送 tools 参数）。
 * 优先级：模型显式声明的 abilities > 内置模型注册表 > 未知模型默认支持。
 *
 * 背景：自定义 provider 的模型（/models 拉取或手动添加）abilities 恒为空，
 * 若 gate 直接判空会导致 tools 从不发送——模型收不到工具定义，
 * 只能凭预训练幻觉输出文本式 tool_call，所有本地工具静默失效。
 */
fun Model.supportsTools(): Boolean {
    if (ModelAbility.TOOL in abilities) return true
    if (abilities.isNotEmpty()) return false
    val registered = ModelRegistry.MODEL_ABILITIES.getData(modelId)
    return registered.isEmpty() || ModelAbility.TOOL in registered
}

/**
 * 模型是否支持思考/推理（决定是否向 API 发送 thinking / reasoning 参数）。
 *
 * 优先级与 [supportsTools] 一致：模型显式声明的 abilities > 内置注册表。
 *
 * 为什么未知模型默认**不支持**：推理参数不是所有 OpenAI 兼容网关都认，
 * 乱发会直接 400；而不发只会「不思考」，请求仍然成功。
 *
 * 为什么必须有注册表回退：手动添加的模型 abilities 恒为空，但模型选择器
 * 会按注册表显示「🧠 思考」。若这里只认 abilities，就会出现「界面能开
 * 思考、请求里一个参数都没有」——用户看到的就是「开了也没用」。
 */
fun Model.supportsReasoning(): Boolean {
    if (ModelAbility.REASONING in abilities) return true
    if (abilities.isNotEmpty()) return false
    return ModelAbility.REASONING in ModelRegistry.MODEL_ABILITIES.getData(modelId)
}

/**
 * 请求预留给输出的 token 数。
 *
 * 不读 maxTokens：那个值是「用户想要多长」，默认经常是 null，
 * 而预算是「必须给输出留多少」，不能是 0。取两者的较大值。
 */
private const val OUTPUT_RESERVE_TOKENS = 4_000

/**
 * 上下文压缩到窗口的这个比例。
 *
 * 不留 100%：输入侧估算必然有误差（我们按字符折算，真实 tokenize 依赖词表），
 * 压缩到 85% 相当于给估算误差留 15% 的容错，避免「算着刚好装下、实际超限」。
 */
private const val INPUT_BUDGET_RATIO = 0.85

/** 注册表未收录、用户也没填时的保守默认窗口（大多数现代模型的下限） */
private const val DEFAULT_CONTEXT_TOKENS = 128_000

/**
 * 单请求输入 token 的软上限。
 *
 * 为什么不直接用满窗口：模型能吃下 ≠ 应该吃下。实测 43 万 token 时
 * 上游 prefill 已经要 24 秒；1M 窗口若用满（85 万 token），prefill 会到
 * 50 秒级，再次撞上服务端 90 秒首包超时——正好是这次要修的问题。
 *
 * 20 万 token 对应约 3~10 秒 prefill，同时远超绝大多数真实会话长度。
 * 需要更长上下文的用户可以在模型编辑页显式填写更小的窗口值来精确控制。
 */
private const val LATENCY_SAFE_MAX_INPUT_TOKENS = 200_000

/**
 * 该模型实际可用于**输入**的 token 预算。
 *
 * 优先级：模型显式填写的 [Model.contextTokens] > 内置注册表 > [DEFAULT_CONTEXT_TOKENS]。
 * 三者都再减去输出预留和误差余量，最后套上 [LATENCY_SAFE_MAX_INPUT_TOKENS]。
 */
fun Model.resolveInputTokenBudget(): Int {
    val window = resolveContextWindow()
    val usable = (window * INPUT_BUDGET_RATIO).toInt() - OUTPUT_RESERVE_TOKENS
    // 极小窗口（比如测试用的小模型）也要留出基本空间，否则预算变成负数
    return usable.coerceIn(1_000, LATENCY_SAFE_MAX_INPUT_TOKENS)
}

/**
 * 该模型的上下文窗口（token），用于 UI 展示。已合并注册表兜底。
 */
fun Model.resolveContextWindow(): Int {
    return contextTokens.takeIf { it > 0 }
        ?: ModelRegistry.MODEL_CONTEXT_LENGTH.getData(modelId)
        ?: DEFAULT_CONTEXT_TOKENS
}
