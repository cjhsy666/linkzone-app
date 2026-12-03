package com.cjhsy.linkzone.data.repository

import androidx.room.withTransaction
import com.cjhsy.linkzone.data.db.AppDatabase
import com.cjhsy.linkzone.data.db.LocalConversationEntity
import com.cjhsy.linkzone.data.db.LocalMessageEntity
import com.cjhsy.linkzone.data.model.ConvItem
import com.cjhsy.linkzone.data.model.LlmAgent
import com.cjhsy.linkzone.data.model.MessageItem
import com.cjhsy.linkzone.data.model.MessageSegment
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.decodeFromString
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import java.util.UUID

/** 待导入的本地会话（id 由调用方按来源生成，重复导入时用于跳过） */
data class ImportConversation(
    val id: String,
    val name: String,
    val createdAt: Long,
    val lastTime: Long,
    val lastMsg: String,
    val messages: List<MessageItem>,
)

/** 导入结果：新写入的会话 + 已存在而跳过的数量 */
data class ImportConversationsResult(
    val imported: List<ConvItem>,
    val skipped: Int,
)

/**
 * 本地智能体会话存储（RikkaHub 式，完全脱离服务器）。
 *
 * 会话与消息只存本机 Room；发送不经 WS、媒体不上传（消息段内是 file:// 路径）。
 * 进出统一使用 UI 层模型 [ConvItem] / [MessageItem]，ChatViewModel 无感切换。
 */
class LocalChatStore(
    private val db: AppDatabase,
    private val json: Json
) {

    private val dao get() = db.localChatDao()

    companion object {
        /**
         * 本地会话 id 前缀。真实定义在 [com.cjhsy.linkzone.core.host.HostPrefixes]，
         * 这里只是转发——避免两处各写一个字符串字面量。
         */
        const val CONV_PREFIX = com.cjhsy.linkzone.core.host.HostPrefixes.LOCAL_CONV

        /** 本地会话 bot_id 前缀（bot-local-{agentId}） */
        const val BOT_PREFIX = com.cjhsy.linkzone.core.host.HostPrefixes.LOCAL_BOT

        /** 每页历史条数（与服务端 loadHistory 默认一致） */
        private const val PAGE_SIZE = 50
    }

    fun isLocalConvId(convId: String): Boolean = convId.startsWith(CONV_PREFIX)

    // ============ 会话 ============

    /** 本地会话列表（置顶优先，按最近时间倒序），供与会话列表合并 */
    fun observeConversations(): Flow<List<ConvItem>> =
        dao.observeConversations().map { list -> list.map { it.toConvItem() } }

    suspend fun getConversations(): List<ConvItem> =
        dao.getConversations().map { it.toConvItem() }

    suspend fun getConversation(convId: String): ConvItem? =
        dao.getConversation(convId)?.toConvItem()

    /**
     * 直接落一行会话记录（不做任何 id / botId 规则推导）。
     *
     * 供 harness 会话使用：它的 id 前缀（`harness-`）和 botId 规则
     * 都由 [com.cjhsy.linkzone.data.repository.HarnessChatStore] 决定，
     * 本类不应该认识那种前缀。已有同 id 行时覆盖（幂等）。
     */
    suspend fun upsertConversationRow(conv: ConvItem) {
        dao.upsertConversation(
            LocalConversationEntity(
                id = conv.id,
                name = conv.name,
                // harness 会话不绑定本地智能体：这两个字段只用于本地会话的
                // 「绑定的 agent / 会话级覆盖」，harness 走自己的 target_id。
                agentId = "",
                botId = conv.target_id,
                pinned = conv.pinned,
                unread = conv.unread,
                lastMsg = conv.last_msg,
                lastTime = conv.lastTime,
                createdAt = if (conv.updatedAt > 0) conv.updatedAt else conv.lastTime,
            )
        )
    }

    /** 新建本地会话：id = local-conv-{uuid}，botId = bot-local-{agentId}。
     *  名称留空（UI 层兜底显示「新对话」），等首条消息/AI 标题再命名，
     *  避免 ChatViewModel.maybeNameConversation 因名字非默认而跳过。 */
    suspend fun createConversation(agent: LlmAgent, name: String? = null): ConvItem {
        val now = System.currentTimeMillis()
        val entity = LocalConversationEntity(
            id = CONV_PREFIX + UUID.randomUUID(),
            name = name.orEmpty(),
            agentId = agent.id,
            botId = BOT_PREFIX + agent.id,
            pinned = false,
            unread = 0,
            lastMsg = "",
            lastTime = now,
            createdAt = now
        )
        dao.upsertConversation(entity)
        return entity.toConvItem()
    }

    /**
     * 批量导入会话到指定智能体。
     * 会话 id 由来源稳定生成：已存在同 id 会话时整段跳过，避免重复导入产生副本，
     * 也避免覆盖用户在导入后继续聊的内容。
     */
    suspend fun importConversations(
        agent: LlmAgent,
        conversations: List<ImportConversation>,
    ): ImportConversationsResult {
        val imported = mutableListOf<ConvItem>()
        var skipped = 0
        db.withTransaction {
            conversations.forEach { conv ->
                if (dao.getConversation(conv.id) != null) {
                    skipped++
                    return@forEach
                }
                val entity = LocalConversationEntity(
                    id = conv.id,
                    name = conv.name,
                    agentId = agent.id,
                    botId = BOT_PREFIX + agent.id,
                    pinned = false,
                    unread = 0,
                    lastMsg = conv.lastMsg,
                    lastTime = conv.lastTime,
                    createdAt = conv.createdAt,
                )
                dao.upsertConversation(entity)
                dao.insertMessages(conv.messages.map { it.copy(convId = conv.id).toEntity() })
                imported += entity.toConvItem()
            }
        }
        return ImportConversationsResult(imported, skipped)
    }

    suspend fun rename(convId: String, name: String) {
        dao.renameConversation(convId, name)
    }

    suspend fun setPinned(convId: String, pinned: Boolean) {
        dao.setConversationPinned(convId, pinned)
    }

    /** 归档 / 取消归档。归档不影响 pinned，两者相互独立。 */
    suspend fun setArchived(convId: String, archived: Boolean) {
        dao.setConversationArchived(convId, archived)
    }

    suspend fun clearUnread(convId: String) {
        dao.clearConversationUnread(convId)
    }

    /** 未读 +1：后台会话收到新消息（当前会话由 UI 层自行清零，不走这里） */
    suspend fun bumpUnread(convId: String) {
        dao.bumpConversationUnread(convId)
    }

    /** 刷新最近消息预览/时间（发送与生成结束时调用） */
    suspend fun touch(convId: String, lastMsg: String, lastTime: Long) {
        dao.touchConversation(convId, lastMsg, lastTime)
    }

    /** 删除会话及全部消息（单事务） */
    suspend fun deleteConversation(convId: String) {
        db.withTransaction {
            val msgs = dao.loadAll(convId)
            if (msgs.isNotEmpty()) dao.deleteMessages(msgs.map { it.id })
            dao.deleteConversation(convId)
        }
    }

    /** 读取会话级智能体覆盖配置 JSON（null = 跟随原智能体） */
    suspend fun getAgentOverrideJson(convId: String): String? =
        dao.getConversation(convId)?.agentOverrideJson

    /** 写入/清除会话级智能体覆盖配置 */
    suspend fun setAgentOverrideJson(convId: String, json: String?) {
        dao.setAgentOverride(convId, json)
    }

    // ============ 消息 ============

    /** 正序一页历史（向上翻页传 before=最早时间戳），hasMore 按多取一条判断 */
    suspend fun loadMessagesPage(convId: String, before: Long?): Pair<List<MessageItem>, Boolean> {
        val raw = dao.loadPageDesc(convId, before, PAGE_SIZE + 1)
        val hasMore = raw.size > PAGE_SIZE
        val items = raw.take(PAGE_SIZE).reversed().map { it.toMessageItem() }
        return items to hasMore
    }

    suspend fun loadAllMessages(convId: String): List<MessageItem> =
        dao.loadAll(convId).map { it.toMessageItem() }

    /**
     * 跨会话搜消息。
     *
     * 返回 (会话, 命中消息) 对 —— 界面要同时显示「哪条消息」和
     * 「它在哪个会话里」，只给消息的话用户点进去会不知道到了哪。
     *
     * 已归档的会话不参与搜索：用户归档它就是因为不想在日常里看到。
     */
    suspend fun searchMessages(query: String, limit: Int = 100): List<Pair<ConvItem, MessageItem>> {
        val q = query.trim()
        if (q.isBlank()) return emptyList()
        // LIKE 的元字符要转义，否则搜「100%」会变成通配符
        val escaped = q.replace("\\", "\\\\").replace("%", "\\%").replace("_", "\\_")
        val rows = dao.searchMessages(escaped, limit)
        if (rows.isEmpty()) return emptyList()
        val convs = dao.getConversations().associate { it.id to it.toConvItem() }
        return rows.mapNotNull { row ->
            convs[row.convId]?.let { it to row.toMessageItem() }
        }
    }

    suspend fun insertMessage(msg: MessageItem) = dao.insertMessage(msg.toEntity())

    suspend fun insertMessages(msgs: List<MessageItem>) {
        if (msgs.isNotEmpty()) dao.insertMessages(msgs.map { it.toEntity() })
    }

    suspend fun deleteMessages(ids: List<String>) {
        if (ids.isNotEmpty()) dao.deleteMessages(ids)
    }

    suspend fun updateMessageContent(id: String, segments: List<MessageSegment>, content: String) {
        dao.updateMessageContent(id, segments.encodeJson(), content)
    }

    suspend fun setRecalled(id: String) = dao.setRecalled(id)

    // ============ 映射 ============

    private fun LocalConversationEntity.toConvItem() = ConvItem(
        id = id,
        name = name,
        type = "local",
        unread = unread,
        pinned = pinned,
        target_id = botId,
        last_msg = lastMsg,
        lastTime = lastTime,
        updatedAt = lastTime,
        // ConvItem 加字段会影响云端接口的序列化，所以归档状态用一个
        // 不会与云端冲突的本地约定传递：type 保持 "local"，
        // 归档标记单独走 archivedIds()（见下）。这里不动。
    )

    /** 已归档的本地会话 id（可观察，抽屉过滤用） */
    fun observeArchivedIds(): Flow<Set<String>> =
        dao.observeArchivedIds().map { it.toSet() }

    private fun LocalMessageEntity.toMessageItem(): MessageItem = MessageItem(
        id = id,
        convId = convId,
        senderId = senderId,
        senderName = senderName,
        segments = runCatching {
            json.decodeFromString(ListSerializer(MessageSegment.serializer()), segmentsJson)
        }.getOrNull(),
        content = content,
        isSelf = isSelf,
        recalled = recalled,
        timestamp = timestamp
    )

    private fun MessageItem.toEntity() = LocalMessageEntity(
        id = id,
        convId = convId,
        senderId = senderId,
        senderName = senderName,
        segmentsJson = segments.encodeJson(),
        content = content,
        isSelf = isSelf,
        recalled = recalled,
        timestamp = timestamp
    )

    private fun List<MessageSegment>?.encodeJson(): String =
        json.encodeToString(ListSerializer(MessageSegment.serializer()), this ?: emptyList())
}
