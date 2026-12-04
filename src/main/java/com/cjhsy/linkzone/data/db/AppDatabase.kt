package com.cjhsy.linkzone.data.db

import androidx.room.Database
import androidx.room.RoomDatabase
import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase

/**
 * 本地 LLM 配置库。
 *
 * 存储范围：Provider / Agent 等纯本地配置 + 收藏消息 + 本地智能体会话（v6 起，
 * 本地会话完全脱离服务器，会话与消息只存本机，媒体只存 file:// 路径）。
 */
@Database(
    entities = [
        LlmProviderEntity::class,
        LlmAgentEntity::class,
        FavoriteMessageEntity::class,
        LlmSkillEntity::class,
        LlmPromptEntity::class,
        LlmLorebookEntity::class,
        LlmQuickMessageEntity::class,
        LlmMcpServerEntity::class,
        LlmSearchProviderEntity::class,
        LlmMemoryEntity::class,
        LocalConversationEntity::class,
        LocalMessageEntity::class,
        CloudQuickCommandEntity::class,
        CloudConversationEntity::class,
        CloudMessageEntity::class,
        LlmSshWorkspaceEntity::class,
    ],
    version = AppDatabase.SCHEMA_VERSION,
    exportSchema = false
)
abstract class AppDatabase : RoomDatabase() {
    abstract fun llmProviderDao(): LlmProviderDao
    abstract fun llmAgentDao(): LlmAgentDao
    abstract fun favoriteMessageDao(): FavoriteMessageDao
    abstract fun llmSkillDao(): LlmSkillDao
    abstract fun llmPromptDao(): LlmPromptDao
    abstract fun llmLorebookDao(): LlmLorebookDao
    abstract fun llmQuickMessageDao(): LlmQuickMessageDao
    abstract fun llmMcpServerDao(): LlmMcpServerDao
    abstract fun llmSearchProviderDao(): LlmSearchProviderDao
    abstract fun llmMemoryDao(): LlmMemoryDao
    abstract fun localChatDao(): LocalChatDao
    abstract fun cloudQuickCommandDao(): CloudQuickCommandDao
    abstract fun cloudChatDao(): CloudChatDao
    abstract fun llmSshWorkspaceDao(): LlmSshWorkspaceDao

    companion object {
        const val DB_NAME = "linkzone.db"

        /**
         * 当前 schema 版本。
         *
         * 必须是**单一来源**：@Database(version=...) 与 DbSafety 的
         * 「哪些版本有 Migration 覆盖」都读它。两处各写一个数字，
         * 加迁移时漏改一处就会让 DbSafety 误判（该备份的没备份）。
         */
        const val SCHEMA_VERSION = 12

        /** v1 → v2：新增收藏消息表 */
        val MIGRATION_1_2 = object : Migration(1, 2) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS favorite_message (
                        id TEXT NOT NULL PRIMARY KEY,
                        convId TEXT NOT NULL,
                        convName TEXT NOT NULL,
                        senderName TEXT NOT NULL,
                        content TEXT NOT NULL,
                        timestamp INTEGER NOT NULL,
                        createdAt INTEGER NOT NULL
                    )
                    """.trimIndent()
                )
            }
        }

        /** v2 → v3：新增 AI 扩展配置表（Skill / 模式注入 / 世界书 / 快捷指令） */
        val MIGRATION_2_3 = object : Migration(2, 3) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS llm_skill (
                        id TEXT NOT NULL PRIMARY KEY,
                        name TEXT NOT NULL,
                        sort INTEGER NOT NULL,
                        json TEXT NOT NULL
                    )
                    """.trimIndent()
                )
                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS llm_prompt (
                        id TEXT NOT NULL PRIMARY KEY,
                        name TEXT NOT NULL,
                        enabled INTEGER NOT NULL,
                        sort INTEGER NOT NULL,
                        json TEXT NOT NULL
                    )
                    """.trimIndent()
                )
                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS llm_lorebook (
                        id TEXT NOT NULL PRIMARY KEY,
                        name TEXT NOT NULL,
                        enabled INTEGER NOT NULL,
                        sort INTEGER NOT NULL,
                        json TEXT NOT NULL
                    )
                    """.trimIndent()
                )
                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS llm_quick_message (
                        id TEXT NOT NULL PRIMARY KEY,
                        title TEXT NOT NULL,
                        sort INTEGER NOT NULL,
                        json TEXT NOT NULL
                    )
                    """.trimIndent()
                )
            }
        }
        /** v3 → v4：新增 MCP 服务器 / 联网搜索服务 / 长期记忆表 */
        val MIGRATION_3_4 = object : Migration(3, 4) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS llm_mcp_server (
                        id TEXT NOT NULL PRIMARY KEY,
                        name TEXT NOT NULL,
                        enabled INTEGER NOT NULL,
                        sort INTEGER NOT NULL,
                        json TEXT NOT NULL
                    )
                    """.trimIndent()
                )
                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS llm_search_provider (
                        id TEXT NOT NULL PRIMARY KEY,
                        type TEXT NOT NULL,
                        enabled INTEGER NOT NULL,
                        selected INTEGER NOT NULL,
                        sort INTEGER NOT NULL,
                        json TEXT NOT NULL
                    )
                    """.trimIndent()
                )
                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS llm_memory (
                        id INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL,
                        agentId TEXT NOT NULL,
                        content TEXT NOT NULL,
                        createdAt INTEGER NOT NULL
                    )
                    """.trimIndent()
                )
            }
        }

        /** v4 → v5：llm_agent 新增本地工具开关列（List<LocalToolOption> JSON） */
        val MIGRATION_4_5 = object : Migration(4, 5) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL(
                    "ALTER TABLE llm_agent ADD COLUMN localTools TEXT NOT NULL DEFAULT '[]'"
                )
            }
        }

        /** v5 → v6：本地智能体会话两表（会话 + 消息，完全脱离服务器） */
        val MIGRATION_5_6 = object : Migration(5, 6) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS llm_local_conversation (
                        id TEXT NOT NULL PRIMARY KEY,
                        name TEXT NOT NULL,
                        agentId TEXT NOT NULL,
                        botId TEXT NOT NULL,
                        pinned INTEGER NOT NULL,
                        unread INTEGER NOT NULL,
                        lastMsg TEXT NOT NULL,
                        lastTime INTEGER NOT NULL,
                        createdAt INTEGER NOT NULL
                    )
                    """.trimIndent()
                )
                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS llm_local_message (
                        id TEXT NOT NULL PRIMARY KEY,
                        convId TEXT NOT NULL,
                        senderId TEXT NOT NULL,
                        senderName TEXT NOT NULL,
                        segmentsJson TEXT NOT NULL,
                        content TEXT NOT NULL,
                        isSelf INTEGER NOT NULL,
                        recalled INTEGER NOT NULL,
                        timestamp INTEGER NOT NULL
                    )
                    """.trimIndent()
                )
                db.execSQL(
                    "CREATE INDEX IF NOT EXISTS index_llm_local_message_convId ON llm_local_message(convId)"
                )
                db.execSQL(
                    "CREATE INDEX IF NOT EXISTS index_llm_local_message_timestamp ON llm_local_message(timestamp)"
                )
            }
        }

        /** v6 → v7：本地会话新增会话级智能体覆盖配置（仅本会话生效，不影响原智能体） */
        val MIGRATION_6_7 = object : Migration(6, 7) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL(
                    "ALTER TABLE llm_local_conversation ADD COLUMN agentOverrideJson TEXT"
                )
            }
        }

        /** v7 → v8：云端助手快捷指令表（独立于本地智能体的 llm_quick_message） */
        val MIGRATION_7_8 = object : Migration(7, 8) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS cloud_quick_command (
                        id TEXT NOT NULL PRIMARY KEY,
                        title TEXT NOT NULL,
                        sort INTEGER NOT NULL,
                        json TEXT NOT NULL
                    )
                    """.trimIndent()
                )
            }
        }

        /** v8 → v9：云端会话/消息缓存两表（QQ 式本地为主，服务端结果幂等 upsert） */
        val MIGRATION_8_9 = object : Migration(8, 9) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS cloud_conversation (
                        id TEXT NOT NULL PRIMARY KEY,
                        name TEXT NOT NULL,
                        type TEXT NOT NULL,
                        unread INTEGER NOT NULL,
                        pinned INTEGER NOT NULL,
                        targetId TEXT NOT NULL,
                        lastMsg TEXT NOT NULL,
                        lastTime INTEGER NOT NULL,
                        lastMsgId TEXT NOT NULL,
                        updatedAt INTEGER NOT NULL
                    )
                    """.trimIndent()
                )
                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS cloud_message (
                        id TEXT NOT NULL PRIMARY KEY,
                        convId TEXT NOT NULL,
                        senderId TEXT NOT NULL,
                        senderName TEXT NOT NULL,
                        segmentsJson TEXT NOT NULL,
                        content TEXT NOT NULL,
                        isSelf INTEGER NOT NULL,
                        recalled INTEGER NOT NULL,
                        timestamp INTEGER NOT NULL
                    )
                    """.trimIndent()
                )
                db.execSQL(
                    "CREATE INDEX IF NOT EXISTS index_cloud_message_convId ON cloud_message(convId)"
                )
                db.execSQL(
                    "CREATE INDEX IF NOT EXISTS index_cloud_message_timestamp ON cloud_message(timestamp)"
                )
            }
        }

        /** v9 → v10：SSH 工作区配置表（常用列 + 全量 JSON 列，同 MCP 策略） */
        val MIGRATION_9_10 = object : Migration(9, 10) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS llm_ssh_workspace (
                        id TEXT NOT NULL PRIMARY KEY,
                        name TEXT NOT NULL,
                        host TEXT NOT NULL,
                        port INTEGER NOT NULL,
                        username TEXT NOT NULL,
                        enabled INTEGER NOT NULL,
                        sort INTEGER NOT NULL,
                        json TEXT NOT NULL
                    )
                    """.trimIndent()
                )
            }
        }
        /**
         * v10 → v11：本地会话新增 archived 列（归档 = 从列表收起但保留）。
         *
         * SQLite 的 ADD COLUMN 必须给默认值：老数据全部视为「未归档」，
         * 否则升级后所有会话会突然从列表里消失。
         */
        val MIGRATION_10_11 = object : Migration(10, 11) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL(
                    "ALTER TABLE llm_local_conversation ADD COLUMN archived INTEGER NOT NULL DEFAULT 0"
                )
            }
        }

        /**
         * v11 → v12：本地消息新增 seq 列（会话内插入序，同毫秒消息的 tie-breaker）。
         *
         * 迁移要点：
         *  1. 新增列必须带 DEFAULT 0，否则老数据无法插入。
         *  2. **回填历史数据的 seq**：按 (timestamp, id) 给每个会话内的消息编号。
         *     不回填的话，所有老消息 seq 都是 0，翻页游标 `seq < 0` 永远不成立，
         *     用户一翻历史就到底——比不加这一列更糟。
         *  3. 加 (convId, seq) 复合索引，翻页查询才走索引。
         *
         * # 为什么用窗口函数而不是相关子查询
         *
         * 相关子查询是 O(n²)：一万条消息要扫一亿次，老用户升级会卡住十几秒
         * 甚至触发 ANR。`ROW_NUMBER() OVER (PARTITION BY convId ORDER BY ...)`
         * 一次扫描即可，O(n log n)。
         *
         * SQLite 3.25+ 支持窗口函数，对应 Android 11+（API 30）。
         * 更低版本回退到相关子查询——那里消息量通常也不大，
         * 而且总比「不回填」好。两条路径语义完全一致。
         */
        val MIGRATION_11_12 = object : Migration(11, 12) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL(
                    "ALTER TABLE llm_local_message ADD COLUMN seq INTEGER NOT NULL DEFAULT 0"
                )
                val supportsWindowFn = db.version >= 3025000
                if (supportsWindowFn) {
                    db.execSQL(
                        """
                        UPDATE llm_local_message SET seq = (
                            SELECT rn FROM (
                                SELECT id AS mid,
                                       ROW_NUMBER() OVER (
                                           PARTITION BY convId
                                           ORDER BY timestamp ASC, id ASC
                                       ) AS rn
                                FROM llm_local_message
                            ) WHERE mid = llm_local_message.id
                        )
                        """.trimIndent()
                    )
                } else {
                    // 老 ROM 回退：语义等价，只是慢
                    db.execSQL(
                        """
                        UPDATE llm_local_message SET seq = (
                            SELECT COUNT(*) FROM llm_local_message AS m2
                            WHERE m2.convId = llm_local_message.convId
                              AND (m2.timestamp < llm_local_message.timestamp
                                   OR (m2.timestamp = llm_local_message.timestamp
                                       AND m2.id <= llm_local_message.id))
                        )
                        """.trimIndent()
                    )
                }
                db.execSQL(
                    "CREATE INDEX IF NOT EXISTS index_llm_local_message_convId_seq " +
                        "ON llm_local_message (convId, seq)"
                )
            }
        }
    }
}
