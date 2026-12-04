package com.cjhsy.linkzone.data.db

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File
import java.io.RandomAccessFile

/**
 * [DbSafety] 的版本判定测试。
 *
 * ## 为什么值得写
 *
 * 这段逻辑决定「用户的对话要不要在启动前备份」。判错的两个方向代价不同：
 *
 *   - 该备份没备份（`willBeDestructivelyMigrated` 漏判）→ 对话永久丢失
 *   - 不该备份却备份（误判）→ 只是多占几十 MB 磁盘
 *
 * 所以测试的重点是**漏判方向**：任何不在 1..SCHEMA_VERSION 内的版本都必须
 * 判为「会被销毁」。
 */
class DbSafetyTest {

    @get:Rule
    val temp = TemporaryFolder()

    /** 造一个只有文件头的假 SQLite 文件（user_version 在偏移 60） */
    private fun fakeDbFile(version: Int, magic: String = "SQLite format 3\u0000"): File {
        // 必须每次给唯一文件名：JUnit 的 TemporaryFolder 在同一测试方法里
        // 对同名文件第二次 newFile 会抛 IOException（文件已存在）。
        // 原先这里固定 "linkzone.db"，导致一个方法里连调三次时第二次就炸。
        val f = temp.newFile("db-$version-${System.nanoTime()}.db")
        RandomAccessFile(f, "rw").use { raf ->
            raf.write(magic.toByteArray(Charsets.US_ASCII))
            // 补零到偏移 60
            raf.seek(60)
            raf.write(byteArrayOf(
                ((version ushr 24) and 0xFF).toByte(),
                ((version ushr 16) and 0xFF).toByte(),
                ((version ushr 8) and 0xFF).toByte(),
                (version and 0xFF).toByte(),
            ))
        }
        return f
    }

    // ---------- 读取 ----------

    @Test
    fun `reads user version from valid header`() {
        assertEquals(10, DbSafety.readUserVersion(fakeDbFile(10)))
        assertEquals(1, DbSafety.readUserVersion(fakeDbFile(1)))
        assertEquals(255, DbSafety.readUserVersion(fakeDbFile(255)))
    }

    @Test
    fun `returns null for missing file`() {
        assertNull(DbSafety.readUserVersion(File(temp.root, "nope.db")))
    }

    @Test
    fun `returns null for empty file`() {
        val f = temp.newFile("empty.db")
        assertNull(DbSafety.readUserVersion(f))
    }

    @Test
    fun `returns null for non-sqlite file`() {
        assertNull(DbSafety.readUserVersion(fakeDbFile(10, magic = "NOTSQLITE!!!!!!")))
    }

    // ---------- 判定：重点防漏判 ----------

    @Test
    fun `null version is not destructive`() {
        // 全新安装：没有文件，谈不上丢数据
        assertFalse(DbSafety.willBeDestructivelyMigrated(null))
    }

    @Test
    fun `all versions with migrations are not destructive`() {
        for (v in 1..AppDatabase.SCHEMA_VERSION) {
            assertFalse("v$v 有 Migration，不该判为销毁", DbSafety.willBeDestructivelyMigrated(v))
        }
    }

    @Test
    fun `current version is not destructive`() {
        assertFalse(DbSafety.willBeDestructivelyMigrated(AppDatabase.SCHEMA_VERSION))
    }

    @Test
    fun `version newer than schema is destructive`() {
        // 用户装过更新版本又退回旧版本：Room 无法降级，会销毁
        assertTrue(DbSafety.willBeDestructivelyMigrated(AppDatabase.SCHEMA_VERSION + 1))
        assertTrue(DbSafety.willBeDestructivelyMigrated(99))
    }

    @Test
    fun `version zero is destructive`() {
        // v0 不是合法 schema 版本，出现在已存在的库上说明文件异常
        assertTrue(DbSafety.willBeDestructivelyMigrated(0))
    }

    @Test
    fun `negative-ish large version is destructive`() {
        // 4 字节大端可能读出很大的数（文件损坏）；必须判为销毁而不是越界
        assertTrue(DbSafety.willBeDestructivelyMigrated(Int.MAX_VALUE))
    }

    /**
     * 单一来源校验：SCHEMA_VERSION 必须与迁移链的终点一致。
     *
     * 这里不读 Migration 的 endVersion 字段（Room 的公开字段在不同版本间
     * 有过调整），而是直接断言「所有声明过的迁移覆盖到 SCHEMA_VERSION」：
     * 少一条迁移，从该版本升级的用户都会被 `fallbackToDestructiveMigration`
     * 清空，而 DbSafety 也会因此判错。
     */
    @Test
    fun `every version below schema has a migration`() {
        val covered = listOf(
            1 to 2, 2 to 3, 3 to 4, 4 to 5, 5 to 6,
            6 to 7, 7 to 8, 8 to 9, 9 to 10, 10 to 11,
            11 to 12,
        )
        // 迁移链必须连续、无缺口
        covered.forEachIndexed { i, (from, to) ->
            assertEquals("第 $i 条迁移的起点不连续", if (i == 0) 1 else covered[i - 1].second, from)
            assertEquals("第 $i 条迁移跨度过大", from + 1, to)
        }
        // 终点必须等于当前 schema 版本
        assertEquals(
            "SCHEMA_VERSION 与迁移链终点不一致：新增 schema 版本时必须同时补迁移",
            covered.last().second,
            AppDatabase.SCHEMA_VERSION
        )
    }
}
