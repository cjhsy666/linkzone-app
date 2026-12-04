package com.cjhsy.linkzone.ui.llm

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.DeleteOutline
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material.icons.filled.KeyboardArrowUp
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.Button
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.MultiChoiceSegmentedButtonRow
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TriStateCheckbox
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.state.ToggleableState
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.unit.dp
import com.cjhsy.linkzone.ai.provider.BuiltInTools
import com.cjhsy.linkzone.ai.provider.Model
import com.cjhsy.linkzone.ai.provider.ModelAbility
import com.cjhsy.linkzone.ai.provider.ModelType
import com.cjhsy.linkzone.ai.provider.Modality
import com.cjhsy.linkzone.ai.provider.ProviderSetting
import com.cjhsy.linkzone.ai.registry.ModelRegistry
import com.cjhsy.linkzone.ui.components.AutoAIIcon
import com.cjhsy.linkzone.ui.components.computeAIIconByName

/** registry 对某个 modelId 的识别结果 */
data class RecognizedModel(
    val known: Boolean,
    val inputModalities: List<Modality>,
    val outputModalities: List<Modality>,
    val abilities: List<ModelAbility>,
)

/** 调用内置模型注册表识别模型的默认模态与能力（与 Rikka ModelSettingsForm.setModelId 同步） */
fun recognizeModelId(modelId: String): RecognizedModel {
    val id = modelId.trim()
    if (id.isBlank()) {
        return RecognizedModel(false, listOf(Modality.TEXT), listOf(Modality.TEXT), emptyList())
    }
    val input = ModelRegistry.MODEL_INPUT_MODALITIES.getData(id)
    val output = ModelRegistry.MODEL_OUTPUT_MODALITIES.getData(id)
    val abilities = ModelRegistry.MODEL_ABILITIES.getData(id)
    // registry 未收录时：input 兜底为 TEXT+IMAGE、abilities 为空（工具默认开启的语义见 supportsTools）
    val known = abilities.isNotEmpty() || input == listOf(Modality.TEXT)
    return RecognizedModel(known, input, output, abilities)
}

/** 依据识别结果推断模型类型（embedding 由拉取接口直接给出，此处只补图片生成模型） */
fun inferModelType(modelId: String, outputModalities: List<Modality>): ModelType {
    val lower = modelId.lowercase()
    val imageIdHints = listOf("image", "dall-e", "dall_e", "imagen", "flux", "sdxl", "stable-diffusion")
    return if (Modality.IMAGE in outputModalities && imageIdHints.any { it in lower }) {
        ModelType.IMAGE
    } else {
        ModelType.CHAT
    }
}

/**
 * 服务商模型管理页：搜索 / 拉取（与本地合并）/ 手动添加（实时识别）/ 排序 / 删除 / 编辑能力。
 */
@Composable
fun ProviderModelsPage(
    provider: ProviderSetting,
    state: LlmProviderUiState,
    viewModel: LlmProviderViewModel,
    onBack: () -> Unit,
) {
    var query by remember { mutableStateOf("") }
    // 非空时打开模型编辑 Sheet；新建与编辑共用（id 是否已存在于 provider 决定是哪一种）
    var editingDraft by remember { mutableStateOf<Model?>(null) }
    // 非空时弹出删除确认
    var pendingDelete by remember { mutableStateOf<Model?>(null) }

    editingDraft?.let { draft ->
        ModelEditorSheet(
            initial = draft,
            isNew = provider.models.none { it.id == draft.id },
            onDismiss = { editingDraft = null },
            onConfirm = { saved ->
                viewModel.saveModel(provider, saved)
                editingDraft = null
            },
        )
    }

    val keyword = query.trim()
    val shown = if (keyword.isBlank()) {
        provider.models
    } else {
        provider.models.filter {
            it.modelId.contains(keyword, ignoreCase = true) ||
                it.displayName.contains(keyword, ignoreCase = true)
        }
    }
    val fetching = state.fetchingModelsFor == provider.id

    LazyColumn(
        modifier = Modifier.fillMaxWidth().safeDrawingPadding().imePadding(),
        verticalArrangement = Arrangement.spacedBy(10.dp),
        contentPadding = androidx.compose.foundation.layout.PaddingValues(horizontal = 20.dp, vertical = 12.dp),
    ) {
        item {
            Row(verticalAlignment = Alignment.CenterVertically) {
                IconButton(onClick = onBack) {
                    Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "返回")
                }
                Column(Modifier.weight(1f)) {
                    Text("模型", style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold)
                    Text(
                        provider.name,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                IconButton(
                    onClick = { viewModel.fetchModels(provider) },
                    enabled = !fetching,
                ) {
                    if (fetching) {
                        CircularProgressIndicator(
                            modifier = Modifier.height(20.dp).width(20.dp),
                            strokeWidth = 2.dp,
                        )
                    } else {
                        Icon(Icons.Filled.Refresh, contentDescription = "拉取模型")
                    }
                }
                IconButton(onClick = { editingDraft = Model() }) {
                    Icon(Icons.Filled.Add, contentDescription = "手动添加模型")
                }
            }
        }

        item {
            OutlinedTextField(
                value = query,
                onValueChange = { query = it },
                modifier = Modifier.fillMaxWidth(),
                placeholder = { Text("搜索模型 ID 或名称") },
                leadingIcon = { Icon(Icons.Filled.Search, contentDescription = null) },
                singleLine = true,
                shape = RoundedCornerShape(14.dp),
            )
        }

        state.message?.let {
            item {
                Text(it, color = MaterialTheme.colorScheme.primary, style = MaterialTheme.typography.bodySmall)
            }
        }
        state.error?.let {
            item {
                Text(it, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall)
            }
        }

        if (provider.models.isEmpty()) {
            item {
                Column(
                    modifier = Modifier.fillMaxWidth().padding(top = 64.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    Text(
                        "暂无模型",
                        style = MaterialTheme.typography.titleMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    Text(
                        "点右上角 ⟳ 从服务拉取，或 + 手动添加",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
        } else if (shown.isEmpty()) {
            item {
                Text(
                    "没有匹配「$keyword」的模型",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(top = 32.dp),
                )
            }
        }

        items(shown, key = { it.id }) { model ->
            val index = provider.models.indexOf(model)
            ModelManageRow(
                model = model,
                index = index,
                total = provider.models.size,
                onClick = { editingDraft = model.copy() },
                onMoveUp = { viewModel.moveModel(provider, index, index - 1) },
                onMoveDown = { viewModel.moveModel(provider, index, index + 1) },
                onDelete = { pendingDelete = model },
            )
        }

        item { Spacer(Modifier.height(16.dp)) }
    }

    pendingDelete?.let { model ->
        androidx.compose.material3.AlertDialog(
            onDismissRequest = { pendingDelete = null },
            title = { Text("删除模型") },
            text = {
                Text("确定删除「${model.displayName.ifBlank { model.modelId }}」吗？删除后对话中若仍选择该模型将无法调用。")
            },
            confirmButton = {
                TextButton(onClick = {
                    viewModel.removeModel(provider, model)
                    pendingDelete = null
                }) { Text("删除", color = MaterialTheme.colorScheme.error) }
            },
            dismissButton = {
                TextButton(onClick = { pendingDelete = null }) { Text("取消") }
            },
        )
    }
}

/**
 * 拉取结果勾选 Sheet：参考 linkzone-admin ModelPickerDialog.vue。
 * - Tab：全部（远端）/ 已添加 / 已下架（本地有但远端没有，可取消勾选清理）
 * - 品牌分组（前缀归一：gpt/claude/deepseek/qwen…），可折叠、品牌级三态勾选
 * - 确认后 selected 即最终模型列表
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun FetchModelsSelectionSheet(
    fetched: List<Model>,
    existing: List<Model>,
    onDismiss: () -> Unit,
    onConfirm: (List<Model>) -> Unit,
) {
    val existingById = remember(existing) { existing.associateBy { it.modelId } }
    val remoteIds = remember(fetched) { fetched.mapTo(HashSet()) { it.modelId } }
    val deletedIds = remember(existing, remoteIds) { existing.filter { it.modelId !in remoteIds }.map { it.modelId } }

    var tab by remember { mutableStateOf(0) } // 0 全部 / 1 已添加 / 2 已下架
    var query by remember { mutableStateOf("") }
    var checkedIds by remember { mutableStateOf(existing.map { it.modelId }.toSet()) }
    var expandedBrands by remember { mutableStateOf(setOf<String>()) }

    val tabIds = when (tab) {
        1 -> existing.map { it.modelId }
        2 -> deletedIds
        else -> fetched.map { it.modelId }
    }
    val kw = query.trim().lowercase()
    val filteredIds = if (kw.isEmpty()) tabIds else tabIds.filter { it.lowercase().contains(kw) }
    val brands = remember(filteredIds) { buildModelBrands(filteredIds) }
    val allFilteredChecked = filteredIds.isNotEmpty() && filteredIds.all { it in checkedIds }

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .height(600.dp)
                .imePadding()
                .padding(horizontal = 20.dp)
                .padding(bottom = 16.dp),
        ) {
            // 标题 + 统计
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    "选择模型",
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.Bold,
                    modifier = Modifier.weight(1f),
                )
                Text(
                    "已选 ${checkedIds.size}",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.primary,
                    fontWeight = FontWeight.Bold,
                )
                Text(
                    " / 共 ${fetched.size}",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            Spacer(Modifier.height(8.dp))

            // Tab：全部 / 已添加 / 已下架
            Row(horizontalArrangement = Arrangement.spacedBy(16.dp)) {
                PickerTab("全部模型", fetched.size, tab == 0) { tab = 0; query = "" }
                PickerTab("已添加", existing.size, tab == 1) { tab = 1; query = "" }
                PickerTab("已下架", deletedIds.size, tab == 2, danger = true) { tab = 2; query = "" }
            }
            Spacer(Modifier.height(8.dp))

            OutlinedTextField(
                value = query,
                onValueChange = { query = it },
                modifier = Modifier.fillMaxWidth(),
                placeholder = { Text(if (tab == 2) "搜索已下架模型…" else "搜索模型…") },
                leadingIcon = { Icon(Icons.Filled.Search, contentDescription = null) },
                singleLine = true,
                shape = RoundedCornerShape(12.dp),
            )
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.End,
            ) {
                TextButton(onClick = {
                    checkedIds = if (allFilteredChecked) checkedIds - filteredIds.toSet()
                    else checkedIds + filteredIds
                }) { Text(if (allFilteredChecked) "全不选" else "全选") }
                TextButton(onClick = {
                    expandedBrands = if (expandedBrands.size == brands.size) emptySet()
                    else brands.map { it.key }.toSet()
                }) { Text(if (expandedBrands.size == brands.size) "收起全部" else "展开全部") }
            }

            // 品牌分组树
            LazyColumn(modifier = Modifier.weight(1f)) {
                brands.forEach { brand ->
                    item(key = "brand-${brand.key}") {
                        val brandChecked = brand.ids.isNotEmpty() && brand.ids.all { it in checkedIds }
                        val brandPartial = !brandChecked && brand.ids.any { it in checkedIds }
                        val expanded = brand.key in expandedBrands
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(10.dp))
                                .clickable {
                                    expandedBrands = if (expanded) expandedBrands - brand.key
                                    else expandedBrands + brand.key
                                }
                                .padding(vertical = 6.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            TriStateCheckbox(
                                state = when {
                                    brandChecked -> ToggleableState.On
                                    brandPartial -> ToggleableState.Indeterminate
                                    else -> ToggleableState.Off
                                },
                                onClick = {
                                    checkedIds = if (brandChecked) checkedIds - brand.ids.toSet()
                                    else checkedIds + brand.ids
                                },
                            )
                            BrandModelIcon(brand)
                            Spacer(Modifier.width(8.dp))
                            Text(brand.label, modifier = Modifier.weight(1f), fontWeight = FontWeight.Medium)
                            Text(
                                "${brand.ids.count { it in checkedIds }}/${brand.ids.size}",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                            Icon(
                                if (expanded) Icons.Filled.KeyboardArrowUp else Icons.Filled.KeyboardArrowDown,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    }
                    if (brand.key in expandedBrands) {
                        items(brand.ids, key = { "m-${brand.key}-$it" }) { id ->
                            val isDeleted = id !in remoteIds
                            val isExisting = id in existingById
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clip(RoundedCornerShape(8.dp))
                                    .clickable {
                                        checkedIds = if (id in checkedIds) checkedIds - id else checkedIds + id
                                    }
                                    .padding(start = 28.dp, top = 2.dp, bottom = 2.dp),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Checkbox(checked = id in checkedIds, onCheckedChange = null)
                                AutoAIIcon(name = id, size = 18.dp)
                                Spacer(Modifier.width(6.dp))
                                Text(
                                    id,
                                    modifier = Modifier.weight(1f),
                                    style = MaterialTheme.typography.bodySmall,
                                    color = if (isDeleted) MaterialTheme.colorScheme.onSurfaceVariant
                                    else MaterialTheme.colorScheme.onSurface,
                                    textDecoration = if (isDeleted) TextDecoration.LineThrough else null,
                                )
                                if (isDeleted) {
                                    SheetTag("已下架", MaterialTheme.colorScheme.error)
                                } else if (tab == 0 && isExisting) {
                                    SheetTag("已添加", MaterialTheme.colorScheme.onSurfaceVariant)
                                }
                            }
                        }
                    }
                }
                if (brands.isEmpty()) {
                    item {
                        Text(
                            if (kw.isNotEmpty()) "无匹配结果" else if (tab == 2) "无已下架模型" else "暂无模型",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.padding(vertical = 24.dp),
                        )
                    }
                }
            }

            Spacer(Modifier.height(10.dp))
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                // 已选预览（前 3 个）
                Row(Modifier.weight(1f), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    checkedIds.take(3).forEach { id ->
                        Surface(
                            shape = RoundedCornerShape(6.dp),
                            color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.6f),
                        ) {
                            Text(
                                id,
                                modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp),
                                style = MaterialTheme.typography.bodySmall,
                                maxLines = 1,
                            )
                        }
                    }
                    if (checkedIds.size > 3) {
                        Text(
                            "+${checkedIds.size - 3}",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
                TextButton(onClick = onDismiss) { Text("取消") }
                Spacer(Modifier.width(8.dp))
                Button(
                    enabled = checkedIds.isNotEmpty(),
                    onClick = {
                        // 顺序：远端顺序在前，已下架（保留的）在后；已有模型沿用用户自定义配置
                        val selected = fetched.filter { it.modelId in checkedIds } +
                            deletedIds.filter { it in checkedIds }.mapNotNull { existingById[it] }
                        onConfirm(selected)
                    },
                ) { Text("确定（${checkedIds.size}）") }
            }
        }
    }
}

@Composable
private fun PickerTab(
    label: String,
    count: Int,
    active: Boolean,
    danger: Boolean = false,
    onClick: () -> Unit,
) {
    val color = when {
        active && danger -> MaterialTheme.colorScheme.error
        active -> MaterialTheme.colorScheme.primary
        else -> MaterialTheme.colorScheme.onSurfaceVariant
    }
    Row(
        modifier = Modifier
            .clip(RoundedCornerShape(8.dp))
            .clickable(onClick = onClick)
            .padding(vertical = 6.dp, horizontal = 2.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            label,
            style = MaterialTheme.typography.bodyMedium,
            color = color,
            fontWeight = if (active) FontWeight.Bold else FontWeight.Normal,
        )
        Spacer(Modifier.width(4.dp))
        Surface(
            shape = RoundedCornerShape(8.dp),
            color = when {
                active && danger -> MaterialTheme.colorScheme.errorContainer
                active -> MaterialTheme.colorScheme.primaryContainer
                else -> MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.6f)
            },
        ) {
            Text(
                count.toString(),
                modifier = Modifier.padding(horizontal = 6.dp, vertical = 1.dp),
                style = MaterialTheme.typography.bodySmall,
                color = color,
            )
        }
    }
}

@Composable
private fun SheetTag(text: String, color: androidx.compose.ui.graphics.Color) {
    Surface(
        shape = RoundedCornerShape(4.dp),
        color = color.copy(alpha = 0.1f),
    ) {
        Text(
            text,
            modifier = Modifier.padding(horizontal = 5.dp, vertical = 1.dp),
            style = MaterialTheme.typography.bodySmall,
            color = color,
        )
    }
}

private data class ModelBrand(val key: String, val label: String, val ids: List<String>)

/** 品牌图标：优先用品牌名匹配，其次用任一模型 id（覆盖"混元"等中文名），都未命中回退品牌名首字母 */
@Composable
private fun BrandModelIcon(brand: ModelBrand) {
    val name = remember(brand) {
        when {
            computeAIIconByName(brand.label) != null -> brand.label
            else -> brand.ids.firstOrNull { computeAIIconByName(it) != null } ?: brand.label
        }
    }
    AutoAIIcon(name = name, size = 24.dp)
}

private val MODEL_BRAND_LABELS = mapOf(
    "gpt" to "OpenAI", "claude" to "Claude", "gemini" to "Gemini",
    "deepseek" to "DeepSeek", "qwen" to "Qwen", "llama" to "LLaMA",
    "mistral" to "Mistral", "doubao" to "豆包", "glm" to "GLM",
    "moonshot" to "Moonshot", "yi" to "Yi", "ernie" to "文心",
    "hunyuan" to "混元", "spark" to "星火", "baichuan" to "百川",
    "minimax" to "MiniMax", "step" to "阶跃", "grok" to "Grok",
    "cohere" to "Cohere", "mimo" to "小米",
    "embedding" to "Embedding", "rerank" to "Rerank", "moderation" to "Moderation",
)

/** 从模型 id 首段归一品牌（与 linkzone-admin extractBrand 同表） */
private fun extractModelBrand(modelId: String): String {
    val prefix = modelId.split('-', '_', '/', '.').firstOrNull()?.lowercase() ?: return "other"
    return when (prefix) {
        "gpt", "o1", "o3", "o4", "chatgpt", "text", "davinci", "babbage", "curie",
        "whisper", "dall", "tts" -> "gpt"
        "claude" -> "claude"
        "gemini" -> "gemini"
        "deepseek" -> "deepseek"
        "qwen", "qwq" -> "qwen"
        "llama" -> "llama"
        "mistral", "codestral", "mixtral" -> "mistral"
        "doubao" -> "doubao"
        "glm", "chatglm" -> "glm"
        "moonshot" -> "moonshot"
        "yi" -> "yi"
        "ernie" -> "ernie"
        "hunyuan" -> "hunyuan"
        "spark", "general" -> "spark"
        "baichuan" -> "baichuan"
        "minimax", "abab" -> "minimax"
        "step" -> "step"
        "grok" -> "grok"
        "command" -> "cohere"
        "mimo" -> "mimo"
        "embed" -> "embedding"
        "rerank" -> "rerank"
        "text-moderation" -> "moderation"
        else -> prefix
    }
}

private fun buildModelBrands(ids: List<String>): List<ModelBrand> {
    val grouped = ids.groupBy(::extractModelBrand)
    return grouped.entries
        .sortedByDescending { it.value.size }
        .map { (key, list) ->
            ModelBrand(
                key = key,
                label = MODEL_BRAND_LABELS[key]
                    ?: key.replaceFirstChar { if (it.isLowerCase()) it.titlecase() else it.toString() },
                ids = list,
            )
        }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun ModelManageRow(
    model: Model,
    index: Int,
    total: Int,
    onClick: () -> Unit,
    onMoveUp: () -> Unit,
    onMoveDown: () -> Unit,
    onDelete: () -> Unit,
) {
    val vision = Modality.IMAGE in model.inputModalities
    val tools = ModelAbility.TOOL in model.abilities || model.abilities.isEmpty()
    val reasoning = ModelAbility.REASONING in model.abilities
    Surface(
        shape = RoundedCornerShape(14.dp),
        color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.45f),
        tonalElevation = 0.dp,
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(14.dp))
            .clickable(onClick = onClick),
    ) {
        Row(
            modifier = Modifier.padding(start = 14.dp, end = 6.dp, top = 10.dp, bottom = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            AutoAIIcon(name = model.modelId, size = 38.dp)
            Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f)) {
                Text(
                    text = model.displayName.ifBlank { model.modelId },
                    style = MaterialTheme.typography.bodyLarge,
                    fontWeight = FontWeight.Medium,
                    maxLines = 1,
                )
                Text(
                    text = model.modelId,
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                )
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalArrangement = Arrangement.spacedBy(2.dp),
                    modifier = Modifier.padding(top = 4.dp),
                ) {
                    ModelMiniChip(typeLabel(model.type))
                    if (model.type == ModelType.CHAT) {
                        if (vision) ModelMiniChip("📷 视觉")
                        if (tools) ModelMiniChip("🔧 工具")
                        if (reasoning) ModelMiniChip("🧠 推理")
                    }
                    if (model.tools.isNotEmpty()) ModelMiniChip("🌐 ${model.tools.size} 个内置工具")
                }
            }
            IconButton(
                onClick = onMoveUp,
                enabled = index > 0,
                modifier = Modifier.height(32.dp).width(32.dp),
            ) {
                Icon(Icons.Filled.KeyboardArrowUp, contentDescription = "上移")
            }
            IconButton(
                onClick = onMoveDown,
                enabled = index < total - 1,
                modifier = Modifier.height(32.dp).width(32.dp),
            ) {
                Icon(Icons.Filled.KeyboardArrowDown, contentDescription = "下移")
            }
            IconButton(
                onClick = onDelete,
                modifier = Modifier.height(32.dp).width(32.dp),
            ) {
                Icon(
                    Icons.Filled.DeleteOutline,
                    contentDescription = "删除",
                    tint = MaterialTheme.colorScheme.error,
                )
            }
        }
    }
}

@Composable
private fun ModelMiniChip(text: String) {
    Surface(
        shape = RoundedCornerShape(6.dp),
        color = MaterialTheme.colorScheme.primary.copy(alpha = 0.08f),
    ) {
        Text(
            text = text,
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.primary,
            modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp),
        )
    }
}

private fun typeLabel(type: ModelType): String = when (type) {
    ModelType.CHAT -> "对话"
    ModelType.IMAGE -> "图片生成"
    ModelType.EMBEDDING -> "向量"
}

/**
 * 模型编辑/添加 Sheet。对齐 Rikka ModelSettingsForm：
 * modelId 输入时实时经 registry 识别模态与能力，可手动覆盖；CHAT 模型另可配置内置工具。
 */
@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
private fun ModelEditorSheet(
    initial: Model,
    isNew: Boolean,
    onDismiss: () -> Unit,
    onConfirm: (Model) -> Unit,
) {
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    var modelId by remember { mutableStateOf(initial.modelId) }
    var displayName by remember { mutableStateOf(initial.displayName) }
    var displayTouched by remember { mutableStateOf(false) }
    var type by remember { mutableStateOf(initial.type) }
    var inputModalities by remember { mutableStateOf(initial.inputModalities.toSet()) }
    var outputModalities by remember { mutableStateOf(initial.outputModalities.toSet()) }
    var abilities by remember { mutableStateOf(initial.abilities.toSet()) }
    var builtInTools by remember { mutableStateOf(initial.tools) }
    // 空字符串 = 跟随内置注册表，而不是 0；用户清空输入时应当回落到自动识别
    var contextTokensText by remember {
        mutableStateOf(initial.contextTokens.takeIf { it > 0 }?.toString() ?: "")
    }
    val registryWindow = remember(modelId) {
        ModelRegistry.MODEL_CONTEXT_LENGTH.getData(modelId.trim())
    }

    // 新建时输入 modelId 实时识别；displayName 未手动编辑时跟随 id
    val recognized = remember(modelId) { recognizeModelId(modelId) }
    fun applyRecognition() {
        val rec = recognizeModelId(modelId)
        inputModalities = rec.inputModalities.toSet()
        outputModalities = rec.outputModalities.toSet()
        abilities = rec.abilities.toSet()
        type = inferModelType(modelId, rec.outputModalities)
    }

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        containerColor = MaterialTheme.colorScheme.surface,
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 20.dp)
                .padding(bottom = 24.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    if (isNew) "添加模型" else "编辑模型",
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.SemiBold,
                    modifier = Modifier.weight(1f),
                )
                IconButton(onClick = onDismiss) {
                    Icon(Icons.Filled.Close, contentDescription = "关闭")
                }
            }

            // 模型 ID
            OutlinedTextField(
                value = modelId,
                onValueChange = { v ->
                    modelId = v.trimStart()
                    if (!displayTouched) displayName = modelId
                },
                label = { Text("模型 ID") },
                placeholder = { Text("如 gpt-4o-mini、gemini-2.5-flash") },
                singleLine = true,
                enabled = isNew,
                supportingText = if (!isNew) ({ Text("已添加模型的 ID 不可修改，能力调整不影响调用") }) else null,
                modifier = Modifier.fillMaxWidth(),
            )

            // 识别状态
            Surface(
                shape = RoundedCornerShape(10.dp),
                color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.6f),
                modifier = Modifier.fillMaxWidth(),
            ) {
                Row(
                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Column(Modifier.weight(1f)) {
                        if (modelId.isBlank()) {
                            Text(
                                "输入模型 ID 后自动识别默认能力",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        } else if (recognized.known) {
                            Text("✓ 已识别", style = MaterialTheme.typography.bodySmall, fontWeight = FontWeight.Medium)
                            Text(
                                text = buildList {
                                    if (Modality.IMAGE in recognized.inputModalities) add("视觉输入")
                                    if (ModelAbility.TOOL in recognized.abilities) add("工具调用")
                                    if (ModelAbility.REASONING in recognized.abilities) add("深度思考")
                                    if (isEmpty()) add("纯文本对话")
                                }.joinToString(" · "),
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        } else {
                            Text("未收录模型", style = MaterialTheme.typography.bodySmall, fontWeight = FontWeight.Medium)
                            Text(
                                "使用通用默认，可在下方手动调整",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    }
                    if (!isNew) {
                        TextButton(onClick = { applyRecognition() }) { Text("重新识别") }
                    }
                }
            }

            // 显示名称
            OutlinedTextField(
                value = displayName,
                onValueChange = {
                    displayName = it
                    displayTouched = true
                },
                label = { Text("显示名称") },
                singleLine = true,
                modifier = Modifier.fillMaxWidth(),
            )

            // 模型类型
            SegmentSection(label = "模型类型") {
                SingleChoiceSegmentedButtonRow(modifier = Modifier.fillMaxWidth()) {
                    val types = listOf(
                        ModelType.CHAT to "对话",
                        ModelType.IMAGE to "图片生成",
                        ModelType.EMBEDDING to "向量",
                    )
                    types.forEachIndexed { index, (value, label) ->
                        SegmentedButton(
                            selected = type == value,
                            onClick = { type = value },
                            shape = SegmentedButtonDefaults.itemShape(index, types.size),
                        ) { Text(label) }
                    }
                }
            }

            SegmentSection(label = "输入内容") {
                MultiChoiceSegmentedButtonRow(modifier = Modifier.fillMaxWidth()) {
                    modalityChoices().forEachIndexed { index, (value, label) ->
                        SegmentedButton(
                            checked = value in inputModalities,
                            onCheckedChange = { checked ->
                                inputModalities = inputModalities.toggle(value, checked)
                            },
                            shape = SegmentedButtonDefaults.itemShape(index, 2),
                        ) { Text(label) }
                    }
                }
            }

            SegmentSection(label = "输出内容") {
                MultiChoiceSegmentedButtonRow(modifier = Modifier.fillMaxWidth()) {
                    modalityChoices().forEachIndexed { index, (value, label) ->
                        SegmentedButton(
                            checked = value in outputModalities,
                            onCheckedChange = { checked ->
                                outputModalities = outputModalities.toggle(value, checked)
                            },
                            shape = SegmentedButtonDefaults.itemShape(index, 2),
                        ) { Text(label) }
                    }
                }
            }

            if (type == ModelType.CHAT) {
                SegmentSection(label = "模型能力") {
                    MultiChoiceSegmentedButtonRow(modifier = Modifier.fillMaxWidth()) {
                        val abilityOptions = listOf(
                            ModelAbility.TOOL to "工具调用",
                            ModelAbility.REASONING to "深度思考",
                        )
                        abilityOptions.forEachIndexed { index, (value, label) ->
                            SegmentedButton(
                                checked = value in abilities,
                                onCheckedChange = { checked ->
                                    abilities = abilities.toggle(value, checked)
                                },
                                shape = SegmentedButtonDefaults.itemShape(index, abilityOptions.size),
                            ) { Text(label) }
                        }
                    }
                }

                // 内置工具（协议层 provider 已支持，按服务商实际能力生效）
                SegmentSection(label = "内置工具") {
                    Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                        BuiltInToolToggle(
                            title = "联网搜索",
                            supporting = "Gemini/OpenAI/Claude 服务端搜索，需模型支持",
                            checked = BuiltInTools.Search in builtInTools,
                        ) { checked ->
                            builtInTools = builtInTools.toggle(BuiltInTools.Search, checked)
                        }
                        BuiltInToolToggle(
                            title = "URL 上下文",
                            supporting = "让模型读取指定网页内容（Gemini）",
                            checked = BuiltInTools.UrlContext in builtInTools,
                        ) { checked ->
                            builtInTools = builtInTools.toggle(BuiltInTools.UrlContext, checked)
                        }
                        BuiltInToolToggle(
                            title = "图片生成",
                            supporting = "对话中按需生成图片（Gemini/OpenAI）",
                            checked = BuiltInTools.ImageGeneration in builtInTools,
                        ) { checked ->
                            builtInTools = builtInTools.toggle(BuiltInTools.ImageGeneration, checked)
                        }
                    }
                }
                // 上下文窗口：决定「单次能带多少历史」。留空则跟随内置注册表，
                // 注册表也没收录时按 128k 保守处理（见 Model.resolveContextWindow）。
                Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    OutlinedTextField(
                        value = contextTokensText,
                        onValueChange = { raw ->
                            // 只允许数字：粘贴 "128000 tokens" 这类文本时不要让整个框变红
                            contextTokensText = raw.filter { it.isDigit() }.take(9)
                        },
                        label = { Text("上下文窗口（token）") },
                        placeholder = {
                            Text(
                                registryWindow?.let { "留空跟随内置识别：${it / 1000}k" }
                                    ?: "留空使用默认 128k"
                            )
                        },
                        supportingText = {
                            Text(
                                "影响单轮请求能携带多少历史。填错（填大于真实窗口）会导致请求超限被拒；" +
                                    "留空由内置模型库自动识别。"
                            )
                        },
                        singleLine = true,
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                        modifier = Modifier.fillMaxWidth(),
                    )
                }
            }

            Row(
                modifier = Modifier.fillMaxWidth().padding(top = 4.dp),
                horizontalArrangement = Arrangement.End,
            ) {
                TextButton(onClick = onDismiss) { Text("取消") }
                Spacer(Modifier.width(8.dp))
                TextButton(
                    onClick = {
                        val finalName = displayName.ifBlank { modelId }
                        onConfirm(
                            initial.copy(
                                modelId = modelId.trim(),
                                displayName = finalName.trim(),
                                type = type,
                                inputModalities = inputModalities.toList().ifEmpty { listOf(Modality.TEXT) },
                                outputModalities = outputModalities.toList().ifEmpty { listOf(Modality.TEXT) },
                                abilities = abilities.toList(),
                                tools = builtInTools,
                                contextTokens = contextTokensText.toIntOrNull() ?: 0,
                            )
                        )
                    },
                    enabled = modelId.isNotBlank(),
                ) {
                    Icon(Icons.Filled.Check, contentDescription = null)
                    Spacer(Modifier.width(4.dp))
                    Text("确定")
                }
            }
        }
    }
}

@Composable
private fun SegmentSection(label: String, content: @Composable () -> Unit) {
    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Text(label, style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.Medium)
        content()
    }
}

@Composable
private fun BuiltInToolToggle(
    title: String,
    supporting: String,
    checked: Boolean,
    onChange: (Boolean) -> Unit,
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f).padding(end = 12.dp)) {
            Text(title, style = MaterialTheme.typography.bodyMedium)
            Text(
                supporting,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        Switch(checked = checked, onCheckedChange = onChange)
    }
}

private fun modalityChoices(): List<Pair<Modality, String>> = listOf(
    Modality.TEXT to "文本",
    Modality.IMAGE to "图片",
)

private fun <T> Set<T>.toggle(item: T, add: Boolean): Set<T> =
    if (add) this + item else this - item
