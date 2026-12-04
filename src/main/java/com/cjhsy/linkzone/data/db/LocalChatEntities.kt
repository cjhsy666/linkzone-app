package com.cjhsy.linkzone.data.db

import androidx.room.Dao
import androidx.room.Entity
import androidx.room.Index
import androidx.room.PrimaryKey
import androidx.room.Query
import androidx.room.Upsert
import kotlinx.coroutines.flow.Flow

/**
 * 本地智能体会话（表 llm_local_conversation）。
 *
 * 本地会话完全脱离服务器（RikkaHub 式）：会话与消息只存本机 Room，
 * 不建服务端会话、不经 WS 发送、媒体不上传（消息段内只存 file:// 本地路径）。
 * 会话 id 规则 local-conv-{uuid}，[botId] 为 bot-local-{agentId}。
 */
@Entity(tableName = "llm_local_conversation")
data class LocalConversationEntity(
    @PrimaryKey val id: String,
    val name: String,
    /** 绑定的本地智能体 id */
    val agentId: String,
    /** bot-local-{agentId}，聊天页 currentBotId / 图标判定用 */
    val botId: String,
    val pinned: Boolean,
    val unread: Int,
    val lastMsg: String,
    val lastTime: Long,
    val createdAt: Long,
    /**
     * 会话级智能体覆盖配置（完整 LlmAgent JSON 快照），非空时聊天页使用它而非绑定的原智能体；
     * 仅影响本会话，不回写 llm_agent 表。null = 跟随原智能体最新配置。
     */
    val agentOverrideJson: String? = null,
    /**
     * 已归档：会话还在，但从默认列表里收起。
     *
     * 与「删除」的区别是它可逆；与「置顶」的区别是它不改变顺序，
     * 只是从主列表挪到「已归档」入口下。
     */
    val archived: Boolean = false,
)

/**
 * 本地智能体会话消息（表 llm_local_message）。
 *
 * [segmentsJson] 为 List<MessageSegment> JSON；媒体段 url 为 file:// 本地路径。
 */
@Entity(
    tableName = "llm_local_message",
    indices = [Index("convId"), Index("timestamp"), Index(value = ["convId", "seq"])]
)
data class LocalMessageEntity(
    @PrimaryKey val id: String,
    val convId: String,
    val senderId: String,
    val senderName: String,
    val segmentsJson: String,
    val content: String,
    val isSelf: Boolean,
    val recalled: Boolean,
    val timestamp: Long,
    /**
     * 会话内单调递增的插入序号（1 起）。
     *
     * # 为什么需要它
     *
     * 排序主键仍是 [timestamp]（版本消息靠 `anchorTs + versionIdx` 把同一节点
     * 的多个版本聚在一起，换排序会打散版本链）。但 timestamp 会并列：用户消息
     * 与助手占位气泡在同一毫秒插入，时间戳完全相同。此时需要一个**确定的**
     * tie-breaker：
     *
     *  - 之前用 `id`（UUID）——顺序稳定但**无意义**，两条同毫秒消息谁在前
     *    全靠随机串字典序，与用户实际发送顺序无关。
     *  - 现在用 [seq]——由 store 层在插入时分配，真实反映「谁先写进来」。
     *
     * 这也让翻页游标 `(timestamp, seq)` 比 `(timestamp, id)` 更可靠：
     * seq 单调，不会因为 id 是随机串而出现「游标两侧都命中」的边界情况。
     *
     * 0 = 历史数据迁移而来（迁移时按 timestamp 顺序回填）。
     */
    val seq: Long = 0L,
)

@Dao
interface LocalChatDao {

    // ---------- 会话 ----------

    @Query("SELECT * FROM llm_local_conversation ORDER BY pinned DESC, lastTime DESC")
    fun observeConversations(): Flow<List<LocalConversationEntity>>

    @Query("SELECT * FROM llm_local_conversation ORDER BY pinned DESC, lastTime DESC")
    suspend fun getConversations(): List<LocalConversationEntity>

    @Query("SELECT * FROM llm_local_conversation WHERE id = :id")
    suspend fun getConversation(id: String): LocalConversationEntity?

    @Upsert
    suspend fun upsertConversation(entity: LocalConversationEntity)

    // 以下均为单字段原子 UPDATE：避免「读-改-写」竞态互相覆盖
    // （如发送时 rename 与 touch 并发，旧实现会把刚写入的标题抹回空串）

    @Query("UPDATE llm_local_conversation SET name = :name WHERE id = :convId")
    suspend fun renameConversation(convId: String, name: String)

    @Query("UPDATE llm_local_conversation SET lastMsg = :lastMsg, lastTime = :lastTime WHERE id = :convId")
    suspend fun touchConversation(convId: String, lastMsg: String, lastTime: Long)

    @Query("UPDATE llm_local_conversation SET pinned = :pinned WHERE id = :convId")
    suspend fun setConversationPinned(convId: String, pinned: Boolean)

    @Query("UPDATE llm_local_conversation SET archived = :archived WHERE id = :convId")
    suspend fun setConversationArchived(convId: String, archived: Boolean)

    /**
     * 已归档会话的 id（可观察）。
     *
     * 单独一条查询而不是从 [observeConversations] 里过滤：
     * ConvItem 是跨云端/本地/远程共用的模型，为了归档给它加个字段
     * 会牵连云端接口的序列化。这里只取 id，代价最小。
     */
    @Query("SELECT id FROM llm_local_conversation WHERE archived = 1")
    fun observeArchivedIds(): Flow<List<String>>

    @Query("UPDATE llm_local_conversation SET unread = 0 WHERE id = :convId")
    suspend fun clearConversationUnread(convId: String)

    /** 未读 +1（后台会话收到新消息时调用；用 SQL 自增避免读-改-写竞态） */
    @Query("UPDATE llm_local_conversation SET unread = unread + 1 WHERE id = :convId")
    suspend fun bumpConversationUnread(convId: String)

    @Query("DELETE FROM llm_local_conversation WHERE id = :convId")
    suspend fun deleteConversation(convId: String)

    // ---------- 消息 ----------

    /**
     * 倒序取一页（before 为 null 时取最新一页）；store 层反转回正序。
     *
     * # 为什么是复合游标 (beforeTs, beforeSeq) 而不是单个 timestamp
     *
     * 同一毫秒插入两条消息（用户消息 + 助手占位气泡）时 timestamp 相同，
     * 旧条件 `timestamp < :before` 会把并列的另一条**整条跳过**——翻页漏消息。
     *
     * tie-breaker 用 [LocalMessageEntity.seq] 而不是 id：
     * seq 是插入序（单调），能真实反映先后；id 是 UUID，字典序随机。
     *
     * 排序仍以 timestamp 为主键：版本消息靠 `anchorTs + versionIdx` 把
     * 同一节点的多个版本聚集在一起（见 MessageNodes.kt），换成别的排序
     * 会打散版本链。seq 只在 timestamp 并列时起作用。
     */
    @Query(
        "SELECT * FROM llm_local_message WHERE convId = :convId " +
            "AND (:beforeTs IS NULL OR timestamp < :beforeTs " +
            "     OR (timestamp = :beforeTs AND seq < :beforeSeq)) " +
            "ORDER BY timestamp DESC, seq DESC, id DESC LIMIT :limit"
    )
    suspend fun loadPageDesc(
        convId: String,
        beforeTs: Long?,
        beforeSeq: Long?,
        limit: Int,
    ): List<LocalMessageEntity>

    @Query(
        "SELECT * FROM llm_local_message WHERE convId = :convId " +
            "ORDER BY timestamp ASC, seq ASC, id ASC"
    )
    suspend fun loadAll(convId: String): List<LocalMessageEntity>

    /** 会话内当前最大 seq；空会话返回 null */
    @Query("SELECT MAX(seq) FROM llm_local_message WHERE convId = :convId")
    suspend fun maxSeq(convId: String): Long?

    /**
     * 已存在消息的 seq。
     *
     * 收尾时占位气泡会被最终内容**覆盖**（同 id upsert）。覆盖必须沿用原 seq，
     * 否则这条消息会跳到会话末尾——用户看到自己的回答突然沉到底部。
     */
    @Query("SELECT seq FROM llm_local_message WHERE id = :id")
    suspend fun seqOf(id: String): Long?

    /**
     * 跨会话按内容搜消息（本地会话）。
     *
     * 用 LIKE 而不是 FTS：消息量在手机上通常是几千条，LIKE 全表扫一遍
     * 也就几十毫秒；FTS 要额外建虚表 + 维护同步触发器，而它的收益
     * （分词、排名）在这个规模上体现不出来。
     *
     * `recalled = 0` 排除已撤回的：搜到一条看不见的消息会让用户以为
     * 「跳转坏了」。
     */
    /**
     * 在**单个会话**内搜消息内容。
     *
     * 只搜当前会话而不是全库：用户按搜索时的意图是「这段对话里某句话在哪」，
     * 跨会话命中会把他带去别的会话，反而丢掉当前上下文。
     *
     * `recalled = 0` 排除已撤回的：搜到一条看不见的消息会让用户以为跳转坏了。
     */
    @Query(
        "SELECT * FROM llm_local_message " +
            "WHERE convId = :convId AND recalled = 0 " +
            "AND (content LIKE '%' || :q || '%' ESCAPE '\\') " +
            "ORDER BY timestamp ASC, seq ASC, id ASC LIMIT :limit"
    )
    suspend fun searchInConversation(
        convId: String,
        q: String,
        limit: Int,
    ): List<LocalMessageEntity>

    @Upsert
    suspend fun insertMessage(entity: LocalMessageEntity)

    @Upsert
    suspend fun insertMessages(entities: List<LocalMessageEntity>)

    @Query("UPDATE llm_local_conversation SET agentOverrideJson = :json WHERE id = :convId")
    suspend fun setAgentOverride(convId: String, json: String?)

    @Query("DELETE FROM llm_local_message WHERE id IN (:ids)")
    suspend fun deleteMessages(ids: List<String>)

    @Query("UPDATE llm_local_message SET segmentsJson = :segmentsJson, content = :content WHERE id = :id")
    suspend fun updateMessageContent(id: String, segmentsJson: String, content: String)

    @Query("UPDATE llm_local_message SET recalled = 1 WHERE id = :id")
    suspend fun setRecalled(id: String)

    // ---------- 陈旧 pending 清扫（进程被杀后恢复） ----------

    /**
     * 找带「生成中」标记的会话。
     *
     * 用 LIKE 扫 segmentsJson：标记段是 JSON 里的 `"type":"sys.pending"`。
     * 只在启动时调一次，全表扫一遍在这个数据量下是可接受的（见搜索接口的说明）。
     */
    @Query(
        "SELECT DISTINCT convId FROM llm_local_message " +
            "WHERE segmentsJson LIKE '%\"sys.pending\"%'"
    )
    suspend fun loadConversationIdsWithPending(): List<String>

    @Query(
        "SELECT * FROM llm_local_message WHERE convId = :convId " +
            "AND segmentsJson LIKE '%\"sys.pending\"%'"
    )
    suspend fun loadMessagesWithPending(convId: String): List<LocalMessageEntity>
}
