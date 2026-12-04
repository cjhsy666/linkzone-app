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
         * # 用 rowid 回填，而不是 `ROW_NUMBER() ORDER BY timestamp, id`
         *
         * 两个原因，都是实测出来的：
         *
         * **1. 正确性。** 迁移的目的是「还原真实先后」。按 `(timestamp, id)` 排序
         * 做不到——历史数据里用户消息与助手气泡常在同一毫秒插入，此时顺序
         * 由 id 决定，而 id 是随机 UUID。实测：先插入的 `zzz-user` 会被后插入
         * 的 `aaa-bot` 顶到后面，等于用随机串把历史对话重排了一遍。
         * rowid 是 SQLite 的物理插入序，正是「谁先写进来」的答案。
         *
         * **2. 性能。** 相关子查询是 O(n²)：实测 2000 条 258ms、10000 条 6.4 秒。
         * 升级时直接 ANR。`UPDATE ... SET seq = rowid` 是全表顺序扫，
         * 实测 5 万条 16ms，且**不需要任何 SQLite 版本判断**——
         * 之前的 `db.version >= 3025000` 是错的：`db.version` 是 Room 的
         * schema 版本（=11），永远不可能达到 3025000，窗口函数分支从未执行过。
         *
         * 注：rowid 只在表不是 WITHOUT ROWID 时存在。`llm_local_message`
         * 用 TEXT 主键、未声明 WITHOUT ROWID，Room 生成的就是普通表。
         *
         * # seq 不要求全局连续
         *
         * 用 rowid 回填后，同一会话内的 seq 是递增的（因为插入顺序递增），
         * 但**可能不连续**（中间夹着别的会话的行）。这不影响任何使用：
         *   - 排序只需要单调
         *   - 新消息取 `MAX(seq)+1`，仍然大于所有历史值
         *   - 翻页游标 `seq < :before` 只比较大小
         */
        val MIGRATION_11_12 = object : Migration(11, 12) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL(
                    "ALTER TABLE llm_local_message ADD COLUMN seq INTEGER NOT NULL DEFAULT 0"
                )
                db.execSQL("UPDATE llm_local_message SET seq = rowid")
                db.execSQL(
                    "CREATE INDEX IF NOT EXISTS index_llm_local_message_convId_seq " +
                        "ON llm_local_message (convId, seq)"
                )
            }
        }
    }
}
