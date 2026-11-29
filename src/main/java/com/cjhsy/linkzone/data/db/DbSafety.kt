package com.cjhsy.linkzone.data.db

import android.content.Context
import java.io.File
import java.io.RandomAccessFile

/**
 * Room 销毁式迁移的兜底备份。
 *
 * ## 问题
 *
 * [com.cjhsy.linkzone.di.appModule] 里给数据库挂了
 * `fallbackToDestructiveMigration()`：任何「没有对应 Migration 的版本跳跃」
 * 都会**直接删表重建**。对登录用户，云端还能拉回一部分；但对**游客模式**
 * （不登录、只用本地智能体），本机会话是唯一副本，一次漏写 Migration
 * 就是全部对话永久蒸发。
 *
 * ## 做法
 *
 * Room 在打开数据库时才会做迁移判断，那时已经晚了——文件已被改写。
 * 所以在 `databaseBuilder` **之前**先看一眼 SQLite 文件头里的 `user_version`
 * （偏移 60，4 字节大端）：
 *
 * - 版本 == 当前 → 无需备份（绝大多数启动走这条，零拷贝）
 * - 版本是已知的旧版本 → 有 Migration 会用，无需备份
 * - **其它**（比已知版本旧太多、或比当前新）→ 会被销毁，先复制一份
 *
 * 备份文件放在 `filesDir/db_backup/linkzone.db.<version>.<时间戳>`。
 * 只保留最近 3 份，避免反复崩溃启动把存储塞满。
 *
 * ## 为什么不用 Room 的 onDestructiveMigration 回调
 *
 * 那个回调在**销毁之后**才触发，此时数据已经没了，只能用来记日志。
 */
object DbSafety {

    /** SQLite 文件头的魔数："SQLite format 3\0" */
    private val MAGIC = "SQLite format 3\u0000".toByteArray(Charsets.US_ASCII)

    /** user_version 在文件头中的偏移 */
    private const val OFFSET_USER_VERSION = 60

    private const val MAX_BACKUPS = 3

    /** 已知有 Migration 覆盖的版本号（与 appModule 的 addMigrations 保持一致） */
    private val MIGRATABLE_VERSIONS = 1..AppDatabase.SCHEMA_VERSION

    /**
     * 读取 SQLite 文件的 user_version；文件不存在或不是合法 SQLite 返回 null。
     *
     * 纯文件头解析，不打开数据库、不加锁，可在 Room 初始化前安全调用。
     */
    fun readUserVersion(dbFile: File): Int? {
        if (!dbFile.isFile || dbFile.length() < OFFSET_USER_VERSION + 4) return null
        return runCatching {
            RandomAccessFile(dbFile, "r").use { raf ->
                val header = ByteArray(MAGIC.size)
                raf.readFully(header)
                if (!header.contentEquals(MAGIC)) return null
                raf.seek(OFFSET_USER_VERSION.toLong())
                // SQLite 头里的多字节整数一律大端
                val b0 = raf.read()
                val b1 = raf.read()
                val b2 = raf.read()
                val b3 = raf.read()
                if (b0 < 0 || b1 < 0 || b2 < 0 || b3 < 0) return null
                (b0 shl 24) or (b1 shl 16) or (b2 shl 8) or b3
            }
        }.getOrNull()
    }

    /**
     * 判断给定版本在打开时是否会被销毁式迁移清空。
     *
     * `null`（读不到版本）视为安全——那是全新安装或文件损坏，
     * 没有数据可丢。
     */
    fun willBeDestructivelyMigrated(version: Int?): Boolean {
        if (version == null) return false
        return version !in MIGRATABLE_VERSIONS
    }

    /**
     * 若当前库会被销毁式迁移，先备份一份。
     *
     * @return 备份文件；无需备份或备份失败返回 null。
     */
    fun backupIfNeeded(context: Context, dbName: String): File? {
        val dbFile = context.getDatabasePath(dbName)
        val version = readUserVersion(dbFile) ?: return null
        if (!willBeDestructivelyMigrated(version)) return null

        return runCatching {
            val dir = File(context.filesDir, "db_backup").apply { mkdirs() }
            val stamp = java.text.SimpleDateFormat("yyyyMMdd-HHmmss", java.util.Locale.US)
                .format(java.util.Date())
            val target = File(dir, "$dbName.v$version.$stamp")
            dbFile.copyTo(target, overwrite = false)
            pruneOldBackups(dir)
            target
        }.getOrNull()
    }

    /** 只保留最近 [MAX_BACKUPS] 份，按文件名里的时间戳排序 */
    private fun pruneOldBackups(dir: File) {
        val all = dir.listFiles()?.filter { it.isFile }?.sortedBy { it.name } ?: return
        if (all.size <= MAX_BACKUPS) return
        all.dropLast(MAX_BACKUPS).forEach { runCatching { it.delete() } }
    }
}
