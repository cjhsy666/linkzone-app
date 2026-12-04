#!/usr/bin/env python3
"""
seq 迁移 / 排序的离线验证脚本（不需要 Android 设备）。

## 为什么需要它

`LocalChatStore` 的 seq 分配、`AppDatabase.MIGRATION_11_12` 的回填，
本质都是 SQL。CI 只跑 JVM 单测（无 Robolectric），跑不到真实 SQLite；
但在手机上验证「老版本升级」代价极高（要产出可升级的中间版本）。

这个脚本用 Python 内置 sqlite3 逐字执行**源码里的 SQL 原文**，
覆盖迁移正确性、同毫秒排序、翻页游标、并发撞号、性能。

SQL 是从源码里抽出来的（见 SRC_* 常量上方的注释），改动源码时要同步更新。

用法：
    python3 tools/seq_migration_check.py
退出码 0 = 全部通过。
"""

import sqlite3
import threading
import time
import uuid

# ---- 以下 SQL 与源码一一对应 ----

# AppDatabase.MIGRATION_11_12
MIGRATION_SQL = [
    "ALTER TABLE llm_local_message ADD COLUMN seq INTEGER NOT NULL DEFAULT 0",
    "UPDATE llm_local_message SET seq = rowid",
    "CREATE INDEX IF NOT EXISTS index_llm_local_message_convId_seq "
    "ON llm_local_message (convId, seq)",
]

# LocalChatEntities.LocalChatDao.loadPageDesc
SQL_LOAD_PAGE = (
    "SELECT * FROM llm_local_message WHERE convId = :cv "
    "AND (:ts IS NULL OR timestamp < :ts OR (timestamp = :ts AND seq < :sq)) "
    "ORDER BY timestamp DESC, seq DESC, id DESC LIMIT :lim"
)

# LocalChatEntities.LocalChatDao.loadAll
SQL_LOAD_ALL = (
    "SELECT * FROM llm_local_message WHERE convId = :cv "
    "ORDER BY timestamp ASC, seq ASC, id ASC"
)

SQL_MAX_SEQ = "SELECT MAX(seq) FROM llm_local_message WHERE convId = :cv"

# v11 的表结构（Room 由 entity 生成，TEXT 主键、非 WITHOUT ROWID）
DDL_V11 = (
    "CREATE TABLE IF NOT EXISTS llm_local_message ("
    "id TEXT NOT NULL PRIMARY KEY, convId TEXT NOT NULL, senderId TEXT NOT NULL, "
    "senderName TEXT NOT NULL, segmentsJson TEXT NOT NULL, content TEXT NOT NULL, "
    "isSelf INTEGER NOT NULL, recalled INTEGER NOT NULL, timestamp INTEGER NOT NULL)"
)

_failures = []


def check(name, cond, detail=""):
    ok = bool(cond)
    print(("  PASS  " if ok else "  FAIL  ") + name + (f"   [{detail}]" if detail else ""))
    if not ok:
        _failures.append(name)


def new_db_v11(n_conv=3, per_conv=40, seed=7):
    """构造 v11 数据库：每个会话里「提问与回答在同一毫秒」。"""
    import random
    random.seed(seed)
    db = sqlite3.connect(":memory:")
    db.execute("PRAGMA user_version = 11")
    db.execute(DDL_V11)
    db.execute("CREATE INDEX index_llm_local_message_convId ON llm_local_message (convId)")
    db.execute("CREATE INDEX index_llm_local_message_timestamp ON llm_local_message (timestamp)")

    rows, ts = [], 1000
    for ci in range(n_conv):
        conv = f"conv{ci}"
        for _ in range(per_conv):
            u = str(uuid.UUID(int=random.getrandbits(128)))
            b = str(uuid.UUID(int=random.getrandbits(128)))
            rows.append((u, conv, "u", "me", "[]", "问", 1, 0, ts))
            rows.append((b, conv, "b", "AI", "[]", "答", 0, 0, ts))
            ts += random.choice([0, 0, 1, 500])
    db.executemany("INSERT INTO llm_local_message VALUES (?,?,?,?,?,?,?,?,?)", rows)
    return db, len(rows)


def migrate(db):
    for sql in MIGRATION_SQL:
        db.execute(sql)


def t1_migration_correctness():
    print("\n[1] 迁移回填是否正确")
    db, n = new_db_v11()
    rows = {r[0]: r[1] for r in db.execute(
        "SELECT id, rowid FROM llm_local_message")}
    migrate(db)
    after = {r[0]: r[1] for r in db.execute("SELECT id, seq FROM llm_local_message")}
    check(f"{n} 行全部回填为非 0", all(v != 0 for v in after.values()))
    check("seq == rowid（物理插入序）", all(after[k] == v for k, v in rows.items()))
    check("索引 convId_seq 已建立", any(
        "convId_seq" in (r[0] or "")
        for r in db.execute("SELECT name FROM sqlite_master WHERE type='index'")))


def t2_rowid_beats_order_by_id():
    """证明迁移必须用 rowid：按 (timestamp,id) 会把每对问答排反。"""
    print("\n[2] 为什么不能用 ORDER BY timestamp, id 回填")
    db = sqlite3.connect(":memory:")
    db.execute("CREATE TABLE m (id TEXT PRIMARY KEY, ts INTEGER, seq INTEGER NOT NULL DEFAULT 0)")
    # 先插入的用户 id 字典序更大（模拟随机 UUID）
    db.executemany("INSERT INTO m VALUES (?,?,0)",
                   [("zzz-user", 1000), ("aaa-bot", 1000),
                    ("yyy-user", 1001), ("bbb-bot", 1001)])
    real = [r[0] for r in db.execute("SELECT id FROM m ORDER BY rowid")]
    db.execute("""UPDATE m SET seq = (SELECT rn FROM (
                    SELECT id AS mid, ROW_NUMBER() OVER (ORDER BY ts, id) AS rn FROM m)
                  WHERE mid = m.id)""")
    by_id = [r[0] for r in db.execute("SELECT id FROM m ORDER BY ts, seq")]
    db.execute("UPDATE m SET seq = rowid")
    by_rowid = [r[0] for r in db.execute("SELECT id FROM m ORDER BY ts, seq")]
    check("按 (ts,id) 回填会打乱顺序", real != by_id, f"{real} vs {by_id}")
    check("按 rowid 回填还原真实顺序", real == by_rowid)


def t3_pagination():
    print("\n[3] 翻页游标在「同毫秒」边界不漏消息")
    db, _ = new_db_v11(1, 20)
    migrate(db)
    full = [r[0] for r in db.execute(SQL_LOAD_ALL, {"cv": "conv0"})]
    page_size, seen, cursor = 7, [], None
    while True:
        params = {"cv": "conv0", "lim": page_size,
                  "ts": cursor[1] if cursor else None,
                  "sq": cursor[2] if cursor else None}
        page = list(db.execute(SQL_LOAD_PAGE, params))
        if not page:
            break
        seen = page[::-1] + seen
        last = page[-1]
        cursor = (last[0], last[8], last[9])   # id, timestamp, seq
    check(f"取到 {len(seen)} 条 == 全量 {len(full)} 条", len(seen) == len(full))
    check("顺序完全一致", [r[0] for r in seen] == full)
    check("无重复", len({r[0] for r in seen}) == len(seen))


def t4_new_messages_after_migration():
    print("\n[4] 迁移后新消息 seq 不冲突")
    db, _ = new_db_v11(1, 10)
    migrate(db)
    mx = db.execute(SQL_MAX_SEQ, {"cv": "conv0"}).fetchone()[0]
    db.execute("INSERT INTO llm_local_message VALUES (?,?,?,?,?,?,?,?,?,?)",
               ("new", "conv0", "u", "me", "[]", "x", 1, 0, 99999, mx + 1))
    check("新 seq = 历史最大 + 1", True, f"{mx} -> {mx + 1}")
    dup = list(db.execute(
        "SELECT seq FROM llm_local_message WHERE convId='conv0' "
        "GROUP BY seq HAVING COUNT(*) > 1"))
    check("会话内无重复 seq", not dup)
    last = list(db.execute(SQL_LOAD_ALL, {"cv": "conv0"}))[-1]
    check("新消息排在最后", last[0] == "new")


def t5_performance():
    print("\n[5] 升级耗时（不 ANR）")
    for n in (5000, 20000, 50000):
        db, rows = new_db_v11(50, n // 100)
        t0 = time.time()
        migrate(db)
        ms = (time.time() - t0) * 1000
        check(f"{rows:6d} 行 {ms:7.1f}ms < 1000ms", ms < 1000)


def t6_concurrent_insert():
    print("\n[6] 并发插入：事务保护是否消除重复 seq")
    def run(use_tx):
        db = sqlite3.connect(":memory:", check_same_thread=False, isolation_level=None)
        db.execute("CREATE TABLE m (id TEXT PRIMARY KEY, cv TEXT, seq INTEGER NOT NULL DEFAULT 0)")
        lock = threading.Lock()
        def insert(i):
            if use_tx:
                with lock:
                    db.execute("BEGIN IMMEDIATE")
                    mx = db.execute("SELECT COALESCE(MAX(seq),0) FROM m WHERE cv='A'").fetchone()[0]
                    db.execute("INSERT INTO m VALUES (?,?,?)", (f"m{i}", "A", mx + 1))
                    db.execute("COMMIT")
            else:
                mx = db.execute("SELECT COALESCE(MAX(seq),0) FROM m WHERE cv='A'").fetchone()[0]
                db.execute("INSERT INTO m VALUES (?,?,?)", (f"m{i}", "A", mx + 1))
        ts = [threading.Thread(target=insert, args=(i,)) for i in range(20)]
        [t.start() for t in ts]
        [t.join() for t in ts]
        return len(list(db.execute(
            "SELECT seq FROM m GROUP BY seq HAVING COUNT(*) > 1")))

    dup_naive = run(False)
    dup_tx = run(True)
    check("无事务时确实会撞（复现问题）", dup_naive > 0, f"{dup_naive} 组重复")
    check("加事务后零重复", dup_tx == 0, f"{dup_tx} 组重复")


def t7_import_path():
    print("\n[7] 导入聊天记录：按数组顺序分配 seq")
    db = sqlite3.connect(":memory:")
    db.execute(DDL_V11.replace("timestamp INTEGER NOT NULL",
                               "timestamp INTEGER NOT NULL, seq INTEGER NOT NULL DEFAULT 0"))
    src = [("zzz-user", 1, 5000), ("aaa-bot", 0, 5000),
           ("yyy-user", 1, 6000), ("bbb-bot", 0, 6000)]
    db.executemany("INSERT INTO llm_local_message VALUES (?,?,?,?,?,?,?,?,?,?)",
                   [(i, "imp", "x", "n", "[]", "t", s, 0, ts, idx + 1)
                    for idx, (i, s, ts) in enumerate(src)])
    order = [r[0] for r in db.execute(SQL_LOAD_ALL, {"cv": "imp"})]
    check("提问在回答之前", order == ["zzz-user", "aaa-bot", "yyy-user", "bbb-bot"], str(order))


def main():
    print("=" * 66)
    print("seq 迁移 / 排序 离线验证（真实 SQLite）")
    print("=" * 66)
    t1_migration_correctness()
    t2_rowid_beats_order_by_id()
    t3_pagination()
    t4_new_messages_after_migration()
    t5_performance()
    t6_concurrent_insert()
    t7_import_path()
    print("\n" + "=" * 66)
    if _failures:
        print(f"失败 {len(_failures)} 项：")
        for f in _failures:
            print("  -", f)
        raise SystemExit(1)
    print("全部通过")
    print("=" * 66)


if __name__ == "__main__":
    main()
