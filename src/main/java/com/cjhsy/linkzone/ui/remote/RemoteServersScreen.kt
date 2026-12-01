package com.cjhsy.linkzone.ui.remote

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.ArrowBack
import androidx.compose.material.icons.filled.Dns
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.cjhsy.linkzone.core.host.RemoteServerConfig
import com.cjhsy.linkzone.ui.theme.SuccessGreen
import org.koin.androidx.compose.koinViewModel

/**
 * 远程 harness 服务器管理。
 *
 * 这里的「远程」指**别人的 LinkZone 服务器**：用那台的 admin token 调它的
 * `/api/v1/admin/agents/...` 会话通道。它不经过你的账号，也不与云端对话
 * 共用会话空间。
 *
 * 界面分两种状态：列表 / 编辑表单（二选一而不是弹窗——表单有 4 个字段，
 * 弹窗在小屏上会被键盘挤扁）。
 */
@Composable
fun RemoteServersScreen(
    onBack: () -> Unit,
    viewModel: RemoteServersViewModel = koinViewModel(),
) {
    val state by viewModel.state.collectAsStateWithLifecycle()

    val draft = state.draft
    if (draft != null) {
        ServerEditor(
            state = state,
            draft = draft,
            onBack = viewModel::cancelEdit,
            onUpdate = viewModel::updateDraft,
            onSave = viewModel::save,
        )
        return
    }

    LazyColumn(
        modifier = Modifier
            .fillMaxSize()
            .safeDrawingPadding(),
        verticalArrangement = Arrangement.spacedBy(12.dp),
        contentPadding = PaddingValues(horizontal = 20.dp, vertical = 16.dp),
    ) {
        item {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    IconButton(onClick = onBack) {
                        Icon(Icons.Filled.ArrowBack, contentDescription = "返回")
                    }
                    Text(
                        "远程服务器",
                        style = MaterialTheme.typography.headlineSmall,
                        fontWeight = FontWeight.Bold,
                    )
                }
                TextButton(onClick = viewModel::startCreate) { Text("+ 添加") }
            }
        }

        state.message?.let { msg ->
            item {
                LaunchedEffect(msg) {
                    kotlinx.coroutines.delay(2500)
                    viewModel.consumeMessage()
                }
                Text(
                    msg,
                    color = MaterialTheme.colorScheme.primary,
                    style = MaterialTheme.typography.bodySmall,
                )
            }
        }
        state.error?.let { err ->
            item {
                Text(err, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall)
            }
        }

        if (state.servers.isEmpty()) {
            item {
                Text(
                    "添加一台运行 LinkZone 的服务器，就能在对话引擎里直接用它上面的智能体。" +
                        "需要那台服务器的管理端 Token（那边「设置 → 服务端 → admin_token」）。",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }

        items(state.servers, key = { it.id }) { config ->
            ServerCard(
                config = config,
                probing = state.probing == config.id,
                probeError = state.probeErrors[config.id],
                agentCount = state.agentCounts[config.id],
                onProbe = { viewModel.probe(config) },
                onEdit = { viewModel.startEdit(config) },
                onToggle = { enabled -> viewModel.toggleEnabled(config, enabled) },
            )
        }
    }
}

@Composable
private fun ServerCard(
    config: RemoteServerConfig,
    probing: Boolean,
    probeError: String?,
    agentCount: Int?,
    onProbe: () -> Unit,
    onEdit: () -> Unit,
    onToggle: (Boolean) -> Unit,
) {
    val muted = MaterialTheme.colorScheme.onSurfaceVariant
    Card(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onEdit),
        shape = RoundedCornerShape(20.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        elevation = CardDefaults.cardElevation(defaultElevation = 0.dp),
    ) {
        Column(modifier = Modifier.padding(16.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Box(
                    modifier = Modifier
                        .size(36.dp)
                        .clip(RoundedCornerShape(11.dp))
                        .background(MaterialTheme.colorScheme.primary.copy(alpha = 0.10f)),
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(
                        Icons.Filled.Dns,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.size(19.dp),
                    )
                }
                Spacer(Modifier.width(12.dp))
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        config.name.ifBlank { "未命名服务器" },
                        style = MaterialTheme.typography.bodyLarge,
                        fontWeight = FontWeight.Medium,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    Text(
                        config.baseUrl,
                        style = MaterialTheme.typography.labelSmall,
                        color = muted,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
                Switch(checked = config.enabled, onCheckedChange = onToggle)
            }

            Spacer(Modifier.height(10.dp))
            Row(verticalAlignment = Alignment.CenterVertically) {
                // 状态点：探测中 / 失败 / 成功 / 从未检查。颜色不是唯一信号，
                // 右侧永远有文字描述（无障碍与色觉障碍）。
                val dotColor = when {
                    probing -> MaterialTheme.colorScheme.primary
                    probeError != null -> MaterialTheme.colorScheme.error
                    config.lastOk == true -> SuccessGreen
                    else -> muted.copy(alpha = 0.45f)
                }
                Box(
                    modifier = Modifier
                        .size(6.dp)
                        .clip(CircleShape)
                        .background(dotColor),
                )
                Spacer(Modifier.width(6.dp))
                Text(
                    text = when {
                        probing -> "连接中…"
                        probeError != null -> probeError
                        agentCount != null -> "已连接 · $agentCount 个智能体"
                        config.lastOk == true -> "上次连接正常"
                        config.lastCheckedAt > 0 -> "上次连接失败"
                        else -> "尚未检查"
                    },
                    style = MaterialTheme.typography.labelSmall,
                    color = if (probeError != null) MaterialTheme.colorScheme.error else muted,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f),
                )
                if (probing) {
                    CircularProgressIndicator(modifier = Modifier.size(14.dp), strokeWidth = 2.dp)
                } else {
                    TextButton(onClick = onProbe) { Text("测试") }
                }
            }
        }
    }
}

@Composable
private fun ServerEditor(
    state: RemoteServersUiState,
    draft: RemoteServerDraft,
    onBack: () -> Unit,
    onUpdate: ((RemoteServerDraft) -> RemoteServerDraft) -> Unit,
    onSave: () -> Unit,
) {
    val muted = MaterialTheme.colorScheme.onSurfaceVariant
    val isNew = draft.editingId == null

    Column(
        modifier = Modifier
            .fillMaxSize()
            .safeDrawingPadding()
            .imePadding()
            .padding(horizontal = 20.dp, vertical = 16.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            IconButton(onClick = onBack) {
                Icon(Icons.Filled.ArrowBack, contentDescription = "返回")
            }
            Text(
                if (isNew) "添加服务器" else "编辑服务器",
                style = MaterialTheme.typography.headlineSmall,
                fontWeight = FontWeight.Bold,
            )
        }

        Spacer(Modifier.height(8.dp))

        OutlinedTextField(
            value = draft.name,
            onValueChange = { v -> onUpdate { it.copy(name = v.take(40)) } },
            label = { Text("名称") },
            placeholder = { Text("家里的服务器") },
            singleLine = true,
            shape = RoundedCornerShape(14.dp),
            modifier = Modifier.fillMaxWidth(),
        )
        Spacer(Modifier.height(12.dp))
        OutlinedTextField(
            value = draft.baseUrl,
            onValueChange = { v -> onUpdate { it.copy(baseUrl = v.take(200)) } },
            label = { Text("地址") },
            placeholder = { Text("https://box.example.com:8808") },
            singleLine = true,
            keyboardOptions = KeyboardOptions(
                keyboardType = KeyboardType.Uri,
                imeAction = ImeAction.Next,
            ),
            shape = RoundedCornerShape(14.dp),
            modifier = Modifier.fillMaxWidth(),
        )
        Spacer(Modifier.height(12.dp))
        OutlinedTextField(
            value = draft.token,
            onValueChange = { v -> onUpdate { it.copy(token = v.take(200)) } },
            label = { Text("管理端 Token") },
            placeholder = {
                Text(if (draft.hasExistingToken) "留空 = 保持原 Token 不变" else "必填")
            },
            singleLine = true,
            visualTransformation = PasswordVisualTransformation(),
            keyboardOptions = KeyboardOptions(
                keyboardType = KeyboardType.Password,
                imeAction = ImeAction.Done,
            ),
            shape = RoundedCornerShape(14.dp),
            modifier = Modifier.fillMaxWidth(),
        )
        Spacer(Modifier.height(6.dp))
        Text(
            "只保存在本机加密存储，不会上传。",
            style = MaterialTheme.typography.labelSmall,
            color = muted,
        )

        Spacer(Modifier.height(16.dp))
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text("启用", style = MaterialTheme.typography.bodyMedium)
                Text(
                    "关闭后不出现在对话引擎里，会话记录保留",
                    style = MaterialTheme.typography.labelSmall,
                    color = muted,
                )
            }
            Switch(
                checked = draft.enabled,
                onCheckedChange = { v -> onUpdate { it.copy(enabled = v) } },
            )
        }

        state.error?.let { err ->
            Spacer(Modifier.height(10.dp))
            Text(err, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall)
        }

        Spacer(Modifier.weight(1f))

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.End,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            TextButton(onClick = onBack) { Text("取消") }
            Spacer(Modifier.width(8.dp))
            Button(
                onClick = onSave,
                enabled = state.canSave && !state.saving,
                shape = RoundedCornerShape(12.dp),
                modifier = Modifier.heightIn(min = 44.dp),
            ) {
                Text("保存", fontWeight = FontWeight.Medium)
            }
        }
    }
}
