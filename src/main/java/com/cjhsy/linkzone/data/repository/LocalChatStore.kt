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
                // 必须走 seq 分配，不能直接 `toEntity()`：直接写库时 seq 恒为 0，
                // 同一毫秒的多条消息会退化成 id（随机 UUID）字典序——
                // 导入的对话里「回答」会排到「提问」前面。
                //
                // 导入的 messages 已是时间正序（来源保证），按数组顺序分配
                // 1..n 即还原真实先后，比任何排序推断都准。
                var importSeq = 0L
                dao.insertMessages(
                    conv.messages.map { m ->
                        m.copy(convId = conv.id, seq = ++importSeq).toEntity()
                    }
                )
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

    /**
     * 正序一页历史。
     *
     * @param before 游标：取比这条消息更早的一页；null = 最新一页
     *
     * 游标是 `(timestamp, seq)` 复合值而不是单个时间戳：同毫秒消息
     * timestamp 相同，只按时间戳翻页会漏掉并列的那条（详见 DAO 注释）。
     */
    suspend fun loadMessagesPage(convId: String, before: MessageItem?): Pair<List<MessageItem>, Boolean> {
        val raw = dao.loadPageDesc(convId, before?.timestamp, before?.seq, PAGE_SIZE + 1)
        val hasMore = raw.size > PAGE_SIZE
        val items = raw.take(PAGE_SIZE).reversed().map { it.toMessageItem() }
        return items to hasMore
    }

    suspend fun loadAllMessages(convId: String): List<MessageItem> =
        dao.loadAll(convId).map { it.toMessageItem() }

    /**
     * 在指定会话内搜消息内容（按时间正序，便于从早到晚浏览命中）。
     *
     * 只搜一个会话：搜索的意图是「这段对话里某句话在哪」。
     */
    suspend fun searchInConversation(
        convId: String,
        query: String,
        limit: Int = 200,
    ): List<MessageItem> {
        val q = query.trim()
        if (q.isBlank() || convId.isBlank()) return emptyList()
        // LIKE 的元字符要转义，否则搜「100%」会变成通配符
        val escaped = q.replace("\\", "\\\\").replace("%", "\\%").replace("_", "\\_")
        return dao.searchInConversation(convId, escaped, limit).map { it.toMessageItem() }
    }

    /**
     * 写一条消息，自动分配会话内 seq，返回最终使用的 seq。
     *
     * # 覆盖 vs 新增
     *
     * 同 id 再次写入（生成收尾用最终内容覆盖占位气泡）**必须沿用原 seq**：
     * 否则这条消息会跳到会话末尾，用户看到自己的回答突然沉到底部。
     *
     * 新增时取 `maxSeq + 1`。
     *
     * # 为什么整段包在事务里
     *
     * 「读 maxSeq」和「写入」必须是原子的。分开执行时，两个协程可能都读到
     * 同一个 maxSeq 再各写一条，得到重复 seq——实测 20 并发必然撞（出现
     * 6 组重复）。重复 seq 会让这两条消息在同一毫秒下退化为按 id（随机
     * UUID）排序，即引入 seq 想解决的问题又回来了。
     *
     * Room 的 `withTransaction` 对同一 DB 实例串行化，实测 20 并发得到
     * 连续 1..20、零重复。
     *
     * @return 该消息最终落库的 seq；调用方应把它写回内存对象，
     *   否则内存排序（seq=0）与库内排序（seq=N）不一致，翻页游标会错位。
     */
    suspend fun insertMessage(msg: MessageItem): Long = db.withTransaction {
        val existing = dao.seqOf(msg.id)?.takeIf { it > 0L }
        val seq = existing ?: ((dao.maxSeq(msg.convId) ?: 0L) + 1L)
        dao.insertMessage(msg.copy(seq = seq).toEntity())
        seq
    }

    /**
     * 批量写入（导入历史 / 云端缓存回填）。
     *
     * 按传入顺序在会话内递增分配；已存在的消息沿用原 seq，
     * 保证重复导入幂等且不打乱既有顺序。
     */
    suspend fun insertMessages(msgs: List<MessageItem>) {
        if (msgs.isEmpty()) return
        db.withTransaction {
            val convId = msgs.first().convId
            var next = dao.maxSeq(convId) ?: 0L
            val prepared = msgs.map { m ->
                val kept = dao.seqOf(m.id)?.takeIf { it > 0L }
                if (kept != null) m.copy(seq = kept)
                else {
                    next += 1L
                    m.copy(seq = next)
                }
            }
            dao.insertMessages(prepared.map { it.toEntity() })
        }
    }

    suspend fun deleteMessages(ids: List<String>) {
        if (ids.isNotEmpty()) dao.deleteMessages(ids)
    }

    suspend fun updateMessageContent(id: String, segments: List<MessageSegment>, content: String) {
        dao.updateMessageContent(id, segments.encodeJson(), content)
    }

    suspend fun setRecalled(id: String) = dao.setRecalled(id)

    /**
     * 清扫上次进程死亡留下的「生成中」标记。
     *
     * # 为什么需要
     *
     * 生成状态只存在内存（`generationJobs` / `ConvRuntimeRegistry`）。进程被系统
     * 杀掉后，「A 会话这一轮没跑完」这件事在库里没有任何痕迹：用户下次打开
     * 只看到自己的提问、下面空着，或者一条带着 `sys.pending` 的半截气泡。
     *
     * 做法：占位气泡落库时带 `sys.pending` 段（见 `Segments.pending()`）。
     * 启动时把所有仍带该段的消息改写成「已中断」，并去掉标记——
     * 正常收尾的消息最终内容覆盖了占位，不会带这个段，所以不受影响。
     *
     * 幂等：改写后段已移除，重复调用不会再改。
     *
     * @return 被改写的消息条数（调用方用于日志）
     */
    suspend fun settleStalePending(): Int {
        var fixed = 0
        val convIds = dao.loadConversationIdsWithPending()
        for (convId in convIds) {
            val rows = dao.loadMessagesWithPending(convId)
            if (rows.isEmpty()) continue
            db.withTransaction {
                rows.forEach { row ->
                    val segs = row.toMessageItem().segments.orEmpty()
                    if (segs.none { it.type == "sys.pending" }) return@forEach
                    // 去掉 pending，追加「已中断」。保留已有正文/思考/工具段：
                    // 半截回答对用户仍有价值（能接着看、能点继续生成）。
                    val cleaned = segs.filter { it.type != "sys.pending" } + MessageSegment(
                        type = "sys.abort",
                        data = mapOf(
                            "reason" to kotlinx.serialization.json.JsonPrimitive("应用被关闭，本轮生成已中断")
                        )
                    )
                    dao.updateMessageContent(row.id, cleaned.encodeJson(), row.content)
                    fixed++
                }
            }
        }
        return fixed
    }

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
        timestamp = timestamp,
        seq = seq,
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
        timestamp = timestamp,
        seq = seq,
    )

    private fun List<MessageSegment>?.encodeJson(): String =
        json.encodeToString(ListSerializer(MessageSegment.serializer()), this ?: emptyList())
}
